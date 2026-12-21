package com.zhengnan.dbtype.ai

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class AiPreset(
    val name: String,
    val prompt: String,
    val enabled: Boolean = true
)

/** AI 灵感词预设风格存储（纯 Kotlin 编解码，上限 12 条，零外部依赖）。 */
object DbAiPresetStore {
    const val MAX_PRESETS = 12
    const val MAX_NAME_LEN = 10
    const val MAX_PROMPT_LEN = 1024

    fun defaultPresets(): List<AiPreset> = listOf(
        AiPreset(
            name = "高情商",
            prompt = "请将以下内容改写得更加高情商、得体且让人舒服，保留核心意思。只输出改写后的最终文本，不要任何解释说明：",
            enabled = true
        ),
        AiPreset(
            name = "评价",
            prompt = "请根据以下内容生成一段自然真实、有重点的评价回复。只输出最终评价文本，不要任何解释说明：",
            enabled = true
        ),
        AiPreset(
            name = "润色",
            prompt = "请在保持原意的前提下，纠正错别字并优化润色文笔，使表达更流畅自然。只输出润色后的最终文本，不要任何解释说明：",
            enabled = true
        ),
        AiPreset(
            name = "扩写",
            prompt = "请在保持核心观点的基础上适当扩写以下内容，使其表达更丰满有说服力。只输出扩写后的最终文本，不要任何解释说明：",
            enabled = true
        ),
        AiPreset(
            name = "缩写",
            prompt = "请精简概括以下内容，去掉冗余表达并保留核心信息。只输出缩写后的最终文本，不要任何解释说明：",
            enabled = true
        ),
        AiPreset(
            name = "翻译",
            prompt = "请将以下内容进行自然地道的翻译（中文译为英文，非中文译为简体中文）。只输出翻译结果，不要任何解释说明：",
            enabled = true
        )
    )

    fun encode(presets: List<AiPreset>): String {
        val clean = presets
            .filter { it.name.isNotBlank() && it.prompt.isNotBlank() }
            .take(MAX_PRESETS)
            .map {
                it.copy(
                    name = it.name.trim().take(MAX_NAME_LEN),
                    prompt = it.prompt.trim().take(MAX_PROMPT_LEN)
                )
            }
        val sb = StringBuilder("[")
        clean.forEachIndexed { idx, p ->
            if (idx > 0) sb.append(',')
            sb.append("{\"n\":\"").append(DbAiJson.escape(p.name)).append("\",")
            sb.append("\"p\":\"").append(DbAiJson.escape(p.prompt)).append("\",")
            sb.append("\"o\":").append(if (p.enabled) "true" else "false").append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    private val presetRegex = Regex(
        """\{\s*"n"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"p"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"o"\s*:\s*(true|false)\s*\}"""
    )

    fun decode(json: String): List<AiPreset> {
        if (json.isBlank()) return defaultPresets()
        val parsed = runCatching {
            presetRegex.findAll(json).mapNotNull { m ->
                val name = DbAiJson.unescape(m.groupValues[1]).trim().take(MAX_NAME_LEN)
                val prompt = DbAiJson.unescape(m.groupValues[2]).trim().take(MAX_PROMPT_LEN)
                val enabled = m.groupValues[3] == "true"
                if (name.isEmpty() || prompt.isEmpty()) null else AiPreset(name, prompt, enabled)
            }.take(MAX_PRESETS).toList()
        }.getOrDefault(emptyList())
        return parsed.ifEmpty { defaultPresets() }
    }
}

/** 轻量纯 Kotlin JSON 编解码（避免 JUnit 下 org.json stub 报错，同时兼容所有 Android 版本）。 */
internal object DbAiJson {
    fun escape(s: String): String = buildString(s.length + 12) {
        s.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        append(String.format("\\u%04x", ch.code))
                    } else {
                        append(ch)
                    }
                }
            }
        }
    }

    fun unescape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (val next = s[i + 1]) {
                    '\\' -> { append('\\'); i += 2 }
                    '"' -> { append('"'); i += 2 }
                    '/' -> { append('/'); i += 2 }
                    'n' -> { append('\n'); i += 2 }
                    'r' -> { append('\r'); i += 2 }
                    't' -> { append('\t'); i += 2 }
                    'b' -> { append('\b'); i += 2 }
                    'f' -> { append('\u000C'); i += 2 }
                    'u' -> {
                        if (i + 5 < s.length) {
                            val hex = s.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        append(ch); i++
                    }
                    else -> { append(next); i += 2 }
                }
            } else {
                append(ch)
                i++
            }
        }
    }

    /** 从 OpenAI chat/completions 响应中提取 choices[0].message.content 字符串。 */
    fun extractFirstMessageContent(json: String): String? {
        val choicesIdx = json.indexOf("\"choices\"")
        if (choicesIdx < 0) return null
        val msgIdx = json.indexOf("\"message\"", choicesIdx)
        val searchFrom = if (msgIdx >= 0) msgIdx else choicesIdx
        val contentKeyIdx = json.indexOf("\"content\"", searchFrom)
        if (contentKeyIdx < 0) return null
        var i = contentKeyIdx + "\"content\"".length
        while (i < json.length && (json[i].isWhitespace() || json[i] == ':')) i++
        if (i >= json.length || json[i] != '"') return null
        i++
        val sb = StringBuilder()
        while (i < json.length) {
            val ch = json[i]
            if (ch == '\\' && i + 1 < json.length) {
                sb.append(ch).append(json[i + 1])
                i += 2
            } else if (ch == '"') {
                return unescape(sb.toString())
            } else {
                sb.append(ch)
                i++
            }
        }
        return null
    }
}

