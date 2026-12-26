package com.zhengnan.dbtype.hook

import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.TypedValue
import android.view.View
import com.zhengnan.dbtype.graphics.DbColorOsMaterial
import com.zhengnan.dbtype.graphics.SfSymbols
import com.zhengnan.dbtype.graphics.createDbContinuousRoundedPath
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbKeySwipeConfig
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.FONT_MODE_DOUBAO
import com.zhengnan.dbtype.settings.FONT_MODE_SF_PRO
import com.zhengnan.dbtype.settings.FONT_MODE_SYSTEM
import com.zhengnan.dbtype.settings.FUNC_KEY_COLOR_ID
import com.zhengnan.dbtype.settings.KEY_COLOR_ID
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

internal enum class DoubaoFillRole {
    NormalKey,
    FuncKey,
    PressedKey,
    BrandActionKey,
    Ignore
}

internal sealed interface DoubaoKeyGlyph {
    data class Symbol(val systemName: String, val sizeFactor: Float = 1f) : DoubaoKeyGlyph
    data object Blank : DoubaoKeyGlyph
}

internal object DbKeyboardDrawClassifier {

    /** 区分豆包 skin XML 中的常规键、功能键、按压态与品牌强调键（Enter）。 */
    fun classifyFill(
        color: Int,
        width: Int,
        height: Int,
        viewWidth: Int,
        viewHeight: Int,
        isDark: Boolean
    ): DoubaoFillRole {
        if (width < 16 || height < 16) return DoubaoFillRole.Ignore
        if (viewWidth > 0 && viewHeight > 0 &&
            width >= viewWidth * 0.90f && height >= viewHeight * 0.68f
        ) {
            return DoubaoFillRole.Ignore
        }
        val a = (color ushr 24) and 0xFF
        if (a == 0) return DoubaoFillRole.Ignore
        val r = (color ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        val b = color and 0xFF
        val minC = minOf(r, g, b)
        val maxC = maxOf(r, g, b)
        val spread = maxC - minC

        // 豆包品牌主题蓝（#4F84FF / #3051F2 / #66BFFF）用于 Enter 动作键
        if (isDoubaoBrandBlue(r, g, b, a)) {
            return DoubaoFillRole.BrandActionKey
        }

        if (!isDark) {
            // 浅色默认：常规键近白、功能键中性浅灰、按下遮罩暗半透
            if (minC >= 230 && spread <= 18 && a >= 140) return DoubaoFillRole.NormalKey
            if (r in 150..232 && g in 152..234 && b in 156..238 && spread <= 26 && a >= 130) return DoubaoFillRole.FuncKey
            if (maxC <= 45 && a in 10..95) return DoubaoFillRole.PressedKey
        } else {
            // 深色默认：偏亮白半透明/中灰为常规键，更暗灰或极低透明白为功能键
            if (minC >= 195 && spread <= 24) {
                return when {
                    a in 46..165 -> DoubaoFillRole.NormalKey
                    a in 8..45 -> DoubaoFillRole.FuncKey
                    else -> DoubaoFillRole.Ignore
                }
            }
            if (spread <= 20 && a >= 165) {
                if (r in 52..120) return DoubaoFillRole.NormalKey
                if (r in 24..51) return DoubaoFillRole.FuncKey
            }
        }
        return DoubaoFillRole.Ignore
    }

    internal fun isDoubaoBrandBlue(r: Int, g: Int, b: Int, a: Int): Boolean {
        val isThemeBlue = kotlin.math.abs(r - 0x4F) <= 18 && kotlin.math.abs(g - 0x84) <= 18 && b >= 0xDF && a >= 140
        val isHighlightBlue = kotlin.math.abs(r - 0x30) <= 18 && kotlin.math.abs(g - 0x51) <= 18 && b >= 0xD8 && a >= 140
        val isDarkHighlightBlue = kotlin.math.abs(r - 0x66) <= 20 && kotlin.math.abs(g - 0xBF) <= 20 && b >= 0xDF && a >= 140
        val isTipBlue = kotlin.math.abs(r - 0x47) <= 20 && kotlin.math.abs(g - 0xB2) <= 20 && b >= 0xDF && a >= 140
        val isCyanBlue = kotlin.math.abs(r - 0x14) <= 20 && kotlin.math.abs(g - 0xA2) <= 20 && b >= 0xDF && a >= 140
        val isGenericBlue = b >= 210 && (b - r) >= 60 && a >= 140
        return isThemeBlue || isHighlightBlue || isDarkHighlightBlue || isTipBlue || isCyanBlue || isGenericBlue
    }

    fun isBrandBlueColor(color: Int): Boolean {
        val a = (color ushr 24) and 0xFF
        val r = (color ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        val b = color and 0xFF
        return isDoubaoBrandBlue(r, g, b, a)
    }

    fun isBottomRightActionText(
        text: String,
        left: Int,
        centerX: Int,
        centerY: Int,
        actionRect: Rect?,
        viewWidth: Int,
        viewHeight: Int
    ): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
        val trimmed = text.trim()
        // 单字母键（如开启上滑符号后下移的 M 键）永不判为右下角品牌动作键文字
        if (trimmed.length == 1 && (trimmed[0] in 'A'..'Z' || trimmed[0] in 'a'..'z')) {
            return false
        }
        if (actionRect != null && actionRect.contains(centerX, centerY)) {
            return true
        }
        // 收紧兜底阈值至第 4 行右下角动作键区域，避免第 3 行键帽误伤
        return left >= viewWidth * 0.76f && centerY >= viewHeight * 0.78f
    }

    fun isBottomRightActionText(
        text: String,
        rect: Rect,
        actionRect: Rect?,
        viewWidth: Int,
        viewHeight: Int
    ): Boolean = isBottomRightActionText(
        text = text,
        left = rect.left,
        centerX = rect.centerX(),
        centerY = rect.centerY(),
        actionRect = actionRect,
        viewWidth = viewWidth,
        viewHeight = viewHeight
    )

    fun isBottomRightActionRect(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        viewWidth: Int,
        viewHeight: Int
    ): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
        val bottom = top + height
        // 同时兼容 26 键右下单行回车与 9 键右下跨 3+4 两行大回车，严格排除 9 键第 2 行「重输」与退格
        return left >= viewWidth * 0.72f &&
            bottom >= viewHeight * 0.85f &&
            top >= viewHeight * 0.42f &&
            width >= viewWidth * 0.13f &&
            height >= viewHeight * 0.13f
    }

