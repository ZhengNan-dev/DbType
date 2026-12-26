package com.zhengnan.dbtype.hook

import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Binder
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import com.zhengnan.dbtype.MiuiBottomInsetCompensation
import com.zhengnan.dbtype.MiuiBottomInsetUpdate
import com.zhengnan.dbtype.MiuiFullscreenSpacerLayout
import com.zhengnan.dbtype.PropertyUtils
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.xposed.HookEnvironment
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.findMethod
import com.zhengnan.dbtype.xposed.getObjectAs
import com.zhengnan.dbtype.xposed.getStaticObject
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.hookReplace
import com.zhengnan.dbtype.xposed.hookReturnConstant
import com.zhengnan.dbtype.xposed.invokeMethodAs
import com.zhengnan.dbtype.xposed.invokeStaticMethodAuto
import com.zhengnan.dbtype.xposed.loadClassOrNull
import com.zhengnan.dbtype.xposed.putStaticObject
import com.zhengnan.dbtype.xposed.sameAs
import dalvik.system.BaseDexClassLoader
import org.luckypray.dexkit.DexKitBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** MIUI / HyperOS 全面屏底栏解锁、透明底栏与剪贴板白名单适配（在非小米设备零执行）。 */
internal object MiuiBottomBarHooks {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val MIUI_INPUT_PROVIDER = "com.miui.provider.InputProvider"
    private const val INPUT_METHOD_BOTTOM_MANAGER = "com.miui.inputmethod.InputMethodBottomManager"
    private const val TRANSPARENT_BOTTOM_DARK = 0xFFF5F5F5.toInt()
    private const val TRANSPARENT_BOTTOM_LIGHT = 0xFF202020.toInt()

    private val installedTokens = ConcurrentHashMap.newKeySet<String>()
    private val imeInputFramesByDecor = WeakHashMap<View, WeakReference<ViewGroup>>()
    private val compensations = WeakHashMap<ViewGroup, MiuiBottomInsetCompensation>()
    private val adjustedContentViews = WeakHashMap<ViewGroup, WeakReference<View>>()
    private val adjustedNaviPaddings = WeakHashMap<View, Int>()
    private val frameViews = WeakHashMap<ViewGroup, Triple<WeakReference<ViewGroup>, WeakReference<View>, WeakReference<View>>>()
    private var navBarColor: Int? = null

    fun isMiuiImeSupported(): Boolean = PropertyUtils["ro.miui.support_miui_ime_bottom", "0"] == "1"

