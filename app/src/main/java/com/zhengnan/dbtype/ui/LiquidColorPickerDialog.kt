package com.zhengnan.dbtype.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.zhengnan.dbtype.graphics.createDbContinuousRoundedShape
import com.zhengnan.dbtype.ui.liquid.LiquidButton
import com.zhengnan.dbtype.ui.liquid.LiquidGlassCard
import com.zhengnan.dbtype.ui.liquid.LiquidSlider
import com.zhengnan.dbtype.ui.liquid.LiquidToggle
import kotlin.math.roundToInt

private val PRESET_SWATCHES = listOf(
    0xFF4F84FF.toInt(),
    0xFF0088FF.toInt(),
    0xFF23C891.toInt(),
    0xFFFB7299.toInt(),
    0xFFFF9500.toInt(),
    0xFFAF52DE.toInt(),
    0xBDD4D4D4.toInt(),
    0x40000000,
    0xABFFFFFF.toInt(),
    0x2BEDEDED
)

@Composable
fun LiquidColorPickerDialog(
    title: String,
    initialColor: Int,
    isFollowingOpposite: Boolean,
    oppositeLabel: String,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (color: Int, followOpposite: Boolean) -> Unit
) {
    val initialHsv = remember(initialColor) {
        FloatArray(3).also { AndroidColor.colorToHSV(initialColor, it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0].coerceIn(0f, 360f)) }
    var sat by remember { mutableFloatStateOf(initialHsv[1].coerceIn(0f, 1f)) }
    var value by remember { mutableFloatStateOf(initialHsv[2].coerceIn(0f, 1f)) }
    var alpha by remember { mutableFloatStateOf(((initialColor ushr 24) / 255f).coerceIn(0f, 1f)) }
    var follow by remember { mutableStateOf(isFollowingOpposite) }

    val currentColor = remember(hue, sat, value, alpha) {
        AndroidColor.HSVToColor(
            (alpha * 255f).roundToInt().coerceIn(0, 255),
            floatArrayOf(hue.coerceIn(0f, 360f), sat.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
        )
    }
    var hexText by remember(currentColor) {
        mutableStateOf(String.format("#%08X", currentColor))
    }

    val textColor = if (isDark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)
    val subColor = textColor.copy(alpha = 0.65f)
    val accent = Color(
        AndroidColor.HSVToColor(
            255,
            floatArrayOf(hue.coerceIn(0f, 360f), sat.coerceIn(0.4f, 1f), value.coerceIn(0.6f, 1f))
        )
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogBackdrop = rememberLayerBackdrop()
        Box(modifier = Modifier.fillMaxSize()) {
            // 仅作背景遮罩与 Backdrop 采样源，绝不把使用同一 backdrop 的组件嵌套在它内部，避免自引用崩溃
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(dialogBackdrop)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(interactionSource = null, indication = null, onClick = onDismiss)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .verticalScroll(rememberScrollState())
                    .clickable(interactionSource = null, indication = null) {}
            ) {
                LiquidGlassCard(
                    backdrop = dialogBackdrop,
                    isDark = isDark,
                    cornerRadius = 28.dp,
                    tint = if (isDark) Color(0xFF181D2A).copy(alpha = 0.88f) else Color(0xFFF7F9FC).copy(alpha = 0.90f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            BasicText(
                                text = title,
                                style = TextStyle(color = textColor, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            )
                            BasicText(
                                text = "调整色彩、透明通道或输入 Hex",
                                style = TextStyle(color = subColor, fontSize = 12.sp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(currentColor))
                                .border(1.5.dp, textColor.copy(alpha = 0.25f), CircleShape)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    SliderRow("色相 Hue", "${hue.roundToInt()}°", hue, 0f..360f, textColor, subColor, accent, dialogBackdrop) { nextHue ->
                        hue = nextHue
                        // 当原色为纯白/纯灰/纯黑（Sat=0%）时拖动色相，自动激活可见色彩避免看起来像滑条无效
                        if (sat < 0.05f) sat = 0.65f
                        if (value < 0.15f) value = 0.85f
                    }
                    SliderRow("饱和度 Sat", "${(sat * 100).roundToInt()}%", sat, 0f..1f, textColor, subColor, accent, dialogBackdrop) {
                        sat = it
                    }
                    SliderRow("明度 Val", "${(value * 100).roundToInt()}%", value, 0f..1f, textColor, subColor, accent, dialogBackdrop) {
                        value = it
                    }
                    SliderRow("不透明度 Alpha", "${(alpha * 255).roundToInt()}", alpha, 0f..1f, textColor, subColor, accent, dialogBackdrop) {
                        alpha = it
                    }

                    Spacer(Modifier.height(10.dp))

                    // Hex 输入框
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(createDbContinuousRoundedShape(14.dp))
                            .background(textColor.copy(alpha = 0.06f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        BasicText("HEX", style = TextStyle(color = subColor, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                        BasicTextField(
                            value = hexText,
                            onValueChange = { input ->
                                hexText = input
                                val cleaned = input.trim()
                                if (cleaned.startsWith("#") && (cleaned.length == 7 || cleaned.length == 9)) {
                                    runCatching { AndroidColor.parseColor(cleaned) }.getOrNull()?.let { parsed ->
                                        val hsv = FloatArray(3)
                                        AndroidColor.colorToHSV(parsed, hsv)
                                        hue = hsv[0]
                                        sat = hsv[1]
                                        value = hsv[2]
                                        alpha = (parsed ushr 24) / 255f
                                    }
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = textColor,
                                fontSize = 14.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(accent),
                            modifier = Modifier.weight(1f).padding(start = 12.dp)
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    // 常用预设色板
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PRESET_SWATCHES.forEach { swatch ->
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(swatch))
                                    .border(1.dp, textColor.copy(alpha = 0.25f), CircleShape)
                                    .clickable {
                                        val hsv = FloatArray(3)
                                        AndroidColor.colorToHSV(swatch, hsv)
                                        hue = hsv[0]
                                        sat = hsv[1]
                                        value = hsv[2]
                                        alpha = (swatch ushr 24) / 255f
                                    }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText("跟随${oppositeLabel}颜色", style = TextStyle(color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                            BasicText("包含透明度实时同步", style = TextStyle(color = subColor, fontSize = 11.sp))
                        }
                        LiquidToggle(
                            selected = { follow },
                            onSelect = { follow = it },
                            backdrop = dialogBackdrop,
                            accentColor = accent
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidButton(
                            onClick = onDismiss,
                            backdrop = dialogBackdrop,
                            surfaceColor = textColor.copy(alpha = 0.08f),
                            modifier = Modifier.weight(1f)
                        ) {
                            BasicText("取消", style = TextStyle(color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                        }
                        LiquidButton(
                            onClick = { onConfirm(currentColor, follow) },
                            backdrop = dialogBackdrop,
                            tint = Color(0xFF0088FF),
                            modifier = Modifier.weight(1f)
                        ) {
                            BasicText("应用", style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    textColor: Color,
    subColor: Color,
    accent: Color,
    backdrop: Backdrop,
    onChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(label, style = TextStyle(color = subColor, fontSize = 12.sp))
            BasicText(valueText, style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium))
        }
        LiquidSlider(
            value = { current },
            onValueChange = onChange,
            valueRange = range,
            visibilityThreshold = (range.endInclusive - range.start) / 255f,
            backdrop = backdrop,
            accentColor = accent
        )
    }
}
