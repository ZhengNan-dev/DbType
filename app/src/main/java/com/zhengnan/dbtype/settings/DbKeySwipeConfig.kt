package com.zhengnan.dbtype.settings

/**
 * 单个键位的上下滑绑定配置。
 * action 约定：
 * - ""：无动作
 * - "text:<内容>"：直接上屏指定文本
 * - "action:<id>"：执行编辑/控制/面板动作（如 copy、paste、text_edit_panel、ai_panel）
 */
data class KeySwipeBinding(
    val downAction: String = "",
    val downLabel: String = "",
    val upAction: String = "",
    val upLabel: String = ""
) {
    fun hasAnyBinding(): Boolean = downAction.isNotBlank() || upAction.isNotBlank()
}

data class KeySwipeActionOption(
    val value: String,
    val displayName: String,
    val defaultSilkscreen: String
)

data class KeyCapSpec(
    val keyId: String,
    val label: String,
    val subHint: String = ""
)

/** 单键上下滑自定义配置：动作注册表、预设生成、轻量纯 Kotlin JSON 编解码与内存缓存。 */
object DbKeySwipeConfig {
    const val TEXT_PREFIX = "text:"
    const val ACTION_PREFIX = "action:"

    val KEY_26_ROWS: List<List<KeyCapSpec>> = listOf(
        listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P").map { KeyCapSpec(it, it) },
        listOf("A", "S", "D", "F", "G", "H", "J", "K", "L").map { KeyCapSpec(it, it) },
        listOf("Z", "X", "C", "V", "B", "N", "M").map { KeyCapSpec(it, it) }
    )

    val KEY_9_ROWS: List<List<KeyCapSpec>> = listOf(
        listOf(KeyCapSpec("9_1", "@#", "1"), KeyCapSpec("9_2", "ABC", "2"), KeyCapSpec("9_3", "DEF", "3")),
        listOf(KeyCapSpec("9_4", "GHI", "4"), KeyCapSpec("9_5", "JKL", "5"), KeyCapSpec("9_6", "MNO", "6")),
        listOf(KeyCapSpec("9_7", "PQRS", "7"), KeyCapSpec("9_8", "TUV", "8"), KeyCapSpec("9_9", "WXYZ", "9"))
    )

    val ACTION_OPTIONS: List<KeySwipeActionOption> = listOf(
        KeySwipeActionOption("", "无", ""),
        KeySwipeActionOption("action:cut", "剪切", "剪切"),
        KeySwipeActionOption("action:copy", "复制", "复制"),
        KeySwipeActionOption("action:paste", "粘贴", "粘贴"),
        KeySwipeActionOption("action:select_all", "全选", "全选"),
        KeySwipeActionOption("action:cut_all", "全剪切", "全剪"),
        KeySwipeActionOption("action:copy_all", "全复制", "全复"),
        KeySwipeActionOption("action:undo", "撤销", "撤销"),
        KeySwipeActionOption("action:redo", "重做", "重做"),
        KeySwipeActionOption("action:cursor_home", "移至段前", "段前"),
        KeySwipeActionOption("action:cursor_end", "移至段后", "段后"),
        KeySwipeActionOption("action:select_before", "选至段前", "选前"),
        KeySwipeActionOption("action:select_after", "选至段后", "选后"),
        KeySwipeActionOption("action:hide", "收起键盘", "收起"),
        KeySwipeActionOption("action:enter", "回车换行", "回车"),
        KeySwipeActionOption("action:clipboard", "剪贴板", "剪贴板"),
        KeySwipeActionOption("action:phrases", "常用语", "常用语"),
        KeySwipeActionOption("action:text_edit_panel", "文字编辑面板", "编辑"),
        KeySwipeActionOption("action:ai_panel", "AI 灵感面板", "灵感"),
        KeySwipeActionOption("action:dbtype_settings", "DbType 设置", "设置")
    )

    private val actionByValue = ACTION_OPTIONS.associateBy { it.value }
    private val key9TextMap = mapOf(
        "@#" to "9_1",
        "分词" to "9_1",
        "ABC" to "9_2",
        "DEF" to "9_3",
        "GHI" to "9_4",
        "JKL" to "9_5",
        "MNO" to "9_6",
        "PQRS" to "9_7",
        "TUV" to "9_8",
        "WXYZ" to "9_9"
    )

