package com.zhengnan.dbtype.graphics

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.Base64
import android.util.Log
import androidx.core.graphics.PathParser
import com.zhengnan.dbtype.hook.DbWindowHooks
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.ICON_COLOR_ID
import kotlin.math.roundToInt

internal class DbLogoDrawable(
    private val getModuleAssets: (() -> AssetManager)? = null,
    private val isToolbarLogo: () -> Boolean = { true }
) : Drawable() {
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val contour by lazy(LazyThreadSafetyMode.NONE) { DbColorOsMaterial.KeyContour() }
    private val circleBounds = RectF()
    private val bitmapDest = RectF()
    private var circle = BACKGROUND_PATH
    private var drawableAlpha: Int = 255

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return

        val appearance = DbTypeSettings.readSnapshotXposed()
        val source = appearance.customIconPath
        val userOpacity = appearance.toolbarIconBgOpacity
        val backgroundAlphaFraction = if (DbTypeSettings.isHostDarkMode()) 0.2f else 0.9f
        val bgAlpha = (userOpacity * backgroundAlphaFraction).toInt().coerceIn(0, 255)

        val iconScale = appearance.iconScale
        val left = bounds.left + bounds.width() * (1f - iconScale) / 2f
        val top = bounds.top + bounds.height() * (1f - iconScale) / 2f
        val width = bounds.width() * iconScale
        val height = bounds.height() * iconScale

        // 1. 内置原彩「豆包萌妹」或用户导入的透明 PNG/JPG/WebP：无白框直接原彩贴合绘制
        if (source == PRESET_MASCOT || source.startsWith(IMAGE_PREFIX)) {
            val bitmap = resolveBitmap(source)
            if (bitmap != null && !bitmap.isRecycled) {
                bitmapPaint.alpha = drawableAlpha
                // 原彩图按可用空间饱满绘制（留出极小 4% 抗锯齿余量，彻底告别“小方框套小图”）
                val padX = width * 0.04f
                val padY = height * 0.04f
                val availW = width - padX * 2f
                val availH = height - padY * 2f
                val scale = minOf(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
                val dw = bitmap.width * scale
                val dh = bitmap.height * scale
                val bx = left + (width - dw) / 2f
                val by = top + (height - dh) / 2f
                bitmapDest.set(bx, by, bx + dw, by + dh)
                canvas.drawBitmap(bitmap, null, bitmapDest, bitmapPaint)
                return
            }
        }

        // 2. 矢量分支：多色 SVG 保持原色且不强盖实心白圆底；单色矢量套用用户选定的前景与圆形微衬底
        val paths = accentPaths(source)
        val isMultiColorSvg = paths.count { it.fillColor != null } >= 2 ||
            paths.any { it.fillColor != null && (it.fillColor and 0x00FFFFFF) != 0 && (it.fillColor and 0x00FFFFFF) != 0xFFFFFF }

        if (!isMultiColorSvg) {
            val accentColor = appearance.appearanceColors.getValue(ICON_COLOR_ID)
            accentPaint.color = accentColor
            backgroundPaint.alpha = resolveAlpha(bgAlpha)

            val contourMode = DbWindowHooks.colorOsKeyMaterialDarkMode?.takeIf {
                backgroundPaint.alpha != 0 && isToolbarLogo()
            }
            if (contourMode != null) {
                val path = scaledCircle(left, top, width, height)
                canvas.drawPath(path, backgroundPaint)
                contour.draw(canvas, path, left, top, width, height, contourMode)
            }
            canvas.save()
            canvas.translate(left, top)
            canvas.scale(width / VIEWPORT_SIZE, height / VIEWPORT_SIZE)
            if (contourMode == null && backgroundPaint.alpha > 0) {
                canvas.drawPath(BACKGROUND_PATH, backgroundPaint)
            }
            paths.forEach { entry ->
                accentPaint.alpha = resolveAlpha((Color.alpha(accentColor) * entry.fillOpacity).roundToInt())
                canvas.drawPath(entry.path, accentPaint)
            }
            canvas.restore()
        } else {
            canvas.save()
            canvas.translate(left, top)
            canvas.scale(width / VIEWPORT_SIZE, height / VIEWPORT_SIZE)
            val fallbackTint = appearance.appearanceColors.getValue(ICON_COLOR_ID)
            paths.forEach { entry ->
                val c = entry.fillColor ?: fallbackTint
                accentPaint.color = c
                accentPaint.alpha = resolveAlpha((Color.alpha(c) * entry.fillOpacity).roundToInt())
                canvas.drawPath(entry.path, accentPaint)
            }
            canvas.restore()
        }
    }

    private fun resolveBitmap(source: String): Bitmap? {
        if (source == PRESET_MASCOT) {
            cachedMascotBitmap?.takeUnless { it.isRecycled }?.let { return it }
            val bmp = runCatching {
                getModuleAssets?.invoke()?.open("icons/doubao_mascot.png")?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
            if (bmp != null) cachedMascotBitmap = bmp
            return bmp
        }
        val cached = cachedCustomBitmap
        if (cached != null && cached.source == source && !cached.bitmap.isRecycled) {
            return cached.bitmap
        }
        val payload = source.removePrefix(IMAGE_PREFIX)
        val bmp = runCatching {
            val bytes = Base64.decode(payload, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
        if (bmp != null) cachedCustomBitmap = CachedBitmap(source, bmp)
        return bmp
    }

    private fun scaledCircle(left: Float, top: Float, width: Float, height: Float): Path {
        val right = left + width
        val bottom = top + height
        if (circleBounds.left != left || circleBounds.top != top ||
            circleBounds.right != right || circleBounds.bottom != bottom
        ) {
            circleBounds.set(left, top, right, bottom)
            val transform = Matrix().apply {
                setScale(width / VIEWPORT_SIZE, height / VIEWPORT_SIZE)
                postTranslate(left, top)
            }
            circle = Path().also { BACKGROUND_PATH.transform(transform, it) }
        }
        return circle
    }

    private fun accentPaths(source: String): List<AccentPath> {
        if (source == accentCache.source) return accentCache.paths
        val parsed = buildAccentPaths(source)
        accentCache = ParsedIconPaths(source, parsed)
        return parsed
    }

    private fun buildAccentPaths(source: String): List<AccentPath> {
        if (source.isBlank() || source == PRESET_MASCOT || source.startsWith(IMAGE_PREFIX)) {
            return listOf(DEFAULT_ACCENT)
        }
        val raw = pathDataEntries(source).mapNotNull { entry ->
            runCatching {
                PathParser.createPathFromPathData(SvgPathNormalizer.normalize(entry.pathData)).apply {
                    val m = entry.transform
                    transform(Matrix().apply {
                        setValues(floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f))
                    })
                    fillType = if (entry.evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
                }.let { AccentPath(it, entry.fillOpacity, entry.fillColor) }
            }.getOrNull()
        }
        if (raw.isEmpty()) {
            Log.e(TAG, "Failed to parse custom icon path, falling back to default DbType badge")
            return listOf(DEFAULT_ACCENT)
        }

        val union = RectF()
        raw.forEach { candidate ->
            val measured = RectF()
            if (candidate.fillOpacity > 0f) candidate.path.computeBounds(measured, true)
            if (!measured.isEmpty) union.union(measured)
        }
        val isMulti = raw.count { it.fillColor != null } >= 2
        val targetFraction = if (isMulti) 0.86f else 0.56f
        val matrix = fitMatrix(union, targetFraction)
        return raw.map { candidate ->
            AccentPath(
                path = Path(candidate.path).apply { matrix?.let { transform(it) } },
                fillOpacity = candidate.fillOpacity,
                fillColor = candidate.fillColor
            )
        }
    }

    private fun pathDataEntries(source: String): List<SvgPathImporter.PathEntry> =
        if (source.trimStart().startsWith("<")) {
            SvgPathImporter.extractPaths(source)
        } else {
            source.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
                .map { SvgPathImporter.PathEntry(it) }.toList()
        }

    private fun fitMatrix(union: RectF, fraction: Float): Matrix? {
        if (union.isEmpty) return null
        val targetSize = VIEWPORT_SIZE * fraction
        val scale = minOf(targetSize / union.width(), targetSize / union.height())
        return Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                (VIEWPORT_SIZE - union.width() * scale) / 2f - union.left * scale,
                (VIEWPORT_SIZE - union.height() * scale) / 2f - union.top * scale
            )
        }
    }

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        backgroundPaint.colorFilter = colorFilter
        accentPaint.colorFilter = colorFilter
        bitmapPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = VIEWPORT_SIZE.toInt()

    override fun getIntrinsicHeight(): Int = VIEWPORT_SIZE.toInt()

    private fun resolveAlpha(sourceAlpha: Int): Int = (sourceAlpha * drawableAlpha) / 255

    companion object {
        private const val TAG = "DbLogoDrawable"
        private const val VIEWPORT_SIZE = 96f
        const val PRESET_MASCOT = "preset:mascot"
        const val IMAGE_PREFIX = "image:"

        private const val BACKGROUND_PATH_DATA =
            "M48,48m-48,0a48,48 0,1 1,96 0a48,48 0,1 1,-96 0"
        private const val ACCENT_PATH_DATA =
            "M30,27h20c13.5,0 22,8.5 22,21s-8.5,21 -22,21H30c-2.2,0 -4,-1.8 -4,-4V31c0,-2.2 1.8,-4 4,-4zm7,9v24h12.5c8.3,0 13.5,-4.8 13.5,-12s-5.2,-12 -13.5,-12H37z"

        private val BACKGROUND_PATH: Path =
            requireNotNull(PathParser.createPathFromPathData(BACKGROUND_PATH_DATA))
        private val DEFAULT_ACCENT_PATH: Path =
            requireNotNull(PathParser.createPathFromPathData(ACCENT_PATH_DATA)).apply {
                fillType = Path.FillType.WINDING
            }

        private data class AccentPath(val path: Path, val fillOpacity: Float = 1f, val fillColor: Int? = null)
        private val DEFAULT_ACCENT = AccentPath(DEFAULT_ACCENT_PATH)

        private class ParsedIconPaths(val source: String, val paths: List<AccentPath>)
        private class CachedBitmap(val source: String, val bitmap: Bitmap)

        @Volatile
        private var accentCache = ParsedIconPaths("", listOf(DEFAULT_ACCENT))

        @Volatile
        private var cachedMascotBitmap: Bitmap? = null

        @Volatile
        private var cachedCustomBitmap: CachedBitmap? = null
    }
}
