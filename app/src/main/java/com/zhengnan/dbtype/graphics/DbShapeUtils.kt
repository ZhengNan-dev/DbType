package com.zhengnan.dbtype.graphics

import android.graphics.Path
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline as ComposeOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.capsule.continuities.G2Continuity
import com.kyant.capsule.continuities.G2ContinuityProfile

internal data class DbCornerRadii(
    val topLeft: Float,
    val topRight: Float,
    val bottomRight: Float,
    val bottomLeft: Float
) {
    fun maxRadius(): Float = maxOf(topLeft, topRight, bottomRight, bottomLeft)

    fun toArray(): FloatArray = floatArrayOf(
        topLeft, topLeft,
        topRight, topRight,
        bottomRight, bottomRight,
        bottomLeft, bottomLeft
    )

    companion object {
        fun uniform(radius: Float): DbCornerRadii = DbCornerRadii(
            topLeft = radius,
            topRight = radius,
            bottomRight = radius,
            bottomLeft = radius
        )
    }
}

private val dbSmoothContinuity = G2Continuity(
    profile = G2ContinuityProfile(
        extendedFraction = 0.66,
        arcFraction = 0.38,
        bezierCurvatureScale = 1.10,
        arcCurvatureScale = 1.10
    ),
    capsuleProfile = G2ContinuityProfile.Capsule
)

internal fun createDbContinuousRoundedShape(
    radius: Dp
): ContinuousRoundedRectangle = createDbContinuousRoundedShape(CornerSize(radius))

internal fun createDbContinuousRoundedShape(
    topStart: CornerSize,
    topEnd: CornerSize = topStart,
    bottomEnd: CornerSize = topStart,
    bottomStart: CornerSize = topStart
): ContinuousRoundedRectangle = ContinuousRoundedRectangle(
    topStart = topStart,
    topEnd = topEnd,
    bottomEnd = bottomEnd,
    bottomStart = bottomStart,
    continuity = dbSmoothContinuity
)

internal fun createDbContinuousRoundedPath(
    width: Float,
    height: Float,
    cornerRadii: DbCornerRadii
): Path {
    if (width <= 0f || height <= 0f) return Path()
    val outline = createDbContinuousRoundedShape(
        topStart = CornerSize(cornerRadii.topLeft),
        topEnd = CornerSize(cornerRadii.topRight),
        bottomEnd = CornerSize(cornerRadii.bottomRight),
        bottomStart = CornerSize(cornerRadii.bottomLeft)
    ).createOutline(
        size = Size(width, height),
        layoutDirection = LayoutDirection.Ltr,
        density = Density(1f)
    )
    return when (outline) {
        is ComposeOutline.Generic -> outline.path.asAndroidPath()
        is ComposeOutline.Rounded -> Path().apply {
            addRoundRect(
                0f,
                0f,
                width,
                height,
                cornerRadii.toArray(),
                Path.Direction.CW
            )
        }
        is ComposeOutline.Rectangle -> Path().apply {
            addRect(0f, 0f, width, height, Path.Direction.CW)
        }
    }
}

internal fun createDbContinuousRoundedPath(
    width: Float,
    height: Float,
    radius: Float
): Path = createDbContinuousRoundedPath(width, height, DbCornerRadii.uniform(radius))