    @Volatile
    private var cachedJson: String? = null

    @Volatile
    private var cachedMap: Map<String, KeySwipeBinding> = emptyMap()

    fun getCachedBindings(json: String): Map<String, KeySwipeBinding> {
        if (json == cachedJson) return cachedMap
        val parsed = decode(json)
        cachedMap = parsed
        cachedJson = json
        return parsed
    }

    fun match9KeyId(rawText: String): String? =
        key9TextMap[rawText.trim().uppercase()]

    fun actionDisplayName(action: String): String {
        if (action.isBlank()) return "无"
        if (action.startsWith(TEXT_PREFIX)) {
            val content = action.removePrefix(TEXT_PREFIX)
            return if (content.isEmpty()) "无" else "文本「$content」"
        }
        return actionByValue[action]?.displayName ?: action.removePrefix(ACTION_PREFIX)
    }

    /** 计算键帽上显示的短丝印文字（自定义优先，最多 4 字）。 */
    fun resolveSilkscreenLabel(action: String, customLabel: String): String {
        if (action.isBlank()) return ""
        val custom = customLabel.trim()
        if (custom.isNotEmpty()) return custom.take(4)
        if (action.startsWith(TEXT_PREFIX)) {
            return action.removePrefix(TEXT_PREFIX).trim().take(4)
        }
        return actionByValue[action]?.defaultSilkscreen.orEmpty().take(4)
    }

    /** 经典效率预设（参考高频编辑快捷键布局，同时覆盖 26 键与 9 键下滑）。 */
    fun classicEfficiencyPreset(): Map<String, KeySwipeBinding> = linkedMapOf(
        // 26 键下滑
        "Q" to KeySwipeBinding(downAction = "text:http", downLabel = "http"),
        "W" to KeySwipeBinding(downAction = "text:www", downLabel = "www"),
        "E" to KeySwipeBinding(downAction = "text:.com", downLabel = ".com"),
        "Y" to KeySwipeBinding(downAction = "action:phrases", downLabel = "常用语"),
        "U" to KeySwipeBinding(downAction = "action:clipboard", downLabel = "剪贴板"),
        "I" to KeySwipeBinding(downAction = "action:select_before", downLabel = "选前"),
        "O" to KeySwipeBinding(downAction = "action:select_all", downLabel = "全选"),
        "P" to KeySwipeBinding(downAction = "action:select_after", downLabel = "选后"),
        "S" to KeySwipeBinding(downAction = "action:dbtype_settings", downLabel = "设置"),
        "F" to KeySwipeBinding(downAction = "action:text_edit_panel", downLabel = "编辑"),
        "G" to KeySwipeBinding(downAction = "action:cursor_home", downLabel = "段前"),
        "H" to KeySwipeBinding(downAction = "action:cursor_end", downLabel = "段后"),
        "J" to KeySwipeBinding(downAction = "action:hide", downLabel = "收起"),
        "K" to KeySwipeBinding(downAction = "action:ai_panel", downLabel = "灵感"),
        "L" to KeySwipeBinding(downAction = "action:undo", downLabel = "撤销"),
        "X" to KeySwipeBinding(downAction = "action:cut", downLabel = "剪切"),
        "C" to KeySwipeBinding(downAction = "action:copy", downLabel = "复制"),
        "V" to KeySwipeBinding(downAction = "action:paste", downLabel = "粘贴"),
        "B" to KeySwipeBinding(downAction = "action:cut_all", downLabel = "全剪"),
        "N" to KeySwipeBinding(downAction = "action:copy_all", downLabel = "全复"),
        "M" to KeySwipeBinding(downAction = "action:enter", downLabel = "回车"),
        // 9 键下滑
        "9_1" to KeySwipeBinding(downAction = "action:dbtype_settings", downLabel = "设置"),
        "9_2" to KeySwipeBinding(downAction = "action:clipboard", downLabel = "剪贴板"),
        "9_3" to KeySwipeBinding(downAction = "action:undo", downLabel = "撤销"),
        "9_4" to KeySwipeBinding(downAction = "action:select_all", downLabel = "全选"),
        "9_5" to KeySwipeBinding(downAction = "action:copy", downLabel = "复制"),
        "9_6" to KeySwipeBinding(downAction = "action:paste", downLabel = "粘贴"),
        "9_7" to KeySwipeBinding(downAction = "action:text_edit_panel", downLabel = "编辑"),
        "9_8" to KeySwipeBinding(downAction = "action:ai_panel", downLabel = "灵感"),
        "9_9" to KeySwipeBinding(downAction = "action:phrases", downLabel = "常用语")
    )

