package com.zhengnan.dbtype.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RectF as AndroidRectF
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.EditText
import com.zhengnan.dbtype.hook.MiuiBottomBarHooks
import com.zhengnan.dbtype.settings.FONT_MODE_DOUBAO
import com.zhengnan.dbtype.settings.FONT_MODE_SF_PRO
import com.zhengnan.dbtype.settings.FONT_MODE_SYSTEM
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import android.os.Handler
import android.os.Looper
import com.zhengnan.dbtype.ai.AiPreset
import com.zhengnan.dbtype.ai.DbAiClient
import com.zhengnan.dbtype.ai.DbAiPresetStore
import com.zhengnan.dbtype.settings.DbKeySwipeConfig
import com.zhengnan.dbtype.settings.KeyCapSpec
import com.zhengnan.dbtype.settings.KeySwipeBinding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.core.graphics.PathParser
import com.zhengnan.dbtype.ModuleRuntime
import com.zhengnan.dbtype.dict.DbDictBridge
import com.zhengnan.dbtype.dict.DbDictParser
import com.zhengnan.dbtype.dict.DbDictStore
import com.zhengnan.dbtype.dict.DictPack
import com.zhengnan.dbtype.graphics.DbLogoDrawable
import com.zhengnan.dbtype.graphics.SvgPathImporter
import com.zhengnan.dbtype.graphics.SvgPathNormalizer
import com.zhengnan.dbtype.hook.DbDictHooks
import com.zhengnan.dbtype.hook.DbHapticHooks
import com.zhengnan.dbtype.hook.DbSoundHooks
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.zhengnan.dbtype.ModuleApplication
import com.zhengnan.dbtype.graphics.DbColorOsMaterial
import com.zhengnan.dbtype.graphics.DbHyperMaterial
import com.zhengnan.dbtype.graphics.createDbContinuousRoundedShape
import com.zhengnan.dbtype.settings.BACKGROUND_COLOR_ID
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.CANDIDATE_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.FUNC_KEY_COLOR_ID
import com.zhengnan.dbtype.settings.GlassSliderParameter
import com.zhengnan.dbtype.settings.ICON_COLOR_ID
import com.zhengnan.dbtype.settings.KEY_COLOR_ID
import com.zhengnan.dbtype.ui.liquid.LiquidBottomTab
import com.zhengnan.dbtype.ui.liquid.LiquidBottomTabs
import com.zhengnan.dbtype.ui.liquid.LiquidButton
import com.zhengnan.dbtype.ui.liquid.LiquidGlassCard
import com.zhengnan.dbtype.ui.liquid.LocalDbUiDark
import com.zhengnan.dbtype.ui.liquid.LocalReduceLiquidGlass
import com.zhengnan.dbtype.ui.liquid.LiquidSlider
import com.zhengnan.dbtype.ui.liquid.LiquidToggle
import kotlin.math.roundToInt

private data class ColorTarget(
    val id: String,
    val title: String
)

private val ICON_PRESETS: List<Pair<String, String>> = listOf(
    "豆包萌妹" to DbLogoDrawable.PRESET_MASCOT,
    "默认 D" to "",
    "星芒" to "M12 2L14.6 9.4L22 12L14.6 14.6L12 22L9.4 14.6L2 12L9.4 9.4Z",
    "猫爪" to "M7 8a2.2 2.6 0 1 0 4.4 0a2.2 2.6 0 1 0 -4.4 0ZM12.6 8a2.2 2.6 0 1 0 4.4 0a2.2 2.6 0 1 0 -4.4 0ZM3.2 12.2a1.8 2.2 0 1 0 3.6 0a1.8 2.2 0 1 0 -3.6 0ZM17.2 12.2a1.8 2.2 0 1 0 3.6 0a1.8 2.2 0 1 0 -3.6 0ZM12 12.5C9.2 12.5 6.8 14.8 6.8 17.8C6.8 19.6 8.2 20.8 9.8 20.8C10.8 20.8 11.4 20.4 12 20.4C12.6 20.4 13.2 20.8 14.2 20.8C15.8 20.8 17.2 19.6 17.2 17.8C17.2 14.8 14.8 12.5 12 12.5Z",
    "闪电" to "M13 2L4.5 13.5H11.5L10.5 22L19.5 10.5H12.5Z",
    "爱心" to "M12 21.35L10.55 20.03C5.4 15.36 2 12.27 2 8.5C2 5.41 4.42 3 7.5 3C9.24 3 10.91 3.81 12 5.08C13.09 3.81 14.76 3 16.5 3C19.58 3 22 5.41 22 8.5C22 12.27 18.6 15.36 13.45 20.03L12 21.35Z"
)

private val SOUND_PRESETS: List<Pair<String, String>> = listOf(
    "clicky" to "清脆青轴",
    "linear" to "沉稳红轴",
    "droplet" to "轻盈水滴",
    "typewriter" to "机械打字机",
    "custom" to "自定义音频"
)

private val REASONING_EFFORT_OPTIONS: List<Pair<String, String>> = listOf(
    "" to "默认关闭",
    "none" to "none",
    "minimal" to "minimal",
    "low" to "low",
    "medium" to "medium",
    "high" to "high"
)