/** OpenAI 兼容 /chat/completions 零依赖客户端。 */
object DbAiClient {
    const val DEFAULT_API_URL = "https://index-translate.bilibili.com/v1"
    const val DEFAULT_MODEL = "Index-Translate-35B-A3B"
    const val DEFAULT_VOICE_PROMPT =
        "请在不改变原意的前提下，去除语音识别口水词、修正错别字并合理添加标点符号，保持自然口语风格。只输出润色后的最终文本，严禁任何解释说明。"
    private const val DEFAULT_POLISH_PROMPT =
        "请在保持原意的前提下，纠正错别字并优化润色文笔，只输出润色后的内容，严禁任何解释说明："
    private const val DEFAULT_ASSISTANT_PROMPT =
        "你是一个高效的输入法创作助手。请直接回答用户的问题或满足其写作需求，简明扼要，只输出内容本身，不要任何多余解释："

    val VALID_REASONING_EFFORTS = setOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra")

    fun buildEndpointUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
    }

    fun normalizeReasoningEffort(raw: String): String {
        val cleaned = raw.trim().removePrefix("effort:").lowercase()
        return if (cleaned in VALID_REASONING_EFFORTS) cleaned else ""
    }

    fun buildRequestBody(
        model: String,
        systemPrompt: String,
        userContent: String,
        reasoningEffort: String = ""
    ): String {
        val effort = normalizeReasoningEffort(reasoningEffort)
        return buildString(256 + systemPrompt.length + userContent.length) {
            append("{\"model\":\"").append(DbAiJson.escape(model.trim())).append("\",")
            append("\"messages\":[")
            append("{\"role\":\"system\",\"content\":\"").append(DbAiJson.escape(systemPrompt)).append("\"},")
            append("{\"role\":\"user\",\"content\":\"").append(DbAiJson.escape(userContent)).append("\"}")
            append(']')
            if (effort.isNotEmpty()) {
                append(",\"reasoning_effort\":\"").append(effort).append('"')
            }
            append('}')
        }
    }

    fun parseResponseContent(responseJson: String): Result<String> {
        val content = DbAiJson.extractFirstMessageContent(responseJson)?.trim()
        return if (!content.isNullOrEmpty()) {
            Result.success(content)
        } else {
            Result.failure(IllegalStateException("AI 返回为空或响应格式异常"))
        }
    }

    /**
     * 组合 AI 灵感提示词与用户正文。
     * 返回 Pair(systemPrompt, userContent)；返回 Pair("", errorMsg) 表示需提示用户输入，
     * 或用 sealed result 更直观，此处提供清晰封装类。
     */
    sealed interface ComposedPrompt {
        data class Ready(val systemPrompt: String, val userContent: String) : ComposedPrompt
        data class Hint(val message: String) : ComposedPrompt
    }

    fun composeInspirationPrompt(
        sourceText: String,
        stylePrompt: String,
        extraRequirement: String
    ): ComposedPrompt {
        val src = sourceText.trim()
        val style = stylePrompt.trim()
        val extra = extraRequirement.trim()
        return when {
            src.isNotEmpty() && style.isNotEmpty() -> {
                val sys = if (extra.isNotEmpty()) {
                    "$style。额外要求：【$extra】。只输出修改后的最终内容，不要任何解释说明："
                } else {
                    style
                }
                ComposedPrompt.Ready(sys, src)
            }
            src.isNotEmpty() && style.isEmpty() -> {
                val sys = if (extra.isNotEmpty()) {
                    "$DEFAULT_POLISH_PROMPT。额外要求：【$extra】。"
                } else {
                    DEFAULT_POLISH_PROMPT
                }
                ComposedPrompt.Ready(sys, src)
            }
            src.isEmpty() && extra.isNotEmpty() && style.isNotEmpty() -> {
                ComposedPrompt.Hint("请先输入或选中内容，或清空风格直接点击「生成」提问")
            }
            src.isEmpty() && extra.isNotEmpty() && style.isEmpty() -> {
                ComposedPrompt.Ready(DEFAULT_ASSISTANT_PROMPT, extra)
            }
            else -> ComposedPrompt.Hint("请先输入/选中原文，或在微调框中输入要求")
        }
    }

    fun chatCompletion(
        apiUrl: String,
        apiKey: String,
        model: String,
        reasoningEffort: String,
        systemPrompt: String,
        userContent: String
    ): Result<String> {
        val endpoint = buildEndpointUrl(apiUrl)
        if (endpoint.isEmpty()) {
            return Result.failure(IllegalArgumentException("AI 接口地址未配置"))
        }
        val cleanModel = model.trim()
        if (cleanModel.isEmpty()) {
            return Result.failure(IllegalArgumentException("AI 模型名称未配置"))
        }
        return runCatching {
            val body = buildRequestBody(cleanModel, systemPrompt, userContent, reasoningEffort)
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                val key = apiKey.trim()
                if (key.isNotEmpty()) {
                    setRequestProperty("Authorization", "Bearer $key")
                }
            }
            try {
                conn.outputStream.use { out ->
                    out.write(body.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = stream?.use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
                }.orEmpty()
                if (code !in 200..299) {
                    val snippet = respText.replace('\n', ' ').take(180)
                    error("AI 请求失败: HTTP $code${if (snippet.isNotBlank()) " · $snippet" else ""}")
                }
                parseResponseContent(respText).getOrThrow()
            } finally {
                conn.disconnect()
            }
        }
    }
}
