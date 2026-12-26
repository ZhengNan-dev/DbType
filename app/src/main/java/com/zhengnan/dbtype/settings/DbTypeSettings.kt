package com.zhengnan.dbtype.settings

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import com.zhengnan.dbtype.ModuleRuntime
import com.zhengnan.dbtype.ai.DbAiClient
import com.zhengnan.dbtype.ai.DbAiPresetStore
import com.zhengnan.dbtype.xposed.HookEnvironment
import com.zhengnan.dbtype.xposed.Log
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

const val BRAND_COLOR_ID = "brand_color"
const val CANDIDATE_COLOR_ID = "candidate_color"
const val ICON_COLOR_ID = "icon_color"
const val KEY_COLOR_ID = "key_color"
const val FUNC_KEY_COLOR_ID = "func_key_color"
const val BACKGROUND_COLOR_ID = "background_color"

const val FONT_MODE_SF_PRO = "sf_pro"
const val FONT_MODE_SYSTEM = "system"
const val FONT_MODE_DOUBAO = "doubao"

enum class ColorGroupMode {
    Direct,
    HueShift
}

data class AppearanceColorGroup(
    val id: String,
    val displayName: String,
    val lightDefault: Int,
    val darkDefault: Int,
    val mode: ColorGroupMode = ColorGroupMode.Direct
) {
    fun defaultColor(isDark: Boolean): Int = if (isDark) darkDefault else lightDefault
}

object DbAppearanceColorGroups {
    val groups: List<AppearanceColorGroup> = listOf(
        AppearanceColorGroup(
            id = BRAND_COLOR_ID,
            displayName = "品牌强调色",
            lightDefault = 0xFF4F84FF.toInt(),
            darkDefault = 0xFF4F84FF.toInt(),
            mode = ColorGroupMode.HueShift
        ),
        AppearanceColorGroup(
            id = CANDIDATE_COLOR_ID,
            displayName = "候选词强调色",
            lightDefault = 0xFF4F84FF.toInt(),
            darkDefault = 0xFF66BFFF.toInt(),
            mode = ColorGroupMode.Direct
        ),
        AppearanceColorGroup(
            id = ICON_COLOR_ID,
            displayName = "键盘徽标颜色",
            lightDefault = 0xFF4F84FF.toInt(),
            darkDefault = 0xFF66BFFF.toInt(),
            mode = ColorGroupMode.Direct
        ),
        AppearanceColorGroup(
            id = KEY_COLOR_ID,
            displayName = "普通按键底色",
            lightDefault = 0xABFFFFFF.toInt(),
            darkDefault = 0x2BEDEDED,
            mode = ColorGroupMode.Direct
        ),
        AppearanceColorGroup(
            id = FUNC_KEY_COLOR_ID,
            displayName = "功能按键底色",
            lightDefault = 0x7ABDC2C8,
            darkDefault = 0x1EFFFFFF,
            mode = ColorGroupMode.Direct
        )
    )

    private val byId = groups.associateBy { it.id }

    fun findById(id: String): AppearanceColorGroup? = byId[id]

    fun defaultColors(isDark: Boolean): Map<String, Int> =
        groups.associate { it.id to it.defaultColor(isDark) }
}

object DbTypeSettings {
    const val PREF_GROUP = "dbtype_settings"
    private const val MODULE_PACKAGE = "com.zhengnan.dbtype"
    private const val KEY_PROFILES_VERSION = "profiles_version"
    private const val LIGHT_PREFIX = "light_"
    private const val DARK_PREFIX = "dark_"

    private const val KEY_FOLLOWING_COLORS = "following_colors"
    private const val KEY_BLUR_RADIUS = "blur_radius"
    private const val KEY_CORNER_RADIUS = "corner_radius"
    private const val KEY_KEY_CORNER_RADIUS = "key_corner_radius"
    private const val KEY_SMOOTH_CORNERS = "smooth_corners"
    private const val KEY_REMOVE_KEY_SHADOW = "remove_key_shadow"
    private const val KEY_REMOVE_KEY_BORDER = "remove_key_border"
    private const val KEY_HIDE_KEY_BACKGROUND = "hide_key_background"
    private const val KEY_EDGE_HIGHLIGHT_ENABLED = "edge_highlight_enabled"
    private const val KEY_EDGE_HIGHLIGHT_INTENSITY = "edge_highlight_intensity"
    private const val KEY_USE_SF_PRO_FONT = "use_sf_pro_font"
    private const val KEY_FONT_MODE = "font_mode"
    private const val KEY_USE_SF_SYMBOLS = "use_sf_symbols"
    private const val KEY_BLANK_SPACE_KEY = "blank_space_key"
    private const val KEY_ACTION_KEY_ICON = "action_key_icon"
    private const val KEY_CANDIDATE_BG_ALPHA = "candidate_bg_alpha"
    private const val KEY_CANDIDATE_BG_CORNER = "candidate_bg_corner"
    private const val KEY_CANDIDATE_LEFT_MARGIN_DP = "candidate_left_margin_dp"
    private const val KEY_CANDIDATE_PINYIN_MARGIN_DP = "candidate_pinyin_margin_dp"
    private const val KEY_TOOLBAR_ICON_BG_OPACITY = "toolbar_icon_bg_opacity"
    private const val KEY_CUSTOM_LOGO_ENABLED = "custom_logo_enabled"
    private const val KEY_CUSTOM_ICON_PATH = "custom_icon_path"
    private const val KEY_ICON_SCALE = "icon_scale"
    private const val KEY_HYPER_MATERIAL_ENABLED = "hyper_material_enabled"
    private const val KEY_COLOR_PREFIX = "color_"

