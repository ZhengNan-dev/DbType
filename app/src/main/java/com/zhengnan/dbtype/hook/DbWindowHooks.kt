package com.zhengnan.dbtype.hook

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.SurfaceTexture
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.graphics.drawable.toDrawable
import com.zhengnan.dbtype.graphics.DbColorOsMaterial
import com.zhengnan.dbtype.graphics.DbCornerRadii
import com.zhengnan.dbtype.graphics.DbGlassHighlight
import com.zhengnan.dbtype.graphics.DbGlassMaterial
import com.zhengnan.dbtype.graphics.DbHyperMaterial
import com.zhengnan.dbtype.graphics.createDbContinuousRoundedPath
import com.zhengnan.dbtype.graphics.glassLightingOutset
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.GlassMaterialOverrides
import com.zhengnan.dbtype.xposed.HookEnvironment
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.getObjectAs
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.invokeMethodAs
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val COLLAPSED_IME_HEIGHT_THRESHOLD_PX = 2
private const val DOUBAO_IME_SERVICE = "com.bytedance.android.doubaoime.ImeService"
private const val DOUBAO_INPUT_VIEW_ROOT = "com.bytedance.android.input.keyboard.areacontrol.InputViewRoot"
private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"

internal object DbWindowHooks {

    private data class BackgroundStyle(
        val color: Int,
        val blurRadius: Int,
        val edgeHighlightEnabled: Boolean,
        val edgeHighlightIntensity: Int,
        val cornerRadii: DbCornerRadii,
        val nightMode: Int,
        val density: Float,
        val hyperMaterialEnabled: Boolean,
        val hyperMaterialAvailable: Boolean,
        val colorOsBlurEnabled: Boolean,
        val floating: Boolean,
        val staticBackground: Boolean = false
    )

    private class ContinuousCornerOutline(val cornerRadii: DbCornerRadii) : ViewOutlineProvider() {
        private var cachedWidth = 0
        private var cachedHeight = 0
        private var cachedPath: Path? = null

        override fun getOutline(target: View, outline: Outline) {
            val width = target.width
            val height = target.height
            if (width <= 0 || height <= 0) return
            if (cachedPath == null || width != cachedWidth || height != cachedHeight) {
                cachedPath = createDbContinuousRoundedPath(width.toFloat(), height.toFloat(), cornerRadii)
                cachedWidth = width
                cachedHeight = height
            }
            runCatching { outline.setPath(checkNotNull(cachedPath)) }.onFailure {
                outline.setRoundRect(0, 0, width, height, cornerRadii.maxRadius())
            }
        }
    }

    private data class WindowState(
        var windowVisible: Boolean = false,
        var backgroundCarrier: View? = null,
        var glassLighting: View? = null,
        var carrierOverrides: GlassMaterialOverrides = GlassMaterialOverrides(),
        var hyperMaterial: DbHyperMaterial? = null,
        var stopMaterialObserver: (() -> Unit)? = null,
        var window: WeakReference<Window>? = null,
        var originalNavigationBarAppearance: Int? = null,
        var backgroundDecorView: WeakReference<View>? = null,
        var backgroundObserver: WeakReference<ViewTreeObserver>? = null,
        var backgroundLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null,
        var backgroundPreDrawListener: ViewTreeObserver.OnPreDrawListener? = null,
        var windowFocusListener: ViewTreeObserver.OnWindowFocusChangeListener? = null,
        var backgroundUpdatePending: Boolean = false,
        var backgroundStyleDirty: Boolean = true,
        var backgroundStyle: BackgroundStyle? = null,
        var colorOsEffects: DbColorOsMaterial.Effects = DbColorOsMaterial.Effects(),
        var colorOsKeyDarkMode: Boolean? = null,
        var backgroundViewRoot: Any? = null,
        val backgroundBounds: Rect = Rect(),
        var awaitingBackgroundTexture: Boolean = false,
        var backgroundTextureWaiter: BackgroundTextureWaiter? = null,
        var startupFill: ColorDrawable? = null,
        var transparentWindowBackground: Drawable? = null,
        val locationBuffer: IntArray = IntArray(2),
        var computedVisibleImeHeightPx: Int? = null,
        var bottomLeftHardwareCornerRadius: Float? = null,
        var bottomRightHardwareCornerRadius: Float? = null,
        var imeInputViewId: Int? = null,
        var keyboardWholeId: Int? = null,
        var topBorderId: Int? = null,
        var floatCornerDimenId: Int? = null
    )

    private class BackgroundTextureWaiter(
        state: WindowState,
        viewRoot: Any,
        val listener: Any
    ) {
        val state = WeakReference(state)
        val viewRoot = WeakReference(viewRoot)
        val dispatchPending = AtomicBoolean(false)
        @Volatile var readyTexture: SurfaceTexture? = null
    }

    private val backgroundTextureWaiters = IdentityHashMap<Any, BackgroundTextureWaiter>()
    private val hookedTextureListeners = HashSet<Method>()
    @Volatile private var hasBackgroundTextureWaiters = false
    private val windowStates = WeakHashMap<Any, WindowState>()
    private var miuiClipboardVisibilityProvider: (() -> Boolean)? = null

    @Volatile
    var colorOsKeyMaterialDarkMode: Boolean? = null
        private set

    fun setMiuiClipboardVisibilityProvider(provider: () -> Boolean) {
        miuiClipboardVisibilityProvider = provider
    }

    fun isMiuiClipboardActive(): Boolean = runCatching {
        miuiClipboardVisibilityProvider?.invoke() == true
    }.getOrDefault(false)

    fun hookWindowBlur() {
        hookInputViewRootBackground()
        hookImeServiceLifecycle()
        DbTypeSettings.addChangeListener(::onSettingsChanged)
    }

    private fun onSettingsChanged() {
        val services = synchronized(windowStates) {
            windowStates.entries.mapNotNull { (k, state) ->
                state.backgroundStyleDirty = true
                k as? InputMethodService
            }
        }
        if (services.isEmpty()) return
        Handler(Looper.getMainLooper()).post {
            services.forEach { service ->
                reconcileCurrentInputMethodService(service)
            }
        }
    }