    fun installSystemServerHook() {
        if (!isMiuiImeSupported()) return
        runCatching {
            findMethod("com.android.server.inputmethod.InputMethodManagerServiceImpl") {
                name == "isCallingBetweenCustomIME"
            }.hookAfter { param ->
                if (param.result == true) return@hookAfter
                val context = param[0] as? Context ?: return@hookAfter
                val uid = param[1] as? Int ?: return@hookAfter
                val currentIme = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.DEFAULT_INPUT_METHOD
                )?.substringBefore('/') ?: return@hookAfter
                val packages = context.packageManager.getPackagesForUid(uid) ?: return@hookAfter
                if (packages.contains(currentIme)) param.result = true
            }
            Log.i("Success: Hook MIUI system_server custom IME permission")
        }.onFailure { Log.i("Skip: MIUI system_server IME permission hook") }
    }

    fun installPhraseValidationHook(sourceDir: String, classLoader: ClassLoader) {
        if (!isMiuiImeSupported()) return
        runCatching {
            System.loadLibrary("dexkit")
            DexKitBridge.create(sourceDir).use { bridge ->
                val validationMethod = bridge.findMethod {
                    matcher {
                        declaredClass = MIUI_INPUT_PROVIDER
                        returnType = "boolean"
                        usingStrings(
                            "InputProvider",
                            "Invalid caller UID: ",
                            "No package name for UID: ",
                            "Package validation failed: ",
                            "Unexpected error during package validation"
                        )
                    }
                }.singleOrNull()?.getMethodInstance(classLoader)
                    // 澎湃 4 宽松兜底匹配
                    ?: bridge.findMethod {
                        matcher {
                            declaredClass = MIUI_INPUT_PROVIDER
                            returnType = "boolean"
                            usingStrings("Package validation failed")
                        }
                    }.firstOrNull()?.getMethodInstance(classLoader)
                    ?: bridge.findMethod {
                        matcher {
                            declaredClass = MIUI_INPUT_PROVIDER
                            returnType = "boolean"
                            usingStrings("Invalid caller UID")
                        }
                    }.firstOrNull()?.getMethodInstance(classLoader)
                    ?: return@use
                validationMethod.hookBefore { param ->
                    runCatching {
                        val provider = param.thisObject ?: return@runCatching
                        val context = provider.invokeMethodAs<Context>("getContext") ?: return@runCatching
                        val currentIme = Settings.Secure.getString(
                            context.contentResolver,
                            Settings.Secure.DEFAULT_INPUT_METHOD
                        )?.substringBefore('/') ?: return@runCatching
                        val pkgs = context.packageManager.getPackagesForUid(Binder.getCallingUid()) ?: return@runCatching
                        if (pkgs.contains(currentIme)) param.result = true
                    }
                }
                Log.i("Success: Hook MIUI InputProvider clipboard validation")
            }
        }.onFailure { Log.i("Skip: MIUI InputProvider validation hook") }
    }

    private fun isClassicThreeButtonNav(context: Context): Boolean = runCatching {
        Settings.Secure.getInt(context.contentResolver, "navigation_mode", 2) == 0
    }.getOrDefault(false)

    fun installDoubaoMiuiHooks(classLoader: ClassLoader) {
        if (!isMiuiImeSupported()) return
        // 默认关闭小米底栏解锁：避免免 Root 集成版 / 未勾系统作用域时出现底部过高与空白假剪贴板
        if (!DbTypeSettings.readProfilesXposed().featureMiuiBottomBar) {
            Log.i("Skip: MIUI bottom bar unlock disabled by user setting")
            return
        }
        val injector = loadClassOrNull("android.inputmethodservice.InputMethodServiceInjector", classLoader)
            ?: loadClassOrNull("android.inputmethodservice.InputMethodServiceStubImpl", classLoader)
        injector?.let { clazz ->
            runCatching { clazz.putStaticObject("sIsImeSupport", 1) }
            runCatching { clazz.getMethod("isXiaoAiEnable").hookReturnConstant(false) }
            hookBottomViewTransparency(clazz)
        }
        runCatching {
            findMethod("android.inputmethodservice.InputMethodServiceInjector\$MiuiSwitchInputMethodListener", classLoader) {
                name == "deleteNotSupportIme"
            }.hookReturnConstant(null)
        }
        runCatching {
            findMethod("android.inputmethodservice.InputMethodModuleManager", classLoader) {
                name == "loadDex" && parameterTypes.sameAs(ClassLoader::class.java, String::class.java)
            }.hookBefore { param ->
                val targetLoader = param[0] as? ClassLoader ?: return@hookBefore
                val dexPath = param[1] as? String ?: return@hookBefore
                if (targetLoader !is BaseDexClassLoader) return@hookBefore
                if (loadClassOrNull(INPUT_METHOD_BOTTOM_MANAGER, targetLoader) == null) {
                    targetLoader.invokeMethodAs<Any?>("addDexPath", dexPath)
                }
                installBottomManagerHooks(targetLoader)
                param.result = null
            }
        }
        Log.i("Success: Installed MIUI bottom bar unlock for Doubao")
    }

    private fun installBottomManagerHooks(classLoader: ClassLoader) {
        runCatching {
            findMethod("$INPUT_METHOD_BOTTOM_MANAGER\$MiuiSwitchInputMethodListener", classLoader) {
                name == "deleteNotSupportIme"
            }.hookReturnConstant(null)
        }
        val bottomMgr = loadClassOrNull(INPUT_METHOD_BOTTOM_MANAGER, classLoader) ?: return
        runCatching { bottomMgr.putStaticObject("sIsImeSupport", 1) }
        runCatching { bottomMgr.getMethod("isXiaoAiEnable").hookReturnConstant(false) }
        hookBottomInsetCompatibility(bottomMgr)
        hookSupportImeList(bottomMgr)
        hookMiuiClipboardMaterial(bottomMgr)
    }

    private fun hookSupportImeList(clazz: Class<*>) {
        val token = "getSupportIme:${System.identityHashCode(clazz.classLoader)}"
        if (!installedTokens.add(token)) return
        runCatching {
            clazz.getDeclaredMethod("getSupportIme").apply { isAccessible = true }.hookReplace {
                val helper = clazz.getStaticObject("sBottomViewHelper") ?: return@hookReplace null
                helper.getObjectAs<InputMethodManager>("mImm")?.enabledInputMethodList
            }
        }
    }

    private fun hookMiuiClipboardMaterial(clazz: Class<*>) {
        val token = "clipboard:${System.identityHashCode(clazz.classLoader)}"
        if (!installedTokens.add(token)) return
        runCatching {
            val enabled = clazz.getDeclaredMethod("isHyperMaterialEnabled")
            val popup = clazz.getDeclaredField("sClipboardWindow").apply { isAccessible = true }
            val hidden = popup.type.getDeclaredField("mInputAreaHidden").apply { isAccessible = true }
            if (Modifier.isStatic(enabled.modifiers) && Modifier.isStatic(popup.modifiers) &&
                PopupWindow::class.java.isAssignableFrom(popup.type)
            ) {
                enabled.hookReturnConstant(true)
                var prev = WeakReference<PopupWindow>(null)
                DbWindowHooks.setMiuiClipboardVisibilityProvider {
                    val win = (popup.get(null) as? PopupWindow)?.also {
                        if (prev.get() !== it) prev = WeakReference(it)
                    } ?: prev.get()
                    val active = win != null && (win.isShowing || hidden.getBoolean(win))
                    if (!active) prev.clear()
                    active
                }
            }
        }
    }

    private fun hookBottomViewTransparency(clazz: Class<*>) {
        val token = "phraseBg:${clazz.name}"
        if (!installedTokens.add(token)) return
        runCatching {
            val setNav = findMethod("com.android.internal.policy.PhoneWindow") {
                name == "setNavigationBarColor" && parameterTypes.sameAs(Int::class.java)
            }
            setNav.hookBefore { param -> param[0] = Color.TRANSPARENT }
            setNav.hookAfter {
                navBarColor = Color.TRANSPARENT
                customizeBottomColor(clazz)
            }
            clazz.findMethod { name == "customizeBottomViewColor" }.hookBefore { param ->
                if (param.argumentCount > 1 && param[1] is Int) param[1] = Color.TRANSPARENT
                val c = resolveContentColor()
                if (param.argumentCount > 2 && param[2] is Int) param[2] = c
                if (param.argumentCount > 3 && param[3] is Int) param[3] = Color.argb(0x66, Color.red(c), Color.green(c), Color.blue(c))
            }
            clazz.findMethod { name == "addMiuiBottomView" }.hookAfter {
                customizeBottomColor(clazz)
            }
        }
    }

    private fun customizeBottomColor(clazz: Class<*>) {
        val c = resolveContentColor()
        runCatching {
            clazz.invokeStaticMethodAuto(
                "customizeBottomViewColor",
                true,
                Color.TRANSPARENT,
                c,
                Color.argb(0x66, Color.red(c), Color.green(c), Color.blue(c))
            )
        }
    }

    private fun resolveContentColor(): Int =
        if (DbTypeSettings.isHostDarkMode(Resources.getSystem())) TRANSPARENT_BOTTOM_DARK else TRANSPARENT_BOTTOM_LIGHT

    private fun hookBottomInsetCompatibility(clazz: Class<*>) {
        val token = "bottomInset:${System.identityHashCode(clazz.classLoader)}"
        if (!installedTokens.add(token)) return
        runCatching {
            clazz.findMethod {
                name == "addMiuiBottomView" && Modifier.isStatic(modifiers) &&
                    parameterTypes.size >= 6 &&
                    Context::class.java.isAssignableFrom(parameterTypes[0]) &&
                    LayoutInflater::class.java.isAssignableFrom(parameterTypes[1]) &&
                    ViewGroup::class.java.isAssignableFrom(parameterTypes[2]) &&
                    ViewGroup::class.java.isAssignableFrom(parameterTypes[3]) &&
                    View::class.java.isAssignableFrom(parameterTypes[4]) &&
                    View::class.java.isAssignableFrom(parameterTypes[5])
            }.hookAfter { param ->
                val fs = param.argumentOrNull(2) as? ViewGroup ?: return@hookAfter
                val inf = param.argumentOrNull(3) as? ViewGroup ?: return@hookAfter
                val root = param.argumentOrNull(4) as? View ?: return@hookAfter
                val bot = param.argumentOrNull(5) as? View ?: return@hookAfter
                frameViews[inf] = Triple(WeakReference(fs), WeakReference(root), WeakReference(bot))
                imeInputFramesByDecor[root.rootView] = WeakReference(inf)
            }
            hookRootMeasurement()
            clazz.declaredMethods
                .filter { it.name == "onWindowShown" || it.name == "changeViewForMiuiBottom" }
                .forEach { method ->
                    method.isAccessible = true
                    method.hookAfter { reconcileCurrentFrame(clazz) }
                }
        }
    }

    private fun hookRootMeasurement() {
        if (!installedTokens.add("miuiRootMeasure")) return
        runCatching {
            InputMethodService::class.java.declaredMethods.filter {
                it.name == "showWindow" || it.name == "hideWindow" ||
                    it.name == "doStartInput" || it.name == "updateFullscreenMode"
            }.forEach { m ->
                m.isAccessible = true
                m.hookBefore { param ->
                    val inputFrame = param.thisObject?.getObjectAs<ViewGroup>("mInputFrame") ?: return@hookBefore
                    restoreFrame(inputFrame, frameViews[inputFrame]?.first?.get())
                }
            }
            findMethod("android.view.ViewRootImpl") {
                name == "dispatchApplyInsets" && parameterTypes.sameAs(View::class.java)
            }.hookBefore { param ->
                val decor = param.argumentOrNull(0) as? View ?: return@hookBefore
                val inputFrame = imeInputFramesByDecor[decor]?.get() ?: return@hookBefore
                restoreFrame(inputFrame, frameViews[inputFrame]?.first?.get())
            }
            findMethod("com.android.internal.policy.DecorView") {
                name == "onMeasure" && parameterTypes.sameAs(Int::class.java, Int::class.java)
            }.hookBefore { param ->
                val inputFrame = imeInputFramesByDecor[param.thisObject]?.get() ?: return@hookBefore
                reconcileFrame(inputFrame)
            }
        }
    }

    private fun reconcileCurrentFrame(clazz: Class<*>) {
        val helper = runCatching { clazz.getStaticObject("sBottomViewHelper") }.getOrNull()
        val inputFrame = helper?.getObjectAs<ViewGroup>("mInputFrame") ?: return
        if (!frameViews.containsKey(inputFrame)) {
            val fs = helper.getObjectAs<ViewGroup>("mFullscreenArea") ?: return
            val root = helper.getObjectAs<View>("mRootView") ?: return
            val bot = helper.getObjectAs<View>("mMiuiBottomArea") ?: return
            frameViews[inputFrame] = Triple(WeakReference(fs), WeakReference(root), WeakReference(bot))
            imeInputFramesByDecor[root.rootView] = WeakReference(inputFrame)
        }
        reconcileFrame(inputFrame)
    }

    private fun reconcileFrame(inputFrame: ViewGroup) {
        if (inputFrame.context.packageName != DOUBAO_PACKAGE) return
        val fv = frameViews[inputFrame] ?: return
        val fullscreenArea = fv.first.get() ?: return
        val rootView = fv.second.get() ?: return
        val bottomArea = fv.third.get() ?: return
        val contentView = (0 until inputFrame.childCount)
            .firstNotNullOfOrNull { inputFrame.getChildAt(it).takeIf { c -> c.visibility == View.VISIBLE } }
        val navInset = rootView.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom

        // 当小米底栏可见且非三键导航时，临时折叠豆包内部的 keyboard_navi_padding_bottom 防止双倍底高
        val naviPaddingId = inputFrame.resources.getIdentifier("keyboard_navi_padding_bottom", "id", DOUBAO_PACKAGE)
        val naviPaddingView = if (naviPaddingId != 0) contentView?.findViewById<View>(naviPaddingId) else null
        val classic3Btn = isClassicThreeButtonNav(inputFrame.context)
        if (naviPaddingView != null && bottomArea.visibility == View.VISIBLE && !classic3Btn) {
            val lp = naviPaddingView.layoutParams
            if (lp != null && lp.height != 0) {
                adjustedNaviPaddings.putIfAbsent(naviPaddingView, lp.height)
                lp.height = 0
                naviPaddingView.layoutParams = lp
            }
        } else if (naviPaddingView != null) {
            adjustedNaviPaddings.remove(naviPaddingView)?.let { origH ->
                naviPaddingView.layoutParams?.let { lp ->
                    if (lp.height != origH) {
                        lp.height = origH
                        naviPaddingView.layoutParams = lp
                    }
                }
            }
        }

        val comp = compensations.getOrPut(inputFrame) { MiuiBottomInsetCompensation() }
        val frameParams = inputFrame.layoutParams as? LinearLayout.LayoutParams
        val eligible = contentView != null && rootView is LinearLayout &&
            fullscreenArea.visibility == View.INVISIBLE &&
            bottomArea.visibility == View.VISIBLE &&
            inputFrame.paddingBottom == 0 &&
            (contentView.layoutParams as? FrameLayout.LayoutParams)?.let {
                (it.gravity and Gravity.VERTICAL_GRAVITY_MASK) in setOf(-1, 0, Gravity.TOP)
            } == true

        val update = comp.reconcile(
            eligible = eligible,
            navigationInset = navInset,
            paddingBottom = contentView?.paddingBottom,
            spacerLayout = (fullscreenArea.layoutParams as? LinearLayout.LayoutParams)?.let {
                MiuiFullscreenSpacerLayout(it.height, it.weight)
            },
            useFlexibleSpacer = frameParams?.height == ViewGroup.LayoutParams.WRAP_CONTENT && frameParams.weight == 0f
        )
        applyUpdate(update, contentView, fullscreenArea)
        if (comp.hasAdjustedPadding && contentView != null) {
            adjustedContentViews[inputFrame] = WeakReference(contentView)
        } else {
            adjustedContentViews.remove(inputFrame)
        }
    }

    private fun applyUpdate(update: MiuiBottomInsetUpdate, contentView: View?, fullscreenArea: ViewGroup?) {
        update.paddingBottom?.let { pb ->
            if (contentView != null && contentView.paddingBottom != pb) {
                contentView.setPadding(contentView.paddingLeft, contentView.paddingTop, contentView.paddingRight, pb)
            }
        }
        update.spacerLayout?.let { layout ->
            val p = fullscreenArea?.layoutParams as? LinearLayout.LayoutParams ?: return@let
            if (p.height != layout.height || p.weight != layout.weight) {
                p.height = layout.height
                p.weight = layout.weight
                fullscreenArea.layoutParams = p
            }
        }
    }

    private fun restoreFrame(inputFrame: ViewGroup, fullscreenArea: ViewGroup?) {
        val contentView = adjustedContentViews.remove(inputFrame)?.get()
        // 还原被临时折叠的豆包 keyboard_navi_padding_bottom 高度
        val naviPaddingId = inputFrame.resources.getIdentifier("keyboard_navi_padding_bottom", "id", DOUBAO_PACKAGE)
        val naviPaddingView = if (naviPaddingId != 0) contentView?.findViewById<View>(naviPaddingId) else null
        if (naviPaddingView != null) {
            adjustedNaviPaddings.remove(naviPaddingView)?.let { origH ->
                naviPaddingView.layoutParams?.let { lp ->
                    if (lp.height != origH) {
                        lp.height = origH
                        naviPaddingView.layoutParams = lp
                    }
                }
            }
        }
        val update = compensations[inputFrame]?.release(
            contentView?.paddingBottom,
            (fullscreenArea?.layoutParams as? LinearLayout.LayoutParams)?.let {
                MiuiFullscreenSpacerLayout(it.height, it.weight)
            }
        ) ?: return
        applyUpdate(update, contentView, fullscreenArea)
    }

    fun prepareForHotReload() {
        frameViews.forEach { (inf, fv) -> restoreFrame(inf, fv.first.get()) }
        imeInputFramesByDecor.clear()
        compensations.clear()
        adjustedContentViews.clear()
        adjustedNaviPaddings.forEach { (view, origH) ->
            runCatching {
                view.layoutParams?.let { lp ->
                    lp.height = origH
                    view.layoutParams = lp
                }
            }
        }
        adjustedNaviPaddings.clear()
        frameViews.clear()
        installedTokens.clear()
        navBarColor = null
    }
}
