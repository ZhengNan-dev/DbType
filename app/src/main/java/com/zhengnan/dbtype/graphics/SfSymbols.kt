package com.zhengnan.dbtype.graphics

import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.util.LruCache
import java.util.IdentityHashMap
import java.util.WeakHashMap

/** SF Pro Text 与 SF Symbols 渲染器；缺失字形优先回退到豆包内置旗黑字体，再回退系统字体。 */
internal object SfSymbols {
    private const val FONT_ASSET = "fonts/sf_pro.ttf"
    private const val TEXT_OPTICAL_SIZE = 17
    private const val SYMBOL_OPTICAL_SIZE = 28
    private const val LETTER_WIDTH = 90
    private const val STANDARD_WIDTH = 100
    private const val SYMBOL_FIT = 0.88f
    private const val MAX_CACHED_TEXTS = 64
    private const val MAX_CACHED_SIZES = 4

    private class FontCache {
        val families = mutableMapOf<Int, FontFamily?>()
        val typefaces = WeakHashMap<Resources?, MutableMap<Int, Typeface>>()
    }

    private class GlyphRun(
        val sizePx: Float,
        val paint: Paint?,
        val left: Float = 0f,
        val top: Float = 0f,
        val right: Float = 0f,
        val bottom: Float = 0f,
    )

    private class GlyphCache {
        val symbols = LruCache<String, MutableList<GlyphRun>>(MAX_CACHED_TEXTS)
        val text = LruCache<String, MutableList<GlyphRun>>(MAX_CACHED_TEXTS)
    }

    private val fontCaches = WeakHashMap<AssetManager, FontCache>()
    private val hostQiheiFamilies = WeakHashMap<Resources, FontFamily?>()
    private val glyphCaches = IdentityHashMap<Typeface, GlyphCache>()

    fun getTypeface(
        assets: AssetManager,
        weight: Int = 400,
        hostResources: Resources? = null,
    ): Typeface? = getTypeface(assets, weight, TEXT_OPTICAL_SIZE, LETTER_WIDTH, hostResources)

    @Synchronized
    private fun getTypeface(
        assets: AssetManager,
        weight: Int,
        opticalSize: Int,
        width: Int,
        hostResources: Resources?,
    ): Typeface? {
        val resolvedWeight = weight.coerceIn(1, 1000)
        val variant = opticalSize * 1_000_000 + width * 1000 + resolvedWeight
        val cache = fontCaches.getOrPut(assets) { FontCache() }
        val typefaces = cache.typefaces.getOrPut(hostResources) { mutableMapOf() }
        typefaces[variant]?.let { return it }
        val primary = if (cache.families.containsKey(variant)) {
            cache.families[variant]
        } else {
            runCatching {
                val font = Font.Builder(assets, FONT_ASSET)
                    .setFontVariationSettings("'wght' $resolvedWeight, 'opsz' $opticalSize, 'wdth' $width")
                    .setWeight(resolvedWeight)
                    .setSlant(FontStyle.FONT_SLANT_UPRIGHT)
                    .build()
                FontFamily.Builder(font).build()
            }.getOrNull().also { cache.families[variant] = it }
        } ?: return null
        return runCatching {
            val builder = Typeface.CustomFallbackBuilder(primary)
                .setStyle(FontStyle(resolvedWeight, FontStyle.FONT_SLANT_UPRIGHT))
                .setSystemFallback("sans-serif")
            hostResources?.let(::getHostQiheiFamily)?.let(builder::addCustomFallback)
            builder.build()
        }.getOrNull()?.also { typefaces[variant] = it }
    }

    private fun getHostQiheiFamily(resources: Resources): FontFamily? {
        if (hostQiheiFamilies.containsKey(resources)) return hostQiheiFamilies[resources]
        return runCatching {
            val qiheiId = resources.getIdentifier("qihei", "font", "com.bytedance.android.doubaoime")
            if (qiheiId == 0) return@runCatching null
            FontFamily.Builder(Font.Builder(resources, qiheiId).build()).build()
        }.getOrNull().also { hostQiheiFamilies[resources] = it }
    }

