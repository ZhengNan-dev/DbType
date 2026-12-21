package com.zhengnan.dbtype.dict

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.LinkedHashSet

data class ParsedDict(
    val name: String,
    val format: String,
    val words: List<String>
)

data class DictPack(
    val id: String,
    val name: String,
    val format: String,
    val words: List<String>,
    val importedAt: Long
)

/** 纯 Kotlin 零依赖词库解析器，支持纯文本 (.txt/.csv)、Rime (.dict.yaml) 与搜狗细胞词库 (.scel)。 */
object DbDictParser {
    const val MAX_WORDS_PER_PACK = 50_000
    private val SCEL_MAGIC = byteArrayOf(0x40, 0x15, 0x00, 0x00)
    private val UTF16_LE: Charset = Charset.forName("UTF-16LE")

    fun parseBytes(fileName: String, bytes: ByteArray): ParsedDict {
        val baseName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.', fileName).ifBlank { "导入词库" }
        val lower = fileName.lowercase()

        if (lower.endsWith(".scel") || hasScelHeader(bytes)) {
            val scel = parseScel(bytes, baseName)
            if (scel.words.isNotEmpty() || lower.endsWith(".scel")) {
                return scel
            }
        }

        val text = decodeText(bytes)
        if (lower.endsWith(".yaml") || lower.endsWith(".yml") || isRimeYaml(text)) {
            return parseRimeYaml(text, baseName)
        }
        return parsePlainText(text, baseName, if (lower.endsWith(".csv")) "CSV" else "TXT")
    }

    fun exportTxt(words: List<String>): String = words.joinToString("\n")

    private fun hasScelHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        for (i in SCEL_MAGIC.indices) {
            if (bytes[i] != SCEL_MAGIC[i]) return false
        }
        return (bytes[4] == 0x44.toByte() || bytes[4] == 0x45.toByte()) &&
            bytes[5] == 0x43.toByte() &&
            bytes[6] == 0x53.toByte()
    }

    private fun parseScel(bytes: ByteArray, fallbackName: String): ParsedDict {
        if (bytes.size <= 0x2628) {
            return ParsedDict(name = fallbackName, format = "SCEL", words = emptyList())
        }
        val embeddedName = readUtf16LeNullTerm(bytes, 0x0130, 0x0200).ifBlank { fallbackName }
        val words = LinkedHashSet<String>()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0x2628
        while (pos + 4 <= bytes.size && words.size < MAX_WORDS_PER_PACK) {
            val sameCount = buf.getShort(pos).toInt() and 0xFFFF
            val pyLen = buf.getShort(pos + 2).toInt() and 0xFFFF
            pos += 4
            if (sameCount <= 0 || sameCount > 4096 || pyLen < 0 || pos + pyLen > bytes.size) {
                break
            }
            pos += pyLen
            for (i in 0 until sameCount) {
                if (pos + 2 > bytes.size) break
                val wordByteLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                if (wordByteLen <= 0 || wordByteLen > 512 || pos + wordByteLen + 2 > bytes.size) {
                    pos = bytes.size
                    break
                }
                val rawWord = String(bytes, pos, wordByteLen, UTF16_LE)
                pos += wordByteLen
                val extLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                if (extLen < 0 || pos + extLen > bytes.size) {
                    pos = bytes.size
                    break
                }
                pos += extLen
                addCleanWord(rawWord, words)
                if (words.size >= MAX_WORDS_PER_PACK) break
            }
        }
        return ParsedDict(name = embeddedName, format = "SCEL", words = words.toList())
    }

    private fun readUtf16LeNullTerm(bytes: ByteArray, start: Int, maxLen: Int): String {
        if (start >= bytes.size) return ""
        val endLimit = minOf(bytes.size, start + maxLen)
        var end = start
        while (end + 1 < endLimit) {
            if (bytes[end] == 0.toByte() && bytes[end + 1] == 0.toByte()) break
            end += 2
        }
        if (end <= start) return ""
        return String(bytes, start, end - start, UTF16_LE).trim()
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, UTF16_LE)
        }
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun isRimeYaml(text: String): Boolean {
        val head = text.take(2048)
        return head.contains("\n...\n") || head.contains("\r\n...\r\n") || head.trimStart().startsWith("---\n")
    }

    private fun parseRimeYaml(text: String, baseName: String): ParsedDict {
        val words = LinkedHashSet<String>()
        var metaName = baseName
        val normalized = text.replace("\r\n", "\n")
        val lines = normalized.split('\n')
        var inBody = !normalized.contains("\n...\n") && !normalized.trimStart().startsWith("---")
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (!inBody) {
                if (line.startsWith("name:")) {
                    val candidate = line.substringAfter("name:").trim().trim('"', '\'')
                    if (candidate.isNotBlank()) metaName = candidate
                } else if (line == "...") {
                    inBody = true
                }
                continue
            }
            if (line.isEmpty() || line.startsWith("#")) continue
            val wordPart = line.substringBefore('\t').trim()
            addCleanWord(wordPart, words)
            if (words.size >= MAX_WORDS_PER_PACK) break
        }
        return ParsedDict(name = metaName, format = "RIME", words = words.toList())
    }

    private fun parsePlainText(text: String, baseName: String, format: String): ParsedDict {
        val words = LinkedHashSet<String>()
        text.lineSequence().forEach { rawLine ->
            if (words.size >= MAX_WORDS_PER_PACK) return@forEach
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//") || line.startsWith(";")) {
                return@forEach
            }
            val cols = when {
                '\t' in line -> line.split('\t')
                ',' in line -> line.split(',')
                else -> line.split(Regex("\\s+"))
            }.map { it.trim() }.filter { it.isNotEmpty() }
            if (cols.isEmpty()) return@forEach
            val picked = if (cols.size >= 2 && isLikelyPinyinCol(cols[0]) && containsNonAscii(cols[1])) {
                cols[1]
            } else {
                cols[0]
            }
            addCleanWord(picked, words)
        }
        return ParsedDict(name = baseName, format = format, words = words.toList())
    }

    private fun isLikelyPinyinCol(col: String): Boolean =
        col.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == ' ' }

    private fun containsNonAscii(s: String): Boolean = s.any { it.code > 0x7F }

    private fun addCleanWord(raw: String, out: LinkedHashSet<String>) {
        val cleaned = raw.trim()
        if (cleaned.isEmpty() || cleaned.length > 32) return
        out.add(cleaned)
    }
}

