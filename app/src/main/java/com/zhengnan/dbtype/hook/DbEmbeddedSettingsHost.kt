package com.zhengnan.dbtype.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.zhengnan.dbtype.ModuleRuntime
import com.zhengnan.dbtype.ui.DbTypeSettingsScreen
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.util.WeakHashMap

/**
 * 单包全内置免 Root 集成版的 Liquid Glass 设置页宿主：
 * 借用豆包主进程内的 FeedbackActivity 托管完整 Compose 设置界面，
 * 实现与 IME 键盘完全同进程共享 SharedPreferences / 词库桥接 / 文件选择器。
 */
internal object DbEmbeddedSettingsHost {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val MODULE_PACKAGE = "com.zhengnan.dbtype"
    private const val MODULE_ACTIVITY = "com.zhengnan.dbtype.MainActivity"
    private const val FEEDBACK_ACTIVITY = "com.bytedance.android.doubaoime.activity.FeedbackActivity"
    private const val BASE_SETTING_ACTIVITY = "com.bytedance.android.doubaoime.activity.BaseSettingActivity"
    private const val APPCOMPAT_ACTIVITY = "androidx.appcompat.app.AppCompatActivity"
    private const val SETTINGS_ACTIVITY_NEXT = "com.bytedance.android.doubaoime.activity.SettingsActivityNext"
    private const val EXTRA_EMBEDDED_SETTINGS = "dbtype_embedded_settings"
    private const val TAG_SETTING_FLOATING_ENTRY = "dbtype_embedded_floating_entry"

    private val ownersByActivity = WeakHashMap<Activity, DbEmbeddedOwners>()