    fun isSpacebarRect(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        viewWidth: Int,
        viewHeight: Int
    ): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
        return top >= viewHeight * 0.70f &&
            width >= viewWidth * 0.25f &&
            left >= viewWidth * 0.12f &&
            (left + width) <= viewWidth * 0.85f
    }

    fun isBottomLeftSwitchRect(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        viewWidth: Int,
        viewHeight: Int
    ): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
        return left <= viewWidth * 0.08f &&
            top >= viewHeight * 0.72f &&
            width in (viewWidth * 0.10f).toInt()..(viewWidth * 0.24f).toInt() &&
            height >= viewHeight * 0.13f
    }

    /** 谷歌 Gboard 风格无按键边界模式：隐藏常规字母/功能键底色，仅保留空格、左下 123/符号、右下动作键与按压态反馈。 */
    fun shouldHideKeyFillInBorderlessMode(
        role: DoubaoFillRole,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        viewWidth: Int,
        viewHeight: Int
    ): Boolean {
        if (role != DoubaoFillRole.NormalKey && role != DoubaoFillRole.FuncKey) return false
        if (isBottomRightActionRect(left, top, width, height, viewWidth, viewHeight)) return false
        if (isSpacebarRect(left, top, width, height, viewWidth, viewHeight)) return false
        if (isBottomLeftSwitchRect(left, top, width, height, viewWidth, viewHeight)) return false
        return true
    }

    fun contrastingActionForeground(brandColor: Int, originalAlpha: Int): Int {
        val r = (brandColor ushr 16) and 0xFF
        val g = (brandColor ushr 8) and 0xFF
        val b = brandColor and 0xFF
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        val rgb = if (luma < 170.0) 0x00FFFFFF else 0x001C1C1E
        val alpha = if (originalAlpha in 1..149) 185 else 255
        return (alpha shl 24) or rgb
    }

    /** 映射豆包 oimeui2023/2025 图标字形码点及右下角动作键文案到 SF Symbols。 */
    fun resolveGlyph(
        text: String,
        isIconFont: Boolean,
        isActionArea: Boolean,
        useSfSymbols: Boolean,
        blankSpaceKey: Boolean,
        actionKeyIcon: Boolean
    ): DoubaoKeyGlyph? {
        if (text.isEmpty()) return null
        if (isIconFont || (text.length == 1 && text[0].code in 0xE000..0xF8FF)) {
            val code = text[0].code
            // 空格图标（麦克风/空格标志）
            if (blankSpaceKey && (code == 0xE368 || code == 0xE31C)) {
                return DoubaoKeyGlyph.Blank
            }
            if (!useSfSymbols) return null
            return when (code) {
                0xE30B -> DoubaoKeyGlyph.Symbol("delete.left", 1.0f)
                0xE316 -> DoubaoKeyGlyph.Symbol("delete.left.fill", 1.0f)
                0xE310 -> DoubaoKeyGlyph.Symbol("shift", 1.05f)
                0xE30E -> DoubaoKeyGlyph.Symbol("shift.fill", 1.05f)
                0xE30F -> DoubaoKeyGlyph.Symbol("capslock.fill", 1.05f)
                0xE358, 0xE359, 0xE360, 0xE361, 0xE39E -> null // 中英/笔画切换保留豆包复合字形
                else -> null
            }
        }

        if (actionKeyIcon && isActionArea) {
            return when (text.trim()) {
                "搜索", "Search" -> DoubaoKeyGlyph.Symbol("magnifyingglass", 0.95f)
                "发送", "Send" -> DoubaoKeyGlyph.Symbol("paperplane.fill", 0.95f)
                "完成", "确定", "Done" -> DoubaoKeyGlyph.Symbol("checkmark", 0.95f)
                "前往", "Go" -> DoubaoKeyGlyph.Symbol("arrow.right", 0.95f)
                "下一项", "下一行", "Next" -> DoubaoKeyGlyph.Symbol("arrow.right", 0.95f)
                "换行", "Return" -> DoubaoKeyGlyph.Symbol("return", 0.95f)
                else -> null
            }
        }
        return null
    }
}