    /** 极简编辑预设（仅保留最核心的复制/粘贴/剪切/全选/撤销/编辑/AI 灵感）。 */
    fun cleanMinimalPreset(): Map<String, KeySwipeBinding> = linkedMapOf(
        "X" to KeySwipeBinding(downAction = "action:cut", downLabel = "剪切"),
        "C" to KeySwipeBinding(downAction = "action:copy", downLabel = "复制"),
        "V" to KeySwipeBinding(downAction = "action:paste", downLabel = "粘贴"),
        "O" to KeySwipeBinding(downAction = "action:select_all", downLabel = "全选"),
        "L" to KeySwipeBinding(downAction = "action:undo", downLabel = "撤销"),
        "F" to KeySwipeBinding(downAction = "action:text_edit_panel", downLabel = "编辑"),
        "K" to KeySwipeBinding(downAction = "action:ai_panel", downLabel = "灵感"),
        "9_4" to KeySwipeBinding(downAction = "action:select_all", downLabel = "全选"),
        "9_5" to KeySwipeBinding(downAction = "action:copy", downLabel = "复制"),
        "9_6" to KeySwipeBinding(downAction = "action:paste", downLabel = "粘贴"),
        "9_7" to KeySwipeBinding(downAction = "action:text_edit_panel", downLabel = "编辑"),
        "9_8" to KeySwipeBinding(downAction = "action:ai_panel", downLabel = "灵感")
    )

    fun emptyPreset(): Map<String, KeySwipeBinding> = emptyMap()

    fun encode(bindings: Map<String, KeySwipeBinding>): String {
        val clean = bindings.entries.filter { it.key.isNotBlank() && it.value.hasAnyBinding() }
            .sortedBy { it.key }
        if (clean.isEmpty()) return "{}"
        val sb = StringBuilder("{")
        clean.forEachIndexed { index, (keyId, b) ->
            if (index > 0) sb.append(',')
            sb.append('"').append(escape(keyId)).append("\":{")
            sb.append("\"da\":\"").append(escape(b.downAction)).append("\",")
            sb.append("\"dl\":\"").append(escape(b.downLabel.take(4))).append("\",")
            sb.append("\"ua\":\"").append(escape(b.upAction)).append("\",")
            sb.append("\"ul\":\"").append(escape(b.upLabel.take(4))).append("\"}")
        }
        sb.append('}')
        return sb.toString()
    }

    private val entryPattern = Regex(
        """"((?:\\.|[^"\\])*)"\s*:\s*\{\s*"da"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"dl"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"ua"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"ul"\s*:\s*"((?:\\.|[^"\\])*)"\s*\}"""
    )

    fun decode(json: String): Map<String, KeySwipeBinding> {
        if (json.isBlank() || json.trim() == "{}") return emptyMap()
        return runCatching {
            val map = LinkedHashMap<String, KeySwipeBinding>()
            entryPattern.findAll(json).forEach { m ->
                val keyId = unescape(m.groupValues[1])
                val b = KeySwipeBinding(
                    downAction = unescape(m.groupValues[2]),
                    downLabel = unescape(m.groupValues[3]).take(4),
                    upAction = unescape(m.groupValues[4]),
                    upLabel = unescape(m.groupValues[5]).take(4)
                )
                if (keyId.isNotBlank() && b.hasAnyBinding()) {
                    map[keyId] = b
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun escape(s: String): String = buildString(s.length + 4) {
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

    private fun unescape(s: String): String = buildString(s.length) {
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
}