/** 词库包本地持久化存储（零外部依赖 JSON）。 */
object DbDictStore {
    private const val FILE_NAME = "dbtype_dict_packs.json"

    fun loadPacks(context: Context): List<DictPack> = runCatching {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        decodeJson(file.readText(Charsets.UTF_8))
    }.getOrDefault(emptyList())

    fun savePacks(context: Context, packs: List<DictPack>) {
        runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            file.writeText(encodeJson(packs), Charsets.UTF_8)
        }
    }

    fun allUniqueWords(packs: List<DictPack>): List<String> {
        val set = LinkedHashSet<String>()
        packs.forEach { pack ->
            pack.words.forEach { w ->
                if (w.isNotBlank()) set.add(w)
            }
        }
        return set.toList()
    }

    internal fun encodeJson(packs: List<DictPack>): String {
        val sb = StringBuilder("[\n")
        packs.forEachIndexed { idx, p ->
            sb.append("  {\n")
            sb.append("    \"id\":\"").append(escape(p.id)).append("\",\n")
            sb.append("    \"name\":\"").append(escape(p.name)).append("\",\n")
            sb.append("    \"format\":\"").append(escape(p.format)).append("\",\n")
            sb.append("    \"importedAt\":").append(p.importedAt).append(",\n")
            sb.append("    \"words\":\"")
            p.words.forEachIndexed { wIdx, w ->
                if (wIdx > 0) sb.append("\\n")
                sb.append(escape(w))
            }
            sb.append("\"\n  }")
            if (idx < packs.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append(']')
        return sb.toString()
    }

    internal fun decodeJson(raw: String): List<DictPack> {
        val objRegex = Regex(
            """\{\s*"id"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"name"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"format"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"importedAt"\s*:\s*(\d+)\s*,\s*"words"\s*:\s*"((?:\\.|[^"\\])*)"\s*\}"""
        )
        return objRegex.findAll(raw).map { m ->
            val id = unescape(m.groupValues[1])
            val name = unescape(m.groupValues[2])
            val format = unescape(m.groupValues[3])
            val ts = m.groupValues[4].toLongOrNull() ?: 0L
            val wordsRaw = unescape(m.groupValues[5])
            val words = wordsRaw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            DictPack(id = id, name = name, format = format, words = words, importedAt = ts)
        }.toList()
    }

    private fun escape(s: String): String = buildString(s.length + 8) {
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