internal object DbKeyboardDrawHooks {
    private const val KEYBOARD_VIEW_CLASS = "com.bytedance.android.input.keyboard.KeyboardView"
    private val activeViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val keyLayoutStates = Collections.synchronizedMap(WeakHashMap<View, KeyLayoutState>())
    private val bottomRightActionRects = Collections.synchronizedMap(WeakHashMap<View, Rect>())
    private val iconFontTypefaces = CopyOnWriteArraySet<Typeface>()
    private val pathCache = LruCache<PathKey, Path>(128)
    private val keyContour by lazy { DbColorOsMaterial.KeyContour() }
    private val silkscreenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }

    private data class PathKey(val w: Int, val h: Int, val r: Float)

    private class KeyLayoutState {
        val frameFillRects = ArrayList<Rect>(48)
        val keyRects = ConcurrentHashMap<String, Rect>()
        var sawBoundableKeyThisFrame = false
        var shiftActiveThisFrame = false
        var sawLowercaseLetterThisFrame = false
        var lastShiftActive = false
        var lastViewWidth = 0
        var lastViewHeight = 0
    }

    private var currentCanvasField: Field? = null
    private var paintField: Field? = null
    private var dirtyField: Field? = null
    private var getModuleAssetsProvider: (() -> AssetManager)? = null

    fun hook(getModuleAssets: () -> AssetManager) {
        getModuleAssetsProvider = getModuleAssets
        runCatching {
            val clazz = loadClassOrNull(KEYBOARD_VIEW_CLASS)
                ?: error("KeyboardView class not found")

            currentCanvasField = clazz.getDeclaredField("mCurrentCanvas").apply { isAccessible = true }
            paintField = clazz.getDeclaredField("mPaint").apply { isAccessible = true }
            dirtyField = clazz.getDeclaredField("mDirty").apply { isAccessible = true }

            hookViewTracking(clazz)
            hookFillRect(clazz)
            hookShadowAndBorder(clazz)
            hookFontsAndText(clazz, getModuleAssets)

            DbTypeSettings.addChangeListener(::invalidateAllKeyboardViews)
            Log.i("Success: Hook Doubao KeyboardView rendering pipeline")
        }.onFailure {
            Log.e("Failed: Hook Doubao KeyboardView")
            Log.e(it)
        }
    }

    private fun hookViewTracking(clazz: Class<*>) {
        val onDrawMethod = clazz.getDeclaredMethod("onDraw", Canvas::class.java)
        onDrawMethod.hookBefore { param ->
            val view = param.thisObject as? View ?: return@hookBefore
            synchronized(activeViews) { activeViews.add(view) }
            val state = synchronized(keyLayoutStates) {
                keyLayoutStates.getOrPut(view) { KeyLayoutState() }
            }
            state.frameFillRects.clear()
            state.sawBoundableKeyThisFrame = false
            state.shiftActiveThisFrame = false
            state.sawLowercaseLetterThisFrame = false
            // 仅当视图尺寸发生真实变化（横竖屏或悬浮切换）时清空旧键位矩形，避免坐标残留
            if (view.width > 0 && view.height > 0 &&
                (view.width != state.lastViewWidth || view.height != state.lastViewHeight)
            ) {
                state.lastViewWidth = view.width
                state.lastViewHeight = view.height
                state.keyRects.clear()
            }
        }
        onDrawMethod.hookAfter { param ->
            val view = param.thisObject as? View ?: return@hookAfter
            val canvas = param[0] as? Canvas ?: return@hookAfter
            val state = synchronized(keyLayoutStates) { keyLayoutStates[view] } ?: return@hookAfter
            // 仅当本帧确实重画了 >= 6 颗键帽底色却无任何字母/9键主标签（如切到 123/符号盘）时才清空丝印；
            // 离屏 mBitmap 缓存贴图刷新时 frameFillRects 为空，保留既有 keyRects 继续绘制丝印
            if (state.frameFillRects.size >= 6 && !state.sawBoundableKeyThisFrame) {
                state.keyRects.clear()
                return@hookAfter
            }
            if (state.sawBoundableKeyThisFrame) {
                state.lastShiftActive = state.shiftActiveThisFrame && !state.sawLowercaseLetterThisFrame
            }
            drawKeySwipeSilkscreen(view, canvas, state)
        }
    }

    private fun hookFillRect(clazz: Class<*>) {
        // fillRect(int left, int top, int right, int bottom, int color, float radius, boolean isSrcOut)
        clazz.getDeclaredMethod(
            "fillRect",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType
        ).hookBefore { param ->
            val view = param.thisObject as? View ?: return@hookBefore
            val isSrcOut = param[6] as? Boolean ?: return@hookBefore
            if (isSrcOut) return@hookBefore

            val left = param[0] as Int
            val top = param[1] as Int
            val right = param[2] as Int
            val bottom = param[3] as Int
            val color = param[4] as Int
            val origRadius = param[5] as Float

            if (handleKeyFill(view, left, top, right, bottom, color, origRadius)) {
                param.result = null
            }
        }

        // fillRect(int left, int top, int right, int bottom, int color, float tl, float tr, float br, float bl, boolean isSrcOut)
        clazz.getDeclaredMethod(
            "fillRect",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType
        ).hookBefore { param ->
            val view = param.thisObject as? View ?: return@hookBefore
            val isSrcOut = param[9] as? Boolean ?: return@hookBefore
            if (isSrcOut) return@hookBefore

            val left = param[0] as Int
            val top = param[1] as Int
            val right = param[2] as Int
            val bottom = param[3] as Int
            val color = param[4] as Int
            val tl = param[5] as Float
            val tr = param[6] as Float
            val br = param[7] as Float
            val bl = param[8] as Float
            val radius = maxOf(tl, tr, br, bl)
            if (handleKeyFill(view, left, top, right, bottom, color, radius)) {
                param.result = null
            }
        }

        // 渐变 fillRect(int left, int top, int right, int bottom, int startColor, int endColor, boolean isHorizontal, float tl, float tr, float br, float bl)
        runCatching {
            clazz.getDeclaredMethod(
                "fillRect",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            ).hookBefore { param ->
                val view = param.thisObject as? View ?: return@hookBefore
                val left = param[0] as Int
                val top = param[1] as Int
                val right = param[2] as Int
                val bottom = param[3] as Int
                val startColor = param[4] as Int
                val radius = maxOf(
                    param[7] as Float,
                    param[8] as Float,
                    param[9] as Float,
                    param[10] as Float
                )
                if (handleKeyFill(view, left, top, right, bottom, startColor, radius)) {
                    param.result = null
                }
            }
        }
    }

    private fun handleKeyFill(
        view: View,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        origColor: Int,
        origRadius: Float
    ): Boolean {
        val w = right - left
        val h = bottom - top
        val isDark = DbTypeSettings.isHostDarkMode(view.resources)
        val role = DbKeyboardDrawClassifier.classifyFill(
            color = origColor,
            width = w,
            height = h,
            viewWidth = view.width,
            viewHeight = view.height,
            isDark = isDark
        )
        if (role == DoubaoFillRole.Ignore) return false

        val profiles = DbTypeSettings.readProfilesXposed()
        val settings = profiles.profile(isDark)
        val liteDraw = profiles.powerSaveLiteDraw
        val canvas = currentCanvasField?.get(view) as? Canvas ?: return false
        val paint = paintField?.get(view) as? Paint ?: return false

        val colorOsDark = DbWindowHooks.colorOsKeyMaterialDarkMode
        val isBottomRightAction = DbKeyboardDrawClassifier.isBottomRightActionRect(
            left = left,
            top = top,
            width = w,
            height = h,
            viewWidth = view.width,
            viewHeight = view.height
        )
        if (isBottomRightAction) {
            bottomRightActionRects[view] = Rect(left, top, right, bottom)
        }
        if (role == DoubaoFillRole.NormalKey &&
            view.width > 0 && view.height > 0 &&
            w in 24..(view.width * 0.45f).toInt() &&
            h in 24..(view.height * 0.42f).toInt()
        ) {
            val state = synchronized(keyLayoutStates) {
                keyLayoutStates.getOrPut(view) { KeyLayoutState() }
            }
            state.frameFillRects.add(Rect(left, top, right, bottom))
        }
        // 在键帽矩形完成追踪之后再跳过无框模式底色填充，确保单键上下滑与丝印定位不受影响
        if (settings.hideKeyBackground && DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                role = role,
                left = left,
                top = top,
                width = w,
                height = h,
                viewWidth = view.width,
                viewHeight = view.height
            )
        ) {
            return true
        }
        val fillColor = when (role) {
            DoubaoFillRole.NormalKey -> {
                val base = settings.appearanceColors.getValue(KEY_COLOR_ID)
                if (colorOsDark != null) DbColorOsMaterial.keyFill(colorOsDark, base) else base
            }
            DoubaoFillRole.FuncKey -> {
                if (isBottomRightAction) {
                    settings.appearanceColors.getValue(BRAND_COLOR_ID)
                } else {
                    val base = settings.appearanceColors.getValue(FUNC_KEY_COLOR_ID)
                    if (colorOsDark != null) DbColorOsMaterial.keyFill(colorOsDark, base) else base
                }
            }
            DoubaoFillRole.PressedKey -> {
                val base = if (isBottomRightAction) {
                    settings.appearanceColors.getValue(BRAND_COLOR_ID)
                } else {
                    settings.appearanceColors.getValue(FUNC_KEY_COLOR_ID)
                }
                darkenOrLightenOverlay(base, isDark)
            }
            DoubaoFillRole.BrandActionKey -> settings.appearanceColors.getValue(BRAND_COLOR_ID)
            DoubaoFillRole.Ignore -> origColor
        }

        val density = view.resources.displayMetrics.density
        val maxRadius = minOf(w, h) * 0.5f
        val targetRadius = if (origRadius <= 0f) 0f else (settings.keyCornerRadius * density).coerceIn(0f, maxRadius)

        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = fillColor

        if (settings.smoothCorners && !liteDraw && targetRadius > 0.5f) {
            val path = getOrCreateSmoothKeyPath(w, h, targetRadius)
            val save = canvas.save()
            try {
                canvas.translate(left.toFloat(), top.toFloat())
                canvas.drawPath(path, paint)
                if (colorOsDark != null && Color.alpha(fillColor) != 0) {
                    keyContour.draw(canvas, path, 0f, 0f, w.toFloat(), h.toFloat(), colorOsDark)
                }
            } finally {
                canvas.restoreToCount(save)
            }
        } else {
            canvas.drawRoundRect(
                left.toFloat(),
                top.toFloat(),
                right.toFloat(),
                bottom.toFloat(),
                targetRadius,
                targetRadius,
                paint
            )
            if (!liteDraw && colorOsDark != null && Color.alpha(fillColor) != 0 && targetRadius > 0f) {
                val path = Path().apply {
                    addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), targetRadius, targetRadius, Path.Direction.CW)
                }
                val save = canvas.save()
                try {
                    canvas.translate(left.toFloat(), top.toFloat())
                    keyContour.draw(canvas, path, 0f, 0f, w.toFloat(), h.toFloat(), colorOsDark)
                } finally {
                    canvas.restoreToCount(save)
                }
            }
        }
        return true
    }

    private fun getOrCreateSmoothKeyPath(w: Int, h: Int, r: Float): Path {
        val key = PathKey(w, h, r)
        pathCache.get(key)?.let { return it }
        return createDbContinuousRoundedPath(w.toFloat(), h.toFloat(), r).also {
            pathCache.put(key, it)
        }
    }

    private fun darkenOrLightenOverlay(base: Int, isDark: Boolean): Int {
        val alpha = (Color.alpha(base) + 38).coerceIn(30, 255)
        return if (isDark) {
            Color.argb(alpha, minOf(255, Color.red(base) + 24), minOf(255, Color.green(base) + 24), minOf(255, Color.blue(base) + 24))
        } else {
            Color.argb(alpha, (Color.red(base) * 0.86f).toInt(), (Color.green(base) * 0.86f).toInt(), (Color.blue(base) * 0.86f).toInt())
        }
    }

    private fun hookShadowAndBorder(clazz: Class<*>) {
        // drawXYAxisShadow(int, int, int, int, float, float, float, float, int, float, float)
        clazz.getDeclaredMethod(
            "drawXYAxisShadow",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType
        ).hookBefore { param ->
            val view = param.thisObject as? View ?: return@hookBefore
            val snap = DbTypeSettings.readSnapshotXposed(view.resources)
            if (snap.removeKeyShadow || snap.hideKeyBackground) {
                param.result = null
            }
        }

        // drawRect(int left, int top, int right, int bottom, int color, int strokeWidth, float radius)
        clazz.getDeclaredMethod(
            "drawRect",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType
        ).hookBefore { param ->
            val view = param.thisObject as? View ?: return@hookBefore
            val w = (param[2] as Int) - (param[0] as Int)
            val h = (param[3] as Int) - (param[1] as Int)
            val snap = DbTypeSettings.readSnapshotXposed(view.resources)
            if (w in 16..600 && h in 16..400 && (snap.removeKeyBorder || snap.hideKeyBackground)) {
                param.result = null
            }
        }
    }

    private fun hookFontsAndText(clazz: Class<*>, getModuleAssets: () -> AssetManager) {
        // createTypeFace(String facename, boolean isItalic, int weight)
        clazz.getDeclaredMethod(
            "createTypeFace",
            String::class.java,
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType
        ).hookAfter { param ->
            val facename = param[0] as? String ?: return@hookAfter
            val italic = param[1] as? Boolean ?: false
            val weight = (param[2] as? Int ?: 400).coerceIn(100, 900)
            val resultTypeface = param.result as? Typeface ?: return@hookAfter

            if (facename.contains("oimeui", ignoreCase = true) ||
                facename.endsWith(".ttf", ignoreCase = true)
            ) {
                iconFontTypefaces.add(resultTypeface)
                return@hookAfter
            }

            if (italic) return@hookAfter
            val settings = DbTypeSettings.readSnapshotXposed()
            when (settings.fontMode) {
                FONT_MODE_SF_PRO -> {
                    val assets = runCatching(getModuleAssets).getOrNull() ?: return@hookAfter
                    SfSymbols.getTypeface(assets, weight = weight, hostResources = null)?.let { sf ->
                        param.result = sf
                    }
                }
                FONT_MODE_SYSTEM -> {
                    param.result = runCatching {
                        Typeface.create(Typeface.DEFAULT, weight, false)
                    }.getOrDefault(Typeface.DEFAULT)
                }
                FONT_MODE_DOUBAO -> Unit
            }
        }

        // drawText(String text, Typeface typeface, int size, int gravity, int color, boolean underline, float lineSpace, float letterSpacing, Rect rect, boolean isSoftKeyboard)
        clazz.getDeclaredMethod(
            "drawText",
            String::class.java,
            Typeface::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Rect::class.java,
            Boolean::class.javaPrimitiveType
        ).hookBefore { param ->
            val view = param.thisObject as? View ?: return@hookBefore
            val text = param[0] as? String ?: return@hookBefore
            val typeface = param[1] as? Typeface
            val textSizePx = param[2] as Int
            val color = param[4] as Int
            val rect = param[8] as? Rect ?: return@hookBefore

            val settings = DbTypeSettings.readSnapshotXposed(view.resources)
            val hasPrivateUseGlyph = text.any { it.code in 0xE000..0xF8FF }
            val isIconFont = hasPrivateUseGlyph || (typeface != null && typeface in iconFontTypefaces)

            if (isIconFont && text.length == 1 && (text[0].code == 0xE30E || text[0].code == 0xE30F)) {
                synchronized(keyLayoutStates) {
                    keyLayoutStates.getOrPut(view) { KeyLayoutState() }.shiftActiveThisFrame = true
                }
            }
            if (!isIconFont) {
                val trimmed = text.trim()
                if (trimmed.length == 1 && trimmed[0] in 'a'..'z') {
                    synchronized(keyLayoutStates) {
                        keyLayoutStates.getOrPut(view) { KeyLayoutState() }.sawLowercaseLetterThisFrame = true
                    }
                }
                recordKeyRectIfMatched(view, text, textSizePx, rect)
            }

            val actionRect = bottomRightActionRects[view]
            val insideBottomRight = actionRect != null && actionRect.contains(rect.centerX(), rect.centerY())
            val isBottomRightText = DbKeyboardDrawClassifier.isBottomRightActionText(
                text = text,
                rect = rect,
                actionRect = actionRect,
                viewWidth = view.width,
                viewHeight = view.height
            )
            val isActionArea = isBottomRightText || (
                view.width > 0 && view.height > 0 &&
                    (insideBottomRight ||
                        (rect.left >= view.width * 0.72f && rect.top >= view.height * 0.42f && rect.centerY() >= view.height * 0.75f))
                )

            val effectiveColor = when {
                isBottomRightText -> DbKeyboardDrawClassifier.contrastingActionForeground(
                    brandColor = settings.appearanceColors.getValue(BRAND_COLOR_ID),
                    originalAlpha = (color ushr 24) and 0xFF
                )
                DbKeyboardDrawClassifier.isBrandBlueColor(color) -> {
                    val brand = settings.appearanceColors.getValue(BRAND_COLOR_ID)
                    (color and 0xFF000000.toInt()) or (brand and 0x00FFFFFF)
                }
                else -> color
            }
            if (effectiveColor != color) {
                param[4] = effectiveColor
            }

            val glyph = DbKeyboardDrawClassifier.resolveGlyph(
                text = text,
                isIconFont = isIconFont,
                isActionArea = isActionArea,
                useSfSymbols = settings.useSfSymbols,
                blankSpaceKey = settings.blankSpaceKey,
                actionKeyIcon = settings.actionKeyIcon
            )

            if (glyph != null) {
                if (glyph is DoubaoKeyGlyph.Blank) {
                    param.result = null
                    return@hookBefore
                }
                if (glyph is DoubaoKeyGlyph.Symbol) {
                    val canvas = currentCanvasField?.get(view) as? Canvas ?: return@hookBefore
                    val assets = runCatching(getModuleAssets).getOrNull() ?: return@hookBefore
                    val bounds = RectF(rect)
                    val iconSize = minOf(bounds.width(), bounds.height()) * 0.44f * glyph.sizeFactor
                    val drawn = SfSymbols.drawSymbol(
                        canvas = canvas,
                        assets = assets,
                        systemName = glyph.systemName,
                        bounds = bounds,
                        sizePx = iconSize,
                        color = effectiveColor,
                        weight = 450,
                        fitFraction = 0.85f,
                        hostResources = view.resources
                    )
                    if (drawn) {
                        param.result = null
                        return@hookBefore
                    }
                }
            }

            if (!isIconFont) {
                when (settings.fontMode) {
                    FONT_MODE_SF_PRO -> {
                        val assets = runCatching(getModuleAssets).getOrNull()
                        if (assets != null) {
                            SfSymbols.getTypeface(assets, weight = 400, hostResources = view.resources)?.let { sf ->
                                param[1] = sf
                            }
                            // 清除过大的自定义 letterSpacing，保持 SF Pro 原生紧凑字距
                            param[7] = 0f
                        }
                    }
                    FONT_MODE_SYSTEM -> {
                        param[1] = runCatching {
                            Typeface.create(Typeface.DEFAULT, 400, false)
                        }.getOrDefault(Typeface.DEFAULT)
                    }
                    FONT_MODE_DOUBAO -> Unit
                }
            }
        }
    }

    private fun recordKeyRectIfMatched(view: View, rawText: String, textSizePx: Int, textRect: Rect) {
        if (view.width <= 0 || view.height <= 0) return
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        val dm = view.resources.displayMetrics
        val minMainSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, dm)
        if (textSizePx < minMainSizePx) return

        val keyId: String? = when {
            trimmed.length == 1 && (trimmed[0] in 'A'..'Z' || trimmed[0] in 'a'..'z') &&
                textRect.top < view.height * 0.78f -> trimmed.uppercase()
            else -> DbKeySwipeConfig.match9KeyId(trimmed)?.takeIf { id ->
                // 避免 9 键「分词」出现在候选栏或非首键位置时误匹配
                if (trimmed == "分词") {
                    textRect.left in (view.width * 0.14f).toInt()..(view.width * 0.45f).toInt() &&
                        textRect.top < view.height * 0.30f
                } else {
                    textRect.top < view.height * 0.78f && id.startsWith("9_")
                }
            }
        }
        if (keyId == null) return

        val state = synchronized(keyLayoutStates) {
            keyLayoutStates.getOrPut(view) { KeyLayoutState() }
        }
        val is9Key = keyId.startsWith("9_")
        if (is9Key) {
            state.keyRects.keys.removeIf { !it.startsWith("9_") }
        } else {
            state.keyRects.keys.removeIf { it.startsWith("9_") }
        }

        val cx = textRect.centerX()
        val cy = textRect.centerY()
        val matchedFill = state.frameFillRects.firstOrNull { r -> r.contains(cx, cy) }
        val finalRect = if (matchedFill != null) Rect(matchedFill) else Rect(textRect)
        state.keyRects[keyId] = finalRect
        state.sawBoundableKeyThisFrame = true
    }

    private fun drawKeySwipeSilkscreen(view: View, canvas: Canvas, state: KeyLayoutState) {
        val profiles = DbTypeSettings.readProfilesXposed()
        if (state.keyRects.isEmpty()) return

        val showKeySwipe = profiles.featureKeySwipe && profiles.keySwipeShowSilkscreen
        val bindings = if (showKeySwipe) {
            DbKeySwipeConfig.getCachedBindings(profiles.keySwipeBindingsJson)
        } else {
            emptyMap()
        }
        val showGerman = profiles.featureGermanUmlaut &&
            profiles.germanUmlautShowSilkscreen &&
            (!profiles.germanUmlautEnglishOnly || DbGermanUmlaut.isEnglishKeyboard())

        if (bindings.isEmpty() && !showGerman) return

        val isDark = DbTypeSettings.isHostDarkMode(view.resources)
        val dm = view.resources.displayMetrics
        val minSp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 7.5f, dm)
        val maxSp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9.5f, dm)
        val bottomInset = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 3.5f, dm)
        val topInset = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2.5f, dm)
        val downColor = if (isDark) 0x99EBEBF5.toInt() else 0x8A3C3C43.toInt()
        val upColor = if (isDark) 0x70EBEBF5 else 0x6A3C3C43
        val shiftActive = state.lastShiftActive

        state.keyRects.forEach { (keyId, rect) ->
            val binding = bindings[keyId]
            val downLabel = if (binding != null) DbKeySwipeConfig.resolveSilkscreenLabel(binding.downAction, binding.downLabel) else ""
            val upLabel = if (binding != null) DbKeySwipeConfig.resolveSilkscreenLabel(binding.upAction, binding.upLabel) else ""
            val germanLabel = if (showGerman && upLabel.isEmpty()) {
                DbGermanUmlaut.resolveChar(keyId, shiftActive).orEmpty()
            } else ""

            if (downLabel.isEmpty() && upLabel.isEmpty() && germanLabel.isEmpty()) return@forEach

            val targetSize = (rect.height() * 0.19f).coerceIn(minSp, maxSp)
            silkscreenPaint.textSize = targetSize

            if (downLabel.isNotEmpty()) {
                silkscreenPaint.textAlign = Paint.Align.CENTER
                silkscreenPaint.color = downColor
                val y = rect.bottom - bottomInset
                canvas.drawText(downLabel, rect.exactCenterX(), y, silkscreenPaint)
            }
            val topLeftText = upLabel.ifEmpty { germanLabel }
            if (topLeftText.isNotEmpty()) {
                // 上滑丝印 / 德语变音提示放在键帽左上角，避开豆包原生右上角数字角标
                silkscreenPaint.textAlign = Paint.Align.LEFT
                silkscreenPaint.color = if (upLabel.isEmpty()) downColor else upColor
                val x = rect.left + topInset * 1.4f
                val y = rect.top + targetSize + topInset
                canvas.drawText(topLeftText, x, y, silkscreenPaint)
            }
        }
    }

    /** 命中测试：返回触摸坐标 (x, y) 所在的 26/9 键 keyId。 */
    fun hitTestKey(view: View, x: Float, y: Float): String? {
        val state = synchronized(keyLayoutStates) { keyLayoutStates[view] } ?: return null
        val ix = x.toInt()
        val iy = y.toInt()
        state.keyRects.entries.firstOrNull { (_, rect) -> rect.contains(ix, iy) }?.let { return it.key }
        return null
    }

    /** 获取指定键位中心坐标（供拼音编辑回放合成触摸使用）。 */
    fun getKeyCenter(view: View, keyId: String): Pair<Float, Float>? {
        val state = synchronized(keyLayoutStates) { keyLayoutStates[view] } ?: return null
        val rect = state.keyRects[keyId] ?: return null
        return rect.exactCenterX() to rect.exactCenterY()
    }

    /** 获取当前已附着且可见的 KeyboardView 实例。 */
    fun getActiveKeyboardView(): View? {
        val views = synchronized(activeViews) { activeViews.toList() }
        return views.lastOrNull { it.isShown && it.width > 0 && it.height > 0 }
            ?: views.lastOrNull()
    }

    /** 获取指定键盘视图当前是否处于 Shift/CapsLock 大写激活状态。 */
    fun isShiftActive(view: View): Boolean {
        val state = synchronized(keyLayoutStates) { keyLayoutStates[view] } ?: return false
        return state.lastShiftActive
    }

    /** 获取右下角动作键（回车/搜索/完成）矩形。 */
    fun getBottomRightActionRect(view: View): Rect? = bottomRightActionRects[view]?.let { Rect(it) }

    fun invalidateAllKeyboardViews() {
        val views = synchronized(activeViews) { activeViews.toList() }
        if (views.isEmpty()) return
        Handler(Looper.getMainLooper()).post {
            views.forEach { view ->
                runCatching {
                    val dirty = dirtyField?.get(view) as? Rect
                    if (dirty != null && view.width > 0 && view.height > 0) {
                        dirty.set(0, 0, view.width, view.height)
                    }
                    view.invalidate()
                }
            }
        }
    }

    fun trimMemory() {
        pathCache.evictAll()
    }

    fun prepareForHotReload() {
        DbTypeSettings.removeChangeListener(::invalidateAllKeyboardViews)
        synchronized(activeViews) { activeViews.clear() }
        keyLayoutStates.clear()
        bottomRightActionRects.clear()
        iconFontTypefaces.clear()
        pathCache.evictAll()
    }
}
