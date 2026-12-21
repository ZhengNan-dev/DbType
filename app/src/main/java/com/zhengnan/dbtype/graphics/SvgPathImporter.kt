package com.zhengnan.dbtype.graphics

import android.graphics.Color
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

object SvgPathImporter {
    private val identity = listOf(1f, 0f, 0f, 1f, 0f, 0f)
    private val transformPattern = Regex("([a-zA-Z]+)\\s*\\(([^)]*)\\)")
    private val numberPattern = Regex("[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
    private val definitionElements = setOf(
        "defs", "mask", "clipPath", "symbol", "pattern", "marker",
        "linearGradient", "radialGradient", "filter"
    )

    data class PathEntry(
        val pathData: String,
        val transform: List<Float> = identity,
        val evenOdd: Boolean = false,
        val fillOpacity: Float = 1f,
        val fillColor: Int? = null
    )

    private data class ElementState(
        val transform: List<Float> = identity,
        val evenOdd: Boolean = false,
        val fillOpacity: Float = 1f,
        val fillEnabled: Boolean = true,
        val rendered: Boolean = true,
        val fillColor: Int? = null
    )

    fun extractPaths(svgText: String): List<PathEntry> = runCatching {
        val parser = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }.newPullParser()
        parser.setInput(StringReader(svgText))
        val results = mutableListOf<PathEntry>()
        val stack = ArrayDeque<ElementState>()
        stack.addLast(ElementState())
        var vbWidth = 0f
        var vbHeight = 0f
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val parent = stack.last()
                    if (parser.name == "svg" && vbWidth == 0f) {
                        val vb = parser.getAttributeValue(null, "viewBox")?.trim()?.split(Regex("[\\s,]+"))
                        if (vb != null && vb.size == 4) {
                            vbWidth = vb[2].toFloatOrNull() ?: 0f
                            vbHeight = vb[3].toFloatOrNull() ?: 0f
                        }
                    }
                    val style = parser.getAttributeValue(null, "style")
                        ?.split(';')
                        ?.map { it.split(':', limit = 2) }
                        ?.filter { it.size == 2 }
                        ?.associate { it[0].trim() to it[1].trim() }.orEmpty()
                    fun property(name: String) = style[name]
                        ?: parser.getAttributeValue(null, name)?.trim()
                    val transform = multiply(
                        parent.transform,
                        parseTransform(parser.getAttributeValue(null, "transform").orEmpty())
                    )
                    val evenOdd = when (property("fill-rule")) {
                        "evenodd" -> true
                        "nonzero" -> false
                        else -> parent.evenOdd
                    }
                    val fillOpacity = (property("fill-opacity") ?: property("opacity"))
                        ?.takeUnless { it == "inherit" }
                        ?.let(::parseOpacity) ?: parent.fillOpacity
                    val rawFill = property("fill")
                    val fillEnabled = when (rawFill?.lowercase(Locale.ROOT)) {
                        null, "inherit" -> parent.fillEnabled
                        "none", "transparent" -> false
                        else -> true
                    }
                    val parsedColor = when (rawFill?.lowercase(Locale.ROOT)) {
                        null, "inherit", "none", "transparent", "currentcolor" -> parent.fillColor
                        else -> parseSvgColor(rawFill) ?: parent.fillColor
                    }
                    val rendered = parent.rendered && parser.name !in definitionElements &&
                        property("display") != "none" && property("visibility") != "hidden"
                    stack.addLast(ElementState(transform, evenOdd, fillOpacity, fillEnabled, rendered, parsedColor))
                    if (rendered && fillEnabled && fillOpacity > 0.01f) {
                        val d = when (parser.name) {
                            "path" -> parser.getAttributeValue(null, "d")?.takeIf { it.isNotBlank() }
                            "rect" -> rectToPath(parser, vbWidth, vbHeight, parsedColor)
                            "circle" -> circleToPath(parser)
                            "ellipse" -> ellipseToPath(parser)
                            "polygon" -> pointsToPath(parser, close = true)
                            "polyline" -> pointsToPath(parser, close = false)
                            else -> null
                        }
                        if (d != null) {
                            results.add(PathEntry(d, transform, evenOdd, fillOpacity, parsedColor))
                        }
                    }
                }
                XmlPullParser.END_TAG -> stack.removeLast()
            }
            event = parser.next()
        }
        require(stack.size == 1) { "Incomplete SVG document" }
        results
    }.getOrElse { emptyList() }

    private fun rectToPath(parser: XmlPullParser, vbW: Float, vbH: Float, fillColor: Int?): String? {
        val w = parser.getAttributeValue(null, "width")?.toFloatOrNull() ?: return null
        val h = parser.getAttributeValue(null, "height")?.toFloatOrNull() ?: return null
        if (w <= 0f || h <= 0f) return null
        val x = parser.getAttributeValue(null, "x")?.toFloatOrNull() ?: 0f
        val y = parser.getAttributeValue(null, "y")?.toFloatOrNull() ?: 0f
        // 自动跳过铺满整张画布的纯白/透明背景方块，避免在键盘左上角盖出正方形框
        if (vbW > 0f && vbH > 0f && w >= vbW * 0.88f && h >= vbH * 0.88f &&
            (fillColor == null || isNearWhite(fillColor))
        ) {
            return null
        }
        return "M${x} ${y}h${w}v${h}h${-w}Z"
    }

    private fun circleToPath(parser: XmlPullParser): String? {
        val r = parser.getAttributeValue(null, "r")?.toFloatOrNull() ?: return null
        if (r <= 0f) return null
        val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull() ?: 0f
        val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull() ?: 0f
        return "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"
    }

    private fun ellipseToPath(parser: XmlPullParser): String? {
        val rx = parser.getAttributeValue(null, "rx")?.toFloatOrNull() ?: return null
        val ry = parser.getAttributeValue(null, "ry")?.toFloatOrNull() ?: return null
        if (rx <= 0f || ry <= 0f) return null
        val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull() ?: 0f
        val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull() ?: 0f
        return "M${cx - rx} ${cy}a$rx $ry 0 1 0 ${2 * rx} 0a$rx $ry 0 1 0 ${-2 * rx} 0Z"
    }

    private fun pointsToPath(parser: XmlPullParser, close: Boolean): String? {
        val pts = parser.getAttributeValue(null, "points")?.trim() ?: return null
        val nums = numberPattern.findAll(pts).mapNotNull { it.value.toFloatOrNull() }.toList()
        if (nums.size < 4) return null
        val sb = StringBuilder("M${nums[0]} ${nums[1]}")
        var i = 2
        while (i + 1 < nums.size) {
            sb.append("L${nums[i]} ${nums[i + 1]}")
            i += 2
        }
        if (close) sb.append('Z')
        return sb.toString()
    }

    private fun isNearWhite(color: Int): Boolean {
        val a = (color ushr 24) and 0xFF
        val r = (color ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        val b = color and 0xFF
        return a == 0 || (r >= 242 && g >= 242 && b >= 242)
    }

    private fun parseSvgColor(raw: String): Int? = runCatching {
        val s = raw.trim().lowercase(Locale.ROOT)
        when {
            s.startsWith("#") -> when (s.length) {
                4 -> {
                    val r = s[1].digitToInt(16) * 17
                    val g = s[2].digitToInt(16) * 17
                    val b = s[3].digitToInt(16) * 17
                    Color.rgb(r, g, b)
                }
                7, 9 -> Color.parseColor(s)
                else -> null
            }
            s.startsWith("rgb(") && s.endsWith(")") -> {
                val parts = s.removePrefix("rgb(").removeSuffix(")").split(',').mapNotNull { it.trim().toIntOrNull() }
                if (parts.size == 3) Color.rgb(parts[0].coerceIn(0, 255), parts[1].coerceIn(0, 255), parts[2].coerceIn(0, 255)) else null
            }
            s == "white" -> Color.WHITE
            s == "black" -> Color.BLACK
            else -> null
        }
    }.getOrNull()

    private fun parseOpacity(source: String): Float {
        val value = source.removeSuffix("%").toFloat()
        require(value.isFinite())
        return (if (source.endsWith('%')) value / 100f else value).coerceIn(0f, 1f)
    }

    private fun parseTransform(source: String): List<Float> {
        var matrix = identity
        var end = 0
        transformPattern.findAll(source).forEach { match ->
            require(source.substring(end, match.range.first).all { it.isWhitespace() || it == ',' })
            val arguments = match.groupValues[2]
            var argumentEnd = 0
            val values = numberPattern.findAll(arguments).map { number ->
                require(arguments.substring(argumentEnd, number.range.first)
                    .all { it.isWhitespace() || it == ',' })
                argumentEnd = number.range.last + 1
                number.value.toFloat().also { require(it.isFinite()) }
            }.toList()
            require(arguments.substring(argumentEnd).all { it.isWhitespace() || it == ',' })
            val next = when (match.groupValues[1]) {
                "matrix" -> values.also { require(it.size == 6) }
                "translate" -> {
                    require(values.size in 1..2)
                    translation(values[0], values.getOrElse(1) { 0f })
                }
                "scale" -> {
                    require(values.size in 1..2)
                    listOf(values[0], 0f, 0f, values.getOrElse(1) { values[0] }, 0f, 0f)
                }
                "rotate" -> {
                    require(values.size == 1 || values.size == 3)
                    val radians = Math.toRadians(values[0].toDouble())
                    val c = cos(radians).toFloat()
                    val s = sin(radians).toFloat()
                    val rotation = listOf(c, s, -s, c, 0f, 0f)
                    if (values.size == 1) rotation else multiply(
                        multiply(translation(values[1], values[2]), rotation),
                        translation(-values[1], -values[2])
                    )
                }
                "skewX", "skewY" -> {
                    require(values.size == 1)
                    val skew = tan(Math.toRadians(values[0].toDouble())).toFloat()
                    if (match.groupValues[1] == "skewX") {
                        listOf(1f, 0f, skew, 1f, 0f, 0f)
                    } else {
                        listOf(1f, skew, 0f, 1f, 0f, 0f)
                    }
                }
                else -> error("Unsupported SVG transform")
            }
            matrix = multiply(matrix, next)
            end = match.range.last + 1
        }
        require(source.substring(end).all { it.isWhitespace() || it == ',' })
        return matrix
    }

    private fun translation(x: Float, y: Float) = listOf(1f, 0f, 0f, 1f, x, y)

    private fun multiply(left: List<Float>, right: List<Float>): List<Float> = listOf(
        left[0] * right[0] + left[2] * right[1],
        left[1] * right[0] + left[3] * right[1],
        left[0] * right[2] + left[2] * right[3],
        left[1] * right[2] + left[3] * right[3],
        left[0] * right[4] + left[2] * right[5] + left[4],
        left[1] * right[4] + left[3] * right[5] + left[5]
    ).also { require(it.all(Float::isFinite)) }
}
