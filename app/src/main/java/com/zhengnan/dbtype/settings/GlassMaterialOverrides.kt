package com.zhengnan.dbtype.settings

data class GlassMaterialOverrides(
    val glass: List<Float>? = null,
    val blurRadii: List<Int>? = null,
    val bloom: List<Float>? = null,
    val materialType: Int? = null
) {
    init {
        require(glass == null || (glass.size == 42 && glass.all { it.isFinite() }))
        require(blurRadii == null || (blurRadii.size == 2 && blurRadii.all { it in 0..400 }))
        require(bloom == null || (bloom.size in 12..16 && bloom.all { it.isFinite() }))
        require(materialType == null || materialType in 0..1)
    }

    fun withGlassEnabled(enabled: Boolean): GlassMaterialOverrides = copy(
        glass = if (enabled) glass ?: GlassSliderParameter.startingGlass() else null,
        blurRadii = if (enabled) blurRadii ?: GlassSliderParameter.startingBlurRadii() else null,
        bloom = if (enabled) bloom ?: GlassSliderParameter.startingBloom() else null,
        materialType = if (enabled) 1 else null
    )

    fun forLiquidGlass(): GlassMaterialOverrides = withGlassEnabled(glass != null)

    fun glassWithTint(argb: Int?): List<Float>? = glass?.let { values ->
        if (argb == null) values else values.toMutableList().apply {
            this[11] = ((argb ushr 16) and 255) / 255f
            this[12] = ((argb ushr 8) and 255) / 255f
            this[13] = (argb and 255) / 255f
            this[14] = 0f
            this[36] = ((argb ushr 24) and 255) / 255f
        }
    }

    companion object {
        fun read(values: Map<String, Any?>): GlassMaterialOverrides = runCatching {
            fun floats(key: String, lengths: IntRange): List<Float>? {
                val count = values["${key}_count"] as? Int ?: return null
                require(count in lengths)
                return List(count) { requireNotNull(values["${key}_$it"] as? Float) }
            }
            val radii = if (values.containsKey("glass_blur_small")) {
                listOf(
                    requireNotNull(values["glass_blur_small"] as? Int),
                    requireNotNull(values["glass_blur_large"] as? Int)
                )
            } else null
            GlassMaterialOverrides(
                GlassSliderParameter.migrateStartingGlass(floats("glass_params", 42..42)),
                radii,
                floats("glass_bloom", 12..16),
                values["glass_material_type"] as? Int
            )
        }.getOrDefault(GlassMaterialOverrides())
    }
}

enum class GlassSliderParameter(
    val label: String,
    val range: ClosedFloatingPointRange<Float>,
    val step: Float,
    private val glassIndex: Int,
    val bloomIndex: Int? = null
) {
    LIGHT_ANGLE("光源角度", 0f..359f, 1f, 25, 2),
    LIGHT_INTENSITY("高光强度", 0f..100f, 1f, 28, 5),
    REFRACTION("折射率", 1f..2.5f, 0.01f, 32),
    DEPTH("边缘折射深度", 1f..100f, 1f, 19, 0),
    SPLAY("色散角度", 1f..180f, 1f, 30, 7),
    THICKNESS("玻璃厚度", 1f..200f, 1f, 21),
    EDGE_CURVE("边缘曲率", 0.1f..4f, 0.05f, 20, 1);

    fun read(glass: List<Float>): Float = readAt(glass, glassIndex)

    private fun readAt(values: List<Float>, index: Int): Float = when (this) {
        LIGHT_ANGLE -> ((Math.toDegrees(kotlin.math.atan2(values[index].toDouble(), values[index + 1].toDouble())) + 360.0) % 360.0).toFloat()
        LIGHT_INTENSITY -> values[index] * 100f
        SPLAY -> values[index] * 180f
        else -> values[index]
    }

    fun write(glass: List<Float>, value: Float): List<Float> {
        require(glass.size == 42)
        return writeAt(glass, glassIndex, value)
    }

    fun writeBloom(bloom: List<Float>, value: Float): List<Float> {
        require(bloom.size in 12..16)
        return writeAt(bloom, requireNotNull(bloomIndex), value)
    }

    private fun writeAt(values: List<Float>, index: Int, value: Float): List<Float> {
        require(values.all { it.isFinite() })
        require(value.isFinite() && value in range)
        return values.toMutableList().apply {
            when (this@GlassSliderParameter) {
                LIGHT_ANGLE -> {
                    val radians = Math.toRadians(value.toDouble())
                    val length = kotlin.math.hypot(this[index].toDouble(), this[index + 1].toDouble())
                        .takeIf { it > 0.0001 } ?: 1.0
                    this[index] = (kotlin.math.sin(radians) * length).toFloat()
                    this[index + 1] = (kotlin.math.cos(radians) * length).toFloat()
                }
                LIGHT_INTENSITY -> this[index] = value / 100f
                SPLAY -> this[index] = value / 180f
                else -> this[index] = value
            }
        }
    }

    companion object {
        fun migrateStartingGlass(values: List<Float>?): List<Float>? {
            if (values == null) return null
            val corrected = listOf(
                0f, 0.33333334f, 0.6666667f, 1f, 0f, 1f, 0f, 0f, 0f, 1f,
                0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 30f, 1f, 30f,
                0f, 0f, 0f, 0f, 1f, 1f, 0.25f, 0f, 0.5f, 1.1764705f,
                1.5f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f
            )
            val previous = corrected.toMutableList().apply { this[6] = 1f; this[34] = 1f }
            return if (values == previous) corrected else values
        }

        fun startingBlurRadii(): List<Int> = listOf(60, 16)

        fun startingBloom(): List<Float> = listOf(
            30f, 1f, 0f, 0.99999994f, 1f, 0.1f, 0f, 0.5f, 0f, 0f, 0f, 0f
        )

        fun startingGlass(): List<Float> = listOf(
            0f, 0.33333334f, 0.6666667f, 1f, 0f, 1f, 0f, 0f, 0f, 1f,
            0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 50f, 1f, 160f,
            0f, 0f, 0f, 0f, 1f, 1f, 0.5f, 0f, 0.5f, 1.1764705f,
            2f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f
        )
    }
}
