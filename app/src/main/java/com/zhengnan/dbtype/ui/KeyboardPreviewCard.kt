package com.zhengnan.dbtype.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.zhengnan.dbtype.graphics.createDbContinuousRoundedShape
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.CANDIDATE_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.FUNC_KEY_COLOR_ID
import com.zhengnan.dbtype.settings.ICON_COLOR_ID
import com.zhengnan.dbtype.settings.KEY_COLOR_ID
import com.zhengnan.dbtype.ui.liquid.LocalReduceLiquidGlass

/** 实时拟真迷你豆包键盘预览，所见即所得反映当前正在编辑的浅/深方案。 */
@Composable
fun KeyboardPreviewCard(
    snapshot: DbTypeSettings.Snapshot,
    isDark: Boolean,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val outerShape = createDbContinuousRoundedShape(snapshot.cornerRadius.coerceIn(8, 32).dp)
    val keyCorner = (snapshot.keyCornerRadius * 0.65f).coerceIn(2f, 16f).dp
    val keyShape = createDbContinuousRoundedShape(keyCorner)
    val bgColor = Color(snapshot.backgroundColor)
    val normalKeyColor = Color(snapshot.appearanceColors.getValue(KEY_COLOR_ID))
    val funcKeyColor = Color(snapshot.appearanceColors.getValue(FUNC_KEY_COLOR_ID))
    val brandColor = Color(snapshot.appearanceColors.getValue(BRAND_COLOR_ID))
    val candColor = Color(snapshot.appearanceColors.getValue(CANDIDATE_COLOR_ID))
    val logoColor = Color(snapshot.appearanceColors.getValue(ICON_COLOR_ID))
    val textColor = if (isDark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)
    val subTextColor = textColor.copy(alpha = 0.62f)
    val blurPx = (snapshot.blurRadius / 100f * 22f).coerceAtLeast(0f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(createDbContinuousRoundedShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFF102542), Color(0xFF281B3E), Color(0xFF0E3A3D))
                    } else {
                        listOf(Color(0xFF9CD8FF), Color(0xFFF3C6FF), Color(0xFFFFD8B0))
                    },
                    start = Offset.Zero,
                    end = Offset(900f, 600f)
                )
            )
            .padding(10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        // 背景装饰气泡，增强玻璃折射对比感
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = (if (isDark) Color(0xFF38BDF8) else Color(0xFFFF6B9D)).copy(alpha = 0.42f),
                radius = size.minDimension * 0.28f,
                center = Offset(size.width * 0.22f, size.height * 0.35f)
            )
            drawCircle(
                color = (if (isDark) Color(0xFFA855F7) else Color(0xFF3B82F6)).copy(alpha = 0.38f),
                radius = size.minDimension * 0.32f,
                center = Offset(size.width * 0.78f, size.height * 0.42f)
            )
        }

        val reduceGlass = LocalReduceLiquidGlass.current
        Column(
            modifier = modifier
                .fillMaxWidth()
                .let { base ->
                    if (reduceGlass) {
                        base
                            .clip(outerShape)
                            .background(bgColor.copy(alpha = (bgColor.alpha + 0.15f).coerceAtMost(0.95f)))
                            .border(
                                0.8.dp,
                                if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.7f),
                                outerShape
                            )
                    } else {
                        base.drawBackdrop(
                            backdrop = backdrop,
                            shape = { outerShape },
                            effects = {
                                vibrancy()
                                if (blurPx > 0.5f) blur(blurPx.dp.toPx())
                                lens(10f.dp.toPx(), 20f.dp.toPx())
                            },
                            highlight = if (snapshot.edgeHighlightEnabled) {
                                { Highlight.Ambient.copy(alpha = (snapshot.edgeHighlightIntensity / 120f).coerceIn(0.15f, 1f)) }
                            } else null,
                            shadow = { Shadow(radius = 10.dp, color = Color.Black.copy(alpha = 0.18f)) },
                            onDrawSurface = { drawRect(bgColor) }
                        )
                    }
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // 候选栏预览
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(
                            (if (isDark) Color.White else Color.White)
                                .copy(alpha = (snapshot.toolbarIconBgOpacity / 255f * (if (isDark) 0.22f else 0.88f)).coerceIn(0f, 1f))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = if (snapshot.customLogoEnabled) "D" else "豆",
                        style = TextStyle(color = logoColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(createDbContinuousRoundedShape((snapshot.candidateBgCorner * 0.5f).dp))
                        .background(candColor.copy(alpha = (snapshot.candidateBgAlpha / 255f * 0.22f).coerceIn(0f, 0.45f)))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    BasicText(
                        text = "豆包",
                        style = TextStyle(color = candColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
                BasicText("输入法", style = TextStyle(color = textColor, fontSize = 12.sp))
                BasicText("质感", style = TextStyle(color = subTextColor, fontSize = 12.sp))
                Spacer(Modifier.weight(1f))
                BasicText("ni hao", style = TextStyle(color = candColor.copy(alpha = 0.85f), fontSize = 10.sp))
            }

            val borderless = snapshot.hideKeyBackground
            val keyShadow = !snapshot.removeKeyShadow && !borderless
            val keyBorder = !snapshot.removeKeyBorder && !borderless

            // 第一排字母键
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P").forEach { key ->
                    PreviewKey(
                        label = key,
                        color = if (borderless) Color.Transparent else normalKeyColor,
                        textColor = textColor,
                        shape = keyShape,
                        showShadow = keyShadow,
                        showBorder = keyBorder,
                        modifier = Modifier.weight(1f).height(28.dp)
                    )
                }
            }

            // 第二排字母键
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("A", "S", "D", "F", "G", "H", "J", "K", "L").forEach { key ->
                    PreviewKey(
                        label = key,
                        color = if (borderless) Color.Transparent else normalKeyColor,
                        textColor = textColor,
                        shape = keyShape,
                        showShadow = keyShadow,
                        showBorder = keyBorder,
                        modifier = Modifier.weight(1f).height(28.dp)
                    )
                }
            }

            // 第三排功能键 + 底部空格与回车（无框模式保留 123、空格与品牌动作键胶囊）
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PreviewKey(
                    label = if (snapshot.useSfSymbols) "⇧" else "Shift",
                    color = if (borderless) Color.Transparent else funcKeyColor,
                    textColor = textColor,
                    shape = keyShape,
                    showShadow = keyShadow,
                    showBorder = keyBorder,
                    modifier = Modifier.weight(1.4f).height(28.dp)
                )
                PreviewKey(
                    label = "123",
                    color = funcKeyColor,
                    textColor = textColor,
                    shape = keyShape,
                    showShadow = keyShadow,
                    showBorder = keyBorder,
                    modifier = Modifier.weight(1.2f).height(28.dp)
                )
                PreviewKey(
                    label = if (snapshot.blankSpaceKey) "" else "豆包语音",
                    color = normalKeyColor,
                    textColor = subTextColor,
                    shape = keyShape,
                    showShadow = keyShadow,
                    showBorder = keyBorder,
                    modifier = Modifier.weight(3.8f).height(28.dp)
                )
                PreviewKey(
                    label = if (snapshot.useSfSymbols) "⌫" else "Del",
                    color = if (borderless) Color.Transparent else funcKeyColor,
                    textColor = textColor,
                    shape = keyShape,
                    showShadow = keyShadow,
                    showBorder = keyBorder,
                    modifier = Modifier.weight(1.3f).height(28.dp)
                )
                PreviewKey(
                    label = if (snapshot.actionKeyIcon) "↵" else "发送",
                    color = brandColor,
                    textColor = Color.White,
                    shape = keyShape,
                    showShadow = keyShadow,
                    showBorder = false,
                    modifier = Modifier.weight(1.6f).height(28.dp)
                )
            }
        }
    }
}

@Composable
private fun PreviewKey(
    label: String,
    color: Color,
    textColor: Color,
    shape: androidx.compose.ui.graphics.Shape,
    showShadow: Boolean,
    showBorder: Boolean,
    modifier: Modifier = Modifier
) {
    val borderColor = if (showBorder) Color.Black.copy(alpha = 0.14f) else Color.Transparent
    val shadowOffset = if (showShadow) 1.dp else 0.dp
    Box(
        modifier = modifier
            .padding(bottom = shadowOffset)
            .clip(shape)
            .background(color)
            .then(if (showBorder) Modifier.border(0.75.dp, borderColor, shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (label.isNotEmpty()) {
            BasicText(
                text = label,
                style = TextStyle(
                    color = textColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            )
        }
    }
}
