package com.zhengnan.dbtype.graphics

object SvgPathNormalizer {
    private val PARAM_COUNTS = mapOf(
        'm' to 2, 'l' to 2, 'h' to 1, 'v' to 1, 'c' to 6,
        's' to 4, 'q' to 4, 't' to 2, 'a' to 7, 'z' to 0,
    )

    fun normalize(pathData: String): String {
        if (pathData.isBlank()) return pathData
        val result = StringBuilder(pathData.length + 16)
        var command = ' '
        var paramIndex = 0
        var index = 0
        while (index < pathData.length) {
            val char = pathData[index]
            when {
                char.isLetter() && char != 'e' && char != 'E' -> {
                    command = char.lowercaseChar()
                    paramIndex = 0
                    result.append(char)
                    index++
                }
                char.isLetter() -> index++
                char.isWhitespace() || char == ',' -> index++
                else -> {
                    val end = readToken(pathData, index, command, paramIndex)
                    appendToken(result, pathData.substring(index, end))
                    index = end
                    val count = PARAM_COUNTS[command]
                    paramIndex = if (count == null || count == 0) 0 else (paramIndex + 1) % count
                }
            }
        }
        return result.toString()
    }

    private fun readToken(text: String, start: Int, command: Char, paramIndex: Int): Int {
        val isArcFlag = command == 'a' && (paramIndex == 3 || paramIndex == 4)
        if (isArcFlag && (text[start] == '0' || text[start] == '1')) return start + 1
        return readNumber(text, start)
    }

    private fun readNumber(text: String, start: Int): Int {
        var index = start
        if (text[index] == '+' || text[index] == '-') index++
        var hasDot = false
        while (index < text.length) {
            val char = text[index]
            if (char.isDigit()) {
                index++
            } else if (char == '.' && !hasDot) {
                hasDot = true
                index++
            } else {
                break
            }
        }
        if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
            var exponent = index + 1
            if (exponent < text.length && (text[exponent] == '+' || text[exponent] == '-')) exponent++
            if (exponent < text.length && text[exponent].isDigit()) {
                index = exponent
                while (index < text.length && text[index].isDigit()) index++
            }
        }
        return if (index == start) start + 1 else index
    }

    private fun appendToken(result: StringBuilder, token: String) {
        if (result.isNotEmpty() && !result.last().isLetter()) result.append(' ')
        result.append(token)
    }
}