    private fun hookInputViewRootBackground() {
        runCatching {
            val rootClass = loadClassOrNull(DOUBAO_INPUT_VIEW_ROOT)
                ?: error("InputViewRoot class not found")

            rootClass.getDeclaredMethod("setInputViewImageBg").hookAfter { param ->
                val root = param.thisObject as? ViewGroup ?: return@hookAfter
                clearDoubaoBackgroundImages(root)
            }

            runCatching {
                rootClass.getDeclaredMethod("setFloatingInputMode", Boolean::class.javaPrimitiveType)
                    .hookAfter { param ->
                        val root = param.thisObject as? ViewGroup ?: return@hookAfter
                        clearDoubaoBackgroundImages(root)
                        root.requestLayout()
                    }
            }

            runCatching {
                rootClass.getDeclaredMethod("h").hookAfter { param ->
                    val root = param.thisObject as? ViewGroup ?: return@hookAfter
                    clearDoubaoBackgroundImages(root)
                }
            }

            Log.i("Success: Hook Doubao InputViewRoot transparent background")
        }.onFailure {
            Log.e("Failed: Hook Doubao InputViewRoot transparent background")
            Log.e(it)
        }
    }

    private fun clearShapeableImageBg(imageView: ImageView) {
        imageView.setImageDrawable(ColorDrawable(Color.TRANSPARENT))
        imageView.setBackgroundColor(Color.TRANSPARENT)
        imageView.setRenderEffect(null)
        runCatching {
            imageView.javaClass.getMethod("setStrokeWidth", Float::class.javaPrimitiveType).invoke(imageView, 0f)
        }
        runCatching {
            imageView.javaClass.getMethod("setStrokeColor", ColorStateList::class.java).invoke(imageView, null)
        }
    }

