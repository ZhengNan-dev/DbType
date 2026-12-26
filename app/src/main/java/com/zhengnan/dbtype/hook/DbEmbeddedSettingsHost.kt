package com.zhengnan.dbtype.hook

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.content.res.AssetManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.TypedArray
import android.content.res.XmlResourceParser
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.AttributeSet
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.ui.DbTypeSettingsScreen
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.io.InputStream
import java.util.WeakHashMap

/**
 * 单包全内置免 Root 集成版的 Liquid Glass 设置页宿主：
 * 借用豆包主进程内的 FeedbackActivity 托管完整 Compose 设置界面，
 * 并通过独立的 DbEmbeddedResources / DbEmbeddedContextWrapper 彻底隔离 0x7f 资源表，
 * 根治开启无障碍服务（如 GKD）、打开「功能」Tab、点击输入框或 Android 16/三星机型的闪退与白屏。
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

    fun isStandaloneModuleInstalled(context: Context): Boolean = runCatching {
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

            // 统一在 Activity 基类监听生命周期，防止混淆/不同系统版本下状态机停留在 STARTED
            Activity::class.java.getDeclaredMethod("onStart")
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val act = param.thisObject as? Activity ?: return@hookAfter
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookAfter
                    ownersByActivity[act]?.onStart()
                }

            Activity::class.java.getDeclaredMethod("onResume")
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val act = param.thisObject as? Activity ?: return@hookAfter
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookAfter
                    if (isEmbeddedSettingsIntent(act.intent) && !ownersByActivity.containsKey(act)) {
                        attachEmbeddedUi(act, null)
                    }
                    ownersByActivity[act]?.onResume()
                }

            Activity::class.java.getDeclaredMethod("onPause")
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val act = param.thisObject as? Activity ?: return@hookAfter
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookAfter
                    ownersByActivity[act]?.onPause()
                }

            Activity::class.java.getDeclaredMethod("onStop")
                .apply { isAccessible = true }
                .hookBefore { param ->
                    val act = param.thisObject as? Activity ?: return@hookBefore
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookBefore
                    ownersByActivity[act]?.onStop()
                }

            Activity::class.java.getDeclaredMethod("onDestroy")
                .apply { isAccessible = true }
                .hookBefore { param ->
                    val act = param.thisObject as? Activity ?: return@hookBefore
                    if (act.javaClass.name != FEEDBACK_ACTIVITY) return@hookBefore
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

    /** 在豆包 :Setting 进程首页右下角注入「✨ DbType 美化设置」悬浮胶囊，兼容 One UI / Android 16 延迟窗口层。 */
    fun hookSettingProcessEntry() {
        runCatching {
            Activity::class.java.getDeclaredMethod("onResume")
                .apply { isAccessible = true }
                .hookAfter { param ->
                    val activity = param.thisObject as? Activity ?: return@hookAfter
                    if (activity.javaClass.name != SETTINGS_ACTIVITY_NEXT) return@hookAfter
                    if (!ModuleRuntime.isEmbeddedMode && isStandaloneModuleInstalled(activity)) return@hookAfter
                    activity.window?.decorView?.post { injectFloatingEntry(activity) }
                }

            loadClassOrNull(SETTINGS_ACTIVITY_NEXT)?.declaredMethods?.firstOrNull {
                it.name == "onWindowFocusChanged" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }?.hookAfter { param ->
                val hasFocus = param[0] as? Boolean ?: return@hookAfter
                if (!hasFocus) return@hookAfter
                val activity = param.thisObject as? Activity ?: return@hookAfter
                if (!ModuleRuntime.isEmbeddedMode && isStandaloneModuleInstalled(activity)) return@hookAfter
                activity.window?.decorView?.post { injectFloatingEntry(activity) }
            }
            Log.i("Success: Hook Doubao SettingsActivityNext floating entry")
        }.onFailure {
            Log.i("Skip: SettingsActivityNext floating entry unavailable (${it.message})")
        }
    }

    private fun injectFloatingEntry(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? FrameLayout ?: return
        decor.findViewWithTag<View>(TAG_SETTING_FLOATING_ENTRY)?.let { existing ->
            existing.bringToFront()
            return
        }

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
            elevation = dp(12f).toFloat()
            translationZ = dp(12f).toFloat()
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
        pill.bringToFront()
        ViewCompat.requestApplyInsets(pill)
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
            runCatching { activity.actionBar?.hide() }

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

            // 为 ComposeView 创建完全隔离的模块 Resources 上下文，彻底消灭与豆包 0x7f 资源冲突
            val moduleAssets = ModuleRuntime.getModuleAssetManager()
            val composeContext: Context = if (moduleAssets != null) {
                val embeddedRes = DbEmbeddedResources(moduleAssets, activity.resources)
                DbEmbeddedContextWrapper(activity, embeddedRes, moduleAssets)
            } else {
                Log.i("Warning: moduleAssetManager unavailable, falling back to host context")
                activity
            }

            val owners = DbEmbeddedOwners(activity)
            owners.performRestore(savedInstanceState)
            ownersByActivity[activity] = owners

            val decor = window.decorView
            decor.setViewTreeLifecycleOwner(owners)
            decor.setViewTreeViewModelStoreOwner(owners)
            decor.setViewTreeSavedStateRegistryOwner(owners)
            decor.setViewTreeOnBackPressedDispatcherOwner(owners)

            val composeView = ComposeView(composeContext).apply {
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
            Log.i(
                "Mounted embedded DbType Compose settings UI in FeedbackActivity " +
                    "(isolatedRes=${composeContext !== activity}, sdk=${Build.VERSION.SDK_INT})"
            )
        }.onFailure { err ->
            Log.e("Failed: mount embedded DbType settings UI")
            Log.e(err)
            showDiagnosticFallbackUi(activity, err)
        }
    }

    /** 挂载异常时的纯原生兜底诊断页，绝不留空白屏。 */
    private fun showDiagnosticFallbackUi(activity: Activity, error: Throwable) {
        runCatching {
            val dm = activity.resources.displayMetrics
            fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)

            val summary = buildString {
                appendLine("DbType 集成设置页加载异常")
                appendLine("版本：${ModuleRuntime.MODULE_VERSION} | embedded=${ModuleRuntime.isEmbeddedMode}")
                appendLine("机型：${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("系统：Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                appendLine("模块资源：${if (ModuleRuntime.getModuleAssetManager() != null) "已就绪" else "未就绪"}")
                appendLine("错误：${error.javaClass.name}: ${error.message}")
                appendLine()
                append(android.util.Log.getStackTraceString(error).take(2400))
            }

            val root = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.WHITE)
                setPadding(dp(20f), dp(52f), dp(20f), dp(28f))
            }
            val title = TextView(activity).apply {
                text = "DbType 设置页加载异常"
                textSize = 19f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF1A1D24.toInt())
            }
            val subtitle = TextView(activity).apply {
                text = "请点击下方按钮复制报错信息反馈，或尝试切换精简渲染模式重试。"
                textSize = 13f
                setTextColor(0xFF5A6070.toInt())
                setPadding(0, dp(6f), 0, dp(14f))
            }
            val btnRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            fun makeButton(label: String, bgColor: Int, fgColor: Int, onClick: () -> Unit): TextView =
                TextView(activity).apply {
                    text = label
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(fgColor)
                    setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12f).toFloat()
                        setColor(bgColor)
                    }
                    setOnClickListener { onClick() }
                }

            val copyBtn = makeButton("一键复制错误日志", 0xFF4F84FF.toInt(), Color.WHITE) {
                runCatching {
                    val cm = activity.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("DbType Error", summary))
                    Toast.makeText(activity, "已复制错误日志", Toast.LENGTH_SHORT).show()
                }
            }
            val retryBtn = makeButton("精简模式重试", 0xFFEEF1F7.toInt(), 0xFF1A1D24.toInt()) {
                runCatching {
                    val cur = DbTypeSettings.readProfiles(activity)
                    DbTypeSettings.save(activity, cur.copy(powerSaveReduceUiGlass = true), null)
                    ownersByActivity.remove(activity)?.onDestroy()
                    attachEmbeddedUi(activity, null)
                }
            }
            btnRow.addView(copyBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8f)
            })
            btnRow.addView(retryBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val scroll = ScrollView(activity).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(12f).toFloat()
                    setColor(0xFFF5F7FA.toInt())
                }
                setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            }
            val logTv = TextView(activity).apply {
                text = summary
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextColor(0xFF2B2F3A.toInt())
                setTextIsSelectable(true)
            }
            scroll.addView(logTv, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            root.addView(title)
            root.addView(subtitle)
            root.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14f)
            })
            root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            activity.setContentView(root)
        }
    }

    /**
     * 独立模块资源上下文：
     * - getAssets() / getResources() / getTheme() 100% 指向 DbType 模块 APK（零 0x7f 碰撞）
     * - SharedPreferences / filesDir / startActivity / SystemService 全量透传宿主 Activity
     */
    private class DbEmbeddedContextWrapper(
        base: Activity,
        private val embeddedResources: Resources,
        private val moduleAssets: AssetManager
    ) : ContextThemeWrapper(base, 0) {
        private var isolatedTheme: Resources.Theme? = null

        override fun getAssets(): AssetManager = moduleAssets

        override fun getResources(): Resources = embeddedResources

        override fun getTheme(): Resources.Theme {
            isolatedTheme?.let { return it }
            val created = embeddedResources.newTheme()
            val isDark = (embeddedResources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val frameworkTheme = if (isDark) {
                android.R.style.Theme_Material_NoActionBar
            } else {
                android.R.style.Theme_Material_Light_NoActionBar
            }
            created.applyStyle(frameworkTheme, true)
            return created.also { isolatedTheme = it }
        }

        override fun getClassLoader(): ClassLoader =
            DbEmbeddedSettingsHost::class.java.classLoader ?: super.getClassLoader()
    }

    /**
     * 优先解析 DbType 独立 Resources，仅在 Resources.NotFoundException 时安全回退至宿主 Resources。
     */
    @Suppress("DEPRECATION")
    private class DbEmbeddedResources(
        moduleAssets: AssetManager,
        private val hostRes: Resources
    ) : Resources(moduleAssets, hostRes.displayMetrics, hostRes.configuration) {

        private inline fun <T> withFallback(block: () -> T, fallback: () -> T): T = try {
            block()
        } catch (_: NotFoundException) {
            fallback()
        }

        override fun getDisplayMetrics(): DisplayMetrics = hostRes.displayMetrics

        override fun getConfiguration(): Configuration = hostRes.configuration

        override fun getString(id: Int): String = withFallback({ super.getString(id) }, { hostRes.getString(id) })

        override fun getString(id: Int, vararg formatArgs: Any?): String =
            withFallback({ super.getString(id, *formatArgs) }, { hostRes.getString(id, *formatArgs) })

        override fun getText(id: Int): CharSequence = withFallback({ super.getText(id) }, { hostRes.getText(id) })

        override fun getText(id: Int, def: CharSequence?): CharSequence? =
            withFallback({ super.getText(id, def) }, { hostRes.getText(id, def) })

        override fun getQuantityString(id: Int, quantity: Int): String =
            withFallback({ super.getQuantityString(id, quantity) }, { hostRes.getQuantityString(id, quantity) })

        override fun getQuantityString(id: Int, quantity: Int, vararg formatArgs: Any?): String =
            withFallback({ super.getQuantityString(id, quantity, *formatArgs) }, { hostRes.getQuantityString(id, quantity, *formatArgs) })

        override fun getQuantityText(id: Int, quantity: Int): CharSequence =
            withFallback({ super.getQuantityText(id, quantity) }, { hostRes.getQuantityText(id, quantity) })

        override fun getStringArray(id: Int): Array<String> =
            withFallback({ super.getStringArray(id) }, { hostRes.getStringArray(id) })

        override fun getIntArray(id: Int): IntArray =
            withFallback({ super.getIntArray(id) }, { hostRes.getIntArray(id) })

        override fun getBoolean(id: Int): Boolean =
            withFallback({ super.getBoolean(id) }, { hostRes.getBoolean(id) })

        override fun getInteger(id: Int): Int =
            withFallback({ super.getInteger(id) }, { hostRes.getInteger(id) })

        override fun getDimension(id: Int): Float =
            withFallback({ super.getDimension(id) }, { hostRes.getDimension(id) })

        override fun getDimensionPixelSize(id: Int): Int =
            withFallback({ super.getDimensionPixelSize(id) }, { hostRes.getDimensionPixelSize(id) })

        override fun getDimensionPixelOffset(id: Int): Int =
            withFallback({ super.getDimensionPixelOffset(id) }, { hostRes.getDimensionPixelOffset(id) })

        override fun getColor(id: Int): Int =
            withFallback({ super.getColor(id) }, { hostRes.getColor(id) })

        override fun getColor(id: Int, theme: Theme?): Int =
            withFallback({ super.getColor(id, theme) }, { hostRes.getColor(id, theme) })

        override fun getColorStateList(id: Int): ColorStateList =
            withFallback({ super.getColorStateList(id) }, { hostRes.getColorStateList(id) })

        override fun getColorStateList(id: Int, theme: Theme?): ColorStateList =
            withFallback({ super.getColorStateList(id, theme) }, { hostRes.getColorStateList(id, theme) })

        override fun getDrawable(id: Int): Drawable =
            withFallback({ super.getDrawable(id) }, { hostRes.getDrawable(id) })

        override fun getDrawable(id: Int, theme: Theme?): Drawable =
            withFallback({ super.getDrawable(id, theme) }, { hostRes.getDrawable(id, theme) })

        override fun getDrawableForDensity(id: Int, density: Int): Drawable? =
            withFallback({ super.getDrawableForDensity(id, density) }, { hostRes.getDrawableForDensity(id, density) })

        override fun getDrawableForDensity(id: Int, density: Int, theme: Theme?): Drawable? =
            withFallback({ super.getDrawableForDensity(id, density, theme) }, { hostRes.getDrawableForDensity(id, density, theme) })

        override fun getLayout(id: Int): XmlResourceParser =
            withFallback({ super.getLayout(id) }, { hostRes.getLayout(id) })

        override fun getXml(id: Int): XmlResourceParser =
            withFallback({ super.getXml(id) }, { hostRes.getXml(id) })

        override fun openRawResource(id: Int): InputStream =
            withFallback({ super.openRawResource(id) }, { hostRes.openRawResource(id) })

        override fun openRawResourceFd(id: Int): AssetFileDescriptor =
            withFallback({ super.openRawResourceFd(id) }, { hostRes.openRawResourceFd(id) })

        override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int {
            val hit = super.getIdentifier(name, defType, defPackage)
            return if (hit != 0) hit else hostRes.getIdentifier(name, defType, defPackage)
        }

        override fun getResourceName(resid: Int): String =
            withFallback({ super.getResourceName(resid) }, { hostRes.getResourceName(resid) })

        override fun getResourcePackageName(resid: Int): String =
            withFallback({ super.getResourcePackageName(resid) }, { hostRes.getResourcePackageName(resid) })

        override fun getResourceTypeName(resid: Int): String =
            withFallback({ super.getResourceTypeName(resid) }, { hostRes.getResourceTypeName(resid) })

        override fun getResourceEntryName(resid: Int): String =
            withFallback({ super.getResourceEntryName(resid) }, { hostRes.getResourceEntryName(resid) })

        override fun getValue(id: Int, outValue: TypedValue?, resolveRefs: Boolean) =
            withFallback({ super.getValue(id, outValue, resolveRefs) }, { hostRes.getValue(id, outValue, resolveRefs) })

        override fun getValue(name: String?, outValue: TypedValue?, resolveRefs: Boolean) =
            withFallback({ super.getValue(name, outValue, resolveRefs) }, { hostRes.getValue(name, outValue, resolveRefs) })

        override fun obtainAttributes(set: AttributeSet?, attrs: IntArray?): TypedArray =
            super.obtainAttributes(set, attrs)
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