    private const val KEY_DISABLE_UPGRADE_TIPS = "disable_upgrade_tips"
    private const val KEY_HIDE_LAUNCHER_ICON = "hide_launcher_icon"
    private const val KEY_POWER_SAVE_STATIC_BG = "power_save_static_bg"
    private const val KEY_POWER_SAVE_LITE_DRAW = "power_save_lite_draw"
    private const val KEY_POWER_SAVE_TRIM_ON_HIDE = "power_save_trim_on_hide"
    private const val KEY_POWER_SAVE_REDUCE_UI_GLASS = "power_save_reduce_ui_glass"

    // 一、二梯队功能增强设置
    private const val KEY_FEATURE_INLINE_AUTOFILL = "feature_inline_autofill"
    private const val KEY_FEATURE_CUSTOM_HAPTIC = "feature_custom_haptic"
    private const val KEY_HAPTIC_USE_PRIMITIVES = "haptic_use_primitives"
    private const val KEY_HAPTIC_DURATION_MS = "haptic_duration_ms"
    private const val KEY_HAPTIC_AMPLITUDE = "haptic_amplitude"
    private const val KEY_HAPTIC_FUNC_MULTIPLIER = "haptic_func_multiplier"
    private const val KEY_FEATURE_CUSTOM_SOUND = "feature_custom_sound"
    private const val KEY_SOUND_PRESET = "sound_preset"
    private const val KEY_SOUND_VOLUME = "sound_volume"
    private const val KEY_SOUND_CUSTOM_BASE64 = "sound_custom_base64"
    private const val KEY_FEATURE_QUICK_EDIT_BAR = "feature_quick_edit_bar"
    private const val KEY_FEATURE_KEY_SWIPE = "feature_key_swipe"
    private const val KEY_KEY_SWIPE_SHOW_SILKSCREEN = "key_swipe_show_silkscreen"
    private const val KEY_KEY_SWIPE_BINDINGS_JSON = "key_swipe_bindings_json"
    private const val KEY_FEATURE_CLIPBOARD_ENHANCER = "feature_clipboard_enhancer"
    private const val KEY_CLIPBOARD_MAX_COUNT = "clipboard_max_count"
    private const val KEY_CUSTOM_PHRASES = "custom_phrases"

    // AI 灵感词与语音自动润色
    private const val KEY_AI_API_URL = "ai_api_url"
    private const val KEY_AI_API_KEY = "ai_api_key"
    private const val KEY_AI_MODEL = "ai_model"
    private const val KEY_AI_REASONING_EFFORT = "ai_reasoning_effort"
    private const val KEY_AI_INSPIRATION_ENABLED = "ai_inspiration_enabled"
    private const val KEY_AI_PRESETS_JSON = "ai_presets_json"
    private const val KEY_AI_VOICE_POLISH_ENABLED = "ai_voice_polish_enabled"
    private const val KEY_AI_VOICE_PROMPT = "ai_voice_prompt"
    private const val KEY_AI_CLIP_BACKUP = "ai_clip_backup"
    private const val KEY_AI_DEBUG_LOG_ENABLED = "ai_debug_log_enabled"
    private const val KEY_FEATURE_MIUI_BOTTOM_BAR = "feature_miui_bottom_bar"
    private const val KEY_FEATURE_PINYIN_EDIT = "feature_pinyin_edit"
    private const val KEY_FEATURE_GERMAN_UMLAUT = "feature_german_umlaut"
    private const val KEY_GERMAN_UMLAUT_ENGLISH_ONLY = "german_umlaut_english_only"
    private const val KEY_GERMAN_UMLAUT_SHOW_SILKSCREEN = "german_umlaut_show_silkscreen"

    const val DEFAULT_LIGHT_BG = 0xBDD4D4D4.toInt()
    const val DEFAULT_DARK_BG = 0x40000000
    const val DEFAULT_BLUR_RADIUS = 60
    const val DEFAULT_CORNER_RADIUS = 28
    const val MAX_CORNER_RADIUS = 56
    const val DEFAULT_KEY_CORNER_RADIUS = 10
    const val MAX_KEY_CORNER_RADIUS = 40
    const val DEFAULT_EDGE_HIGHLIGHT_ENABLED = true
    const val DEFAULT_EDGE_HIGHLIGHT_INTENSITY = 80
    const val DEFAULT_CANDIDATE_BG_ALPHA = 150
    const val DEFAULT_CANDIDATE_BG_CORNER = 14f
    const val MAX_CANDIDATE_BG_CORNER = 32
    const val DEFAULT_CANDIDATE_LEFT_MARGIN_DP = 6
    const val DEFAULT_CANDIDATE_PINYIN_MARGIN_DP = 20
    const val DEFAULT_TOOLBAR_ICON_BG_OPACITY = 150
    const val DEFAULT_ICON_SCALE = 1.0f
    const val MIN_ICON_SCALE = 0.6f
    const val MAX_ICON_SCALE = 1.4f

    private val colorIds = setOf(BACKGROUND_COLOR_ID) + DbAppearanceColorGroups.groups.map { it.id }
    private val settingsLock = Any()
    private val snapshotDirty = AtomicBoolean(true)
    private val changeListeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    private var cachedProfiles: Profiles? = null

    @Volatile
    private var hostContext: Context? = null