    private fun clearDoubaoShapeableImageViews(group: ViewGroup, rootWidth: Int) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val clsName = child.javaClass.name
            if (child is ImageView && clsName.contains("ShapeableImageView")) {
                if (child.layoutParams?.width == ViewGroup.LayoutParams.MATCH_PARENT ||
                    child.layoutParams?.width == 0 ||
                    (rootWidth > 0 && child.width >= rootWidth * 0.7f)
                ) {
                    clearShapeableImageBg(child)
                }
            }
            if (child is ViewGroup) {
                clearDoubaoShapeableImageViews(child, rootWidth)
            }
        }
    }

    private fun clearDoubaoBackgroundImages(root: ViewGroup) {
        runCatching {
            val res = root.resources
            val imgBgId = res.getIdentifier("input_view_image_bg", "id", DOUBAO_PACKAGE)
            if (imgBgId != 0) {
                (root.findViewById<View>(imgBgId) as? ImageView)?.let(::clearShapeableImageBg)
            }
            clearDoubaoShapeableImageViews(root, root.width)

            val containerIds = listOf(
                "keyboard_whole",
                "keyboard_whole_board_area",
                "keyboard_whole_board_area_bottom",
                "keyboard_navi_padding_bottom",
                "input_view_root",
                "common_phrase_edit_view"
            )
            containerIds.forEach { idName ->
                val resId = res.getIdentifier(idName, "id", DOUBAO_PACKAGE)
                if (resId != 0) {
                    root.findViewById<View>(resId)?.let { target ->
                        if (target.background is ColorDrawable || target.background is GradientDrawable) {
                            target.setBackgroundColor(Color.TRANSPARENT)
                        }
                    }
                }
            }
            if (root.background is ColorDrawable) {
                root.setBackgroundColor(Color.TRANSPARENT)
            }
            if (DbThemeMode.isFloatingMode()) {
                root.elevation = 0f
            }

            val topBorderId = res.getIdentifier("keyboard_top_border", "id", DOUBAO_PACKAGE)
            if (topBorderId != 0) {
                root.findViewById<View>(topBorderId)?.visibility = View.GONE
            }
        }
    }

    private fun hookImeServiceLifecycle() {
        runCatching {
            val ims = InputMethodService::class.java
            val doubaoService = loadClassOrNull(DOUBAO_IME_SERVICE) ?: ims

            ims.getMethod(
                "onStartInputView",
                android.view.inputmethod.EditorInfo::class.java,
                Boolean::class.javaPrimitiveType
            ).hookAfter { param ->
                onWindowStage(param.thisObject, "onStartInputView")
            }

            runCatching {
                ims.getMethod("onWindowShown").hookAfter { param ->
                    onWindowStage(param.thisObject, "onWindowShown")
                }
            }
            runCatching {
                ims.getMethod("updateFullscreenMode").hookAfter { param ->
                    onWindowStage(param.thisObject, "updateFullscreenMode")
                }
            }
            runCatching {
                ims.getMethod("onConfigurationChanged", Configuration::class.java).hookAfter { param ->
                    val state = getWindowState(param.thisObject)
                    state.backgroundStyleDirty = true
                    if (state.windowVisible) {
                        scheduleWindowBlur(param.thisObject, refreshStyle = true)
                    }
                }
            }

            doubaoService.getMethod(
                "onComputeInsets",
                InputMethodService.Insets::class.java
            ).hookAfter { param ->
                onComputeInsets(param.thisObject, param.argumentOrNull(0) as? InputMethodService.Insets)
            }

            runCatching {
                ims.getMethod("onWindowHidden").hookAfter { param ->
                    onWindowInactive(param.thisObject, removeCarrier = false)
                }
            }
            runCatching {
                ims.getMethod("hideWindow").hookAfter { param ->
                    onWindowInactive(param.thisObject, removeCarrier = false)
                }
            }
            runCatching {
                ims.getMethod("onDestroy").hookAfter { param ->
                    onWindowInactive(param.thisObject, removeCarrier = true)
                }
            }
            Log.i("Success: Hook Doubao window lifecycle & blur")
        }.onFailure {
            Log.e("Failed: Hook Doubao window lifecycle & blur")
            Log.e(it)
        }
    }

    fun reconcileCurrentInputMethodService(inputMethodService: InputMethodService) {
        if (!inputMethodService.isInputViewShown) return
        val state = getWindowState(inputMethodService)
        state.windowVisible = true
        state.backgroundStyleDirty = true
        state.computedVisibleImeHeightPx = null
        scheduleWindowBlur(inputMethodService)
    }

    private fun onComputeInsets(inputMethodService: Any, insets: InputMethodService.Insets?) {
        runCatching {
            val state = getWindowState(inputMethodService)
            val service = inputMethodService as? InputMethodService ?: return@runCatching
            val window = service.window?.window ?: return@runCatching
            val rootHeight = window.decorView.rootView?.height?.takeIf { it > 0 }
                ?: window.decorView.height.takeIf { it > 0 }
                ?: return@runCatching
            insets ?: return@runCatching

            if (rootHeight - insets.visibleTopInsets <= COLLAPSED_IME_HEIGHT_THRESHOLD_PX &&
                state.windowVisible && isMiuiClipboardActive()
            ) {
                val inputFrame = runCatching { inputMethodService.getObjectAs<View>("mInputFrame") }.getOrNull()
                if (inputFrame?.visibility == View.INVISIBLE && inputFrame.isAttachedToWindow &&
                    inputFrame.isLaidOut && inputFrame.height > 0
                ) {
                    inputFrame.getLocationInWindow(state.locationBuffer)
                    val top = state.locationBuffer[1]
                    if (top in 0 until rootHeight) {
                        insets.contentTopInsets = minOf(insets.contentTopInsets, top)
                        insets.visibleTopInsets = top
                    }
                }
            }

            if (!state.windowVisible) return@runCatching

            if (DbThemeMode.isFloatingMode()) {
                // 悬浮模式下 visibleTopInsets 恒为 0，直接标记更新载体以紧贴悬浮卡片
                scheduleWindowBlur(inputMethodService, refreshStyle = false)
                return@runCatching
            }

            val visibleImeHeight = (rootHeight - insets.visibleTopInsets).coerceAtLeast(0)
            val previousVisibleImeHeight = state.computedVisibleImeHeightPx
            state.computedVisibleImeHeightPx = visibleImeHeight

            if (visibleImeHeight <= COLLAPSED_IME_HEIGHT_THRESHOLD_PX) {
                // 切后台过渡帧窗口尚未真正隐藏时避免过早隐藏底板，防止切回瞬间透出深色背景
                if (!service.isInputViewShown) {
                    hideBackgroundCarrier(state)
                }
                return@runCatching
            }
            if (visibleImeHeight == previousVisibleImeHeight) return@runCatching
            scheduleWindowBlur(inputMethodService, refreshStyle = false)
        }.onFailure {
            Log.i("Failed: Track Doubao visible IME height")
            Log.i(it)
        }
    }

    private fun onWindowStage(inputMethodService: Any, stage: String) {
        runCatching {
            val state = getWindowState(inputMethodService)
            when (stage) {
                "onStartInputView" -> {
                    state.computedVisibleImeHeightPx = null
                    state.backgroundStyleDirty = true
                }
                "onWindowShown" -> {
                    if (!state.windowVisible) prepareBackgroundShow(state)
                    state.windowVisible = true
                    state.computedVisibleImeHeightPx = null
                }
                "updateFullscreenMode" -> {
                    if (!state.windowVisible) return@runCatching
                }
            }
            scheduleWindowBlur(inputMethodService)
        }.onFailure {
            Log.i("Failed: Handle Doubao window stage $stage")
            Log.i(it)
        }
    }

    private fun prepareBackgroundShow(state: WindowState) {
        cancelBackgroundTextureWait(state)
        state.awaitingBackgroundTexture = true
        val carrier = state.backgroundCarrier ?: return
        val style = state.backgroundStyle ?: return
        if (!style.hyperMaterialEnabled) return
        val viewRoot = runCatching { carrier.invokeMethodAs<Any>("getViewRootImpl") }.getOrNull() ?: return
        if (awaitBackgroundTexture(state, viewRoot)) applyStartupFill(state, style)
    }

    private fun awaitBackgroundTexture(state: WindowState, viewRoot: Any): Boolean {
        if (state.backgroundTextureWaiter?.viewRoot?.get() === viewRoot) return true
        return runCatching {
            val listener = checkNotNull(viewRoot.getObjectAs<Any>("mUpdateListener"))
            val method = listener.javaClass.getMethod("onFrameAvailable", SurfaceTexture::class.java)
            if (method !in hookedTextureListeners) {
                HookEnvironment.registerHook(method, "dbtype-background-texture") { chain ->
                    if (!hasBackgroundTextureWaiters) return@registerHook chain.proceed()
                    val result = chain.proceed()
                    runCatching {
                        val waiter = synchronized(backgroundTextureWaiters) {
                            backgroundTextureWaiters[chain.thisObject]
                        } ?: return@runCatching
                        val root = waiter.viewRoot.get() ?: return@runCatching
                        val texture = chain.args.firstOrNull() as? SurfaceTexture ?: return@runCatching
                        if (texture.isReleased || root.getObjectAs<Any>("mSurTex") !== texture) return@runCatching
                        val owner = waiter.state.get() ?: return@runCatching
                        waiter.readyTexture = texture
                        if (!waiter.dispatchPending.compareAndSet(false, true)) return@runCatching
                        val decor = owner.backgroundDecorView?.get() ?: owner.backgroundCarrier
                        if (decor == null || !HookEnvironment.postTracked(decor) {
                                waiter.dispatchPending.set(false)
                                if (owner.backgroundTextureWaiter !== waiter) return@postTracked
                                val ready = waiter.readyTexture ?: return@postTracked
                                if (ready.isReleased || root.getObjectAs<Any>("mSurTex") !== ready) return@postTracked
                                synchronized(backgroundTextureWaiters) {
                                    if (backgroundTextureWaiters[waiter.listener] !== waiter) return@postTracked
                                    backgroundTextureWaiters.remove(waiter.listener)
                                    hasBackgroundTextureWaiters = backgroundTextureWaiters.isNotEmpty()
                                }
                                owner.backgroundTextureWaiter = null
                                owner.awaitingBackgroundTexture = false
                                clearStartupFill(owner)
                            }
                        ) waiter.dispatchPending.set(false)
                    }.onFailure { Log.e(it) }
                    result
                }
                hookedTextureListeners.add(method)
            }
            state.backgroundTextureWaiter?.let { old ->
                synchronized(backgroundTextureWaiters) {
                    if (backgroundTextureWaiters[old.listener] === old) backgroundTextureWaiters.remove(old.listener)
                }
            }
            val waiter = BackgroundTextureWaiter(state, viewRoot, listener)
            state.backgroundTextureWaiter = waiter
            synchronized(backgroundTextureWaiters) {
                backgroundTextureWaiters[listener] = waiter
                hasBackgroundTextureWaiters = true
            }
            true
        }.getOrElse {
            cancelBackgroundTextureWait(state)
            false
        }
    }

    private fun applyStartupFill(state: WindowState, style: BackgroundStyle) {
        if (!state.awaitingBackgroundTexture || state.backgroundTextureWaiter == null) return
        val carrier = state.backgroundCarrier ?: return
        val fill = state.startupFill ?: return
        if (carrier.foreground !== fill) return
        val color = if (state.carrierOverrides.glass != null) style.color else {
            DbHyperMaterial.fallbackColor(style.nightMode == Configuration.UI_MODE_NIGHT_YES)
        }
        if (fill.color != color) fill.color = color
    }

    private fun clearStartupFill(state: WindowState) {
        state.startupFill?.takeIf { it.color != Color.TRANSPARENT }?.color = Color.TRANSPARENT
    }

    private fun cancelBackgroundTextureWait(state: WindowState) {
        state.backgroundTextureWaiter?.let { waiter ->
            synchronized(backgroundTextureWaiters) {
                if (backgroundTextureWaiters[waiter.listener] === waiter) backgroundTextureWaiters.remove(waiter.listener)
                hasBackgroundTextureWaiters = backgroundTextureWaiters.isNotEmpty()
            }
        }
        state.backgroundTextureWaiter = null
        state.awaitingBackgroundTexture = false
        clearStartupFill(state)
    }

    private fun scheduleWindowBlur(inputMethodService: Any, refreshStyle: Boolean = true) {
        val state = getWindowState(inputMethodService)
        if (!state.windowVisible) return
        val service = inputMethodService as? InputMethodService ?: return
        val window = service.window?.window ?: return
        val decorView = window.decorView
        val observer = decorView.viewTreeObserver
        if (!observer.isAlive) return
        if (state.window?.get() !== window) restoreColorOsNavigationAppearance(state)
        state.window = WeakReference(window)
        if (state.stopMaterialObserver == null) {
            val serviceRef = WeakReference(inputMethodService)
            state.stopMaterialObserver = observeMaterialAvailability(decorView.context) {
                serviceRef.get()?.let { scheduleWindowBlur(it) }
            }
        }
        val updateAlreadyPending = state.backgroundUpdatePending
        state.backgroundUpdatePending = true
        state.backgroundStyleDirty = state.backgroundStyleDirty || refreshStyle
        if (state.backgroundObserver?.get() === observer) {
            if (!updateAlreadyPending && refreshStyle) decorView.invalidate()
            return
        }
        removeBackgroundListeners(state)
        state.backgroundUpdatePending = true

        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            state.backgroundUpdatePending = true
        }
        val serviceRef = WeakReference(inputMethodService)
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            if (!state.backgroundUpdatePending) {
                true
            } else {
                state.backgroundUpdatePending = false
                runCatching {
                    if (!state.windowVisible) {
                        hideBackgroundCarrier(state)
                        return@runCatching true
                    }
                    val svc = serviceRef.get() ?: return@runCatching true
                    val win = svc.window?.window ?: return@runCatching true
                    val latestDecor = win.decorView
                    val bounds = collectDoubaoBounds(svc, latestDecor, state)
                    if (bounds == null) {
                        hideBackgroundCarrier(state)
                    } else {
                        applyBackgroundCarrier(win, latestDecor, svc, state, bounds)
                    }
                    true
                }.getOrElse {
                    Log.e(it)
                    true
                }
            }
        }
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (!hasFocus) return@OnWindowFocusChangeListener
            val svc = serviceRef.get() ?: return@OnWindowFocusChangeListener
            if (svc.isInputViewShown) {
                state.windowVisible = true
                state.backgroundStyleDirty = true
                state.backgroundUpdatePending = true
                state.backgroundCarrier?.visibility = View.VISIBLE
                svc.window?.window?.decorView?.invalidate()
                DbKeyboardDrawHooks.invalidateAllKeyboardViews()
            }
        }
        state.backgroundDecorView = WeakReference(decorView)
        state.backgroundObserver = WeakReference(observer)
        state.backgroundLayoutListener = layoutListener
        state.backgroundPreDrawListener = preDrawListener
        state.windowFocusListener = focusListener
        observer.addOnGlobalLayoutListener(layoutListener)
        observer.addOnPreDrawListener(preDrawListener)
        observer.addOnWindowFocusChangeListener(focusListener)
        decorView.invalidate()
    }

    private fun collectDoubaoBounds(
        service: InputMethodService,
        decorView: View,
        state: WindowState
    ): Rect? {
        val loc = state.locationBuffer
        decorView.getLocationInWindow(loc)
        val decorTop = loc[1]

        val imeInputViewId = state.imeInputViewId ?: service.resources
            .getIdentifier("ime_inputview", "id", DOUBAO_PACKAGE)
            .also { state.imeInputViewId = it }
        val inputView = if (imeInputViewId != 0) decorView.findViewById<ViewGroup>(imeInputViewId) else null

        // keyboard_top_border 是 ime_inputview 的直接子 View，必须在 inputView 与 decorView 上显式隐藏
        val topBorderId = state.topBorderId ?: service.resources
            .getIdentifier("keyboard_top_border", "id", DOUBAO_PACKAGE)
            .also { state.topBorderId = it }
        if (topBorderId != 0) {
            listOfNotNull(inputView, decorView).forEach { container ->
                container.findViewById<View>(topBorderId)?.let { border ->
                    if (border.visibility != View.GONE) border.visibility = View.GONE
                    if (border.background != null) border.background = null
                }
            }
        }
        if (inputView != null && inputView.background is ColorDrawable) {
            inputView.setBackgroundColor(Color.TRANSPARENT)
        }

        if (DbThemeMode.isFloatingMode() && inputView != null) {
            val floatingRoot = findInputViewRoot(inputView)
            if (floatingRoot != null && floatingRoot.isShown && floatingRoot.isAttachedToWindow &&
                floatingRoot.width > 0 && floatingRoot.height > 0
            ) {
                clearDoubaoBackgroundImages(floatingRoot)
                val wholeId = state.keyboardWholeId ?: service.resources
                    .getIdentifier("keyboard_whole", "id", DOUBAO_PACKAGE)
                    .also { state.keyboardWholeId = it }
                val anchor = (if (wholeId != 0) floatingRoot.findViewById<View>(wholeId) else null)
                    ?.takeIf { it.isShown && it.isAttachedToWindow && it.width > 0 && it.height > 0 }
                    ?: floatingRoot
                anchor.getLocationInWindow(loc)
                val left = loc[0]
                val top = loc[1] - decorTop
                return Rect(left, top, left + anchor.width, top + anchor.height)
            }
            return null
        }

        if (inputView != null) {
            findInputViewRoot(inputView)?.let(::clearDoubaoBackgroundImages)
        }

        val inputFrame = runCatching { service.getObjectAs<View>("mInputFrame") }.getOrNull()
        val candidatesFrame = runCatching { service.getObjectAs<View>("mCandidatesFrame") }.getOrNull()
        val clipboardActive = isMiuiClipboardActive()
        val inputRoot = inputView?.let(::findInputViewRoot)

        var minTop = Int.MAX_VALUE
        var maxBottom = Int.MIN_VALUE
        val targets = buildList {
            if (candidatesFrame != null) add(candidatesFrame)
            if (inputView != null) {
                // 豆包的 mInputFrame (android:id/inputArea) 占满整窗高度，需优先取 ime_inputview / InputViewRoot 边界
                add(inputView)
                if (inputRoot != null && inputRoot.isShown) add(inputRoot)
            } else if (inputFrame != null) {
                add(inputFrame)
            }
            if (clipboardActive && inputFrame != null) add(inputFrame)
        }
        targets.forEach { v ->
            val visible = v.isShown || (clipboardActive && v === inputFrame && v.visibility == View.INVISIBLE)
            if (visible && v.isAttachedToWindow && v.isLaidOut && v.height > 0) {
                // 剪贴板接管时若 inputView 不可见但 inputFrame 为 INVISIBLE 且占全屏，避免把 top 拉到 0
                if (v === inputFrame && v.height >= decorView.height * 0.85f && inputView != null && inputView.height in 1 until decorView.height) {
                    return@forEach
                }
                v.getLocationInWindow(loc)
                val top = loc[1] - decorTop
                val bottom = top + v.height
                if (top < minTop) minTop = top
                if (bottom > maxBottom) maxBottom = bottom
            }
        }
        if (minTop == Int.MAX_VALUE || maxBottom <= minTop) return null
        val bottom = decorView.height.takeIf { it > minTop } ?: maxBottom
        return Rect(0, minTop.coerceAtLeast(0), decorView.width, bottom)
    }

    private fun findInputViewRoot(container: ViewGroup): ViewGroup? {
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child.javaClass.name == DOUBAO_INPUT_VIEW_ROOT) return child as? ViewGroup
            if (child is ViewGroup) {
                findInputViewRoot(child)?.let { return it }
            }
        }
        return null
    }

    private fun applyBackgroundCarrier(
        window: Window,
        decorView: View,
        context: Context,
        state: WindowState,
        bounds: Rect
    ) {
        val decorGroup = decorView as? ViewGroup ?: return
        val floating = DbThemeMode.isFloatingMode()
        val settings = DbTypeSettings.readSnapshotXposed(context.resources)
        val cornerRadii = resolveCornerRadii(decorView, context, state, settings.cornerRadius, floating)
        if (bounds.height() < cornerRadii.maxRadius() || bounds.width() <= 0) {
            hideBackgroundCarrier(state)
            return
        }
        if (state.backgroundStyleDirty || decorView.background !== state.transparentWindowBackground) {
            val transparent = state.transparentWindowBackground
                ?: Color.TRANSPARENT.toDrawable().also { state.transparentWindowBackground = it }
            if (decorView.background !== transparent) {
                window.setBackgroundBlurRadius(0)
                window.setBackgroundDrawable(transparent)
            }
        }
        applyBackgroundSurface(decorGroup, context, state, cornerRadii, bounds, floating)
        updateColorOsNavigationAppearance(window, state)
    }

    private fun resolveCornerRadii(
        targetView: View,
        context: Context,
        state: WindowState,
        cornerRadiusDp: Int,
        floating: Boolean
    ): DbCornerRadii {
        if (floating) {
            val floatDimenId = state.floatCornerDimenId ?: context.resources
                .getIdentifier("float_keyboard_corner", "dimen", DOUBAO_PACKAGE)
                .also { state.floatCornerDimenId = it }
            val r = if (floatDimenId != 0) {
                context.resources.getDimension(floatDimenId)
            } else {
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, cornerRadiusDp.toFloat(), context.resources.displayMetrics)
            }
            return DbCornerRadii.uniform(r)
        }
        val topRadius = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            cornerRadiusDp.toFloat(),
            context.resources.displayMetrics
        )
        val insets = targetView.rootWindowInsets
        if (insets != null) {
            state.bottomLeftHardwareCornerRadius = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat()
            state.bottomRightHardwareCornerRadius = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat()
        }
        return DbCornerRadii(
            topLeft = topRadius,
            topRight = topRadius,
            bottomRight = state.bottomRightHardwareCornerRadius ?: topRadius,
            bottomLeft = state.bottomLeftHardwareCornerRadius ?: topRadius
        )
    }

    private fun applyBackgroundSurface(
        parent: ViewGroup,
        context: Context,
        state: WindowState,
        cornerRadii: DbCornerRadii,
        bounds: Rect,
        floating: Boolean
    ) {
        val profiles = DbTypeSettings.readProfilesXposed()
        val settings = profiles.profile(DbTypeSettings.isHostDarkMode(context.resources))
        val staticBackground = profiles.powerSaveStaticBackground
        val isColorOs = DbColorOsMaterial.isSupported
        val useColorOsMaterial = !staticBackground && isColorOs && settings.hyperMaterialEnabled
        val hyperMaterialEnabled = !staticBackground && settings.hyperMaterialEnabled && !isColorOs
        val overrides = if (hyperMaterialEnabled && DbHyperMaterial.areGlassOverridesAvailable()) {
            settings.glassOverrides
        } else GlassMaterialOverrides()

        val carrier = ensureBackgroundCarrier(context, parent, state, overrides, !floating)
        carrier.visibility = View.VISIBLE
        val isDark = DbTypeSettings.isHostDarkMode(context.resources)
        if (isColorOs && !staticBackground) {
            if (state.backgroundStyleDirty || state.backgroundStyle == null) {
                state.colorOsEffects = DbColorOsMaterial.readEffects(context)
            }
            val keyMaterial = isDark.takeIf { useColorOsMaterial && state.colorOsEffects.stroke }
            colorOsKeyMaterialDarkMode = keyMaterial
            state.colorOsKeyDarkMode = keyMaterial
        } else {
            colorOsKeyMaterialDarkMode = null
        }

        val style = BackgroundStyle(
            color = settings.backgroundColor,
            blurRadius = if (staticBackground) 0 else settings.blurRadius,
            edgeHighlightEnabled = !staticBackground && settings.edgeHighlightEnabled,
            edgeHighlightIntensity = if (staticBackground) 0 else settings.edgeHighlightIntensity,
            cornerRadii = cornerRadii,
            nightMode = if (isDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO,
            density = context.resources.displayMetrics.density,
            hyperMaterialEnabled = hyperMaterialEnabled,
            hyperMaterialAvailable = if (isColorOs || staticBackground) false else if (state.backgroundStyleDirty || state.backgroundStyle == null) {
                DbHyperMaterial.isAvailable(context)
            } else checkNotNull(state.backgroundStyle).hyperMaterialAvailable,
            colorOsBlurEnabled = useColorOsMaterial && state.colorOsEffects.blur,
            floating = floating,
            staticBackground = staticBackground
        )

        val viewRoot = if (state.backgroundStyleDirty || carrier.background == null) {
            runCatching { carrier.invokeMethodAs<Any>("getViewRootImpl") }.getOrNull()
        } else null

        if (state.backgroundStyleDirty || state.backgroundStyle != style ||
            (style.hyperMaterialEnabled && state.backgroundViewRoot !== viewRoot)
        ) {
            val useHyperMaterial = style.hyperMaterialEnabled && style.hyperMaterialAvailable
            val useColorOsBlur = style.colorOsBlurEnabled
            state.backgroundViewRoot = if (useHyperMaterial) viewRoot else null
            state.backgroundStyleDirty = false
            state.backgroundStyle = style

            val glassMaterial = if (!useHyperMaterial && !useColorOsBlur) {
                DbGlassMaterial(
                    dark = style.nightMode == Configuration.UI_MODE_NIGHT_YES,
                    tint = style.color,
                    blurStrength = style.blurRadius,
                    density = style.density
                )
            } else null

            val colorOsBackground = if (useColorOsBlur) {
                DbColorOsMaterial.createBackground(
                    carrier,
                    style.nightMode == Configuration.UI_MODE_NIGHT_YES,
                    cornerRadii,
                    style.color,
                    style.blurRadius
                )
            } else null

            if (colorOsBackground != null) {
                state.hyperMaterial?.clear()
                carrier.foreground = null
                carrier.background = colorOsBackground
                if (carrier.width > 0 && carrier.height > 0) {
                    colorOsBackground.setBounds(0, 0, carrier.width, carrier.height)
                    carrier.invalidate()
                }
                state.glassLighting?.let {
                    it.background = null
                    it.visibility = View.GONE
                }
            } else if (useHyperMaterial) {
                val hyper = state.hyperMaterial ?: DbHyperMaterial(carrier, overrides, !floating).also {
                    state.hyperMaterial = it
                }
                val applied = hyper.apply(style.nightMode == Configuration.UI_MODE_NIGHT_YES, style.color)
                if (applied) {
                    val fill = state.startupFill ?: ColorDrawable(Color.TRANSPARENT).also { state.startupFill = it }
                    if (carrier.foreground !== fill) carrier.foreground = fill
                    if (state.awaitingBackgroundTexture && viewRoot != null) {
                        if (awaitBackgroundTexture(state, viewRoot)) applyStartupFill(state, style)
                    }
                    state.glassLighting?.let {
                        it.background = null
                        it.visibility = View.GONE
                    }
                } else {
                    applyFallbackGlasmio(carrier, state, style, glassMaterial)
                }
            } else {
                state.hyperMaterial?.clear()
                cancelBackgroundTextureWait(state)
                applyFallbackGlasmio(carrier, state, style, glassMaterial)
            }

            if (settings.smoothCorners) {
                carrier.outlineProvider = ContinuousCornerOutline(cornerRadii)
                carrier.clipToOutline = true
            } else {
                carrier.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(target: View, outline: Outline) {
                        outline.setRoundRect(0, 0, target.width, target.height, cornerRadii.maxRadius())
                    }
                }
                carrier.clipToOutline = true
            }
        }

        layoutBackgroundCarrier(carrier, state, bounds, cornerRadii, style)
    }

    private fun applyFallbackGlasmio(
        carrier: View,
        state: WindowState,
        style: BackgroundStyle,
        material: DbGlassMaterial?
    ) {
        val m = material ?: DbGlassMaterial(
            dark = style.nightMode == Configuration.UI_MODE_NIGHT_YES,
            tint = style.color,
            blurStrength = style.blurRadius,
            density = style.density
        )
        val blurDrawable = if (!style.staticBackground && m.windowRadius > 0) {
            val smoothCorners = DbTypeSettings.readSnapshotXposed(carrier.resources).smoothCorners
            createWindowBlurDrawable(carrier, m, style.cornerRadii, smoothCorners)
        } else null
        if (blurDrawable != null) {
            carrier.background = blurDrawable
            if (carrier.width > 0 && carrier.height > 0) {
                blurDrawable.setBounds(0, 0, carrier.width, carrier.height)
                carrier.invalidate()
            }
        } else {
            val fillTint = if (style.staticBackground && Color.alpha(style.color) < 120) {
                val rgb = style.color and 0x00FFFFFF
                (0xB8 shl 24) or rgb
            } else style.color
            val gd = GradientDrawable().apply {
                setColor(fillTint)
                cornerRadii = style.cornerRadii.toArray()
            }
            carrier.background = gd
            if (carrier.width > 0 && carrier.height > 0) {
                gd.setBounds(0, 0, carrier.width, carrier.height)
                carrier.invalidate()
            }
        }
        val lightingView = state.glassLighting
        if (style.edgeHighlightEnabled && style.edgeHighlightIntensity > 0 && lightingView != null) {
            val outset = glassLightingOutset(style.density)
            val existing = (lightingView.background as? InsetDrawable)?.drawable as? DbGlassHighlight
            if (existing != null) {
                existing.updateStyle(m, style.cornerRadii, style.edgeHighlightIntensity)
            } else {
                val highlight = DbGlassHighlight(m, style.cornerRadii, style.edgeHighlightIntensity)
                lightingView.background = InsetDrawable(highlight, outset)
            }
            lightingView.visibility = View.VISIBLE
        } else {
            lightingView?.let {
                it.background = null
                it.visibility = View.GONE
            }
        }
    }

    private fun createWindowBlurDrawable(
        carrier: View,
        material: DbGlassMaterial,
        cornerRadii: DbCornerRadii,
        smoothCorners: Boolean
    ): Drawable? = runCatching {
        val viewRoot = carrier.invokeMethodAs<Any>("getViewRootImpl") ?: return null
        val createBlur = viewRoot.javaClass.methods.firstOrNull {
            it.name == "createBackgroundBlurDrawable" && it.parameterCount == 0
        } ?: return null
        val blur = createBlur.invoke(viewRoot) as? Drawable ?: return null
        val blurClass = blur.javaClass
        blurClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType).invoke(blur, material.windowRadius)
        blurClass.getMethod("setColor", Int::class.javaPrimitiveType).invoke(blur, material.coating)
        // 外层使用 G2 连续曲率轮廓裁切时，略微收敛硬件标准圆弧半径避免深色背景下拐角露双层细边
        val factor = if (smoothCorners) 0.92f else 1.0f
        val fourArg = runCatching {
            blurClass.getMethod(
                "setCornerRadius",
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            )
        }.getOrNull()
        if (fourArg != null) {
            fourArg.invoke(
                blur,
                cornerRadii.topLeft * factor,
                cornerRadii.topRight * factor,
                cornerRadii.bottomLeft * factor,
                cornerRadii.bottomRight * factor
            )
        } else {
            runCatching {
                blurClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType)
                    .invoke(blur, cornerRadii.topLeft * factor)
            }
        }
        material.applyWindowFilter(blur)
        blur
    }.getOrNull()

    private fun layoutBackgroundCarrier(
        carrier: View,
        state: WindowState,
        bounds: Rect,
        cornerRadii: DbCornerRadii,
        style: BackgroundStyle
    ) {
        val width = bounds.width()
        val height = bounds.height()
        val needsCarrierLayout = state.backgroundBounds != bounds ||
            carrier.width != width || carrier.height != height ||
            carrier.left != bounds.left || carrier.top != bounds.top
        if (needsCarrierLayout) {
            state.backgroundBounds.set(bounds)
            val lp = (carrier.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(width, height)
            if (lp.width != width || lp.height != height ||
                lp.leftMargin != bounds.left || lp.topMargin != bounds.top ||
                lp.gravity != (Gravity.TOP or Gravity.START)
            ) {
                lp.width = width
                lp.height = height
                lp.leftMargin = bounds.left
                lp.topMargin = bounds.top
                lp.gravity = Gravity.TOP or Gravity.START
                carrier.layoutParams = lp
            }
            carrier.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            carrier.layout(bounds.left, bounds.top, bounds.right, bounds.bottom)
            carrier.background?.setBounds(0, 0, width, height)
            carrier.invalidateOutline()
            carrier.invalidate()
        }
        val lighting = state.glassLighting
        if (lighting != null && lighting.visibility == View.VISIBLE) {
            val outset = glassLightingOutset(style.density)
            val lw = width + outset * 2
            val lh = height + outset * 2
            val ll = bounds.left - outset
            val lt = bounds.top - outset
            if (lighting.width != lw || lighting.height != lh || lighting.left != ll || lighting.top != lt) {
                val lp = (lighting.layoutParams as? FrameLayout.LayoutParams)
                    ?: FrameLayout.LayoutParams(lw, lh)
                lp.width = lw
                lp.height = lh
                lp.leftMargin = ll
                lp.topMargin = lt
                lp.gravity = Gravity.TOP or Gravity.START
                lighting.layoutParams = lp
                lighting.measure(
                    View.MeasureSpec.makeMeasureSpec(lw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(lh, View.MeasureSpec.EXACTLY)
                )
                lighting.layout(ll, lt, bounds.right + outset, bounds.bottom + outset)
            }
        }
        if (style.hyperMaterialEnabled && style.hyperMaterialAvailable) {
            state.hyperMaterial?.updateGeometry(cornerRadii)
        }
    }

    private fun ensureBackgroundCarrier(
        context: Context,
        parent: ViewGroup,
        state: WindowState,
        overrides: GlassMaterialOverrides,
        sampleBehindWindow: Boolean
    ): ViewGroup {
        val existing = state.backgroundCarrier as? ViewGroup
        if (existing != null && existing.parent === parent && state.carrierOverrides == overrides) {
            return existing
        }
        removeBackgroundCarrier(state)
        state.carrierOverrides = overrides
        val carrier = FrameLayout(context).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val lighting = View(context).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
        }
        parent.addView(carrier, 0, FrameLayout.LayoutParams(0, 0))
        parent.addView(lighting, 1, FrameLayout.LayoutParams(0, 0))
        state.backgroundCarrier = carrier
        state.glassLighting = lighting
        state.backgroundStyleDirty = true
        return carrier
    }

    private fun hideBackgroundCarrier(state: WindowState) {
        state.backgroundCarrier?.visibility = View.GONE
        state.glassLighting?.visibility = View.GONE
        state.backgroundBounds.setEmpty()
    }

    private fun removeBackgroundCarrier(state: WindowState) {
        cancelBackgroundTextureWait(state)
        state.hyperMaterial?.clear(force = true)
        state.hyperMaterial = null
        state.backgroundCarrier?.let { (it.parent as? ViewGroup)?.removeView(it) }
        state.glassLighting?.let { (it.parent as? ViewGroup)?.removeView(it) }
        state.backgroundCarrier = null
        state.glassLighting = null
        state.backgroundStyle = null
        state.backgroundBounds.setEmpty()
    }

    private fun observeMaterialAvailability(context: Context, onChanged: () -> Unit): (() -> Unit)? =
        if (DbColorOsMaterial.isSupported) DbColorOsMaterial.observeEffects(context, onChanged)
        else DbHyperMaterial.observeAvailability(context, onChanged)

    private fun updateColorOsNavigationAppearance(window: Window, state: WindowState) {
        val style = state.backgroundStyle
        if (style?.colorOsBlurEnabled != true) {
            restoreColorOsNavigationAppearance(state)
            return
        }
        val controller = window.insetsController ?: return
        val mask = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val appearance = controller.systemBarsAppearance and mask
        if (state.originalNavigationBarAppearance == null) state.originalNavigationBarAppearance = appearance
        val desired = if (style.nightMode == Configuration.UI_MODE_NIGHT_YES) 0 else mask
        if (appearance != desired) controller.setSystemBarsAppearance(desired, mask)
    }

    private fun restoreColorOsNavigationAppearance(state: WindowState) {
        val appearance = state.originalNavigationBarAppearance ?: return
        state.originalNavigationBarAppearance = null
        state.window?.get()?.insetsController?.setSystemBarsAppearance(
            appearance, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        )
    }

    private fun removeBackgroundListeners(state: WindowState) {
        listOfNotNull(
            state.backgroundObserver?.get(),
            state.backgroundDecorView?.get()?.viewTreeObserver
        ).distinct().filter { it.isAlive }.forEach { observer ->
            state.backgroundLayoutListener?.let(observer::removeOnGlobalLayoutListener)
            state.backgroundPreDrawListener?.let(observer::removeOnPreDrawListener)
            state.windowFocusListener?.let(observer::removeOnWindowFocusChangeListener)
        }
        state.backgroundDecorView = null
        state.backgroundObserver = null
        state.backgroundLayoutListener = null
        state.backgroundPreDrawListener = null
        state.windowFocusListener = null
        state.backgroundUpdatePending = false
    }

    private fun onWindowInactive(inputMethodService: Any, removeCarrier: Boolean) {
        runCatching {
            val state = getWindowState(inputMethodService)
            if (!state.windowVisible && !removeCarrier) return@runCatching
            state.windowVisible = false
            restoreColorOsNavigationAppearance(state)
            state.stopMaterialObserver?.invoke()
            state.stopMaterialObserver = null
            state.computedVisibleImeHeightPx = null
            state.backgroundUpdatePending = true
            if (removeCarrier) {
                removeBackgroundListeners(state)
                removeBackgroundCarrier(state)
                synchronized(windowStates) {
                    windowStates.remove(inputMethodService)
                }
            } else if (DbTypeSettings.readProfilesXposed().powerSaveTrimOnHide) {
                removeBackgroundListeners(state)
                hideBackgroundCarrier(state)
                DbKeyboardDrawHooks.trimMemory()
            }
        }.onFailure { Log.e(it) }
    }

    private fun getWindowState(inputMethodService: Any): WindowState =
        synchronized(windowStates) {
            windowStates.getOrPut(inputMethodService) { WindowState() }
        }

    fun prepareForHotReload(): Boolean {
        DbTypeSettings.removeChangeListener(::onSettingsChanged)
        val states = synchronized(windowStates) { windowStates.values.toList() }
        val cleaned = runOnMainThreadBlocking {
            miuiClipboardVisibilityProvider = null
            colorOsKeyMaterialDarkMode = null
            states.forEach { state ->
                state.windowVisible = false
                removeBackgroundListeners(state)
                restoreColorOsNavigationAppearance(state)
                removeBackgroundCarrier(state)
            }
        }
        if (cleaned) {
            synchronized(windowStates) { windowStates.clear() }
        }
        return cleaned
    }

    private fun runOnMainThreadBlocking(block: () -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching(block).isSuccess
        }
        val latch = CountDownLatch(1)
        var failure: Throwable? = null
        if (!Handler(Looper.getMainLooper()).post {
                try { block() } catch (t: Throwable) { failure = t } finally { latch.countDown() }
            }
        ) return false
        return runCatching { latch.await(2, TimeUnit.SECONDS) }.getOrDefault(false) && failure == null
    }
}
