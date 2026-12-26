package com.zhengnan.dbtype

import com.zhengnan.dbtype.ai.AiPreset
import com.zhengnan.dbtype.ai.DbAiClient
import com.zhengnan.dbtype.ai.DbAiPresetStore
import com.zhengnan.dbtype.dict.DbDictParser
import com.zhengnan.dbtype.dict.DbDictStore
import com.zhengnan.dbtype.dict.DictPack
import com.zhengnan.dbtype.graphics.DbLogoDrawable
import com.zhengnan.dbtype.graphics.SvgPathImporter
import com.zhengnan.dbtype.graphics.SvgPathNormalizer
import com.zhengnan.dbtype.hook.DbGermanUmlaut
import com.zhengnan.dbtype.hook.DbKeyboardDrawClassifier
import com.zhengnan.dbtype.hook.DbPinyinEditHooks
import com.zhengnan.dbtype.hook.DbSoundHooks
import com.zhengnan.dbtype.hook.DoubaoFillRole
import com.zhengnan.dbtype.hook.DoubaoKeyGlyph
import com.zhengnan.dbtype.settings.BACKGROUND_COLOR_ID
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.DbKeySwipeConfig
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.DbTypeSettings.toPreferenceValues
import com.zhengnan.dbtype.settings.DbTypeSettings.toProfiles
import com.zhengnan.dbtype.settings.FONT_MODE_DOUBAO
import com.zhengnan.dbtype.settings.FONT_MODE_SF_PRO
import com.zhengnan.dbtype.settings.FONT_MODE_SYSTEM
import com.zhengnan.dbtype.settings.FUNC_KEY_COLOR_ID
import com.zhengnan.dbtype.settings.KEY_COLOR_ID
import com.zhengnan.dbtype.settings.KeySwipeBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DbTypeUnitTest {

    @Test
    fun settingsRoundtripClampingAndIndependentProfiles() {
        val base = DbTypeSettings.defaultProfiles()
        val customLight = base.light.copy(
            backgroundColor = 0x99ABCDEF.toInt(),
            blurRadius = 150, // 超出上限应被 clamp 到 100
            cornerRadius = -5, // 低于下限应被 clamp 到 0
            keyCornerRadius = 99, // 应被 clamp 到 MAX_KEY_CORNER_RADIUS (40)
            edgeHighlightIntensity = 300, // 应被 clamp 到 200
            candidateBgAlpha = -10, // 应被 clamp 到 0
            iconScale = 3.0f, // 应被 clamp 到 MAX_ICON_SCALE (1.4f)
            customLogoEnabled = true,
            customIconPath = "M0 0L10 10Z",
            hideKeyBackground = true,
            appearanceColors = base.light.appearanceColors + (BRAND_COLOR_ID to 0xFFFB7299.toInt())
        )
        val customDark = base.dark.copy(
            backgroundColor = 0x80112233.toInt(),
            blurRadius = 42,
            appearanceColors = base.dark.appearanceColors + (KEY_COLOR_ID to 0x33445566)
        )
        val profiles = base.copy(
            light = customLight,
            dark = customDark,
            disableUpgradeTips = false,
            hideLauncherIcon = true,
            powerSaveStaticBackground = true,
            powerSaveLiteDraw = true,
            powerSaveTrimOnHide = false,
            powerSaveReduceUiGlass = true
        )

        // 默认节能开关应当全部关闭以保留满血视效
        assertFalse(base.powerSaveStaticBackground)
        assertFalse(base.powerSaveLiteDraw)
        assertFalse(base.powerSaveTrimOnHide)
        assertFalse(base.powerSaveReduceUiGlass)

        val serialized = profiles.toPreferenceValues()
        val restored = serialized.toProfiles()

        assertFalse(restored.disableUpgradeTips)
        assertTrue(restored.hideLauncherIcon)
        assertTrue(restored.powerSaveStaticBackground)
        assertTrue(restored.powerSaveLiteDraw)
        assertFalse(restored.powerSaveTrimOnHide)
        assertTrue(restored.powerSaveReduceUiGlass)

        val light = restored.profile(isDark = false)
        val dark = restored.profile(isDark = true)

        assertEquals(0x99ABCDEF.toInt(), light.backgroundColor)
        assertEquals(100, light.blurRadius)
        assertEquals(0, light.cornerRadius)
        assertEquals(DbTypeSettings.MAX_KEY_CORNER_RADIUS, light.keyCornerRadius)
        assertEquals(200, light.edgeHighlightIntensity)
        assertEquals(0, light.candidateBgAlpha)
        assertEquals(DbTypeSettings.MAX_ICON_SCALE, light.iconScale, 0.0001f)
        assertTrue(light.customLogoEnabled)
        assertEquals("M0 0L10 10Z", light.customIconPath)
        assertTrue(light.hideKeyBackground)
        assertFalse(dark.hideKeyBackground)
        assertEquals(0xFFFB7299.toInt(), light.appearanceColors[BRAND_COLOR_ID])

        // 深浅配置互不干扰
        assertEquals(0x80112233.toInt(), dark.backgroundColor)
        assertEquals(42, dark.blurRadius)
        assertEquals(0x33445566, dark.appearanceColors[KEY_COLOR_ID])
        assertEquals(DbTypeSettings.defaultSnapshot(true).appearanceColors[BRAND_COLOR_ID], dark.appearanceColors[BRAND_COLOR_ID])
    }

    @Test
    fun settingsFollowingColorsDeduplicationAndResolution() {
        val base = DbTypeSettings.defaultProfiles()
        // 若浅深同时勾选了同一跟随 ID，normalized 应保留深色跟随浅色，剔除浅色侧冲突项防止死循环
        val light = base.light.copy(
            backgroundColor = 0xAA123456.toInt(),
            appearanceColors = base.light.appearanceColors + (BRAND_COLOR_ID to 0xFFFF5500.toInt()),
            followingColors = setOf(BRAND_COLOR_ID, KEY_COLOR_ID, "unknown_id")
        )
        val dark = base.dark.copy(
            backgroundColor = 0xCC000000.toInt(),
            appearanceColors = base.dark.appearanceColors + (KEY_COLOR_ID to 0x44FFFFFF),
            followingColors = setOf(BRAND_COLOR_ID, BACKGROUND_COLOR_ID)
        )
        val normalized = base.copy(light = light, dark = dark).normalized()
        val resolvedLight = normalized.profile(isDark = false)
        val resolvedDark = normalized.profile(isDark = true)

        assertFalse(BRAND_COLOR_ID in resolvedLight.followingColors)
        assertTrue(KEY_COLOR_ID in resolvedLight.followingColors)
        assertEquals(0x44FFFFFF, resolvedLight.appearanceColors[KEY_COLOR_ID])

        assertTrue(BRAND_COLOR_ID in resolvedDark.followingColors)
        assertTrue(BACKGROUND_COLOR_ID in resolvedDark.followingColors)
        assertEquals(0xFFFF5500.toInt(), resolvedDark.appearanceColors[BRAND_COLOR_ID])
        assertEquals(0xAA123456.toInt(), resolvedDark.backgroundColor)
    }

    @Test
    fun keyboardDrawClassifierFillRoles() {
        // 小尺寸或全屏底图必须忽略
        assertEquals(
            DoubaoFillRole.Ignore,
            DbKeyboardDrawClassifier.classifyFill(0xFFFFFFFF.toInt(), 12, 12, 1080, 900, isDark = false)
        )
        assertEquals(
            DoubaoFillRole.Ignore,
            DbKeyboardDrawClassifier.classifyFill(0xFFFFFFFF.toInt(), 1080, 800, 1080, 900, isDark = false)
        )

        // 浅色普通键、功能键、按压态、品牌键
        assertEquals(
            DoubaoFillRole.NormalKey,
            DbKeyboardDrawClassifier.classifyFill(0xFFFFFFFF.toInt(), 92, 120, 1080, 900, isDark = false)
        )
        assertEquals(
            DoubaoFillRole.FuncKey,
            DbKeyboardDrawClassifier.classifyFill(0xFFBDC2C8.toInt(), 130, 120, 1080, 900, isDark = false)
        )
        assertEquals(
            DoubaoFillRole.PressedKey,
            DbKeyboardDrawClassifier.classifyFill(0x28000000, 92, 120, 1080, 900, isDark = false)
        )
        assertEquals(
            DoubaoFillRole.BrandActionKey,
            DbKeyboardDrawClassifier.classifyFill(0xFF4F84FF.toInt(), 180, 120, 1080, 900, isDark = false)
        )

        // 深色普通键、功能键、品牌键
        assertEquals(
            DoubaoFillRole.NormalKey,
            DbKeyboardDrawClassifier.classifyFill(0x47FFFFFF, 92, 120, 1080, 900, isDark = true)
        )
        assertEquals(
            DoubaoFillRole.FuncKey,
            DbKeyboardDrawClassifier.classifyFill(0x14FFFFFF, 130, 120, 1080, 900, isDark = true)
        )
        assertEquals(
            DoubaoFillRole.BrandActionKey,
            DbKeyboardDrawClassifier.classifyFill(0xFF66BFFF.toInt(), 180, 120, 1080, 900, isDark = true)
        )
    }

    @Test
    fun keyboardDrawClassifierGlyphResolution() {
        // SF Symbols PUA 码点映射
        assertEquals(
            DoubaoKeyGlyph.Symbol("delete.left", 1.0f),
            DbKeyboardDrawClassifier.resolveGlyph("\uE30B", isIconFont = true, isActionArea = false, useSfSymbols = true, blankSpaceKey = true, actionKeyIcon = true)
        )
        assertEquals(
            DoubaoKeyGlyph.Symbol("shift.fill", 1.05f),
            DbKeyboardDrawClassifier.resolveGlyph("\uE30E", isIconFont = true, isActionArea = false, useSfSymbols = true, blankSpaceKey = true, actionKeyIcon = true)
        )
        // 空白空格隐藏图标
        assertEquals(
            DoubaoKeyGlyph.Blank,
            DbKeyboardDrawClassifier.resolveGlyph("\uE368", isIconFont = true, isActionArea = false, useSfSymbols = true, blankSpaceKey = true, actionKeyIcon = true)
        )
        // 动作键文本映射（仅右下角动作区生效）
        assertEquals(
            DoubaoKeyGlyph.Symbol("magnifyingglass", 0.95f),
            DbKeyboardDrawClassifier.resolveGlyph("搜索", isIconFont = false, isActionArea = true, useSfSymbols = true, blankSpaceKey = true, actionKeyIcon = true)
        )
        assertNull(
            DbKeyboardDrawClassifier.resolveGlyph("搜索", isIconFont = false, isActionArea = false, useSfSymbols = true, blankSpaceKey = true, actionKeyIcon = true)
        )
        // 中英/笔画复合字形一律保留原字形，不替换 SF Symbols
        listOf("\uE358", "\uE359", "\uE360", "\uE361", "\uE39E").forEach { glyph ->
            assertNull(
                DbKeyboardDrawClassifier.resolveGlyph(glyph, isIconFont = true, isActionArea = false, useSfSymbols = true, blankSpaceKey = true, actionKeyIcon = true)
            )
        }
        // 品牌强调蓝检测与排除
        assertTrue(DbKeyboardDrawClassifier.isBrandBlueColor(0xFF4F84FF.toInt()))
        assertTrue(DbKeyboardDrawClassifier.isBrandBlueColor(0xF24F84FF.toInt()))
        assertTrue(DbKeyboardDrawClassifier.isBrandBlueColor(0xFF3051F2.toInt()))
        assertTrue(DbKeyboardDrawClassifier.isBrandBlueColor(0xFF66BFFF.toInt()))
        assertFalse(DbKeyboardDrawClassifier.isBrandBlueColor(0xFF888888.toInt()))
        assertFalse(DbKeyboardDrawClassifier.isBrandBlueColor(0xFFFFFFFF.toInt()))
        assertFalse(DbKeyboardDrawClassifier.isBrandBlueColor(0xFF000000.toInt()))
        assertFalse(DbKeyboardDrawClassifier.isBrandBlueColor(0xFFFF9500.toInt()))
    }

    @Test
    fun svgNormalizerAndImporterSafety() {
        assertEquals("", SvgPathNormalizer.normalize(""))
        assertEquals("M10 20L30 40Z", SvgPathNormalizer.normalize("M10,20L30,40Z"))
        // Compact arc flag separation: A rx ry rotation large-arc sweep x y
        assertEquals("M0 0A10 10 0 1 0 20 20", SvgPathNormalizer.normalize("M0,0A10,10 0 10 20,20"))

        assertTrue(SvgPathImporter.extractPaths("").isEmpty())
        assertTrue(SvgPathImporter.extractPaths("<invalid>xml").isEmpty())
    }

    @Test
    fun miuiBottomInsetCompensationContract() {
        val comp = MiuiBottomInsetCompensation()
        val normalSpacer = MiuiFullscreenSpacerLayout(height = 0, weight = 0f)

        // 不符条件时无动作
        assertEquals(
            MiuiBottomInsetUpdate.NO_CHANGE,
            comp.reconcile(eligible = false, navigationInset = 60, paddingBottom = 60, spacerLayout = normalSpacer, useFlexibleSpacer = true)
        )
        assertFalse(comp.hasAdjustedPadding)

        // 符合条件且 paddingBottom == navigationInset：清零 padding 并启用弹性 spacer
        val apply = comp.reconcile(eligible = true, navigationInset = 60, paddingBottom = 60, spacerLayout = normalSpacer, useFlexibleSpacer = true)
        assertEquals(0, apply.paddingBottom)
        assertEquals(MiuiFullscreenSpacerLayout(0, 1f), apply.spacerLayout)
        assertTrue(comp.hasAdjustedPadding)

        // 宿主中途自己改写了 paddingBottom（!= 0），应当释放并放弃接管 (relinquish)
        val relinquished = comp.reconcile(eligible = true, navigationInset = 60, paddingBottom = 24, spacerLayout = MiuiFullscreenSpacerLayout(0, 1f), useFlexibleSpacer = true)
        assertEquals(normalSpacer, relinquished.spacerLayout)
        assertFalse(comp.hasAdjustedPadding)

        // relinquish 后后续即使条件再次满足也不应再强改宿主布局
        assertEquals(
            MiuiBottomInsetUpdate.NO_CHANGE,
            comp.reconcile(eligible = true, navigationInset = 60, paddingBottom = 60, spacerLayout = normalSpacer, useFlexibleSpacer = true)
        )
    }

    @Test
    fun presetIconPathsNormalizeCleanly() {
        val presets = listOf(
            "M12 2L14.6 9.4L22 12L14.6 14.6L12 22L9.4 14.6L2 12L9.4 9.4Z",
            "M7 8a2.2 2.6 0 1 0 4.4 0a2.2 2.6 0 1 0 -4.4 0ZM12.6 8a2.2 2.6 0 1 0 4.4 0a2.2 2.6 0 1 0 -4.4 0ZM3.2 12.2a1.8 2.2 0 1 0 3.6 0a1.8 2.2 0 1 0 -3.6 0ZM17.2 12.2a1.8 2.2 0 1 0 3.6 0a1.8 2.2 0 1 0 -3.6 0ZM12 12.5C9.2 12.5 6.8 14.8 6.8 17.8C6.8 19.6 8.2 20.8 9.8 20.8C10.8 20.8 11.4 20.4 12 20.4C12.6 20.4 13.2 20.8 14.2 20.8C15.8 20.8 17.2 19.6 17.2 17.8C17.2 14.8 14.8 12.5 12 12.5Z",
            "M13 2L4.5 13.5H11.5L10.5 22L19.5 10.5H12.5Z",
            "M12 21.35L10.55 20.03C5.4 15.36 2 12.27 2 8.5C2 5.41 4.42 3 7.5 3C9.24 3 10.91 3.81 12 5.08C13.09 3.81 14.76 3 16.5 3C19.58 3 22 5.41 22 8.5C22 12.27 18.6 15.36 13.45 20.03L12 21.35Z"
        )
        presets.forEach { raw ->
            val normalized = SvgPathNormalizer.normalize(raw)
            assertTrue(normalized.startsWith("M"))
            assertTrue(normalized.endsWith("Z"))
        }
    }

    @Test
    fun mascotAndImagePayloadsSurviveSettingsRoundtrip() {
        val base = DbTypeSettings.defaultProfiles()
        val withMascot = base.copy(light = base.light.copy(customLogoEnabled = true, customIconPath = DbLogoDrawable.PRESET_MASCOT))
        val restoredMascot = withMascot.toPreferenceValues().toProfiles()
        assertEquals(DbLogoDrawable.PRESET_MASCOT, restoredMascot.light.customIconPath)

        val imgPayload = DbLogoDrawable.IMAGE_PREFIX + "iVBORw0KGgoAAAANSUhEUg=="
        val withImage = base.copy(dark = base.dark.copy(customLogoEnabled = true, customIconPath = imgPayload))
        val restoredImage = withImage.toPreferenceValues().toProfiles()
        assertEquals(imgPayload, restoredImage.dark.customIconPath)
    }

    @Test
    fun enhancedFeaturesJsonExportImportAndClamping() {
        val base = DbTypeSettings.defaultProfiles()
        val rich = base.copy(
            featureInlineAutofill = true,
            featureCustomHaptic = true,
            hapticUsePrimitives = false,
            hapticDurationMs = 999, // clamp -> 50
            hapticAmplitude = 300, // clamp -> 255
            hapticFuncMultiplier = 3.5f, // clamp -> 2.0f
            featureCustomSound = true,
            soundPreset = "droplet",
            soundVolume = 150, // clamp -> 100
            soundCustomBase64 = "UklGRg==",
            featureQuickEditBar = true,
            featureKeySwipe = true,
            keySwipeShowSilkscreen = false,
            keySwipeBindingsJson = DbKeySwipeConfig.encode(
                mapOf("C" to KeySwipeBinding(downAction = "action:copy", downLabel = "复", upAction = "text:\"hi\"", upLabel = "打招"))
            ),
            featureClipboardEnhancer = true,
            clipboardMaxCount = 9999, // clamp -> 500
            customPhrases = "你好，征南！\n第二行\"测试\"\\路径",
            aiApiUrl = "https://example.com/v1",
            aiApiKey = "sk-test",
            aiModel = "gpt-test",
            aiReasoningEffort = "low",
            aiInspirationEnabled = false,
            aiVoicePolishEnabled = true,
            aiVoicePrompt = "精简口语\n保持原意",
            aiClipBackup = false,
            aiDebugLogEnabled = true
        )
        val json = DbTypeSettings.exportJson(rich)
        val restored = DbTypeSettings.importJson(json)
        assertTrue(restored != null)
        requireNotNull(restored)
        assertTrue(restored.featureInlineAutofill)
        assertTrue(restored.featureCustomHaptic)
        assertFalse(restored.hapticUsePrimitives)
        assertEquals(50, restored.hapticDurationMs)
        assertEquals(255, restored.hapticAmplitude)
        assertEquals(2.0f, restored.hapticFuncMultiplier, 0.001f)
        assertTrue(restored.featureCustomSound)
        assertEquals("droplet", restored.soundPreset)
        assertEquals(100, restored.soundVolume)
        assertEquals("UklGRg==", restored.soundCustomBase64)
        assertTrue(restored.featureQuickEditBar)
        assertTrue(restored.featureKeySwipe)
        assertFalse(restored.keySwipeShowSilkscreen)
        val restoredBindings = DbKeySwipeConfig.decode(restored.keySwipeBindingsJson)
        assertEquals("action:copy", restoredBindings["C"]?.downAction)
        assertEquals("text:\"hi\"", restoredBindings["C"]?.upAction)
        assertTrue(restored.featureClipboardEnhancer)
        assertEquals(500, restored.clipboardMaxCount)
        assertEquals("你好，征南！\n第二行\"测试\"\\路径", restored.customPhrases)
        assertEquals("https://example.com/v1", restored.aiApiUrl)
        assertEquals("sk-test", restored.aiApiKey)
        assertEquals("gpt-test", restored.aiModel)
        assertEquals("low", restored.aiReasoningEffort)
        assertFalse(restored.aiInspirationEnabled)
        assertTrue(restored.aiVoicePolishEnabled)
        assertEquals("精简口语\n保持原意", restored.aiVoicePrompt)
        assertFalse(restored.aiClipBackup)
        assertTrue(restored.aiDebugLogEnabled)
    }

    @Test
    fun legacyBackupImportBackwardCompatible() {
        val legacyJson = """
            {
              "dbtype_backup_version": 1,
              "entries": {
                "profiles_version": {"t":"i","v":"1"},
                "feature_swipe_gestures": {"t":"b","v":"true"},
                "gesture_swipe_down": {"t":"s","v":"hide"}
              }
            }
        """.trimIndent()
        val imported = DbTypeSettings.importJson(legacyJson)
        assertTrue(imported != null)
        requireNotNull(imported)
        assertFalse(imported.featureKeySwipe)
        assertTrue(imported.keySwipeShowSilkscreen)
        assertEquals(DbAiClient.DEFAULT_API_URL, imported.aiApiUrl)
        assertTrue(DbKeySwipeConfig.decode(imported.keySwipeBindingsJson).isNotEmpty())
    }

    @Test
    fun keySwipeConfigPresetsRoundtripAndLabels() {
        val classic = DbKeySwipeConfig.classicEfficiencyPreset()
        assertTrue(classic.containsKey("C"))
        assertTrue(classic.containsKey("9_5"))
        val encoded = DbKeySwipeConfig.encode(classic)
        val decoded = DbKeySwipeConfig.decode(encoded)
        assertEquals(classic, decoded)

        assertEquals("复制", DbKeySwipeConfig.resolveSilkscreenLabel("action:copy", ""))
        assertEquals("复!", DbKeySwipeConfig.resolveSilkscreenLabel("action:copy", "复!"))
        assertEquals("http", DbKeySwipeConfig.resolveSilkscreenLabel("text:http://a.b", ""))
        assertEquals("9_7", DbKeySwipeConfig.match9KeyId("PQRS"))
        assertEquals("", DbKeySwipeConfig.resolveSilkscreenLabel("", "忽略"))
    }

    @Test
    fun aiClientAndPresetStoreContract() {
        assertEquals("https://api.example.com/v1/chat/completions", DbAiClient.buildEndpointUrl("https://api.example.com/v1/"))
        assertEquals("https://api.example.com/v1/chat/completions", DbAiClient.buildEndpointUrl("https://api.example.com/v1/chat/completions"))
        assertEquals("", DbAiClient.normalizeReasoningEffort("unknown"))
        assertEquals("high", DbAiClient.normalizeReasoningEffort("effort:HIGH"))

        val bodyNoEffort = DbAiClient.buildRequestBody("m1", "sys \"x\"", "user\nhi", "")
        assertFalse(bodyNoEffort.contains("reasoning_effort"))
        assertTrue(bodyNoEffort.contains("\"sys \\\"x\\\"\""))
        assertTrue(bodyNoEffort.contains("\"user\\nhi\""))

        val bodyWithEffort = DbAiClient.buildRequestBody("m1", "sys", "hi", "effort:low")
        assertTrue(bodyWithEffort.contains("\"reasoning_effort\":\"low\""))

        val respOk = """{"id":"1","choices":[{"message":{"role":"assistant","content":"  润色结果：\"你好\"\\n世界  "}}]}"""
        assertEquals("润色结果：\"你好\"\\n世界", DbAiClient.parseResponseContent(respOk).getOrNull())
        assertTrue(DbAiClient.parseResponseContent("""{"choices":[{"message":{"content":"  "}}]}""").isFailure)

        val p1 = DbAiClient.composeInspirationPrompt("原文", "润色：", "简短")
        assertTrue(p1 is DbAiClient.ComposedPrompt.Ready && p1.systemPrompt.contains("额外要求：【简短】"))
        val p2 = DbAiClient.composeInspirationPrompt("", "润色", "帮我写请假条")
        assertTrue(p2 is DbAiClient.ComposedPrompt.Hint)
        val p3 = DbAiClient.composeInspirationPrompt("", "", "帮我写请假条")
        assertTrue(p3 is DbAiClient.ComposedPrompt.Ready && p3.userContent == "帮我写请假条")
        val p4 = DbAiClient.composeInspirationPrompt("", "", "")
        assertTrue(p4 is DbAiClient.ComposedPrompt.Hint)

        val defaults = DbAiPresetStore.defaultPresets()
        assertEquals(6, defaults.size)
        val customPresets = defaults + AiPreset("极简", "缩短到\"十个字\"内", false)
        val decoded = DbAiPresetStore.decode(DbAiPresetStore.encode(customPresets))
        assertEquals(7, decoded.size)
        assertEquals("缩短到\"十个字\"内", decoded.last().prompt)
        assertFalse(decoded.last().enabled)
    }

    @Test
    fun synthesizedWavHeadersValid() {
        listOf("clicky", "linear", "droplet", "typewriter").forEach { preset ->
            val wav = DbSoundHooks.synthesizePresetWav(preset)
            assertTrue(wav.size > 44)
            assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
            assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
            assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        }
    }

    @Test
    fun bottomRightActionAndContrastingForeground() {
        // 26 键右下单行回车
        assertTrue(DbKeyboardDrawClassifier.isBottomRightActionRect(820, 620, 210, 140, 1080, 820))
        // 9 键右下跨两行大回车（top 约 50%，bottom 接近底部）
        assertTrue(DbKeyboardDrawClassifier.isBottomRightActionRect(850, 410, 210, 390, 1080, 820))
        // 排除 9 键第 2 行「重输」（top 25%..50%，bottom < 85%）和第 1 行退格
        assertFalse(DbKeyboardDrawClassifier.isBottomRightActionRect(850, 210, 210, 180, 1080, 820))
        assertFalse(DbKeyboardDrawClassifier.isBottomRightActionRect(850, 20, 210, 180, 1080, 820))
        assertFalse(DbKeyboardDrawClassifier.isBottomRightActionRect(20, 620, 210, 140, 1080, 820))
        assertFalse(DbKeyboardDrawClassifier.isBottomRightActionRect(820, 120, 210, 140, 1080, 820))

        // 深蓝/深紫背景 -> 亮白前景；亮黄背景 -> 深黑前景；半透明禁用态保留软透明度
        val onBlue = DbKeyboardDrawClassifier.contrastingActionForeground(0xFF0088FF.toInt(), 255)
        assertEquals(0xFFFFFFFF.toInt(), onBlue)
        val disabledOnBlue = DbKeyboardDrawClassifier.contrastingActionForeground(0xFF0088FF.toInt(), 76)
        assertEquals((185 shl 24) or 0x00FFFFFF, disabledOnBlue)
        val onBrightYellow = DbKeyboardDrawClassifier.contrastingActionForeground(0xFFFFFF66.toInt(), 255)
        assertEquals(0xFF1C1C1E.toInt(), onBrightYellow)
    }

    @Test
    fun borderlessModeHidesRegularKeysAndKeepsAnchors() {
        // 字母键与常规功能键（Shift、退格）隐藏底色
        assertTrue(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.NormalKey, 120, 40, 96, 120, 1080, 820
            )
        )
        assertTrue(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.FuncKey, 16, 420, 140, 120, 1080, 820
            )
        )
        assertTrue(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.FuncKey, 910, 420, 140, 120, 1080, 820
            )
        )
        // 空格键、左下 123、右下回车、品牌键与按压态必须保留
        assertFalse(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.NormalKey, 300, 620, 420, 140, 1080, 820
            )
        )
        assertFalse(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.FuncKey, 16, 620, 160, 140, 1080, 820
            )
        )
        assertFalse(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.FuncKey, 820, 620, 210, 140, 1080, 820
            )
        )
        assertFalse(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.BrandActionKey, 820, 620, 210, 140, 1080, 820
            )
        )
        assertFalse(
            DbKeyboardDrawClassifier.shouldHideKeyFillInBorderlessMode(
                DoubaoFillRole.PressedKey, 120, 40, 96, 120, 1080, 820
            )
        )
    }

    @Test
    fun dictParserSupportsTxtRimeAndScel() {
        // 1. 纯文本（注释 + 频次 + 拼音列 + 去重）
        val txt = """
            # comment
            // skip
            豆包输入法	900
            doubao	液体玻璃
            豆包输入法
            哈基米 120
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val parsedTxt = DbDictParser.parseBytes("my_words.txt", txt)
        assertEquals("TXT", parsedTxt.format)
        assertEquals(listOf("豆包输入法", "液体玻璃", "哈基米"), parsedTxt.words)

        // 2. Rime .dict.yaml
        val rime = """
            ---
            name: test_rime
            version: "1.0"
            ...
            # header done
            征南	zheng nan	100
            豆包插件	dou bao cha jian	50
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val parsedRime = DbDictParser.parseBytes("custom.dict.yaml", rime)
        assertEquals("RIME", parsedRime.format)
        assertEquals("test_rime", parsedRime.name)
        assertEquals(listOf("征南", "豆包插件"), parsedRime.words)

        // 3. 构造最小合法搜狗 .scel 二进制流
        val scel = java.io.ByteArrayOutputStream()
        val header = ByteArray(0x2628)
        byteArrayOf(0x40, 0x15, 0x00, 0x00, 0x44, 0x43, 0x53, 0x01).copyInto(header, 0)
        "测试细胞库".toByteArray(Charsets.UTF_16LE).copyInto(header, 0x0130)
        scel.write(header)

        fun writeLe16(v: Int) {
            scel.write(v and 0xFF)
            scel.write((v ushr 8) and 0xFF)
        }
        val pyBytes = byteArrayOf(0x01, 0x00, 0x02, 0x00)
        val w1 = "液体玻璃".toByteArray(Charsets.UTF_16LE)
        val w2 = "传说对决".toByteArray(Charsets.UTF_16LE)
        writeLe16(2) // sameCount
        writeLe16(pyBytes.size)
        scel.write(pyBytes)
        writeLe16(w1.size)
        scel.write(w1)
        writeLe16(4)
        scel.write(ByteArray(4))
        writeLe16(w2.size)
        scel.write(w2)
        writeLe16(4)
        scel.write(ByteArray(4))

        val parsedScel = DbDictParser.parseBytes("demo.scel", scel.toByteArray())
        assertEquals("SCEL", parsedScel.format)
        assertEquals("测试细胞库", parsedScel.name)
        assertEquals(listOf("液体玻璃", "传说对决"), parsedScel.words)

        // 4. DictStore JSON 往返测试
        val pack = DictPack("id_1", "我的词库", "TXT", listOf("第一行", "第二\"行\""), 123456L)
        val encoded = DbDictStore.encodeJson(listOf(pack))
        val decoded = DbDictStore.decodeJson(encoded)
        assertEquals(1, decoded.size)
        assertEquals("我的词库", decoded[0].name)
        assertEquals(listOf("第一行", "第二\"行\""), decoded[0].words)
    }

    @Test
    fun v140LetterMNotWhiteAndBottomRightActionGuard() {
        // 开启上滑符号后字母 M 下移踩进 0.72/0.70 区域时，仍不得被判定为右下角动作键文字
        assertFalse(
            DbKeyboardDrawClassifier.isBottomRightActionText(
                text = "M",
                left = 790,
                centerX = 835,
                centerY = 620,
                actionRect = null,
                viewWidth = 1080,
                viewHeight = 850
            )
        )
        assertFalse(
            DbKeyboardDrawClassifier.isBottomRightActionText(
                text = "m",
                left = 790,
                centerX = 835,
                centerY = 620,
                actionRect = null,
                viewWidth = 1080,
                viewHeight = 850
            )
        )
        // 右下角「搜索」「发送」应正确命中
        assertTrue(
            DbKeyboardDrawClassifier.isBottomRightActionText(
                text = "搜索",
                left = 860,
                centerX = 940,
                centerY = 750,
                actionRect = null,
                viewWidth = 1080,
                viewHeight = 850
            )
        )
    }

    @Test
    fun v140DictParserZipGbkAndBinaryRejection() {
        // 1. 构造含 .dict.yaml 与 .txt 的 .zip 包
        val zipOut = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("rime/sub.dict.yaml"))
            zos.write("---\nname: sub\n...\n征南输入\tzheng nan\t10\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("extra.txt"))
            zos.write("德语变音\n液态玻璃\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("ignored.bin"))
            zos.write(byteArrayOf(0x00, 0x01, 0x02, 0x03))
            zos.closeEntry()
        }
        val parsedZip = DbDictParser.parseBytes("rime-wanxiang-base.zip", zipOut.toByteArray())
        assertEquals("ZIP", parsedZip.format)
        assertEquals(listOf("征南输入", "德语变音", "液态玻璃"), parsedZip.words)

        // 2. 二进制文件必须被拒绝而非解析出乱码
        val junk = ByteArray(128) { i -> if (i % 5 == 0) 0 else (i and 0x7F).toByte() }
        val parsedBin = DbDictParser.parseBytes("unknown.txt", junk)
        assertEquals(DbDictParser.FORMAT_UNSUPPORTED_BINARY, parsedBin.format)
        assertTrue(parsedBin.words.isEmpty())

        // 3. GB18030 纯文本自动回退解码
        val gbkBytes = "豆包词库\n系统字体\n".toByteArray(java.nio.charset.Charset.forName("GB18030"))
        val parsedGbk = DbDictParser.parseBytes("legacy_gbk.txt", gbkBytes)
        assertEquals("TXT", parsedGbk.format)
        assertEquals(listOf("豆包词库", "系统字体"), parsedGbk.words)
    }

    @Test
    fun v140GermanUmlautAndPinyinOffsetAndNewSettings() {
        assertEquals("ä", DbGermanUmlaut.resolveChar("A", uppercase = false))
        assertEquals("Ä", DbGermanUmlaut.resolveChar("A", uppercase = true))
        assertEquals("ö", DbGermanUmlaut.resolveChar("O", uppercase = false))
        assertEquals("Ö", DbGermanUmlaut.resolveChar("O", uppercase = true))
        assertEquals("ü", DbGermanUmlaut.resolveChar("U", uppercase = false))
        assertEquals("Ü", DbGermanUmlaut.resolveChar("U", uppercase = true))
        assertEquals("ß", DbGermanUmlaut.resolveChar("S", uppercase = false))
        assertEquals("€", DbGermanUmlaut.resolveChar("E", uppercase = false))
        assertNull(DbGermanUmlaut.resolveChar("Q", uppercase = false))

        assertEquals(2, DbPinyinEditHooks.mapRawOffsetToPure("wo'zin'qing", 3))
        assertEquals(5, DbPinyinEditHooks.mapRawOffsetToPure("wo'zin'qing", 6))

        val base = DbTypeSettings.defaultProfiles()
        assertFalse(base.featureMiuiBottomBar)
        assertTrue(base.featurePinyinEdit)
        assertFalse(base.featureGermanUmlaut)

        val updated = base.copy(
            light = base.light.copy(fontMode = FONT_MODE_SYSTEM),
            dark = base.dark.copy(fontMode = FONT_MODE_DOUBAO),
            featureMiuiBottomBar = true,
            featurePinyinEdit = false,
            featureGermanUmlaut = true,
            germanUmlautEnglishOnly = true,
            germanUmlautShowSilkscreen = false
        )
        val restored = updated.toPreferenceValues().toProfiles()
        assertEquals(FONT_MODE_SYSTEM, restored.light.fontMode)
        assertFalse(restored.light.useSfProFont)
        assertEquals(FONT_MODE_DOUBAO, restored.dark.fontMode)
        assertTrue(restored.featureMiuiBottomBar)
        assertFalse(restored.featurePinyinEdit)
        assertTrue(restored.featureGermanUmlaut)
        assertTrue(restored.germanUmlautEnglishOnly)
        assertFalse(restored.germanUmlautShowSilkscreen)

        // 旧版仅有 use_sf_pro_font 的偏好也必须兼容
        val legacyMap = base.toPreferenceValues().toMutableMap()
        legacyMap.remove("light_font_mode")
        legacyMap["light_use_sf_pro_font"] = false
        legacyMap.remove("dark_font_mode")
        legacyMap["dark_use_sf_pro_font"] = true
        val fromLegacy = legacyMap.toProfiles()
        assertEquals(FONT_MODE_DOUBAO, fromLegacy.light.fontMode)
        assertEquals(FONT_MODE_SF_PRO, fromLegacy.dark.fontMode)
    }

    @Test
    fun pinyinCursorScrubFindsNearestCharBoundary() {
        val positions = floatArrayOf(0f, 10f, 20f, 30f, 40f)
        assertEquals(0, DbPinyinEditHooks.findNearestCursorIndex(-5f, positions))
        assertEquals(0, DbPinyinEditHooks.findNearestCursorIndex(4.9f, positions))
        assertEquals(1, DbPinyinEditHooks.findNearestCursorIndex(5.1f, positions))
        assertEquals(2, DbPinyinEditHooks.findNearestCursorIndex(22f, positions))
        assertEquals(4, DbPinyinEditHooks.findNearestCursorIndex(99f, positions))
        assertEquals(0, DbPinyinEditHooks.findNearestCursorIndex(10f, floatArrayOf()))
    }
}