    /** 统一打开 DbType 设置页（独立 Root 模块模式直启 MainActivity，单包集成模式直启宿主 FeedbackActivity）。 */
    fun openSettings(context: Context) {
        val useEmbedded = ModuleRuntime.isEmbeddedMode || !isStandaloneModuleInstalled(context)
        runCatching {
            val intent = if (useEmbedded) {
                Intent().setClassName(DOUBAO_PACKAGE, FEEDBACK_ACTIVITY)
                    .putExtra(EXTRA_EMBEDDED_SETTINGS, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            } else {
                Intent().setClassName(MODULE_PACKAGE, MODULE_ACTIVITY)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(intent)
        }.onFailure {
            Log.e("Failed: openSettings (embedded=$useEmbedded)")
            Log.e(it)
        }
    }

    private fun isStandaloneModuleInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(MODULE_PACKAGE, 0)
        true
    }.getOrDefault(false)

    private fun isEmbeddedSettingsIntent(intent: Intent?): Boolean =
        intent?.getBooleanExtra(EXTRA_EMBEDDED_SETTINGS, false) == true

    /** 在豆包主进程 Hook FeedbackActivity，按 EXTRA_EMBEDDED_SETTINGS 接管为 DbType 设置页。 */
    fun hookMainProcess() {
        runCatching {
            val feedbackClass = loadClassOrNull(FEEDBACK_ACTIVITY) ?: run {
                Log.i("Skip: FeedbackActivity not found for embedded settings host")
                return
            }

            // 阻止豆包初始化原始反馈页布局与表单刷新
            feedbackClass.declaredMethods.firstOrNull {
                it.name == "J" && it.parameterCount == 0
            }?.hookBefore { param ->
                val act = param.thisObject as? Activity ?: return@hookBefore
                if (isEmbeddedSettingsIntent(act.intent)) {
                    param.result = null
                }
            }

            feedbackClass.declaredMethods.firstOrNull {
                it.name == "initView" && it.parameterCount == 0
            }?.hookBefore { param ->
                val act = param.thisObject as? Activity ?: return@hookBefore
                if (isEmbeddedSettingsIntent(act.intent)) {
                    param.result = null
                }
            }

            feedbackClass.declaredMethods.firstOrNull {
                it.name == "O" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }?.hookBefore { param ->
                val act = param.thisObject as? Activity ?: return@hookBefore
                if (isEmbeddedSettingsIntent(act.intent)) {
                    param.result = null
                }
            }

            // 版本无关兜底：拦截 AppCompatActivity.setContentView(int) 防止原生反馈布局覆盖 ComposeView
            loadClassOrNull(APPCOMPAT_ACTIVITY)?.declaredMethods?.firstOrNull {
                it.name == "setContentView" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType
            }?.hookBefore { param ->
                val act = param.thisObject as? Activity ?: return@hookBefore
                if (act.javaClass.name == FEEDBACK_ACTIVITY && isEmbeddedSettingsIntent(act.intent)) {
                    param.result = null
                }
            }

            // 挂载时机放在 BaseSettingActivity.onCreate(Bundle) 返回之后（避免被子类 J() 覆盖）
            val onCreateOwner = loadClassOrNull(BASE_SETTING_ACTIVITY)?.takeIf { cls ->
                cls.declaredMethods.any {
                    it.name == "onCreate" &&
                        it.parameterCount == 1 &&
                        it.parameterTypes[0] == Bundle::class.java
                }
            } ?: findFirstOnCreateDeclarer(feedbackClass)

            onCreateOwner.getDeclaredMethod("onCreate", Bundle::class.java)
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val act = param.thisObject as? Activity ?: return@hookAfter
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookAfter
                    if (!isEmbeddedSettingsIntent(act.intent)) return@hookAfter
                    if (!ownersByActivity.containsKey(act)) {
                        attachEmbeddedUi(act, param[0] as? Bundle)
                    }
                }

            // 兜底：onPostCreate / onNewIntent（兼容 SINGLE_TOP 复用）
            Activity::class.java.getDeclaredMethod("onPostCreate", Bundle::class.java)
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val act = param.thisObject as? Activity ?: return@hookAfter
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookAfter
                    if (!isEmbeddedSettingsIntent(act.intent)) return@hookAfter
                    if (!ownersByActivity.containsKey(act)) {
                        attachEmbeddedUi(act, param[0] as? Bundle)
                    }
                }

            Activity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java)
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val act = param.thisObject as? Activity ?: return@hookAfter
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookAfter
                    val newIntent = param[0] as? Intent ?: return@hookAfter
                    if (isEmbeddedSettingsIntent(newIntent)) {
                        act.intent = newIntent
                        if (!ownersByActivity.containsKey(act)) {
                            attachEmbeddedUi(act, null)
                        }
                    }
                }

            Activity::class.java.getDeclaredMethod("onStart")
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val act = param.thisObject as? Activity ?: return@hookAfter
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookAfter
                    ownersByActivity[act]?.onStart()
                }

            Activity::class.java.getDeclaredMethod("onStop")
                .apply { isAccessible = true }
                .hookBefore { param ->
                    val act = param.thisObject as? Activity ?: return@hookBefore
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookBefore
                    ownersByActivity[act]?.onStop()
                }

            feedbackClass.declaredMethods.firstOrNull {
                it.name == "onResume" && it.parameterCount == 0
            }?.hookAfter { param ->
                val act = param.thisObject as? Activity ?: return@hookAfter
                ownersByActivity[act]?.onResume()
            }

            feedbackClass.declaredMethods.firstOrNull {
                it.name == "onPause" && it.parameterCount == 0
            }?.hookAfter { param ->
                val act = param.thisObject as? Activity ?: return@hookAfter
                ownersByActivity[act]?.onPause()
            }

            feedbackClass.declaredMethods.firstOrNull {
                it.name == "onDestroy" && it.parameterCount == 0
            }?.hookBefore { param ->
                val act = param.thisObject as? Activity ?: return@hookBefore
                ownersByActivity.remove(act)?.onDestroy()
            }

            feedbackClass.declaredMethods.firstOrNull {
                it.name == "onBackPressed" && it.parameterCount == 0
            }?.hookBefore { param ->
                val act = param.thisObject as? Activity ?: return@hookBefore
                val owners = ownersByActivity[act] ?: return@hookBefore
                if (owners.onBackPressedDispatcher.hasEnabledCallbacks()) {
                    owners.onBackPressedDispatcher.onBackPressed()
                    param.result = null
                }
            }

            Activity::class.java.getDeclaredMethod(
                "onActivityResult",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Intent::class.java
            ).apply { isAccessible = true }.hookBefore { param ->
                val act = param.thisObject as? Activity ?: return@hookBefore
                val owners = ownersByActivity[act] ?: return@hookBefore
                val reqCode = param[0] as Int
                val resCode = param[1] as Int
                val data = param[2] as? Intent
                if (owners.activityResultRegistry.dispatchResult(reqCode, resCode, data)) {
                    param.result = null
                }
            }

            Log.i("Success: Hook Doubao FeedbackActivity as DbType embedded settings host (onCreate=${onCreateOwner.name})")
        }.onFailure {
            Log.e(it)
        }
    }

    private fun findFirstOnCreateDeclarer(startClass: Class<*>): Class<*> {
        var cursor: Class<*>? = startClass
        while (cursor != null) {
            val declared = cursor.declaredMethods.any {
                it.name == "onCreate" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Bundle::class.java
            }
            if (declared) return cursor
            cursor = cursor.superclass
        }
        return Activity::class.java
    }

    /** 在豆包 :Setting 进程首页右下角注入「✨ DbType 美化设置」悬浮胶囊，方便免 Root 用户直达设置。 */
    fun hookSettingProcessEntry() {
        runCatching {
            val settingsClass = loadClassOrNull(SETTINGS_ACTIVITY_NEXT) ?: return
            settingsClass.declaredMethods.firstOrNull {
                it.name == "onResume" && it.parameterCount == 0
            }?.hookAfter { param ->
                if (!ModuleRuntime.isEmbeddedMode) return@hookAfter
                val activity = param.thisObject as? Activity ?: return@hookAfter
                injectFloatingEntry(activity)
            }
            Log.i("Success: Hook Doubao SettingsActivityNext floating entry")
        }.onFailure {
            Log.i("Skip: SettingsActivityNext floating entry unavailable (${it.message})")
        }
    }

    private fun injectFloatingEntry(activity: Activity) {
        val decor = activity.window?.decorView as? FrameLayout ?: return
        if (decor.findViewWithTag<View>(TAG_SETTING_FLOATING_ENTRY) != null) return

        val dm = activity.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

        val pill = TextView(activity).apply {
            tag = TAG_SETTING_FLOATING_ENTRY
            text = "✨ DbType 美化设置"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(16f), 0, dp(16f), 0)
            elevation = dp(8f).toFloat()
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF4F84FF.toInt(), 0xFF7B61FF.toInt())
            ).apply {
                cornerRadius = dp(999f).toFloat()
            }
            setOnClickListener { openSettings(activity) }
        }
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(42f),
            Gravity.BOTTOM or Gravity.END
        ).apply {
            rightMargin = dp(18f)
            bottomMargin = dp(34f)
        }
        ViewCompat.setOnApplyWindowInsetsListener(pill) { v, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val params = v.layoutParams as? FrameLayout.LayoutParams
            if (params != null) {
                params.bottomMargin = navBottom + dp(20f)
                v.layoutParams = params
            }
            insets
        }
        decor.addView(pill, lp)
    }

    private fun attachEmbeddedUi(activity: Activity, savedInstanceState: Bundle?) {
        runCatching {
            runCatching {
                val getSupportActionBar = activity.javaClass.getMethod("getSupportActionBar")
                val bar = getSupportActionBar.invoke(activity)
                if (bar != null) {
                    bar.javaClass.getMethod("hide").invoke(bar)
                }
            }
            runCatching {
                activity.actionBar?.hide()
            }

            val window = activity.window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
            val isDark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }

            val owners = DbEmbeddedOwners(activity)
            owners.performRestore(savedInstanceState)
            ownersByActivity[activity] = owners

            val decor = window.decorView
            decor.setViewTreeLifecycleOwner(owners)
            decor.setViewTreeViewModelStoreOwner(owners)
            decor.setViewTreeSavedStateRegistryOwner(owners)
            decor.setViewTreeOnBackPressedDispatcherOwner(owners)

            val composeView = ComposeView(activity).apply {
                setViewTreeLifecycleOwner(owners)
                setViewTreeViewModelStoreOwner(owners)
                setViewTreeSavedStateRegistryOwner(owners)
                setViewTreeOnBackPressedDispatcherOwner(owners)
                setContent {
                    CompositionLocalProvider(
                        LocalActivityResultRegistryOwner provides owners,
                        LocalOnBackPressedDispatcherOwner provides owners
                    ) {
                        DbTypeSettingsScreen(context = activity)
                    }
                }
            }
            activity.setContentView(composeView)
            owners.onCreateAndStart()
            Log.i("Mounted embedded DbType Compose settings UI in FeedbackActivity")
        }.onFailure {
            Log.e("Failed: mount embedded DbType settings UI")
            Log.e(it)
        }
    }

    private class DbEmbeddedOwners(
        private val activity: Activity
    ) : LifecycleOwner,
        ViewModelStoreOwner,
        SavedStateRegistryOwner,
        OnBackPressedDispatcherOwner,
        ActivityResultRegistryOwner {

        private val lifecycleRegistry = LifecycleRegistry(this)
        private val store = ViewModelStore()
        private val savedStateController = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val viewModelStore: ViewModelStore
            get() = store

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateController.savedStateRegistry

        override val onBackPressedDispatcher: OnBackPressedDispatcher = OnBackPressedDispatcher {
            activity.finish()
        }

        override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) {
                val synchronousResult = contract.getSynchronousResult(activity, input)
                if (synchronousResult != null) {
                    activity.window?.decorView?.post {
                        dispatchResult(requestCode, synchronousResult.value)
                    }
                    return
                }
                val intent = contract.createIntent(activity, input)
                runCatching {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(intent, requestCode, options?.toBundle())
                }.onFailure {
                    Log.e("Failed: embedded ActivityResult launch")
                    Log.e(it)
                }
            }
        }

        fun performRestore(savedInstanceState: Bundle?) {
            savedStateController.performAttach()
            savedStateController.performRestore(savedInstanceState)
        }

        fun onCreateAndStart() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }

        fun onStart() {
            if (lifecycleRegistry.currentState == Lifecycle.State.CREATED) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            }
        }

        fun onResume() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun onPause() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }

        fun onStop() {
            if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            }
        }

        fun onDestroy() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            store.clear()
        }
    }

    fun prepareForHotReload() {
        ownersByActivity.values.forEach { runCatching { it.onDestroy() } }
        ownersByActivity.clear()
    }
}