    fun drawSymbol(
        canvas: Canvas,
        assets: AssetManager,
        systemName: String,
        bounds: RectF,
        sizePx: Float,
        color: Int,
        weight: Int = 400,
        fitFraction: Float = SYMBOL_FIT,
        hostResources: Resources? = null,
    ): Boolean {
        if (bounds.isEmpty || !fitFraction.isFinite() || fitFraction <= 0f) return false
        return draw(
            canvas, assets, SfSymbolCatalog.glyph(systemName) ?: return false,
            bounds.centerX(), bounds.centerY(), sizePx, color, weight, symbol = true,
            maxWidth = bounds.width() * fitFraction, maxHeight = bounds.height() * fitFraction,
            hostResources = hostResources,
        )
    }

    fun drawSymbol(
        canvas: Canvas,
        assets: AssetManager,
        systemName: String,
        centerX: Float,
        centerY: Float,
        sizePx: Float,
        color: Int,
        weight: Int = 400,
        hostResources: Resources? = null,
    ): Boolean {
        return draw(
            canvas, assets, SfSymbolCatalog.glyph(systemName) ?: return false,
            centerX, centerY, sizePx, color, weight, symbol = true, hostResources = hostResources,
        )
    }

    fun drawText(
        canvas: Canvas,
        assets: AssetManager,
        text: String,
        bounds: RectF,
        sizePx: Float,
        color: Int,
        weight: Int = 400,
        hostResources: Resources? = null,
    ): Boolean {
        if (bounds.isEmpty) return false
        return draw(
            canvas, assets, text, bounds.centerX(), bounds.centerY(), sizePx, color, weight,
            symbol = false, maxWidth = bounds.width(), maxHeight = bounds.height(),
            hostResources = hostResources,
        )
    }

    @Synchronized
    private fun draw(
        canvas: Canvas,
        assets: AssetManager,
        text: String,
        centerX: Float,
        centerY: Float,
        sizePx: Float,
        color: Int,
        weight: Int,
        symbol: Boolean,
        maxWidth: Float = Float.POSITIVE_INFINITY,
        maxHeight: Float = Float.POSITIVE_INFINITY,
        hostResources: Resources? = null,
    ): Boolean {
        if (text.isEmpty() || sizePx <= 0f || !sizePx.isFinite() ||
            !centerX.isFinite() || !centerY.isFinite() || maxWidth <= 0f || maxHeight <= 0f
        ) return false
        val opticalSize = if (symbol) SYMBOL_OPTICAL_SIZE else TEXT_OPTICAL_SIZE
        val typeface = getTypeface(assets, weight, opticalSize, STANDARD_WIDTH, hostResources) ?: return false
        val cache = glyphCaches.getOrPut(typeface) { GlyphCache() }
        val runs = (if (symbol) cache.symbols else cache.text).let { entries ->
            entries.get(text) ?: mutableListOf<GlyphRun>().also { entries.put(text, it) }
        }
        var run: GlyphRun? = null
        for (index in runs.indices) {
            if (runs[index].sizePx == sizePx) {
                run = runs[index]
                break
            }
        }
        val glyph = run ?: createGlyph(typeface, text, sizePx).also {
            if (runs.size == MAX_CACHED_SIZES) runs.removeAt(0)
            runs.add(it)
        }
        val paint = glyph.paint ?: return false
        val scale = minOf(1f, maxWidth / (glyph.right - glyph.left), maxHeight / (glyph.bottom - glyph.top))
        if (!scale.isFinite() || scale <= 0f) return false
        paint.color = color
        val saveCount = canvas.save()
        try {
            canvas.translate(
                centerX - (glyph.left + glyph.right) * scale / 2f,
                centerY - (glyph.top + glyph.bottom) * scale / 2f,
            )
            if (scale != 1f) canvas.scale(scale, scale)
            canvas.drawText(text, 0f, 0f, paint)
        } finally {
            canvas.restoreToCount(saveCount)
        }
        return true
    }

    private fun createGlyph(typeface: Typeface, text: String, sizePx: Float): GlyphRun {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            textSize = sizePx
            textAlign = Paint.Align.LEFT
        }
        var offset = 0
        while (offset < text.length) {
            val end = offset + Character.charCount(text.codePointAt(offset))
            if (!paint.hasGlyph(text.substring(offset, end))) return GlyphRun(sizePx, null)
            offset = end
        }
        val ink = Rect()
        paint.getTextBounds(text, 0, text.length, ink)
        if (ink.isEmpty) return GlyphRun(sizePx, null)
        return GlyphRun(sizePx, paint, ink.left.toFloat(), ink.top.toFloat(), ink.right.toFloat(), ink.bottom.toFloat())
    }
}