    @Volatile
    private var hostDarkModeProvider: (() -> Boolean?)? = null

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    private var remoteListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    data class Snapshot(
        val backgroundColor: Int,
        val blurRadius: Int,
        val cornerRadius: Int,
        val keyCornerRadius: Int,
        val smoothCorners: Boolean,
        val removeKeyShadow: Boolean,
        val removeKeyBorder: Boolean,
        val hideKeyBackground: Boolean = false,
        val edgeHighlightEnabled: Boolean,
        val edgeHighlightIntensity: Int,
        val useSfProFont: Boolean,
        val fontMode: String = if (useSfProFont) FONT_MODE_SF_PRO else FONT_MODE_DOUBAO,
        val useSfSymbols: Boolean,
        val blankSpaceKey: Boolean,
        val actionKeyIcon: Boolean,
        val candidateBgAlpha: Int,
        val candidateBgCorner: Float,
        val candidateLeftMarginDp: Int,
        val candidatePinyinMarginDp: Int,
        val toolbarIconBgOpacity: Int,
        val customLogoEnabled: Boolean,
        val customIconPath: String,
        val iconScale: Float,
        val appearanceColors: Map<String, Int>,
        val hyperMaterialEnabled: Boolean,
        val glassOverrides: GlassMaterialOverrides = GlassMaterialOverrides(),
        val followingColors: Set<String> = emptySet()
    ) {
        fun normalized(isDark: Boolean): Snapshot {
            val normalizedFontMode = when (fontMode) {
                FONT_MODE_SF_PRO, FONT_MODE_SYSTEM, FONT_MODE_DOUBAO -> fontMode
                else -> if (useSfProFont) FONT_MODE_SF_PRO else FONT_MODE_DOUBAO
            }
            return copy(
                blurRadius = blurRadius.coerceIn(0, 100),
                cornerRadius = cornerRadius.coerceIn(0, MAX_CORNER_RADIUS),
                keyCornerRadius = keyCornerRadius.coerceIn(0, MAX_KEY_CORNER_RADIUS),
                edgeHighlightIntensity = edgeHighlightIntensity.coerceIn(0, 200),
                useSfProFont = normalizedFontMode == FONT_MODE_SF_PRO,
                fontMode = normalizedFontMode,
                candidateBgAlpha = candidateBgAlpha.coerceIn(0, 255),
                candidateBgCorner = candidateBgCorner.coerceIn(0f, MAX_CANDIDATE_BG_CORNER.toFloat()),
                candidateLeftMarginDp = candidateLeftMarginDp.coerceIn(0, 48),
                candidatePinyinMarginDp = candidatePinyinMarginDp.coerceIn(0, 48),
                toolbarIconBgOpacity = toolbarIconBgOpacity.coerceIn(0, 255),
                iconScale = iconScale.coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE),
                appearanceColors = DbAppearanceColorGroups.groups.associate { group ->
                    group.id to (appearanceColors[group.id] ?: group.defaultColor(isDark))
                },
                followingColors = followingColors.filterTo(mutableSetOf()) { it in colorIds }
            )
        }
    }

    data class Profiles(
        val light: Snapshot,
        val dark: Snapshot,
        val disableUpgradeTips: Boolean = true,
        val hideLauncherIcon: Boolean = false,
        val powerSaveStaticBackground: Boolean = false,
        val powerSaveLiteDraw: Boolean = false,
        val powerSaveTrimOnHide: Boolean = false,
        val powerSaveReduceUiGlass: Boolean = false,
        val featureInlineAutofill: Boolean = false,
        val featureCustomHaptic: Boolean = false,
        val hapticUsePrimitives: Boolean = true,
        val hapticDurationMs: Int = 12,
        val hapticAmplitude: Int = 140,
        val hapticFuncMultiplier: Float = 1.25f,
        val featureCustomSound: Boolean = false,
        val soundPreset: String = "clicky",
        val soundVolume: Int = 70,
        val soundCustomBase64: String = "",
        val featureQuickEditBar: Boolean = false,
        val featureKeySwipe: Boolean = false,
        val keySwipeShowSilkscreen: Boolean = true,
        val keySwipeBindingsJson: String = DbKeySwipeConfig.encode(DbKeySwipeConfig.classicEfficiencyPreset()),
        val featureClipboardEnhancer: Boolean = false,
        val clipboardMaxCount: Int = 100,
        val customPhrases: String = "",
        val aiApiUrl: String = DbAiClient.DEFAULT_API_URL,
        val aiApiKey: String = "",
        val aiModel: String = DbAiClient.DEFAULT_MODEL,
        val aiReasoningEffort: String = "",
        val aiInspirationEnabled: Boolean = true,
        val aiPresetsJson: String = DbAiPresetStore.encode(DbAiPresetStore.defaultPresets()),
        val aiVoicePolishEnabled: Boolean = false,
        val aiVoicePrompt: String = DbAiClient.DEFAULT_VOICE_PROMPT,
        val aiClipBackup: Boolean = true,
        val aiDebugLogEnabled: Boolean = false,
        val featureMiuiBottomBar: Boolean = false,
        val featurePinyinEdit: Boolean = true,
        val featureGermanUmlaut: Boolean = false,
        val germanUmlautEnglishOnly: Boolean = false,
        val germanUmlautShowSilkscreen: Boolean = true
    ) {
        private val resolvedLight by lazy { resolveProfile(light, dark, isDark = false) }
        private val resolvedDark by lazy { resolveProfile(dark, light, isDark = true) }

        fun profile(isDark: Boolean): Snapshot = if (isDark) resolvedDark else resolvedLight

        fun normalized(): Profiles {
            val nLight = light.normalized(false)
            val nDark = dark.normalized(true)
            val lightFollowing = nLight.followingColors.filterTo(mutableSetOf()) { id ->
                id !in nDark.followingColors
            }
            return copy(
                light = nLight.copy(followingColors = lightFollowing),
                dark = nDark,
                hapticDurationMs = hapticDurationMs.coerceIn(1, 50),
                hapticAmplitude = hapticAmplitude.coerceIn(1, 255),
                hapticFuncMultiplier = hapticFuncMultiplier.coerceIn(0.5f, 2.0f),
                soundVolume = soundVolume.coerceIn(0, 100),
                clipboardMaxCount = clipboardMaxCount.coerceIn(20, 500)
            )
        }
    }

    private fun resolveProfile(own: Snapshot, opposite: Snapshot, isDark: Boolean): Snapshot {
        val following = own.followingColors.filterTo(mutableSetOf()) { id ->
            id in colorIds && (isDark || id !in opposite.followingColors)
        }
        if (following.isEmpty()) {
            return if (own.followingColors.isEmpty()) own else own.copy(followingColors = emptySet())
        }
        val colors = if (following.any { it != BACKGROUND_COLOR_ID }) {
            DbAppearanceColorGroups.groups.associate { group ->
                val color = if (group.id in following) {
                    opposite.appearanceColors[group.id] ?: group.defaultColor(!isDark)
                } else {
                    own.appearanceColors[group.id]
                }
                group.id to (color ?: group.defaultColor(isDark))
            }
        } else own.appearanceColors
        return own.copy(
            backgroundColor = if (BACKGROUND_COLOR_ID in following) opposite.backgroundColor else own.backgroundColor,
            appearanceColors = colors,
            followingColors = following
        )
    }

    fun attachHostContext(context: Context) {
        hostContext = context.applicationContext ?: context
    }

    fun attachRemotePreferences(prefs: SharedPreferences?) {
        if (prefs == null) return
        synchronized(settingsLock) {
            if (remotePrefs === prefs) return
            remoteListener?.let { old -> runCatching { remotePrefs?.unregisterOnSharedPreferenceChangeListener(old) } }
            remotePrefs = prefs
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                snapshotDirty.set(true)
                notifyListeners()
            }
            remoteListener = listener
            runCatching { prefs.registerOnSharedPreferenceChangeListener(listener) }
            snapshotDirty.set(true)
        }
        notifyListeners()
    }

    fun addChangeListener(listener: () -> Unit) {
        changeListeners.add(listener)
    }

    fun removeChangeListener(listener: () -> Unit) {
        changeListeners.remove(listener)
    }

    private fun notifyListeners() {
        changeListeners.forEach { runCatching(it) }
    }

    fun setHostDarkModeProvider(provider: (() -> Boolean?)?) {
        hostDarkModeProvider = provider
    }

    fun isHostDarkMode(resources: Resources? = null): Boolean {
        runCatching { hostDarkModeProvider?.invoke() }.getOrNull()?.let { return it }
        val config = (resources ?: hostContext?.resources)?.configuration ?: return false
        return config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }

    fun readProfilesXposed(): Profiles {
        if (!snapshotDirty.get()) cachedProfiles?.let { return it }
        return synchronized(settingsLock) {
            if (!snapshotDirty.get()) cachedProfiles?.let { return@synchronized it }
            val prefs = resolveReadablePreferences()
            val profiles = if (prefs != null) {
                runCatching { prefs.all.toProfiles() }
                    .onFailure { Log.e(it) }
                    .getOrElse { defaultProfiles() }
            } else {
                defaultProfiles()
            }
            cachedProfiles = profiles
            snapshotDirty.set(false)
            profiles
        }
    }

    fun readSnapshotXposed(resources: Resources? = null): Snapshot =
        readProfilesXposed().profile(isHostDarkMode(resources))

    fun readProfiles(context: Context): Profiles {
        val localPrefs = context.applicationContext.getSharedPreferences(PREF_GROUP, Context.MODE_PRIVATE)
        val source = if (ModuleRuntime.isEmbeddedMode) {
            localPrefs.all
        } else {
            val remote = remotePrefs
            when {
                remote != null && remote.all.isNotEmpty() -> remote.all
                else -> localPrefs.all
            }
        }
        return runCatching { source.toProfiles() }.getOrElse { defaultProfiles() }
    }

    fun save(context: Context, profiles: Profiles, remoteServicePrefs: SharedPreferences? = remotePrefs): Boolean {
        val normalized = profiles.normalized()
        val values = normalized.toPreferenceValues()
        val localPrefs = context.applicationContext.getSharedPreferences(PREF_GROUP, Context.MODE_PRIVATE)
        val localOk = writeMapToPrefs(localPrefs, values)
        val remoteOk = if (ModuleRuntime.isEmbeddedMode) {
            false
        } else {
            remoteServicePrefs?.let { writeMapToPrefs(it, values) } ?: false
        }
        synchronized(settingsLock) {
            cachedProfiles = normalized
            snapshotDirty.set(false)
        }
        notifyListeners()
        return localOk || remoteOk
    }

    fun syncLocalToRemoteIfNeeded(context: Context, remote: SharedPreferences) {
        attachRemotePreferences(remote)
        val localPrefs = context.applicationContext.getSharedPreferences(PREF_GROUP, Context.MODE_PRIVATE)
        if (remote.all.isEmpty() && localPrefs.all.isNotEmpty()) {
            writeMapToPrefs(remote, localPrefs.all.filterValues { it != null }.mapValues { it.value!! })
        } else if (remote.all.isNotEmpty()) {
            writeMapToPrefs(localPrefs, remote.all.filterValues { it != null }.mapValues { it.value!! })
        }
        snapshotDirty.set(true)
    }

    private fun resolveReadablePreferences(): SharedPreferences? {
        if (ModuleRuntime.isEmbeddedMode) {
            // 单包全内置模式：与豆包主进程同进程共享 SharedPreferences，零 IPC 直读
            return hostContext?.getSharedPreferences(PREF_GROUP, Context.MODE_PRIVATE)
        }
        remotePrefs?.let { return it }
        HookEnvironment.moduleOrNull()?.let { module ->
            runCatching { module.getRemotePreferences(PREF_GROUP) }.getOrNull()?.let { prefs ->
                attachRemotePreferences(prefs)
                return prefs
            }
        }
        val ctx = hostContext ?: return null
        if (ctx.packageName == MODULE_PACKAGE) {
            return ctx.getSharedPreferences(PREF_GROUP, Context.MODE_PRIVATE)
        }
        return null
    }

    private fun writeMapToPrefs(prefs: SharedPreferences, values: Map<String, Any>): Boolean = runCatching {
        val editor = prefs.edit()
        editor.clear()
        values.forEach { (key, value) ->
            when (value) {
                is Int -> editor.putInt(key, value)
                is Float -> editor.putFloat(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is String -> editor.putString(key, value)
            }
        }
        editor.commit()
    }.onFailure { Log.e(it) }.getOrDefault(false)

    fun Profiles.toPreferenceValues(): Map<String, Any> = buildMap {
        val norm = this@toPreferenceValues.normalized()
        put(KEY_PROFILES_VERSION, 1)
        put(KEY_DISABLE_UPGRADE_TIPS, norm.disableUpgradeTips)
        put(KEY_HIDE_LAUNCHER_ICON, norm.hideLauncherIcon)
        put(KEY_POWER_SAVE_STATIC_BG, norm.powerSaveStaticBackground)
        put(KEY_POWER_SAVE_LITE_DRAW, norm.powerSaveLiteDraw)
        put(KEY_POWER_SAVE_TRIM_ON_HIDE, norm.powerSaveTrimOnHide)
        put(KEY_POWER_SAVE_REDUCE_UI_GLASS, norm.powerSaveReduceUiGlass)
        put(KEY_FEATURE_INLINE_AUTOFILL, norm.featureInlineAutofill)
        put(KEY_FEATURE_CUSTOM_HAPTIC, norm.featureCustomHaptic)
        put(KEY_HAPTIC_USE_PRIMITIVES, norm.hapticUsePrimitives)
        put(KEY_HAPTIC_DURATION_MS, norm.hapticDurationMs)
        put(KEY_HAPTIC_AMPLITUDE, norm.hapticAmplitude)
        put(KEY_HAPTIC_FUNC_MULTIPLIER, norm.hapticFuncMultiplier)
        put(KEY_FEATURE_CUSTOM_SOUND, norm.featureCustomSound)
        put(KEY_SOUND_PRESET, norm.soundPreset)
        put(KEY_SOUND_VOLUME, norm.soundVolume)
        put(KEY_SOUND_CUSTOM_BASE64, norm.soundCustomBase64)
        put(KEY_FEATURE_QUICK_EDIT_BAR, norm.featureQuickEditBar)
        put(KEY_FEATURE_KEY_SWIPE, norm.featureKeySwipe)
        put(KEY_KEY_SWIPE_SHOW_SILKSCREEN, norm.keySwipeShowSilkscreen)
        put(KEY_KEY_SWIPE_BINDINGS_JSON, norm.keySwipeBindingsJson)
        put(KEY_FEATURE_CLIPBOARD_ENHANCER, norm.featureClipboardEnhancer)
        put(KEY_CLIPBOARD_MAX_COUNT, norm.clipboardMaxCount)
        put(KEY_CUSTOM_PHRASES, norm.customPhrases)
        put(KEY_AI_API_URL, norm.aiApiUrl)
        put(KEY_AI_API_KEY, norm.aiApiKey)
        put(KEY_AI_MODEL, norm.aiModel)
        put(KEY_AI_REASONING_EFFORT, norm.aiReasoningEffort)
        put(KEY_AI_INSPIRATION_ENABLED, norm.aiInspirationEnabled)
        put(KEY_AI_PRESETS_JSON, norm.aiPresetsJson)
        put(KEY_AI_VOICE_POLISH_ENABLED, norm.aiVoicePolishEnabled)
        put(KEY_AI_VOICE_PROMPT, norm.aiVoicePrompt)
        put(KEY_AI_CLIP_BACKUP, norm.aiClipBackup)
        put(KEY_AI_DEBUG_LOG_ENABLED, norm.aiDebugLogEnabled)
        put(KEY_FEATURE_MIUI_BOTTOM_BAR, norm.featureMiuiBottomBar)
        put(KEY_FEATURE_PINYIN_EDIT, norm.featurePinyinEdit)
        put(KEY_FEATURE_GERMAN_UMLAUT, norm.featureGermanUmlaut)
        put(KEY_GERMAN_UMLAUT_ENGLISH_ONLY, norm.germanUmlautEnglishOnly)
        put(KEY_GERMAN_UMLAUT_SHOW_SILKSCREEN, norm.germanUmlautShowSilkscreen)

        fun writeSnapshot(prefix: String, s: Snapshot) {
            fun p(k: String, v: Any) = put(prefix + k, v)
            p(BACKGROUND_COLOR_ID, s.backgroundColor)
            p(KEY_FOLLOWING_COLORS, s.followingColors.sorted().joinToString(","))
            p(KEY_BLUR_RADIUS, s.blurRadius)
            p(KEY_CORNER_RADIUS, s.cornerRadius)
            p(KEY_KEY_CORNER_RADIUS, s.keyCornerRadius)
            p(KEY_SMOOTH_CORNERS, s.smoothCorners)
            p(KEY_REMOVE_KEY_SHADOW, s.removeKeyShadow)
            p(KEY_REMOVE_KEY_BORDER, s.removeKeyBorder)
            p(KEY_HIDE_KEY_BACKGROUND, s.hideKeyBackground)
            p(KEY_EDGE_HIGHLIGHT_ENABLED, s.edgeHighlightEnabled)
            p(KEY_EDGE_HIGHLIGHT_INTENSITY, s.edgeHighlightIntensity)
            p(KEY_USE_SF_PRO_FONT, s.fontMode == FONT_MODE_SF_PRO)
            p(KEY_FONT_MODE, s.fontMode)
            p(KEY_USE_SF_SYMBOLS, s.useSfSymbols)
            p(KEY_BLANK_SPACE_KEY, s.blankSpaceKey)
            p(KEY_ACTION_KEY_ICON, s.actionKeyIcon)
            p(KEY_CANDIDATE_BG_ALPHA, s.candidateBgAlpha)
            p(KEY_CANDIDATE_BG_CORNER, s.candidateBgCorner)
            p(KEY_CANDIDATE_LEFT_MARGIN_DP, s.candidateLeftMarginDp)
            p(KEY_CANDIDATE_PINYIN_MARGIN_DP, s.candidatePinyinMarginDp)
            p(KEY_TOOLBAR_ICON_BG_OPACITY, s.toolbarIconBgOpacity)
            p(KEY_CUSTOM_LOGO_ENABLED, s.customLogoEnabled)
            p(KEY_CUSTOM_ICON_PATH, s.customIconPath)
            p(KEY_ICON_SCALE, s.iconScale)
            p(KEY_HYPER_MATERIAL_ENABLED, s.hyperMaterialEnabled)
            s.appearanceColors.forEach { (id, color) -> p(KEY_COLOR_PREFIX + id, color) }
            s.glassOverrides.glass?.let { list ->
                p("glass_params_count", list.size)
                list.forEachIndexed { idx, v -> p("glass_params_$idx", v) }
            }
            s.glassOverrides.bloom?.let { list ->
                p("glass_bloom_count", list.size)
                list.forEachIndexed { idx, v -> p("glass_bloom_$idx", v) }
            }
            s.glassOverrides.blurRadii?.let { radii ->
                p("glass_blur_small", radii[0])
                p("glass_blur_large", radii[1])
            }
            s.glassOverrides.materialType?.let { p("glass_material_type", it) }
        }

        writeSnapshot(LIGHT_PREFIX, norm.light)
        writeSnapshot(DARK_PREFIX, norm.dark)
    }

    fun Map<String, *>.toProfiles(): Profiles {
        if ((this[KEY_PROFILES_VERSION] as? Int ?: 0) < 1) return defaultProfiles()
        fun readSnapshot(isDark: Boolean): Snapshot {
            val prefix = if (isDark) DARK_PREFIX else LIGHT_PREFIX
            val m = entries.filter { it.key.startsWith(prefix) }
                .associate { it.key.removePrefix(prefix) to it.value }
                val rawUseSf = m[KEY_USE_SF_PRO_FONT] as? Boolean ?: true
                val rawFontMode = (m[KEY_FONT_MODE] as? String)?.takeIf {
                    it == FONT_MODE_SF_PRO || it == FONT_MODE_SYSTEM || it == FONT_MODE_DOUBAO
                } ?: if (rawUseSf) FONT_MODE_SF_PRO else FONT_MODE_DOUBAO
                return Snapshot(
                    backgroundColor = m[BACKGROUND_COLOR_ID] as? Int ?: if (isDark) DEFAULT_DARK_BG else DEFAULT_LIGHT_BG,
                    blurRadius = m[KEY_BLUR_RADIUS] as? Int ?: DEFAULT_BLUR_RADIUS,
                    cornerRadius = m[KEY_CORNER_RADIUS] as? Int ?: DEFAULT_CORNER_RADIUS,
                    keyCornerRadius = m[KEY_KEY_CORNER_RADIUS] as? Int ?: DEFAULT_KEY_CORNER_RADIUS,
                    smoothCorners = m[KEY_SMOOTH_CORNERS] as? Boolean ?: true,
                    removeKeyShadow = m[KEY_REMOVE_KEY_SHADOW] as? Boolean ?: true,
                    removeKeyBorder = m[KEY_REMOVE_KEY_BORDER] as? Boolean ?: true,
                    hideKeyBackground = m[KEY_HIDE_KEY_BACKGROUND] as? Boolean ?: false,
                    edgeHighlightEnabled = m[KEY_EDGE_HIGHLIGHT_ENABLED] as? Boolean ?: DEFAULT_EDGE_HIGHLIGHT_ENABLED,
                    edgeHighlightIntensity = m[KEY_EDGE_HIGHLIGHT_INTENSITY] as? Int ?: DEFAULT_EDGE_HIGHLIGHT_INTENSITY,
                    useSfProFont = rawFontMode == FONT_MODE_SF_PRO,
                    fontMode = rawFontMode,
                    useSfSymbols = m[KEY_USE_SF_SYMBOLS] as? Boolean ?: true,
                    blankSpaceKey = m[KEY_BLANK_SPACE_KEY] as? Boolean ?: true,
                    actionKeyIcon = m[KEY_ACTION_KEY_ICON] as? Boolean ?: true,
                    candidateBgAlpha = m[KEY_CANDIDATE_BG_ALPHA] as? Int ?: DEFAULT_CANDIDATE_BG_ALPHA,
                    candidateBgCorner = m[KEY_CANDIDATE_BG_CORNER] as? Float ?: DEFAULT_CANDIDATE_BG_CORNER,
                    candidateLeftMarginDp = m[KEY_CANDIDATE_LEFT_MARGIN_DP] as? Int ?: DEFAULT_CANDIDATE_LEFT_MARGIN_DP,
                    candidatePinyinMarginDp = m[KEY_CANDIDATE_PINYIN_MARGIN_DP] as? Int ?: DEFAULT_CANDIDATE_PINYIN_MARGIN_DP,
                    toolbarIconBgOpacity = m[KEY_TOOLBAR_ICON_BG_OPACITY] as? Int ?: DEFAULT_TOOLBAR_ICON_BG_OPACITY,
                    customLogoEnabled = m[KEY_CUSTOM_LOGO_ENABLED] as? Boolean ?: false,
                    customIconPath = m[KEY_CUSTOM_ICON_PATH] as? String ?: "",
                    iconScale = m[KEY_ICON_SCALE] as? Float ?: DEFAULT_ICON_SCALE,
                    appearanceColors = DbAppearanceColorGroups.groups.associate { group ->
                        group.id to (m[KEY_COLOR_PREFIX + group.id] as? Int ?: group.defaultColor(isDark))
                    },
                    hyperMaterialEnabled = m[KEY_HYPER_MATERIAL_ENABLED] as? Boolean ?: false,
                    glassOverrides = GlassMaterialOverrides.read(m),
                    followingColors = (m[KEY_FOLLOWING_COLORS] as? String).orEmpty()
                        .split(',').filter { it.isNotBlank() }.toSet()
                ).normalized(isDark)
        }
        return Profiles(
            light = readSnapshot(false),
            dark = readSnapshot(true),
            disableUpgradeTips = this[KEY_DISABLE_UPGRADE_TIPS] as? Boolean ?: true,
            hideLauncherIcon = this[KEY_HIDE_LAUNCHER_ICON] as? Boolean ?: false,
            powerSaveStaticBackground = this[KEY_POWER_SAVE_STATIC_BG] as? Boolean ?: false,
            powerSaveLiteDraw = this[KEY_POWER_SAVE_LITE_DRAW] as? Boolean ?: false,
            powerSaveTrimOnHide = this[KEY_POWER_SAVE_TRIM_ON_HIDE] as? Boolean ?: false,
            powerSaveReduceUiGlass = this[KEY_POWER_SAVE_REDUCE_UI_GLASS] as? Boolean ?: false,
            featureInlineAutofill = this[KEY_FEATURE_INLINE_AUTOFILL] as? Boolean ?: false,
            featureCustomHaptic = this[KEY_FEATURE_CUSTOM_HAPTIC] as? Boolean ?: false,
            hapticUsePrimitives = this[KEY_HAPTIC_USE_PRIMITIVES] as? Boolean ?: true,
            hapticDurationMs = (this[KEY_HAPTIC_DURATION_MS] as? Number)?.toInt() ?: 12,
            hapticAmplitude = (this[KEY_HAPTIC_AMPLITUDE] as? Number)?.toInt() ?: 140,
            hapticFuncMultiplier = (this[KEY_HAPTIC_FUNC_MULTIPLIER] as? Number)?.toFloat() ?: 1.25f,
            featureCustomSound = this[KEY_FEATURE_CUSTOM_SOUND] as? Boolean ?: false,
            soundPreset = this[KEY_SOUND_PRESET] as? String ?: "clicky",
            soundVolume = (this[KEY_SOUND_VOLUME] as? Number)?.toInt() ?: 70,
            soundCustomBase64 = this[KEY_SOUND_CUSTOM_BASE64] as? String ?: "",
            featureQuickEditBar = this[KEY_FEATURE_QUICK_EDIT_BAR] as? Boolean ?: false,
            featureKeySwipe = this[KEY_FEATURE_KEY_SWIPE] as? Boolean ?: false,
            keySwipeShowSilkscreen = this[KEY_KEY_SWIPE_SHOW_SILKSCREEN] as? Boolean ?: true,
            keySwipeBindingsJson = (this[KEY_KEY_SWIPE_BINDINGS_JSON] as? String)
                ?.takeIf { it.isNotBlank() }
                ?: DbKeySwipeConfig.encode(DbKeySwipeConfig.classicEfficiencyPreset()),
            featureClipboardEnhancer = this[KEY_FEATURE_CLIPBOARD_ENHANCER] as? Boolean ?: false,
            clipboardMaxCount = (this[KEY_CLIPBOARD_MAX_COUNT] as? Number)?.toInt() ?: 100,
            customPhrases = this[KEY_CUSTOM_PHRASES] as? String ?: "",
            aiApiUrl = (this[KEY_AI_API_URL] as? String)?.takeIf { it.isNotBlank() } ?: DbAiClient.DEFAULT_API_URL,
            aiApiKey = this[KEY_AI_API_KEY] as? String ?: "",
            aiModel = (this[KEY_AI_MODEL] as? String)?.takeIf { it.isNotBlank() } ?: DbAiClient.DEFAULT_MODEL,
            aiReasoningEffort = this[KEY_AI_REASONING_EFFORT] as? String ?: "",
            aiInspirationEnabled = this[KEY_AI_INSPIRATION_ENABLED] as? Boolean ?: true,
            aiPresetsJson = (this[KEY_AI_PRESETS_JSON] as? String)?.takeIf { it.isNotBlank() }
                ?: DbAiPresetStore.encode(DbAiPresetStore.defaultPresets()),
            aiVoicePolishEnabled = this[KEY_AI_VOICE_POLISH_ENABLED] as? Boolean ?: false,
            aiVoicePrompt = (this[KEY_AI_VOICE_PROMPT] as? String) ?: DbAiClient.DEFAULT_VOICE_PROMPT,
            aiClipBackup = this[KEY_AI_CLIP_BACKUP] as? Boolean ?: true,
            aiDebugLogEnabled = this[KEY_AI_DEBUG_LOG_ENABLED] as? Boolean ?: false,
            featureMiuiBottomBar = this[KEY_FEATURE_MIUI_BOTTOM_BAR] as? Boolean ?: false,
            featurePinyinEdit = this[KEY_FEATURE_PINYIN_EDIT] as? Boolean ?: true,
            featureGermanUmlaut = this[KEY_FEATURE_GERMAN_UMLAUT] as? Boolean ?: false,
            germanUmlautEnglishOnly = this[KEY_GERMAN_UMLAUT_ENGLISH_ONLY] as? Boolean ?: false,
            germanUmlautShowSilkscreen = this[KEY_GERMAN_UMLAUT_SHOW_SILKSCREEN] as? Boolean ?: true
        ).normalized()
    }

    fun defaultSnapshot(isDark: Boolean): Snapshot = Snapshot(
        backgroundColor = if (isDark) DEFAULT_DARK_BG else DEFAULT_LIGHT_BG,
        blurRadius = DEFAULT_BLUR_RADIUS,
        cornerRadius = DEFAULT_CORNER_RADIUS,
        keyCornerRadius = DEFAULT_KEY_CORNER_RADIUS,
        smoothCorners = true,
        removeKeyShadow = true,
        removeKeyBorder = true,
        hideKeyBackground = false,
        edgeHighlightEnabled = DEFAULT_EDGE_HIGHLIGHT_ENABLED,
        edgeHighlightIntensity = DEFAULT_EDGE_HIGHLIGHT_INTENSITY,
        useSfProFont = true,
        fontMode = FONT_MODE_SF_PRO,
        useSfSymbols = true,
        blankSpaceKey = true,
        actionKeyIcon = true,
        candidateBgAlpha = DEFAULT_CANDIDATE_BG_ALPHA,
        candidateBgCorner = DEFAULT_CANDIDATE_BG_CORNER,
        candidateLeftMarginDp = DEFAULT_CANDIDATE_LEFT_MARGIN_DP,
        candidatePinyinMarginDp = DEFAULT_CANDIDATE_PINYIN_MARGIN_DP,
        toolbarIconBgOpacity = DEFAULT_TOOLBAR_ICON_BG_OPACITY,
        customLogoEnabled = false,
        customIconPath = "",
        iconScale = DEFAULT_ICON_SCALE,
        appearanceColors = DbAppearanceColorGroups.defaultColors(isDark),
        hyperMaterialEnabled = false
    )

    fun defaultProfiles(): Profiles = Profiles(defaultSnapshot(false), defaultSnapshot(true))

    /** 全量配置 + 常用语导出为结构化 JSON 备份字符串（零外部依赖，兼容全平台）。 */
    fun exportJson(profiles: Profiles): String {
        val values = profiles.toPreferenceValues()
        val sb = StringBuilder("{\n  \"dbtype_backup_version\": 1,\n  \"entries\": {\n")
        val entries = values.entries.sortedBy { it.key }
        entries.forEachIndexed { idx, (k, v) ->
            val typeTag = when (v) {
                is Boolean -> "b"
                is Int -> "i"
                is Float -> "f"
                else -> "s"
            }
            val encodedVal = jsonEscape(v.toString())
            sb.append("    \"").append(jsonEscape(k)).append("\": {\"t\":\"").append(typeTag).append("\",\"v\":\"").append(encodedVal).append("\"}")
            if (idx < entries.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  }\n}")
        return sb.toString()
    }

    /** 解析 JSON 备份并还原为 Profiles，失败返回 null。 */
    fun importJson(json: String): Profiles? = runCatching {
        val entryRegex = Regex(""""((?:\\.|[^"\\])*)"\s*:\s*\{\s*"t"\s*:\s*"([bifs])"\s*,\s*"v"\s*:\s*"((?:\\.|[^"\\])*)"\s*\}""")
        val map = LinkedHashMap<String, Any>()
        entryRegex.findAll(json).forEach { m ->
            val k = jsonUnescape(m.groupValues[1])
            val t = m.groupValues[2]
            val rawV = jsonUnescape(m.groupValues[3])
            val typed: Any? = when (t) {
                "b" -> rawV.toBooleanStrictOrNull()
                "i" -> rawV.toIntOrNull()
                "f" -> rawV.toFloatOrNull()
                "s" -> rawV
                else -> null
            }
            if (typed != null) map[k] = typed
        }
        if ((map[KEY_PROFILES_VERSION] as? Int ?: 0) < 1) return null
        map.toProfiles()
    }.getOrNull()

    private fun jsonEscape(s: String): String = buildString(s.length + 8) {
        s.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun jsonUnescape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> { append('\\'); i += 2 }
                    '"' -> { append('"'); i += 2 }
                    'n' -> { append('\n'); i += 2 }
                    'r' -> { append('\r'); i += 2 }
                    't' -> { append('\t'); i += 2 }
                    else -> { append(ch); i++ }
                }
            } else {
                append(ch)
                i++
            }
        }
    }

    fun prepareForHotReload() {
        synchronized(settingsLock) {
            remoteListener?.let { listener ->
                runCatching { remotePrefs?.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            remoteListener = null
            remotePrefs = null
            hostContext = null
            hostDarkModeProvider = null
            cachedProfiles = null
            snapshotDirty.set(true)
        }
        changeListeners.clear()
    }
}