@Composable
fun DbTypeSettingsScreen(context: Context) {
    val systemDark = isSystemInDarkTheme()
    var profiles by remember { mutableStateOf(DbTypeSettings.readProfiles(context)) }
    var editingDark by remember { mutableStateOf(systemDark) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var hasPendingChanges by remember { mutableStateOf(false) }
    var activeColorTarget by remember { mutableStateOf<ColorTarget?>(null) }
    var fwStatus by remember { mutableStateOf(ModuleApplication.status) }

    // 参数变更后 350ms 自动保存并实时同步至豆包输入法，无需额外手工点保存
    LaunchedEffect(profiles, hasPendingChanges) {
        if (hasPendingChanges) {
            delay(350L)
            DbTypeSettings.save(
                context,
                profiles,
                ModuleApplication.xposedService?.getRemotePreferences(DbTypeSettings.PREF_GROUP)
            )
            hasPendingChanges = false
        }
    }

    DisposableEffect(Unit) {
        val listener: (ModuleApplication.FrameworkStatus) -> Unit = { fwStatus = it }
        ModuleApplication.addStatusListener(listener)
        onDispose { ModuleApplication.removeStatusListener(listener) }
    }

    val isColorOs = remember { DbColorOsMaterial.isSupported }
    val isHyperOsAvailable = remember(context) { DbHyperMaterial.isAvailable(context) }
    val isGlassOverridesAvailable = remember { DbHyperMaterial.areGlassOverridesAvailable() }

    val uiDark = editingDark
    val currentSnapshot = profiles.profile(editingDark)
    val rawSnapshot = if (editingDark) profiles.dark else profiles.light
    val accentColor = Color(currentSnapshot.appearanceColors.getValue(BRAND_COLOR_ID))
    val textColor = if (uiDark) Color(0xFFF5F5F7) else Color(0xFF1A1D24)
    val subTextColor = textColor.copy(alpha = 0.65f)
    val rootBackdrop = rememberLayerBackdrop()

    fun updateCurrentSnapshot(transform: DbTypeSettings.Snapshot.() -> DbTypeSettings.Snapshot) {
        val updated = if (editingDark) {
            profiles.copy(dark = profiles.dark.transform())
        } else {
            profiles.copy(light = profiles.light.transform())
        }
        profiles = updated.normalized()
        hasPendingChanges = true
    }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    CompositionLocalProvider(
        LocalReduceLiquidGlass provides profiles.powerSaveReduceUiGlass,
        LocalDbUiDark provides uiDark
    ) {
    Box(Modifier.fillMaxSize()) {
        // 动态网格流光背景层（供 Liquid Glass 采样与折射；精简模式时不采集离屏纹理）
        Box(
            Modifier
                .fillMaxSize()
                .let { if (profiles.powerSaveReduceUiGlass) it else it.layerBackdrop(rootBackdrop) }
                .background(
                    Brush.verticalGradient(
                        if (uiDark) {
                            listOf(Color(0xFF0A0F1D), Color(0xFF111827), Color(0xFF090D16))
                        } else {
                            listOf(Color(0xFFEAF2FF), Color(0xFFF6EEFF), Color(0xFFE7F6F5))
                        }
                    )
                )
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    color = accentColor.copy(alpha = if (uiDark) 0.28f else 0.25f),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.15f, size.height * 0.14f)
                )
                drawCircle(
                    color = Color(0xFFA855F7).copy(alpha = if (uiDark) 0.22f else 0.18f),
                    radius = size.width * 0.58f,
                    center = Offset(size.width * 0.88f, size.height * 0.45f)
                )
                drawCircle(
                    color = Color(0xFF06B6D4).copy(alpha = if (uiDark) 0.20f else 0.20f),
                    radius = size.width * 0.52f,
                    center = Offset(size.width * 0.25f, size.height * 0.82f)
                )
            }
        }

        Column(Modifier.fillMaxSize()) {
            // 顶部悬浮液态玻璃控制栏（固定在状态栏下方，避免列表滚进状态栏文字）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = statusBarTop + 10.dp, bottom = 8.dp, start = 14.dp, end = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LiquidButton(
                        onClick = { ModuleApplication().run {} },
                        backdrop = rootBackdrop,
                        surfaceColor = if (uiDark) Color(0xFF1A2234).copy(0.65f) else Color.White.copy(0.68f),
                        isInteractive = false,
                        height = 46.dp,
                        horizontalPadding = 14.dp
                    ) {
                        Box(
                            Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        ModuleRuntime.isEmbeddedMode || fwStatus.hostActive -> Color(0xFF34C759)
                                        fwStatus.connected -> Color(0xFFFF9F0A)
                                        else -> Color(0xFFFF453A)
                                    }
                                )
                        )
                        Column {
                            BasicText("DbType", style = TextStyle(color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Bold))
                            BasicText("by 征南", style = TextStyle(color = subTextColor, fontSize = 10.sp))
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiquidButton(
                            onClick = {
                                val nextDark = !editingDark
                                editingDark = nextDark
                                if (nextDark != systemDark) {
                                    val modeName = if (nextDark) "深色" else "浅色"
                                    val sysName = if (systemDark) "深色" else "浅色"
                                    Toast.makeText(
                                        context,
                                        "正在编辑${modeName}配置（当前手机为${sysName}模式，切换系统或豆包为${modeName}后键盘即生效）",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            backdrop = rootBackdrop,
                            surfaceColor = if (uiDark) Color(0xFF1A2234).copy(0.65f) else Color.White.copy(0.68f),
                            height = 46.dp,
                            horizontalPadding = 14.dp
                        ) {
                            BasicText(
                                text = if (editingDark) "编辑: 深色" else "编辑: 浅色",
                                style = TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            )
                        }

                        LiquidButton(
                            onClick = {
                                val ok = DbTypeSettings.save(context, profiles, ModuleApplication.xposedService?.getRemotePreferences(DbTypeSettings.PREF_GROUP))
                                hasPendingChanges = false
                                Toast.makeText(
                                    context,
                                    if (ok) "配置已保存并实时同步到豆包输入法" else "已保存到本地（等待 Xposed 服务连接）",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            backdrop = rootBackdrop,
                            tint = if (hasPendingChanges) accentColor else Color(0xFF34C759),
                            height = 46.dp,
                            horizontalPadding = 16.dp
                        ) {
                            BasicText(
                                text = if (hasPendingChanges) "保存*" else "已保存",
                                style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }

            // 中部独立裁剪内容区 + 底部悬浮液态导航栏
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = 6.dp,
                        bottom = navBarBottom + 92.dp,
                        start = 16.dp,
                        end = 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
            if (selectedTab <= 2) {
                item("preview") {
                    KeyboardPreviewCard(
                        snapshot = currentSnapshot,
                        isDark = editingDark,
                        backdrop = rootBackdrop
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    item("appearance_bg") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("窗口与背景材质", textColor)
                            ColorPickerRow(
                                title = "键盘背景颜色与透明度",
                                subtitle = if (rawSnapshot.followingColors.contains(BACKGROUND_COLOR_ID)) "已跟随${if (editingDark) "浅色" else "深色"}" else "点击调整 Hex 与透明度",
                                colorInt = currentSnapshot.backgroundColor,
                                textColor = textColor,
                                subTextColor = subTextColor
                            ) {
                                activeColorTarget = ColorTarget(BACKGROUND_COLOR_ID, "键盘背景颜色")
                            }
                            DividerLine(textColor)
                            SliderSettingRow(
                                title = "通用毛玻璃模糊强度",
                                valueText = "${rawSnapshot.blurRadius}",
                                value = rawSnapshot.blurRadius.toFloat(),
                                range = 0f..100f,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(blurRadius = v.roundToInt()) }
                            }
                            SliderSettingRow(
                                title = "键盘外圆角",
                                valueText = "${rawSnapshot.cornerRadius} dp",
                                value = rawSnapshot.cornerRadius.toFloat(),
                                range = 0f..DbTypeSettings.MAX_CORNER_RADIUS.toFloat(),
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(cornerRadius = v.roundToInt()) }
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "G2 曲率连续平滑圆角",
                                subtitle = "窗口与按键均使用 iOS 风格平滑圆角曲线",
                                checked = rawSnapshot.smoothCorners,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                updateCurrentSnapshot { copy(smoothCorners = enabled) }
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "玻璃边缘高光与投影",
                                subtitle = "顶部高光描边与微弱外投影",
                                checked = rawSnapshot.edgeHighlightEnabled,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                updateCurrentSnapshot { copy(edgeHighlightEnabled = enabled) }
                            }
                            if (rawSnapshot.edgeHighlightEnabled) {
                                SliderSettingRow(
                                    title = "高光强度",
                                    valueText = "${rawSnapshot.edgeHighlightIntensity}%",
                                    value = rawSnapshot.edgeHighlightIntensity.toFloat(),
                                    range = 0f..200f,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { v ->
                                    updateCurrentSnapshot { copy(edgeHighlightIntensity = v.roundToInt()) }
                                }
                            }
                        }
                    }

                    item("system_material") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("系统原生视效（ColorOS / HyperOS）", textColor)
                            val materialTitle = when {
                                isColorOs -> "ColorOS 键盘质感视效"
                                isHyperOsAvailable -> "HyperOS 高级磨砂材质"
                                else -> "系统原生高级材质（当前 ROM 暂不支持）"
                            }
                            val materialSubtitle = when {
                                isColorOs -> "已检测到 ColorOS 模糊与流光轮廓接口（可在 Android 17 ColorOS 开启）"
                                isHyperOsAvailable -> "采用超级小爱系统磨砂混合材质，保留平滑圆角"
                                else -> "当前设备将使用通用 Glasmio 染色玻璃；在 ColorOS 主力机安装时自动解锁"
                            }
                            ToggleSettingRow(
                                title = materialTitle,
                                subtitle = materialSubtitle,
                                checked = rawSnapshot.hyperMaterialEnabled,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                updateCurrentSnapshot { copy(hyperMaterialEnabled = enabled) }
                            }

                            if (!isColorOs && isGlassOverridesAvailable && rawSnapshot.hyperMaterialEnabled) {
                                DividerLine(textColor)
                                val glassEnabled = rawSnapshot.glassOverrides.glass != null
                                ToggleSettingRow(
                                    title = "HyperOS 原生液态玻璃",
                                    subtitle = "启用折射、色散、厚度与边缘高光物理参数",
                                    checked = glassEnabled,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { enabled ->
                                    updateCurrentSnapshot {
                                        copy(glassOverrides = glassOverrides.withGlassEnabled(enabled))
                                    }
                                }
                                val glassList = rawSnapshot.glassOverrides.glass
                                if (glassEnabled && glassList != null) {
                                    GlassSliderParameter.entries.forEach { param ->
                                        val currentVal = param.read(glassList)
                                        SliderSettingRow(
                                            title = param.label,
                                            valueText = if (param.step < 1f) String.format("%.2f", currentVal) else "${currentVal.roundToInt()}",
                                            value = currentVal,
                                            range = param.range,
                                            accent = accentColor,
                                            textColor = textColor,
                                            subTextColor = subTextColor,
                                            backdrop = rootBackdrop
                                        ) { newVal ->
                                            updateCurrentSnapshot {
                                                val nextGlass = param.write(glassList, newVal)
                                                val nextBloom = if (param.bloomIndex != null && glassOverrides.bloom != null) {
                                                    param.writeBloom(glassOverrides.bloom, newVal)
                                                } else glassOverrides.bloom
                                                copy(glassOverrides = glassOverrides.copy(glass = nextGlass, bloom = nextBloom))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item("keys_color") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("按键配色与强调色", textColor)
                            ColorPickerRow(
                                title = "普通按键底色",
                                subtitle = "字母键、数字键、空格键底色",
                                colorInt = currentSnapshot.appearanceColors.getValue(KEY_COLOR_ID),
                                textColor = textColor,
                                subTextColor = subTextColor
                            ) { activeColorTarget = ColorTarget(KEY_COLOR_ID, "普通按键底色") }
                            DividerLine(textColor)
                            ColorPickerRow(
                                title = "功能按键底色",
                                subtitle = "Shift、退格、123、符号键底色",
                                colorInt = currentSnapshot.appearanceColors.getValue(FUNC_KEY_COLOR_ID),
                                textColor = textColor,
                                subTextColor = subTextColor
                            ) { activeColorTarget = ColorTarget(FUNC_KEY_COLOR_ID, "功能按键底色") }
                            DividerLine(textColor)
                            ColorPickerRow(
                                title = "全局品牌强调色",
                                subtitle = "影响回车动作键、发送按钮及选定状态",
                                colorInt = currentSnapshot.appearanceColors.getValue(BRAND_COLOR_ID),
                                textColor = textColor,
                                subTextColor = subTextColor
                            ) { activeColorTarget = ColorTarget(BRAND_COLOR_ID, "全局品牌强调色") }
                            Spacer(Modifier.height(6.dp))
                            LiquidButton(
                                onClick = {
                                    val brand = currentSnapshot.appearanceColors.getValue(BRAND_COLOR_ID)
                                    updateCurrentSnapshot {
                                        copy(
                                            appearanceColors = appearanceColors +
                                                (CANDIDATE_COLOR_ID to brand) +
                                                (ICON_COLOR_ID to brand)
                                        )
                                    }
                                    Toast.makeText(context, "已同步品牌强调色到候选词与徽标", Toast.LENGTH_SHORT).show()
                                },
                                backdrop = rootBackdrop,
                                tint = accentColor,
                                height = 34.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BasicText(
                                    text = "一键同步强调色到候选词与徽标",
                                    style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    }

                    item("keys_geometry_font") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("按键形状、字体与符号", textColor)
                            ToggleSettingRow(
                                title = "无按键边界（极简无框面板）",
                                subtitle = "类似 Gboard 去除字母与常规键底色、阴影与边缘，仅保留空格、123 与品牌动作键胶囊",
                                checked = rawSnapshot.hideKeyBackground,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { updateCurrentSnapshot { copy(hideKeyBackground = it) } }
                            DividerLine(textColor)
                            SliderSettingRow(
                                title = "按键圆角",
                                valueText = "${rawSnapshot.keyCornerRadius} dp",
                                value = rawSnapshot.keyCornerRadius.toFloat(),
                                range = 0f..DbTypeSettings.MAX_KEY_CORNER_RADIUS.toFloat(),
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(keyCornerRadius = v.roundToInt()) }
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "移除按键立体阴影",
                                subtitle = "消除按键底部 1px 硬边投影，视觉更通透",
                                checked = rawSnapshot.removeKeyShadow,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { updateCurrentSnapshot { copy(removeKeyShadow = it) } }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "移除按键外边框描边",
                                subtitle = "清理功能键默认边框线",
                                checked = rawSnapshot.removeKeyBorder,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { updateCurrentSnapshot { copy(removeKeyBorder = it) } }
                            DividerLine(textColor)
                            BasicText(
                                "键盘与候选词字体",
                                style = TextStyle(color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            )
                            BasicText(
                                "选择「跟随手机字体」可将 26/9 键与候选词同步为系统主题字体",
                                style = TextStyle(color = subTextColor, fontSize = 11.5.sp),
                                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    FONT_MODE_SF_PRO to "SF Pro",
                                    FONT_MODE_SYSTEM to "跟随手机字体",
                                    FONT_MODE_DOUBAO to "豆包默认"
                                ).forEach { (mode, label) ->
                                    val selected = rawSnapshot.fontMode == mode
                                    LiquidButton(
                                        onClick = {
                                            updateCurrentSnapshot {
                                                copy(fontMode = mode, useSfProFont = mode == FONT_MODE_SF_PRO)
                                            }
                                        },
                                        backdrop = rootBackdrop,
                                        tint = if (selected) accentColor else Color.Unspecified,
                                        surfaceColor = if (selected) Color.Unspecified else textColor.copy(alpha = 0.08f),
                                        height = 34.dp,
                                        horizontalPadding = 8.dp,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        BasicText(
                                            label,
                                            style = TextStyle(
                                                color = if (selected) Color.White else textColor,
                                                fontSize = 11.5.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                            )
                                        )
                                    }
                                }
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "功能键使用 SF Symbols 图标",
                                subtitle = "Shift（三态）/ 退格键替换为 SF Symbols 矢量符号",
                                checked = rawSnapshot.useSfSymbols,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { updateCurrentSnapshot { copy(useSfSymbols = it) } }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "空格键保持空白",
                                subtitle = "隐藏空格键上的图标文字",
                                checked = rawSnapshot.blankSpaceKey,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { updateCurrentSnapshot { copy(blankSpaceKey = it) } }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "动作键使用 SF Symbols 图标",
                                subtitle = "发送 / 搜索 / 完成 / 前往 / 换行自动映射图标",
                                checked = rawSnapshot.actionKeyIcon,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { updateCurrentSnapshot { copy(actionKeyIcon = it) } }
                        }
                    }
                }

                2 -> {
                    item("candidate_bar") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("候选栏与拼音条", textColor)
                            ColorPickerRow(
                                title = "首选候选词强调色",
                                subtitle = "独立于全局品牌强调色",
                                colorInt = currentSnapshot.appearanceColors.getValue(CANDIDATE_COLOR_ID),
                                textColor = textColor,
                                subTextColor = subTextColor
                            ) { activeColorTarget = ColorTarget(CANDIDATE_COLOR_ID, "候选词强调色") }
                            DividerLine(textColor)
                            SliderSettingRow(
                                title = "候选高亮背景不透明度",
                                valueText = "${rawSnapshot.candidateBgAlpha}",
                                value = rawSnapshot.candidateBgAlpha.toFloat(),
                                range = 0f..255f,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(candidateBgAlpha = v.roundToInt()) }
                            }
                            SliderSettingRow(
                                title = "候选高亮圆角",
                                valueText = "${rawSnapshot.candidateBgCorner.roundToInt()} dp",
                                value = rawSnapshot.candidateBgCorner,
                                range = 0f..DbTypeSettings.MAX_CANDIDATE_BG_CORNER.toFloat(),
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(candidateBgCorner = v) }
                            }
                            SliderSettingRow(
                                title = "首候选词左边距",
                                valueText = "${rawSnapshot.candidateLeftMarginDp} dp",
                                value = rawSnapshot.candidateLeftMarginDp.toFloat(),
                                range = 0f..48f,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(candidateLeftMarginDp = v.roundToInt()) }
                            }
                            SliderSettingRow(
                                title = "拼音栏左边距",
                                valueText = "${rawSnapshot.candidatePinyinMarginDp} dp",
                                value = rawSnapshot.candidatePinyinMarginDp.toFloat(),
                                range = 0f..48f,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(candidatePinyinMarginDp = v.roundToInt()) }
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "点击拼音条修改单字拼音",
                                subtitle = "26 键拼错一个字母时点对应位置即可原地修改并自动重算候选词",
                                checked = profiles.featurePinyinEdit,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featurePinyinEdit = enabled)
                                hasPendingChanges = true
                            }
                        }
                    }

                    item("toolbar_and_logo") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("工具栏与自定义徽标", textColor)
                            SliderSettingRow(
                                title = "工具栏图标背景透明度",
                                valueText = "${rawSnapshot.toolbarIconBgOpacity}",
                                value = rawSnapshot.toolbarIconBgOpacity.toFloat(),
                                range = 0f..255f,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { v ->
                                updateCurrentSnapshot { copy(toolbarIconBgOpacity = v.roundToInt()) }
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "替换左上角自定义矢量徽标",
                                subtitle = "默认绘制 DbType D 徽标，支持自定义 SVG Path",
                                checked = rawSnapshot.customLogoEnabled,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { updateCurrentSnapshot { copy(customLogoEnabled = it) } }

                            if (rawSnapshot.customLogoEnabled) {
                                DividerLine(textColor)
                                ColorPickerRow(
                                    title = "徽标前景颜色",
                                    subtitle = "独立配置徽标色值",
                                    colorInt = currentSnapshot.appearanceColors.getValue(ICON_COLOR_ID),
                                    textColor = textColor,
                                    subTextColor = subTextColor
                                ) { activeColorTarget = ColorTarget(ICON_COLOR_ID, "键盘徽标颜色") }

                                SliderSettingRow(
                                    title = "徽标缩放",
                                    valueText = String.format("%.2fx", rawSnapshot.iconScale),
                                    value = rawSnapshot.iconScale,
                                    range = DbTypeSettings.MIN_ICON_SCALE..DbTypeSettings.MAX_ICON_SCALE,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { v ->
                                    updateCurrentSnapshot { copy(iconScale = v) }
                                }

                                val iconFilePicker = rememberLauncherForActivityResult(
                                    contract = ActivityResultContracts.OpenDocument()
                                ) { uri: Uri? ->
                                    if (uri != null) {
                                        val imported = importIconFileFromUri(context, uri)
                                        if (imported.payload != null) {
                                            updateCurrentSnapshot { copy(customIconPath = imported.payload) }
                                        }
                                        Toast.makeText(context, imported.message, Toast.LENGTH_SHORT).show()
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    LogoLivePreviewBadge(
                                        context = context,
                                        customIconPath = rawSnapshot.customIconPath,
                                        iconColor = currentSnapshot.appearanceColors.getValue(ICON_COLOR_ID),
                                        iconScale = rawSnapshot.iconScale
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LiquidButton(
                                            onClick = {
                                                iconFilePicker.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/svg+xml", "*/*"))
                                            },
                                            backdrop = rootBackdrop,
                                            tint = accentColor,
                                            height = 36.dp,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            BasicText(
                                                text = "从文件选择图标 (PNG / SVG)",
                                                style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            )
                                        }
                                        BasicText(
                                            text = "支持透明 PNG、图片（自动去纯白底防方框）或 SVG 文件",
                                            style = TextStyle(color = subTextColor, fontSize = 11.sp)
                                        )
                                    }
                                }

                                BasicText(
                                    "内置快捷预设",
                                    style = TextStyle(color = subTextColor, fontSize = 12.sp),
                                    modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ICON_PRESETS.forEach { (label, presetValue) ->
                                        val selected = rawSnapshot.customIconPath.trim() == presetValue
                                        LiquidButton(
                                            onClick = { updateCurrentSnapshot { copy(customIconPath = presetValue) } },
                                            backdrop = rootBackdrop,
                                            tint = if (selected) accentColor else Color.Unspecified,
                                            surfaceColor = if (selected) Color.Unspecified else textColor.copy(alpha = 0.08f),
                                            height = 32.dp,
                                            horizontalPadding = 12.dp
                                        ) {
                                            BasicText(
                                                text = label,
                                                style = TextStyle(
                                                    color = if (selected) Color.White else textColor,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                )
                                            )
                                        }
                                    }
                                }
                                val pathValue = rawSnapshot.customIconPath
                                if (pathValue == DbLogoDrawable.PRESET_MASCOT || pathValue.startsWith(DbLogoDrawable.IMAGE_PREFIX)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 10.dp)
                                            .clip(createDbContinuousRoundedShape(12.dp))
                                            .background(textColor.copy(alpha = 0.06f))
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        BasicText(
                                            text = if (pathValue == DbLogoDrawable.PRESET_MASCOT) {
                                                "当前已选：内置原彩「豆包萌妹」（无方框）"
                                            } else {
                                                "当前已导入：本地图片（${(pathValue.length / 1024).coerceAtLeast(1)} KB）"
                                            },
                                            style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                            modifier = Modifier.weight(1f)
                                        )
                                        LiquidButton(
                                            onClick = { updateCurrentSnapshot { copy(customIconPath = "") } },
                                            backdrop = rootBackdrop,
                                            surfaceColor = textColor.copy(alpha = 0.10f),
                                            height = 28.dp,
                                            horizontalPadding = 10.dp
                                        ) {
                                            BasicText("清空", style = TextStyle(color = textColor, fontSize = 11.sp))
                                        }
                                    }
                                } else {
                                    BasicText(
                                        "自定义 SVG 源码 / Path（留空使用内置 DbType 徽标）",
                                        style = TextStyle(color = subTextColor, fontSize = 12.sp),
                                        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                                    )
                                    DbNativeTextField(
                                        value = pathValue,
                                        onValueChange = { path -> updateCurrentSnapshot { copy(customIconPath = path) } },
                                        textColor = textColor,
                                        hintColor = subTextColor,
                                        accentColor = accentColor,
                                        monospace = true,
                                        fontSizeSp = 12f,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(68.dp)
                                    )
                                }
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "屏蔽豆包输入法升级弹窗提示",
                                subtitle = "拦截键盘顶部的版本更新引导条",
                                checked = profiles.disableUpgradeTips,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) {
                                profiles = profiles.copy(disableUpgradeTips = it)
                                hasPendingChanges = true
                            }
                        }
                    }
                }

                3 -> {
                    item("feat_inline_autofill") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("内嵌自动填充与快捷编辑", textColor)
                            ToggleSettingRow(
                                title = "内嵌自动填充建议（Inline Autofill）",
                                subtitle = "接管系统密码本与短信验证码胶囊建议，显示于键盘顶部一键上屏",
                                checked = profiles.featureInlineAutofill,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featureInlineAutofill = enabled)
                                hasPendingChanges = true
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "快捷文字编辑面板",
                                subtitle = "已修复工具栏重叠：顶部独立一行提供全键盘「文字编辑」、✨AI 灵感、全选/复制/粘贴/撤销/重做及剪贴板常用语",
                                checked = profiles.featureQuickEditBar,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featureQuickEditBar = enabled)
                                hasPendingChanges = true
                            }
                        }
                    }

                    item("feat_haptic") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("触感反馈增强（自定义马达震动）", textColor)
                            ToggleSettingRow(
                                title = "启用自定义触感震动",
                                subtitle = "拦截豆包默认震动，独立调校清脆度、震动时长与振幅",
                                checked = profiles.featureCustomHaptic,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featureCustomHaptic = enabled)
                                hasPendingChanges = true
                            }
                            if (profiles.featureCustomHaptic) {
                                DividerLine(textColor)
                                ToggleSettingRow(
                                    title = "优先使用线性马达清脆波形",
                                    subtitle = "Android 11+ 调用 PRIMITIVE_CLICK/THUD 脉冲（关闭则使用精准毫秒数）",
                                    checked = profiles.hapticUsePrimitives,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { enabled ->
                                    profiles = profiles.copy(hapticUsePrimitives = enabled)
                                    hasPendingChanges = true
                                }
                                SliderSettingRow(
                                    title = "震动强度振幅",
                                    valueText = "${profiles.hapticAmplitude}",
                                    value = profiles.hapticAmplitude.toFloat(),
                                    range = 10f..255f,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { v ->
                                    profiles = profiles.copy(hapticAmplitude = v.roundToInt())
                                    hasPendingChanges = true
                                }
                                if (!profiles.hapticUsePrimitives) {
                                    SliderSettingRow(
                                        title = "震动脉冲时长",
                                        valueText = "${profiles.hapticDurationMs} ms",
                                        value = profiles.hapticDurationMs.toFloat(),
                                        range = 2f..45f,
                                        accent = accentColor,
                                        textColor = textColor,
                                        subTextColor = subTextColor,
                                        backdrop = rootBackdrop
                                    ) { v ->
                                        profiles = profiles.copy(hapticDurationMs = v.roundToInt())
                                        hasPendingChanges = true
                                    }
                                }
                                SliderSettingRow(
                                    title = "功能键增强倍率",
                                    valueText = String.format("%.2fx", profiles.hapticFuncMultiplier),
                                    value = profiles.hapticFuncMultiplier,
                                    range = 0.6f..1.8f,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { v ->
                                    profiles = profiles.copy(hapticFuncMultiplier = v)
                                    hasPendingChanges = true
                                }
                                Spacer(Modifier.height(6.dp))
                                LiquidButton(
                                    onClick = { DbHapticHooks.previewHaptic(context, profiles) },
                                    backdrop = rootBackdrop,
                                    tint = accentColor,
                                    height = 36.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    BasicText("试震一下当前手感", style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
                                }
                            }
                        }
                    }

                    item("feat_sound") {
                        val soundFilePicker = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.OpenDocument()
                        ) { uri: Uri? ->
                            if (uri != null) {
                                val res = runCatching {
                                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                        ?: return@runCatching "无法读取音频文件"
                                    if (bytes.size > 240 * 1024) return@runCatching "音频文件请小于 240KB"
                                    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                                    profiles = profiles.copy(
                                        featureCustomSound = true,
                                        soundPreset = "custom",
                                        soundCustomBase64 = b64
                                    )
                                    hasPendingChanges = true
                                    "已导入自定义音效（${bytes.size / 1024} KB）"
                                }.getOrElse { "音频导入失败" }
                                Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
                            }
                        }

                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("触感音效增强（自定义按键音）", textColor)
                            ToggleSettingRow(
                                title = "启用独立按键音效",
                                subtitle = "内置 4 套低延迟机械/气泡音效，亦支持导入本地 .wav/.ogg",
                                checked = profiles.featureCustomSound,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featureCustomSound = enabled)
                                hasPendingChanges = true
                            }
                            if (profiles.featureCustomSound) {
                                DividerLine(textColor)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SOUND_PRESETS.forEach { (key, label) ->
                                        val selected = profiles.soundPreset == key
                                        LiquidButton(
                                            onClick = {
                                                if (key == "custom" && profiles.soundCustomBase64.isBlank()) {
                                                    soundFilePicker.launch(arrayOf("audio/*"))
                                                } else {
                                                    profiles = profiles.copy(soundPreset = key)
                                                    hasPendingChanges = true
                                                }
                                            },
                                            backdrop = rootBackdrop,
                                            tint = if (selected) accentColor else Color.Unspecified,
                                            surfaceColor = if (selected) Color.Unspecified else textColor.copy(alpha = 0.08f),
                                            height = 32.dp,
                                            horizontalPadding = 12.dp
                                        ) {
                                            BasicText(
                                                text = label,
                                                style = TextStyle(
                                                    color = if (selected) Color.White else textColor,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                )
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                SliderSettingRow(
                                    title = "音效音量",
                                    valueText = "${profiles.soundVolume}%",
                                    value = profiles.soundVolume.toFloat(),
                                    range = 5f..100f,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { v ->
                                    profiles = profiles.copy(soundVolume = v.roundToInt())
                                    hasPendingChanges = true
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    LiquidButton(
                                        onClick = { DbSoundHooks.previewSound(context, profiles) },
                                        backdrop = rootBackdrop,
                                        tint = accentColor,
                                        height = 36.dp,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        BasicText("试听当前音效", style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
                                    }
                                    LiquidButton(
                                        onClick = { soundFilePicker.launch(arrayOf("audio/*")) },
                                        backdrop = rootBackdrop,
                                        surfaceColor = textColor.copy(alpha = 0.08f),
                                        height = 36.dp,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        BasicText("导入本地音频", style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                                    }
                                }
                            }
                        }
                    }

                    item("feat_german_umlaut") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("德语输入辅助（变音字母）", textColor)
                            ToggleSettingRow(
                                title = "启用德语变音快速输入（ä ö ü ß €）",
                                subtitle = "上滑或长按 A / O / U / S / E 快速输入变音字符，自动跟随 Shift 切换 Ä / Ö / Ü",
                                checked = profiles.featureGermanUmlaut,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featureGermanUmlaut = enabled)
                                hasPendingChanges = true
                            }
                            if (profiles.featureGermanUmlaut) {
                                DividerLine(textColor)
                                ToggleSettingRow(
                                    title = "仅在英文键盘生效",
                                    subtitle = "避免中文拼音输入时上滑/长按误触变音符",
                                    checked = profiles.germanUmlautEnglishOnly,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { enabled ->
                                    profiles = profiles.copy(germanUmlautEnglishOnly = enabled)
                                    hasPendingChanges = true
                                }
                                DividerLine(textColor)
                                ToggleSettingRow(
                                    title = "在键帽左上角显示变音丝印",
                                    subtitle = "未绑定自定义上滑动作时自动绘制 ä / ö / ü / ß / € 提示",
                                    checked = profiles.germanUmlautShowSilkscreen,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { enabled ->
                                    profiles = profiles.copy(germanUmlautShowSilkscreen = enabled)
                                    hasPendingChanges = true
                                }
                            }
                        }
                    }

                    if (MiuiBottomBarHooks.isMiuiImeSupported()) {
                        item("feat_miui_bottom") {
                            LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                                SectionTitle("小米 / 澎湃系统适配", textColor)
                                ToggleSettingRow(
                                    title = "解锁小米 / 澎湃全面屏底栏",
                                    subtitle = "开启后可调用小米原生底栏；免 Root 集成版或未勾选系统框架/常用语作用域时建议保持关闭，可避免底部过高与空白剪贴板（重启输入法生效）",
                                    checked = profiles.featureMiuiBottomBar,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { enabled ->
                                    profiles = profiles.copy(featureMiuiBottomBar = enabled)
                                    hasPendingChanges = true
                                }
                            }
                        }
                    }

                    item("feat_gestures") {
                        var show9KeyEditor by remember { mutableStateOf(false) }
                        var editingKeySpec by remember { mutableStateOf<KeyCapSpec?>(null) }
                        val bindings = remember(profiles.keySwipeBindingsJson) {
                            DbKeySwipeConfig.decode(profiles.keySwipeBindingsJson)
                        }

                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("单键上下滑自定义与丝印", textColor)
                            ToggleSettingRow(
                                title = "启用单键上下滑快捷操作",
                                subtitle = "仅按住已绑定的单个按键上下轻扫才触发，告别大区域误触",
                                checked = profiles.featureKeySwipe,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featureKeySwipe = enabled)
                                hasPendingChanges = true
                            }
                            if (profiles.featureKeySwipe) {
                                DividerLine(textColor)
                                ToggleSettingRow(
                                    title = "在键帽上显示自定义丝印标签",
                                    subtitle = "下滑标签印在键帽底部，上滑标签印在键帽左上角",
                                    checked = profiles.keySwipeShowSilkscreen,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { enabled ->
                                    profiles = profiles.copy(keySwipeShowSilkscreen = enabled)
                                    hasPendingChanges = true
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        "经典效率预设" to DbKeySwipeConfig.classicEfficiencyPreset(),
                                        "极简编辑预设" to DbKeySwipeConfig.cleanMinimalPreset(),
                                        "全部清空" to DbKeySwipeConfig.emptyPreset()
                                    ).forEach { (label, presetMap) ->
                                        LiquidButton(
                                            onClick = {
                                                profiles = profiles.copy(
                                                    keySwipeBindingsJson = DbKeySwipeConfig.encode(presetMap)
                                                )
                                                hasPendingChanges = true
                                                Toast.makeText(context, "已应用「$label」", Toast.LENGTH_SHORT).show()
                                            },
                                            backdrop = rootBackdrop,
                                            surfaceColor = textColor.copy(alpha = 0.08f),
                                            height = 30.dp,
                                            horizontalPadding = 12.dp
                                        ) {
                                            BasicText(label, style = TextStyle(color = textColor, fontSize = 11.5.sp, fontWeight = FontWeight.Medium))
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(false to "26 键布局", true to "9 键布局").forEach { (is9, label) ->
                                        val selected = show9KeyEditor == is9
                                        LiquidButton(
                                            onClick = { show9KeyEditor = is9 },
                                            backdrop = rootBackdrop,
                                            tint = if (selected) accentColor else Color.Unspecified,
                                            surfaceColor = if (selected) Color.Unspecified else textColor.copy(alpha = 0.08f),
                                            height = 30.dp,
                                            horizontalPadding = 12.dp
                                        ) {
                                            BasicText(
                                                label,
                                                style = TextStyle(
                                                    color = if (selected) Color.White else textColor,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                )
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                BasicText(
                                    "点击任意键帽编辑它的下滑 / 上滑动作或自定义文本：",
                                    style = TextStyle(color = subTextColor, fontSize = 11.sp),
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )

                                val rows = if (show9KeyEditor) DbKeySwipeConfig.KEY_9_ROWS else DbKeySwipeConfig.KEY_26_ROWS
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rows.forEachIndexed { rowIdx, rowKeys ->
                                        val sidePad = if (!show9KeyEditor && rowIdx == 1) 14.dp else if (!show9KeyEditor && rowIdx == 2) 32.dp else 0.dp
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = sidePad),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            rowKeys.forEach { spec ->
                                                val b = bindings[spec.keyId]
                                                val downText = b?.let { DbKeySwipeConfig.resolveSilkscreenLabel(it.downAction, it.downLabel) }.orEmpty()
                                                val upText = b?.let { DbKeySwipeConfig.resolveSilkscreenLabel(it.upAction, it.upLabel) }.orEmpty()
                                                val bound = b?.hasAnyBinding() == true
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(if (show9KeyEditor) 46.dp else 44.dp)
                                                        .clip(createDbContinuousRoundedShape(8.dp))
                                                        .background(
                                                            if (bound) accentColor.copy(alpha = 0.14f)
                                                            else textColor.copy(alpha = 0.06f)
                                                        )
                                                        .border(
                                                            0.7.dp,
                                                            if (bound) accentColor.copy(alpha = 0.45f) else textColor.copy(alpha = 0.10f),
                                                            createDbContinuousRoundedShape(8.dp)
                                                        )
                                                        .clickable { editingKeySpec = spec }
                                                        .padding(vertical = 3.dp, horizontal = 2.dp)
                                                ) {
                                                    if (upText.isNotEmpty()) {
                                                        BasicText(
                                                            text = upText,
                                                            maxLines = 1,
                                                            style = TextStyle(color = accentColor.copy(alpha = 0.85f), fontSize = 7.5.sp),
                                                            modifier = Modifier.align(Alignment.TopStart)
                                                        )
                                                    }
                                                    BasicText(
                                                        text = spec.label,
                                                        maxLines = 1,
                                                        style = TextStyle(
                                                            color = textColor,
                                                            fontSize = if (show9KeyEditor) 12.sp else 12.5.sp,
                                                            fontWeight = FontWeight.SemiBold
                                                        ),
                                                        modifier = Modifier.align(Alignment.Center)
                                                    )
                                                    if (downText.isNotEmpty()) {
                                                        BasicText(
                                                            text = downText,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Clip,
                                                            style = TextStyle(color = subTextColor, fontSize = 7.5.sp),
                                                            modifier = Modifier.align(Alignment.BottomCenter)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        editingKeySpec?.let { spec ->
                            KeySwipeEditDialog(
                                spec = spec,
                                initial = bindings[spec.keyId] ?: KeySwipeBinding(),
                                accent = accentColor,
                                isDark = uiDark,
                                onDismiss = { editingKeySpec = null },
                                onConfirm = { updated ->
                                    val nextMap = LinkedHashMap(bindings)
                                    if (updated.hasAnyBinding()) {
                                        nextMap[spec.keyId] = updated
                                    } else {
                                        nextMap.remove(spec.keyId)
                                    }
                                    profiles = profiles.copy(keySwipeBindingsJson = DbKeySwipeConfig.encode(nextMap))
                                    hasPendingChanges = true
                                    editingKeySpec = null
                                }
                            )
                        }
                    }

                    item("feat_ai") {
                        var testingApi by remember { mutableStateOf(false) }
                        var editingPresetIndex by remember { mutableStateOf<Int?>(null) }
                        var addingNewPreset by remember { mutableStateOf(false) }
                        val presets = remember(profiles.aiPresetsJson) {
                            DbAiPresetStore.decode(profiles.aiPresetsJson)
                        }

                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("AI 灵感与语音自动润色", textColor)
                            BasicText(
                                "兼容任意 OpenAI /v1/chat/completions 接口（默认 B 站免费兼容端，可自由替换为 DeepSeek / 硅基流动 / 自建模型）",
                                style = TextStyle(color = subTextColor, fontSize = 11.5.sp, lineHeight = 16.sp),
                                modifier = Modifier.padding(bottom = 8.dp)
                            )

                            BasicText("API 接口地址", style = TextStyle(color = subTextColor, fontSize = 11.5.sp))
                            DbNativeTextField(
                                value = profiles.aiApiUrl,
                                onValueChange = { profiles = profiles.copy(aiApiUrl = it); hasPendingChanges = true },
                                textColor = textColor,
                                hintColor = subTextColor,
                                accentColor = accentColor,
                                singleLine = true,
                                monospace = true,
                                fontSizeSp = 12f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 8.dp)
                                    .height(40.dp)
                            )

                            BasicText("API Key（免 Key 接口可留空）", style = TextStyle(color = subTextColor, fontSize = 11.5.sp))
                            DbNativeTextField(
                                value = profiles.aiApiKey,
                                onValueChange = { profiles = profiles.copy(aiApiKey = it); hasPendingChanges = true },
                                textColor = textColor,
                                hintColor = subTextColor,
                                accentColor = accentColor,
                                singleLine = true,
                                monospace = true,
                                fontSizeSp = 12f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 8.dp)
                                    .height(40.dp)
                            )

                            BasicText("模型名称（Model）", style = TextStyle(color = subTextColor, fontSize = 11.5.sp))
                            DbNativeTextField(
                                value = profiles.aiModel,
                                onValueChange = { profiles = profiles.copy(aiModel = it); hasPendingChanges = true },
                                textColor = textColor,
                                hintColor = subTextColor,
                                accentColor = accentColor,
                                singleLine = true,
                                monospace = true,
                                fontSizeSp = 12f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 8.dp)
                                    .height(40.dp)
                            )

                            BasicText("思考深度（reasoning_effort，可选）", style = TextStyle(color = subTextColor, fontSize = 11.5.sp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 8.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                REASONING_EFFORT_OPTIONS.forEach { (value, label) ->
                                    val selected = profiles.aiReasoningEffort == value
                                    LiquidButton(
                                        onClick = {
                                            profiles = profiles.copy(aiReasoningEffort = value)
                                            hasPendingChanges = true
                                        },
                                        backdrop = rootBackdrop,
                                        tint = if (selected) accentColor else Color.Unspecified,
                                        surfaceColor = if (selected) Color.Unspecified else textColor.copy(alpha = 0.08f),
                                        height = 28.dp,
                                        horizontalPadding = 10.dp
                                    ) {
                                        BasicText(
                                            label,
                                            style = TextStyle(
                                                color = if (selected) Color.White else textColor,
                                                fontSize = 11.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        )
                                    }
                                }
                            }

                            LiquidButton(
                                onClick = {
                                    if (testingApi) return@LiquidButton
                                    testingApi = true
                                    val snap = profiles
                                    Thread {
                                        val start = System.currentTimeMillis()
                                        val res = DbAiClient.chatCompletion(
                                            apiUrl = snap.aiApiUrl,
                                            apiKey = snap.aiApiKey,
                                            model = snap.aiModel,
                                            reasoningEffort = snap.aiReasoningEffort,
                                            systemPrompt = "只回复OK两个字母",
                                            userContent = "ping"
                                        )
                                        val cost = System.currentTimeMillis() - start
                                        Handler(Looper.getMainLooper()).post {
                                            testingApi = false
                                            val msg = res.fold(
                                                onSuccess = { "连接成功（${cost}ms）：${it.take(24)}" },
                                                onFailure = { "连接失败：${it.message?.take(60) ?: "未知异常"}" }
                                            )
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    }.start()
                                },
                                backdrop = rootBackdrop,
                                tint = accentColor,
                                height = 34.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BasicText(
                                    if (testingApi) "测试连接中..." else "测试 API 连接",
                                    style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }

                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "启用「✨ AI 灵感」面板",
                                subtitle = "可从快捷编辑栏或单键上下滑「灵感」呼出，支持选区/全文改写与微调提问",
                                checked = profiles.aiInspirationEnabled,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(aiInspirationEnabled = enabled)
                                hasPendingChanges = true
                            }

                            if (profiles.aiInspirationEnabled) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BasicText("风格预设（${presets.size}/${DbAiPresetStore.MAX_PRESETS}）", style = TextStyle(color = subTextColor, fontSize = 12.sp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LiquidButton(
                                            onClick = {
                                                profiles = profiles.copy(
                                                    aiPresetsJson = DbAiPresetStore.encode(DbAiPresetStore.defaultPresets())
                                                )
                                                hasPendingChanges = true
                                            },
                                            backdrop = rootBackdrop,
                                            surfaceColor = textColor.copy(alpha = 0.08f),
                                            height = 26.dp,
                                            horizontalPadding = 10.dp
                                        ) {
                                            BasicText("恢复默认", style = TextStyle(color = textColor, fontSize = 10.5.sp))
                                        }
                                        if (presets.size < DbAiPresetStore.MAX_PRESETS) {
                                            LiquidButton(
                                                onClick = { addingNewPreset = true },
                                                backdrop = rootBackdrop,
                                                surfaceColor = accentColor.copy(alpha = 0.16f),
                                                height = 26.dp,
                                                horizontalPadding = 10.dp
                                            ) {
                                                BasicText("+ 新增", style = TextStyle(color = accentColor, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold))
                                            }
                                        }
                                    }
                                }
                                presets.forEachIndexed { idx, preset ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp)
                                            .clip(createDbContinuousRoundedShape(10.dp))
                                            .background(textColor.copy(alpha = 0.05f))
                                            .clickable { editingPresetIndex = idx }
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                            BasicText(preset.name, style = TextStyle(color = textColor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold))
                                            BasicText(
                                                preset.prompt,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = TextStyle(color = subTextColor, fontSize = 10.5.sp)
                                            )
                                        }
                                        LiquidToggle(
                                            selected = { preset.enabled },
                                            onSelect = { on ->
                                                val next = presets.toMutableList()
                                                next[idx] = preset.copy(enabled = on)
                                                profiles = profiles.copy(aiPresetsJson = DbAiPresetStore.encode(next))
                                                hasPendingChanges = true
                                            },
                                            backdrop = rootBackdrop,
                                            accentColor = accentColor
                                        )
                                    }
                                }
                            }

                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "启用语音识别自动 AI 润色",
                                subtitle = "接管豆包语音整理结果并替换为 AI 润色文本（兼容 1.5.10 / 1.5.11 独立调用栈隔离）",
                                checked = profiles.aiVoicePolishEnabled,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(aiVoicePolishEnabled = enabled)
                                hasPendingChanges = true
                            }
                            if (profiles.aiVoicePolishEnabled) {
                                ToggleSettingRow(
                                    title = "润色前备份原文到剪贴板",
                                    subtitle = "防止网络异常或润色偏差丢失原语音内容",
                                    checked = profiles.aiClipBackup,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { enabled ->
                                    profiles = profiles.copy(aiClipBackup = enabled)
                                    hasPendingChanges = true
                                }
                                BasicText(
                                    "语音润色提示词（System Prompt）",
                                    style = TextStyle(color = subTextColor, fontSize = 11.5.sp),
                                    modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
                                )
                                DbNativeTextField(
                                    value = profiles.aiVoicePrompt,
                                    onValueChange = { profiles = profiles.copy(aiVoicePrompt = it); hasPendingChanges = true },
                                    textColor = textColor,
                                    hintColor = subTextColor,
                                    accentColor = accentColor,
                                    fontSizeSp = 12f,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(82.dp)
                                )
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "记录 AI 调试日志",
                                subtitle = "异常或生成结果中附带 API 地址、模型与请求摘要，便于一键复制排查",
                                checked = profiles.aiDebugLogEnabled,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(aiDebugLogEnabled = enabled)
                                hasPendingChanges = true
                            }
                        }

                        if (addingNewPreset) {
                            AiPresetEditDialog(
                                title = "新增 AI 风格预设",
                                initial = AiPreset("", "请将以下内容…只输出最终结果，不要任何解释说明：", true),
                                canDelete = false,
                                accent = accentColor,
                                isDark = uiDark,
                                onDismiss = { addingNewPreset = false },
                                onDelete = {},
                                onConfirm = { created ->
                                    val next = (presets + created).take(DbAiPresetStore.MAX_PRESETS)
                                    profiles = profiles.copy(aiPresetsJson = DbAiPresetStore.encode(next))
                                    hasPendingChanges = true
                                    addingNewPreset = false
                                }
                            )
                        }
                        editingPresetIndex?.let { idx ->
                            val current = presets.getOrNull(idx)
                            if (current != null) {
                                AiPresetEditDialog(
                                    title = "编辑预设「${current.name}」",
                                    initial = current,
                                    canDelete = presets.size > 1,
                                    accent = accentColor,
                                    isDark = uiDark,
                                    onDismiss = { editingPresetIndex = null },
                                    onDelete = {
                                        val next = presets.filterIndexed { i, _ -> i != idx }
                                        profiles = profiles.copy(aiPresetsJson = DbAiPresetStore.encode(next))
                                        hasPendingChanges = true
                                        editingPresetIndex = null
                                    },
                                    onConfirm = { updated ->
                                        val next = presets.toMutableList()
                                        next[idx] = updated
                                        profiles = profiles.copy(aiPresetsJson = DbAiPresetStore.encode(next))
                                        hasPendingChanges = true
                                        editingPresetIndex = null
                                    }
                                )
                            }
                        }
                    }

                    item("feat_clipboard_phrases_backup") {
                        val backupExporter = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.CreateDocument("application/json")
                        ) { uri: Uri? ->
                            if (uri != null) {
                                val msg = runCatching {
                                    context.contentResolver.openOutputStream(uri)?.use { out ->
                                        out.write(DbTypeSettings.exportJson(profiles).toByteArray(Charsets.UTF_8))
                                    }
                                    "已导出全量配置与常用语备份"
                                }.getOrElse { "导出失败：${it.message}" }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                        val backupImporter = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.OpenDocument()
                        ) { uri: Uri? ->
                            if (uri != null) {
                                val msg = runCatching {
                                    val json = context.contentResolver.openInputStream(uri)?.use {
                                        it.readBytes().toString(Charsets.UTF_8)
                                    } ?: return@runCatching "无法读取备份文件"
                                    val imported = DbTypeSettings.importJson(json)
                                        ?: return@runCatching "备份文件格式无效"
                                    profiles = imported
                                    hasPendingChanges = true
                                    "已恢复配置与常用语备份（即将自动生效）"
                                }.getOrElse { "恢复失败：${it.message}" }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }

                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("剪贴板增强、常用语与全量备份", textColor)
                            ToggleSettingRow(
                                title = "无限剪贴板本地历史增强",
                                subtitle = "绕过系统条数与时效限制，在快捷编辑面板长期保存与置顶历史记录",
                                checked = profiles.featureClipboardEnhancer,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(featureClipboardEnhancer = enabled)
                                hasPendingChanges = true
                            }
                            if (profiles.featureClipboardEnhancer) {
                                SliderSettingRow(
                                    title = "本地保留条数上限",
                                    valueText = "${profiles.clipboardMaxCount} 条",
                                    value = profiles.clipboardMaxCount.toFloat(),
                                    range = 20f..500f,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { v ->
                                    profiles = profiles.copy(clipboardMaxCount = v.roundToInt())
                                    hasPendingChanges = true
                                }
                            }
                            DividerLine(textColor)
                            BasicText(
                                text = "自定义常用语（每行一条，可在快捷编辑面板「常用语」一键上屏）",
                                style = TextStyle(color = subTextColor, fontSize = 12.sp),
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                            DbNativeTextField(
                                value = profiles.customPhrases,
                                onValueChange = { text ->
                                    profiles = profiles.copy(customPhrases = text)
                                    hasPendingChanges = true
                                },
                                textColor = textColor,
                                hintColor = subTextColor,
                                accentColor = accentColor,
                                fontSizeSp = 12f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(88.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiquidButton(
                                    onClick = { backupExporter.launch("DbType_backup.json") },
                                    backdrop = rootBackdrop,
                                    tint = accentColor,
                                    height = 36.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    BasicText("导出 JSON 备份", style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
                                }
                                LiquidButton(
                                    onClick = { backupImporter.launch(arrayOf("application/json", "text/*", "*/*")) },
                                    backdrop = rootBackdrop,
                                    surfaceColor = textColor.copy(alpha = 0.08f),
                                    height = 36.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    BasicText("从备份恢复", style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                                }
                            }
                        }
                    }

                    item("feature_dictionary") {
                        var dictPacks by remember { mutableStateOf(DbDictStore.loadPacks(context)) }
                        var manualWordsText by remember { mutableStateOf("") }
                        var pendingExportPack by remember { mutableStateOf<DictPack?>(null) }
                        var confirmClearArmAt by remember { mutableStateOf(0L) }
                        val totalUniqueWords = remember(dictPacks) { DbDictStore.allUniqueWords(dictPacks) }

                        val dictFilePicker = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.OpenDocument()
                        ) { uri: Uri? ->
                            if (uri != null) {
                                val msg = runCatching {
                                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                        ?: return@runCatching "无法读取词库文件"
                                    val displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "词库"
                                    val parsed = DbDictParser.parseBytes(displayName, bytes)
                                    if (parsed.format == DbDictParser.FORMAT_UNSUPPORTED_BINARY) {
                                        return@runCatching "不支持二进制词库文件，请选择 .txt / .csv / .dict.yaml / .scel 或含文本词表的 .zip 压缩包"
                                    }
                                    if (parsed.words.isEmpty()) {
                                        return@runCatching "未解析到有效词条（请确认格式为 TXT / .scel / Rime / ZIP）"
                                    }
                                    val newPack = DictPack(
                                        id = "pack_${System.currentTimeMillis()}",
                                        name = parsed.name,
                                        format = parsed.format,
                                        words = parsed.words,
                                        importedAt = System.currentTimeMillis()
                                    )
                                    val nextPacks = dictPacks + newPack
                                    dictPacks = nextPacks
                                    DbDictStore.savePacks(context, nextPacks)
                                    "已导入「${parsed.name}」(${parsed.format}) ${parsed.words.size} 条"
                                }.getOrElse { "导入失败：${it.message}" }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }

                        val dictFileExporter = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.CreateDocument("text/plain")
                        ) { uri: Uri? ->
                            val pack = pendingExportPack
                            pendingExportPack = null
                            if (uri != null && pack != null) {
                                val msg = runCatching {
                                    context.contentResolver.openOutputStream(uri)?.use { out ->
                                        out.write(DbDictParser.exportTxt(pack.words).toByteArray(Charsets.UTF_8))
                                    }
                                    "已导出「${pack.name}」${pack.words.size} 条"
                                }.getOrElse { "导出失败：${it.message}" }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }

                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("用户词库管理与导入", textColor)
                            BasicText(
                                text = "已导入 ${dictPacks.size} 个词包 · 去重总词条 ${totalUniqueWords.size} 条\n支持纯文本 (.txt/.csv)、搜狗细胞词库 (.scel)、Rime 词表 (.dict.yaml) 与 .zip 自动解包",
                                style = TextStyle(color = subTextColor, fontSize = 12.sp, lineHeight = 17.sp)
                            )
                            Spacer(Modifier.height(10.dp))
                            LiquidButton(
                                onClick = { dictFilePicker.launch(arrayOf("*/*")) },
                                backdrop = rootBackdrop,
                                tint = accentColor,
                                height = 38.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BasicText(
                                    "选择文件导入词库 (TXT / .scel / Rime / ZIP)",
                                    style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                text = "快速手动添加词条（每行一个词）",
                                style = TextStyle(color = subTextColor, fontSize = 12.sp),
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                            DbNativeTextField(
                                value = manualWordsText,
                                onValueChange = { manualWordsText = it },
                                textColor = textColor,
                                hintColor = subTextColor,
                                accentColor = accentColor,
                                fontSizeSp = 12f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(78.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            LiquidButton(
                                onClick = {
                                    val words = manualWordsText.lineSequence()
                                        .map { it.trim() }
                                        .filter { it.isNotEmpty() && it.length <= 32 }
                                        .distinct()
                                        .toList()
                                    if (words.isEmpty()) {
                                        Toast.makeText(context, "请先在上方输入要添加的词条", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val pack = DictPack(
                                            id = "manual_${System.currentTimeMillis()}",
                                            name = "手动词包 (${words.first()})",
                                            format = "MANUAL",
                                            words = words,
                                            importedAt = System.currentTimeMillis()
                                        )
                                        val nextPacks = dictPacks + pack
                                        dictPacks = nextPacks
                                        DbDictStore.savePacks(context, nextPacks)
                                        manualWordsText = ""
                                        Toast.makeText(context, "已添加 ${words.size} 条到词库列表", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                backdrop = rootBackdrop,
                                surfaceColor = textColor.copy(alpha = 0.08f),
                                height = 34.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BasicText(
                                    "添加为自定义词包",
                                    style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                )
                            }

                            if (dictPacks.isNotEmpty()) {
                                DividerLine(textColor)
                                dictPacks.forEach { pack ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                            BasicText(
                                                text = "${pack.name}  [${pack.format} · ${pack.words.size}条]",
                                                style = TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                            )
                                            BasicText(
                                                text = pack.words.take(4).joinToString(" · "),
                                                style = TextStyle(color = subTextColor, fontSize = 11.sp)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            LiquidButton(
                                                onClick = {
                                                    pendingExportPack = pack
                                                    dictFileExporter.launch("${pack.name}.txt")
                                                },
                                                backdrop = rootBackdrop,
                                                surfaceColor = textColor.copy(alpha = 0.08f),
                                                height = 30.dp,
                                                horizontalPadding = 10.dp
                                            ) {
                                                BasicText("导出", style = TextStyle(color = textColor, fontSize = 11.sp))
                                            }
                                            LiquidButton(
                                                onClick = {
                                                    val next = dictPacks.filterNot { it.id == pack.id }
                                                    dictPacks = next
                                                    DbDictStore.savePacks(context, next)
                                                },
                                                backdrop = rootBackdrop,
                                                surfaceColor = Color(0xFFFF3B30).copy(alpha = 0.14f),
                                                height = 30.dp,
                                                horizontalPadding = 10.dp
                                            ) {
                                                BasicText("删除", style = TextStyle(color = Color(0xFFFF453A), fontSize = 11.sp))
                                            }
                                        }
                                    }
                                }
                            }

                            DividerLine(textColor)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiquidButton(
                                    onClick = {
                                        val isEmbedded = ModuleRuntime.isEmbeddedMode ||
                                            context.packageName == "com.bytedance.android.doubaoime"
                                        if (totalUniqueWords.isEmpty()) {
                                            Toast.makeText(context, "请先导入或添加词条", Toast.LENGTH_SHORT).show()
                                        } else if (isEmbedded) {
                                            DbDictHooks.importWordsDirect(context, totalUniqueWords)
                                            Toast.makeText(context, "正在写入 ${totalUniqueWords.size} 条到豆包原生词库...", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val result = DbDictBridge.sendImportWords(
                                                { name -> ModuleApplication.xposedService?.getRemotePreferences(name) },
                                                totalUniqueWords
                                            )
                                            Toast.makeText(
                                                context,
                                                if (result.ok) "已分片派发写入 ${result.count} 条到豆包原生词库（拉起键盘即刻同步）"
                                                else result.errorReason,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    backdrop = rootBackdrop,
                                    tint = accentColor,
                                    height = 38.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    BasicText("写入豆包原生词库", style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
                                }
                                LiquidButton(
                                    onClick = {
                                        val isEmbedded = ModuleRuntime.isEmbeddedMode ||
                                            context.packageName == "com.bytedance.android.doubaoime"
                                        if (profiles.customPhrases.isBlank()) {
                                            Toast.makeText(context, "上方自定义常用语为空", Toast.LENGTH_SHORT).show()
                                        } else if (isEmbedded) {
                                            DbDictHooks.syncPhrasesDirect(context, profiles.customPhrases)
                                            Toast.makeText(context, "正在同步常用语到豆包原生词库...", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val ok = DbDictBridge.sendSyncPhrases(
                                                ModuleApplication.xposedService?.getRemotePreferences(DbDictBridge.PREF_GROUP),
                                                profiles.customPhrases
                                            )
                                            Toast.makeText(
                                                context,
                                                if (ok) "已派发常用语到豆包原生词库"
                                                else "Xposed 远端配置暂未连接，请确认模块已激活",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    backdrop = rootBackdrop,
                                    surfaceColor = textColor.copy(alpha = 0.08f),
                                    height = 38.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    BasicText("同步常用语到豆包", style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            val nowClearCheck = System.currentTimeMillis()
                            val isClearArmed = confirmClearArmAt > 0L && (nowClearCheck - confirmClearArmAt) <= 5000L
                            LiquidButton(
                                onClick = {
                                    val now = System.currentTimeMillis()
                                    if (confirmClearArmAt == 0L || (now - confirmClearArmAt) > 5000L) {
                                        confirmClearArmAt = now
                                        Toast.makeText(context, "5 秒内再次点击将清空豆包原生用户词库", Toast.LENGTH_SHORT).show()
                                    } else if (ModuleRuntime.isEmbeddedMode || context.packageName == "com.bytedance.android.doubaoime") {
                                        confirmClearArmAt = 0L
                                        DbDictHooks.clearUserDictDirect(context)
                                        Toast.makeText(context, "正在清空豆包原生用户词库...", Toast.LENGTH_SHORT).show()
                                    } else {
                                        confirmClearArmAt = 0L
                                        val ok = DbDictBridge.sendClearUserDict(
                                            ModuleApplication.xposedService?.getRemotePreferences(DbDictBridge.PREF_GROUP)
                                        )
                                        Toast.makeText(
                                            context,
                                            if (ok) "已派发清空豆包原生用户词库指令"
                                            else "Xposed 远端配置暂未连接，请确认模块已激活",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                backdrop = rootBackdrop,
                                surfaceColor = Color(0xFFFF3B30).copy(alpha = 0.14f),
                                height = 36.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BasicText(
                                    text = if (isClearArmed) "再次点击确认清空豆包用户词库" else "清空豆包用户词库",
                                    style = TextStyle(color = Color(0xFFFF453A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    }
                }

                4 -> {
                    item("about_brand") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            BasicText(
                                text = "DbType",
                                style = TextStyle(color = textColor, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            )
                            BasicText(
                                text = "豆包输入法质感增强模块 · by 征南",
                                style = TextStyle(color = accentColor, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                text = "基于 Xposed Modern API 102 与 Kyant0 AndroidLiquidGlass 打造。" +
                                    "针对豆包输入法（com.bytedance.android.doubaoime）的 KeyboardView 渲染桥接层与原生候选栏视图深度定制，" +
                                    "同时兼容 ColorOS 17 质感视觉模糊 / 流光轮廓与 HyperOS 高级材质。",
                                style = TextStyle(color = subTextColor, fontSize = 13.sp, lineHeight = 19.sp)
                            )
                        }
                    }

                    item("about_status") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("运行环境与状态", textColor)
                            val moduleVersion = remember(context) {
                                if (ModuleRuntime.isEmbeddedMode) {
                                    "${ModuleRuntime.MODULE_VERSION} (免 Root 单包集成版)"
                                } else {
                                    runCatching {
                                        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ModuleRuntime.MODULE_VERSION
                                    }.getOrDefault(ModuleRuntime.MODULE_VERSION)
                                }
                            }
                            InfoRow("模块版本", "v$moduleVersion", textColor, subTextColor)
                            InfoRow("模块包名", context.packageName, textColor, subTextColor)
                            if (ModuleRuntime.isEmbeddedMode) {
                                InfoRow("运行模式", "单包全内置集成模式（同进程直连，免 Root）", textColor, subTextColor)
                            } else {
                                InfoRow(
                                    "Xposed 框架",
                                    if (fwStatus.connected) "${fwStatus.frameworkName} ${fwStatus.frameworkVersion} (API ${fwStatus.apiVersion})" else "未连接 XposedService（请检查模块是否激活）",
                                    textColor,
                                    subTextColor
                                )
                                InfoRow(
                                    "豆包输入法宿主",
                                    if (fwStatus.hostActive) "运行中 (${fwStatus.hostProcess})" else if (fwStatus.scopeGranted) "已授权作用域，等待输入法启动" else "请在 LSPosed 勾选豆包输入法",
                                    textColor,
                                    subTextColor
                                )
                            }
                            InfoRow(
                                "系统视效能力",
                                when {
                                    isColorOs -> "ColorOS 质感视觉模糊 & 流光轮廓可用"
                                    isHyperOsAvailable -> "HyperOS 高级材质可用"
                                    else -> "通用 Glasmio AGSL 染色玻璃"
                                },
                                textColor,
                                subTextColor
                            )
                        }
                    }

                    item("about_power_save") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("功耗与占用优化", textColor)
                            BasicText(
                                text = "按需开启可减少实时 GPU 模糊采样、后台绘制唤醒与内存缓存占用（需点击右上角保存生效）",
                                style = TextStyle(color = subTextColor, fontSize = 12.sp, lineHeight = 17.sp),
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            val allPowerSaveOn = profiles.powerSaveStaticBackground &&
                                profiles.powerSaveLiteDraw &&
                                profiles.powerSaveTrimOnHide &&
                                profiles.powerSaveReduceUiGlass
                            LiquidButton(
                                onClick = {
                                    val target = !allPowerSaveOn
                                    profiles = profiles.copy(
                                        powerSaveStaticBackground = target,
                                        powerSaveLiteDraw = target,
                                        powerSaveTrimOnHide = target,
                                        powerSaveReduceUiGlass = target
                                    )
                                    hasPendingChanges = true
                                },
                                backdrop = rootBackdrop,
                                tint = if (allPowerSaveOn) Color(0xFF34C759) else accentColor,
                                height = 38.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BasicText(
                                    text = if (allPowerSaveOn) "已开启全部节能优化（点击恢复满血视效）" else "一键开启全部节能与低占用优化",
                                    style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "静态半透明省电背景",
                                subtitle = "关闭实时窗口模糊与玻璃高光着色器，改用纯色圆角半透明底板",
                                checked = profiles.powerSaveStaticBackground,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(powerSaveStaticBackground = enabled)
                                hasPendingChanges = true
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "精简按键绘制管线",
                                subtitle = "按键退化为原生硬件圆角矩形，跳过 G2 连续曲率 Path 构造与缓存",
                                checked = profiles.powerSaveLiteDraw,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(powerSaveLiteDraw = enabled)
                                hasPendingChanges = true
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "收起时释放缓存并挂起监听",
                                subtitle = "键盘隐藏后摘除视图绘制监听并回收临时 Path 缓存，减少后台唤醒",
                                checked = profiles.powerSaveTrimOnHide,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(powerSaveTrimOnHide = enabled)
                                hasPendingChanges = true
                            }
                            DividerLine(textColor)
                            ToggleSettingRow(
                                title = "设置页精简玻璃动效",
                                subtitle = "关闭设置界面的实时背景折射与模糊重采样，降低配置页 GPU 功耗",
                                checked = profiles.powerSaveReduceUiGlass,
                                accent = accentColor,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                backdrop = rootBackdrop
                            ) { enabled ->
                                profiles = profiles.copy(powerSaveReduceUiGlass = enabled)
                                hasPendingChanges = true
                            }
                        }
                    }

                    item("about_actions") {
                        LiquidGlassCard(backdrop = rootBackdrop, isDark = uiDark) {
                            SectionTitle("通用控制与重置", textColor)
                            if (!ModuleRuntime.isEmbeddedMode) {
                                ToggleSettingRow(
                                    title = "隐藏桌面应用图标",
                                    subtitle = "仍可在 LSPosed 模块管理或豆包「关于」页进入设置",
                                    checked = profiles.hideLauncherIcon,
                                    accent = accentColor,
                                    textColor = textColor,
                                    subTextColor = subTextColor,
                                    backdrop = rootBackdrop
                                ) { hide ->
                                    profiles = profiles.copy(hideLauncherIcon = hide)
                                    hasPendingChanges = true
                                    setLauncherIconVisible(context, !hide)
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                            LiquidButton(
                                onClick = {
                                    val reset = DbTypeSettings.defaultSnapshot(editingDark)
                                    profiles = if (editingDark) profiles.copy(dark = reset) else profiles.copy(light = reset)
                                    hasPendingChanges = true
                                    Toast.makeText(context, "已重置当前方案（请点击右上角保存生效）", Toast.LENGTH_SHORT).show()
                                },
                                backdrop = rootBackdrop,
                                surfaceColor = Color(0xFFFF3B30).copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                BasicText(
                                    text = "重置当前（${if (editingDark) "深色" else "浅色"}）方案默认外观",
                                    style = TextStyle(color = Color(0xFFFF453A), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            BasicText(
                                text = "开源致谢与协议（AGPL-3.0）：\n" +
                                    "• NEORUAA/WeType_UI_Enhanced (AGPL-3.0)\n" +
                                    "• Kyant0/AndroidLiquidGlass (Apache-2.0)\n" +
                                    "• RC1844/MIUI_IME_Unlock (MIT)",
                                style = TextStyle(color = subTextColor, fontSize = 12.sp, lineHeight = 18.sp)
                            )
                        }
                    }
                }
            }
            }

            // 底部悬浮 LiquidBottomTabs 导航栏
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = navBarBottom + 12.dp, start = 18.dp, end = 18.dp)
            ) {
                LiquidBottomTabs(
                    selectedTabIndex = { selectedTab },
                    onTabSelected = { selectedTab = it },
                    backdrop = rootBackdrop,
                    tabsCount = 5,
                    accentColor = accentColor
                ) {
                    listOf("外观", "按键", "候选", "功能", "关于").forEachIndexed { idx, label ->
                        val selected = selectedTab == idx
                        LiquidBottomTab(onClick = { selectedTab = idx }) {
                            BasicText(
                                text = label,
                                style = TextStyle(
                                    color = if (selected) accentColor else textColor.copy(alpha = 0.78f),
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            )
                        }
                    }
                }
            }
            }
        }
    }
    }

    activeColorTarget?.let { target ->
        val isFollowing = rawSnapshot.followingColors.contains(target.id)
        val initialColor = if (target.id == BACKGROUND_COLOR_ID) {
            currentSnapshot.backgroundColor
        } else {
            currentSnapshot.appearanceColors.getValue(target.id)
        }
        LiquidColorPickerDialog(
            title = target.title,
            initialColor = initialColor,
            isFollowingOpposite = isFollowing,
            oppositeLabel = if (editingDark) "浅色" else "深色",
            isDark = uiDark,
            onDismiss = { activeColorTarget = null },
            onConfirm = { pickedColor, follow ->
                updateCurrentSnapshot {
                    val nextFollowing = if (follow) followingColors + target.id else followingColors - target.id
                    if (target.id == BACKGROUND_COLOR_ID) {
                        copy(backgroundColor = pickedColor, followingColors = nextFollowing)
                    } else {
                        copy(
                            appearanceColors = appearanceColors + (target.id to pickedColor),
                            followingColors = nextFollowing
                        )
                    }
                }
                activeColorTarget = null
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String, textColor: Color) {
    BasicText(
        text = text,
        style = TextStyle(color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Bold),
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun DividerLine(textColor: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .height(0.5.dp)
            .background(textColor.copy(alpha = 0.12f))
    )
}

@Composable
private fun ColorPickerRow(
    title: String,
    subtitle: String,
    colorInt: Int,
    textColor: Color,
    subTextColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            BasicText(title, style = TextStyle(color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium))
            BasicText(subtitle, style = TextStyle(color = subTextColor, fontSize = 11.sp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(
                text = String.format("#%08X", colorInt),
                style = TextStyle(color = subTextColor, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(colorInt))
                    .border(1.dp, textColor.copy(alpha = 0.25f), CircleShape)
            )
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    textColor: Color,
    subTextColor: Color,
    backdrop: Backdrop,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            BasicText(title, style = TextStyle(color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium))
            BasicText(subtitle, style = TextStyle(color = subTextColor, fontSize = 11.sp, lineHeight = 15.sp))
        }
        LiquidToggle(
            selected = { checked },
            onSelect = onCheckedChange,
            backdrop = backdrop,
            accentColor = accent
        )
    }
}

@Composable
private fun SliderSettingRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    textColor: Color,
    subTextColor: Color,
    backdrop: Backdrop,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(title, style = TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium))
            BasicText(valueText, style = TextStyle(color = subTextColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace))
        }
        LiquidSlider(
            value = { value },
            onValueChange = onValueChange,
            valueRange = range,
            visibilityThreshold = ((range.endInclusive - range.start) / 200f).coerceAtLeast(0.001f),
            backdrop = backdrop,
            accentColor = accent
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeySwipeEditDialog(
    spec: KeyCapSpec,
    initial: KeySwipeBinding,
    accent: Color,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (KeySwipeBinding) -> Unit
) {
    val bgColor = if (isDark) Color(0xFF1F2229) else Color(0xFFF6F7FB)
    val textColor = if (isDark) Color(0xFFF5F5F7) else Color(0xFF1A1D24)
    val subColor = textColor.copy(alpha = 0.62f)

    var editingUp by remember { mutableStateOf(false) }
    var downAction by remember { mutableStateOf(initial.downAction) }
    var downLabel by remember { mutableStateOf(initial.downLabel) }
    var downCustomText by remember {
        mutableStateOf(if (initial.downAction.startsWith(DbKeySwipeConfig.TEXT_PREFIX)) initial.downAction.removePrefix(DbKeySwipeConfig.TEXT_PREFIX) else "")
    }
    var upAction by remember { mutableStateOf(initial.upAction) }
    var upLabel by remember { mutableStateOf(initial.upLabel) }
    var upCustomText by remember {
        mutableStateOf(if (initial.upAction.startsWith(DbKeySwipeConfig.TEXT_PREFIX)) initial.upAction.removePrefix(DbKeySwipeConfig.TEXT_PREFIX) else "")
    }

    val curAction = if (editingUp) upAction else downAction
    val curLabel = if (editingUp) upLabel else downLabel
    val curCustomText = if (editingUp) upCustomText else downCustomText

    fun setAction(next: String) {
        if (editingUp) upAction = next else downAction = next
    }
    fun setLabel(next: String) {
        val trimmed = next.take(4)
        if (editingUp) upLabel = trimmed else downLabel = trimmed
    }
    fun setCustomText(next: String) {
        if (editingUp) {
            upCustomText = next
            upAction = if (next.isEmpty()) "" else DbKeySwipeConfig.TEXT_PREFIX + next
        } else {
            downCustomText = next
            downAction = if (next.isEmpty()) "" else DbKeySwipeConfig.TEXT_PREFIX + next
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(createDbContinuousRoundedShape(22.dp))
                .background(bgColor)
                .border(0.8.dp, textColor.copy(alpha = 0.14f), createDbContinuousRoundedShape(22.dp))
                .padding(16.dp)
        ) {
            BasicText(
                "自定义按键「${spec.label}」上下滑",
                style = TextStyle(color = textColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "下滑", true to "上滑").forEach { (isUp, label) ->
                    val active = editingUp == isUp
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(createDbContinuousRoundedShape(10.dp))
                            .background(if (active) accent else textColor.copy(alpha = 0.08f))
                            .clickable { editingUp = isUp },
                        contentAlignment = Alignment.Center
                    ) {
                        val preview = if (isUp) DbKeySwipeConfig.actionDisplayName(upAction) else DbKeySwipeConfig.actionDisplayName(downAction)
                        BasicText(
                            "$label · $preview",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = if (active) Color.White else textColor, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BasicText("选择预设动作", style = TextStyle(color = subColor, fontSize = 11.5.sp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DbKeySwipeConfig.ACTION_OPTIONS.forEach { opt ->
                        val selected = curAction == opt.value
                        Box(
                            modifier = Modifier
                                .clip(createDbContinuousRoundedShape(999.dp))
                                .background(if (selected) accent else textColor.copy(alpha = 0.08f))
                                .clickable {
                                    setAction(opt.value)
                                    setLabel(opt.defaultSilkscreen)
                                    if (editingUp) upCustomText = "" else downCustomText = ""
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            BasicText(
                                opt.displayName,
                                style = TextStyle(
                                    color = if (selected) Color.White else textColor,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            )
                        }
                    }
                }

                BasicText("或输入自定义上屏文本（填了会自动切换为文本上屏）", style = TextStyle(color = subColor, fontSize = 11.5.sp))
                DbNativeTextField(
                    value = curCustomText,
                    onValueChange = { setCustomText(it) },
                    textColor = textColor,
                    hintColor = subColor,
                    accentColor = accent,
                    singleLine = true,
                    fontSizeSp = 12.5f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                )

                BasicText("自定义丝印短文字（最多 4 字，留空自动推断）", style = TextStyle(color = subColor, fontSize = 11.5.sp))
                DbNativeTextField(
                    value = curLabel,
                    onValueChange = { setLabel(it) },
                    textColor = textColor,
                    hintColor = subColor,
                    accentColor = accent,
                    singleLine = true,
                    fontSizeSp = 12.5f,
                    maxLength = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(createDbContinuousRoundedShape(12.dp))
                        .background(textColor.copy(alpha = 0.09f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("取消", style = TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(createDbContinuousRoundedShape(12.dp))
                        .background(accent)
                        .clickable {
                            onConfirm(KeySwipeBinding(downAction, downLabel, upAction, upLabel))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("确定", style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

@Composable
private fun AiPresetEditDialog(
    title: String,
    initial: AiPreset,
    canDelete: Boolean,
    accent: Color,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onConfirm: (AiPreset) -> Unit
) {
    val bgColor = if (isDark) Color(0xFF1F2229) else Color(0xFFF6F7FB)
    val textColor = if (isDark) Color(0xFFF5F5F7) else Color(0xFF1A1D24)
    val subColor = textColor.copy(alpha = 0.62f)
    var name by remember { mutableStateOf(initial.name) }
    var prompt by remember { mutableStateOf(initial.prompt) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(createDbContinuousRoundedShape(22.dp))
                .background(bgColor)
                .border(0.8.dp, textColor.copy(alpha = 0.14f), createDbContinuousRoundedShape(22.dp))
                .padding(16.dp)
        ) {
            BasicText(title, style = TextStyle(color = textColor, fontSize = 16.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(10.dp))
            BasicText("胶囊名称（最多 ${DbAiPresetStore.MAX_NAME_LEN} 字）", style = TextStyle(color = subColor, fontSize = 11.5.sp))
            DbNativeTextField(
                value = name,
                onValueChange = { name = it.take(DbAiPresetStore.MAX_NAME_LEN) },
                textColor = textColor,
                hintColor = subColor,
                accentColor = accent,
                singleLine = true,
                fontSizeSp = 13f,
                maxLength = DbAiPresetStore.MAX_NAME_LEN,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 10.dp)
                    .height(40.dp)
            )
            BasicText("提示词（Prompt）", style = TextStyle(color = subColor, fontSize = 11.5.sp))
            DbNativeTextField(
                value = prompt,
                onValueChange = { prompt = it.take(DbAiPresetStore.MAX_PROMPT_LEN) },
                textColor = textColor,
                hintColor = subColor,
                accentColor = accent,
                fontSizeSp = 12f,
                maxLength = DbAiPresetStore.MAX_PROMPT_LEN,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .padding(top = 4.dp, bottom = 12.dp)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canDelete) {
                    Box(
                        modifier = Modifier
                            .weight(0.8f)
                            .height(38.dp)
                            .clip(createDbContinuousRoundedShape(12.dp))
                            .background(Color(0xFFFF3B30).copy(alpha = 0.16f))
                            .clickable(onClick = onDelete),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText("删除", style = TextStyle(color = Color(0xFFFF453A), fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(createDbContinuousRoundedShape(12.dp))
                        .background(textColor.copy(alpha = 0.09f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("取消", style = TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(createDbContinuousRoundedShape(12.dp))
                        .background(accent)
                        .clickable {
                            if (name.isNotBlank() && prompt.isNotBlank()) {
                                onConfirm(initial.copy(name = name.trim(), prompt = prompt.trim()))
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("保存", style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, textColor: Color, subTextColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BasicText(label, style = TextStyle(color = subTextColor, fontSize = 12.sp))
        Spacer(Modifier.width(12.dp))
        BasicText(value, style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium))
    }
}

private fun setLauncherIconVisible(context: Context, visible: Boolean) {
    runCatching {
        val state = if (visible) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, "com.zhengnan.dbtype.LauncherAlias"),
            state,
            PackageManager.DONT_KILL_APP
        )
    }
}

private data class ImportedIconResult(val payload: String?, val message: String)

private fun importIconFileFromUri(context: Context, uri: Uri): ImportedIconResult = runCatching {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri).orEmpty().lowercase()
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
        ?: return ImportedIconResult(null, "无法读取所选文件")

    val headerText = bytes.take(512).toByteArray().decodeToString()
    val looksLikeSvg = mime.contains("svg") || headerText.contains("<svg", ignoreCase = true)
    if (looksLikeSvg) {
        if (bytes.size > 180 * 1024) {
            return ImportedIconResult(null, "SVG 文件过大 (>180KB)，建议直接导出 PNG 导入")
        }
        val svgText = bytes.toString(Charsets.UTF_8)
        val entries = SvgPathImporter.extractPaths(svgText)
        if (entries.isEmpty()) {
            return ImportedIconResult(null, "未解析出可用矢量路径，建议改用 PNG 图片导入")
        }
        return ImportedIconResult(svgText, "已导入 SVG（识别到 ${entries.size} 个矢量图层），请保存生效")
    }

    // 图片文件分支 (PNG / JPG / WebP)
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
    var sampleSize = 1
    while (boundsOpts.outWidth / sampleSize > 512 || boundsOpts.outHeight / sampleSize > 512) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val rawBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        ?: return ImportedIconResult(null, "不支持的图片格式")

    val processed = stripSolidWhiteBorderAndTrim(rawBmp)
    if (rawBmp !== processed) rawBmp.recycle()

    val targetSize = 192
    val scale = minOf((targetSize * 0.90f) / processed.width, (targetSize * 0.90f) / processed.height)
    val dw = (processed.width * scale).toInt().coerceAtLeast(1)
    val dh = (processed.height * scale).toInt().coerceAtLeast(1)
    val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val dst = AndroidRectF(
        (targetSize - dw) / 2f,
        (targetSize - dh) / 2f,
        (targetSize + dw) / 2f,
        (targetSize + dh) / 2f
    )
    canvas.drawBitmap(processed, null, dst, AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG))
    processed.recycle()

    val outBytes = ByteArrayOutputStream()
    out.compress(Bitmap.CompressFormat.PNG, 95, outBytes)
    out.recycle()
    val b64 = Base64.encodeToString(outBytes.toByteArray(), Base64.NO_WRAP)
    ImportedIconResult(DbLogoDrawable.IMAGE_PREFIX + b64, "已导入图片徽标（${outBytes.size() / 1024} KB），请点击保存")
}.getOrElse {
    ImportedIconResult(null, "导入失败：${it.message ?: "文件解析异常"}")
}

private fun stripSolidWhiteBorderAndTrim(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)

    fun isNearWhitePixel(px: Int): Boolean {
        val a = (px ushr 24) and 0xFF
        val r = (px ushr 16) and 0xFF
        val g = (px ushr 8) and 0xFF
        val b = px and 0xFF
        return a < 20 || (r >= 238 && g >= 238 && b >= 238)
    }

    // 仅当四个角全是纯白不透明底时，才执行四边 BFS 去白底，防止误伤自带设计白框的图或普通透明图
    val cornersWhite = isNearWhitePixel(pixels[0]) &&
        isNearWhitePixel(pixels[w - 1]) &&
        isNearWhitePixel(pixels[(h - 1) * w]) &&
        isNearWhitePixel(pixels[h * w - 1])
    if (cornersWhite) {
        val visited = BooleanArray(w * h)
        val queue = ArrayDeque<Int>()
        fun tryAdd(x: Int, y: Int) {
            if (x !in 0 until w || y !in 0 until h) return
            val idx = y * w + x
            if (!visited[idx] && isNearWhitePixel(pixels[idx])) {
                visited[idx] = true
                queue.addLast(idx)
            }
        }
        for (x in 0 until w) { tryAdd(x, 0); tryAdd(x, h - 1) }
        for (y in 0 until h) { tryAdd(0, y); tryAdd(w - 1, y) }
        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val x = idx % w
            val y = idx / w
            tryAdd(x + 1, y); tryAdd(x - 1, y)
            tryAdd(x, y + 1); tryAdd(x, y - 1)
        }
        for (i in pixels.indices) {
            if (visited[i]) pixels[i] = 0
        }
    }

    var minX = w; var minY = h; var maxX = -1; var maxY = -1
    for (y in 0 until h) {
        for (x in 0 until w) {
            if (((pixels[y * w + x] ushr 24) and 0xFF) > 15) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
    }
    val res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    res.setPixels(pixels, 0, w, 0, 0, w, h)
    if (maxX < minX || maxY < minY) return res
    val trimmed = Bitmap.createBitmap(res, minX, minY, maxX - minX + 1, maxY - minY + 1)
    res.recycle()
    return trimmed
}

@Composable
private fun LogoLivePreviewBadge(
    context: Context,
    customIconPath: String,
    iconColor: Int,
    iconScale: Float
) {
    val bmpPreview = remember(customIconPath) {
        when {
            customIconPath == DbLogoDrawable.PRESET_MASCOT -> runCatching {
                ModuleRuntime.openModuleAsset(context, "icons/doubao_mascot.png").use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            customIconPath.startsWith(DbLogoDrawable.IMAGE_PREFIX) -> runCatching {
                val raw = Base64.decode(customIconPath.removePrefix(DbLogoDrawable.IMAGE_PREFIX), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(raw, 0, raw.size)
            }.getOrNull()
            else -> null
        }
    }

    val vectorPreview = remember(customIconPath) {
        if (bmpPreview != null || customIconPath.isBlank()) null
        else {
            val entries = if (customIconPath.trimStart().startsWith("<")) {
                SvgPathImporter.extractPaths(customIconPath)
            } else {
                customIconPath.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
                    .map { SvgPathImporter.PathEntry(it) }.toList()
            }
            entries.mapNotNull { entry ->
                runCatching {
                    PathParser.createPathFromPathData(SvgPathNormalizer.normalize(entry.pathData)).apply {
                        val m = entry.transform
                        transform(AndroidMatrix().apply {
                            setValues(floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f))
                        })
                        fillType = if (entry.evenOdd) AndroidPath.FillType.EVEN_ODD else AndroidPath.FillType.WINDING
                    }.let { Triple(it, entry.fillOpacity, entry.fillColor) }
                }.getOrNull()
            }
        }
    }

    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.72f))
            .border(1.dp, Color(iconColor).copy(alpha = 0.25f), CircleShape)
            .padding(6.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            bmpPreview != null -> {
                Image(
                    bitmap = bmpPreview.asImageBitmap(),
                    contentDescription = "自定义徽标预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            vectorPreview != null && vectorPreview.isNotEmpty() -> {
                Canvas(Modifier.fillMaxSize()) {
                    val union = AndroidRectF()
                    vectorPreview.forEach { (path, _, _) ->
                        val b = AndroidRectF()
                        path.computeBounds(b, true)
                        if (!b.isEmpty) union.union(b)
                    }
                    if (!union.isEmpty) {
                        val target = minOf(size.width, size.height) * (0.76f * iconScale.coerceIn(0.6f, 1.3f))
                        val scale = minOf(target / union.width(), target / union.height())
                        val tx = (size.width - union.width() * scale) / 2f - union.left * scale
                        val ty = (size.height - union.height() * scale) / 2f - union.top * scale
                        val isMulti = vectorPreview.count { it.third != null } >= 2
                        val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { style = AndroidPaint.Style.FILL }
                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            nc.save()
                            nc.translate(tx, ty)
                            nc.scale(scale, scale)
                            vectorPreview.forEach { (path, op, col) ->
                                val c = if (isMulti) (col ?: iconColor) else iconColor
                                p.color = c
                                p.alpha = (android.graphics.Color.alpha(c) * op).toInt().coerceIn(0, 255)
                                nc.drawPath(path, p)
                            }
                            nc.restore()
                        }
                    }
                }
            }
            customIconPath.isNotBlank() -> {
                BasicText("!", style = TextStyle(color = Color(0xFFFF3B30), fontSize = 18.sp, fontWeight = FontWeight.Bold))
            }
            else -> {
                BasicText("D", style = TextStyle(color = Color(iconColor), fontSize = 20.sp, fontWeight = FontWeight.Bold))
            }
        }
    }
}

/**
 * 原生 EditText 封装组件：
 * 彻底替代集成版中容易触发 Compose 资源缺失闪退（Resources$NotFoundException）的 BasicTextField，
 * 同时提供更顺滑的原生光标拖动、长按复制粘贴菜单以及多行内滚动触摸协商。
 */
@Composable
private fun DbNativeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    textColor: Color,
    hintColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
    hint: String = "",
    singleLine: Boolean = false,
    monospace: Boolean = false,
    fontSizeSp: Float = 12.5f,
    maxLength: Int? = null
) {
    val uiDark = com.zhengnan.dbtype.ui.liquid.LocalDbUiDark.current ?: isSystemInDarkTheme()
    val latestOnValueChange = androidx.compose.runtime.rememberUpdatedState(onValueChange)
    val bgColorInt = textColor.copy(alpha = 0.065f).toArgb()
    val strokeColorInt = accentColor.copy(alpha = 0.35f).toArgb()
    val fgColorInt = textColor.toArgb()
    val hintColorInt = hintColor.toArgb()

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val dm = ctx.resources.displayMetrics
            fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)
            val themedCtx = android.view.ContextThemeWrapper(
                ctx,
                if (uiDark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar
            )
            EditText(themedCtx).apply {
                setPadding(dp(10f), dp(if (singleLine) 0f else 8f), dp(10f), dp(if (singleLine) 0f else 8f))
                gravity = if (singleLine) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.TOP or Gravity.START
                isSingleLine = singleLine
                if (!singleLine) {
                    isVerticalScrollBarEnabled = true
                    setOnTouchListener { v, ev ->
                        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        } else if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
                if (monospace) typeface = android.graphics.Typeface.MONOSPACE
                setHint(hint)
                setTextColor(fgColorInt)
                setHintTextColor(hintColorInt)
                background = GradientDrawable().apply {
                    cornerRadius = dp(10f).toFloat()
                    setColor(bgColorInt)
                    setStroke(dp(0.75f), strokeColorInt)
                }
                if (maxLength != null && maxLength > 0) {
                    filters = arrayOf(InputFilter.LengthFilter(maxLength))
                }
                setText(value)
                setSelection(text?.length ?: 0)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        if (tag == "syncing") return
                        val next = s?.toString().orEmpty()
                        latestOnValueChange.value(next)
                    }
                })
            }
        },
        update = { et ->
            val dm = et.resources.displayMetrics
            fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt().coerceAtLeast(1)
            et.setTextColor(fgColorInt)
            et.setHintTextColor(hintColorInt)
            (et.background as? GradientDrawable)?.apply {
                setColor(bgColorInt)
                setStroke(dp(0.75f), strokeColorInt)
            }
            if (et.text?.toString() != value) {
                et.tag = "syncing"
                val prevSel = et.selectionStart.coerceIn(0, value.length)
                et.setText(value)
                et.setSelection(if (et.hasFocus()) prevSel else value.length)
                et.tag = null
            }
        }
    )
}
