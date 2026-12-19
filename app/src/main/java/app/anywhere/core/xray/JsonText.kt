package app.anywhere.core.xray

/** Formatting and tokenizing that keep string contents exactly as written. */
object JsonText {
    /** Two-space indentation. Null if the text has comments (formatting would have to drop them). */
    fun format(text: String): String? {
        val sb = StringBuilder(text.length + text.length / 4)
        var indent = 0
        var i = 0
        val n = text.length

        fun newline() {
            sb.append('\n')
            repeat(indent) { sb.append("  ") }
        }

        while (i < n) {
            val c = text[i]
            when {
                c == '"' -> {
                    val end = stringEnd(text, i)
                    sb.append(text, i, end)
                    i = end
                    continue
                }
                c == '{' || c == '[' -> {
                    val close = if (c == '{') '}' else ']'
                    var j = i + 1
                    while (j < n && text[j].isWhitespace()) j++
                    if (j < n && text[j] == close) {
                        sb.append(c).append(close)
                        i = j + 1
                        continue
                    }
                    sb.append(c)
                    indent++
                    newline()
                }
                c == '}' || c == ']' -> {
                    indent = (indent - 1).coerceAtLeast(0)
                    newline()
                    sb.append(c)
                }
                c == ',' -> {
                    sb.append(',')
                    newline()
                }
                c == ':' -> sb.append(": ")
                c == '/' || c == '#' -> return null
                c.isWhitespace() -> Unit
                else -> sb.append(c)
            }
            i++
        }
        return sb.append('\n').toString()
    }

    enum class Kind { KEY, STRING, NUMBER, LITERAL, COMMENT }

    data class Token(val kind: Kind, val start: Int, val end: Int)

    /** Tokens for highlighting. Tolerates invalid or unfinished text. */
    fun tokens(text: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            when {
                c == '"' -> {
                    val end = stringEnd(text, i)
                    var j = end
                    while (j < n && text[j].isWhitespace()) j++
                    out += Token(if (j < n && text[j] == ':') Kind.KEY else Kind.STRING, i, end)
                    i = end
                }
                c == '/' && i + 1 < n && text[i + 1] == '/' || c == '#' -> {
                    val end = text.indexOf('\n', i).let { if (it < 0) n else it }
                    out += Token(Kind.COMMENT, i, end)
                    i = end
                }
                c == '/' && i + 1 < n && text[i + 1] == '*' -> {
                    val end = text.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    out += Token(Kind.COMMENT, i, end)
                    i = end
                }
                c == '-' || c.isDigit() -> {
                    var j = i + 1
                    while (j < n && (text[j].isDigit() || text[j] in ".eE+-")) j++
                    out += Token(Kind.NUMBER, i, j)
                    i = j
                }
                c.isLetter() -> {
                    var j = i + 1
                    while (j < n && text[j].isLetter()) j++
                    val word = text.substring(i, j)
                    if (word == "true" || word == "false" || word == "null") out += Token(Kind.LITERAL, i, j)
                    i = j
                }
                else -> i++
            }
        }
        return out
    }

    /** Index just past the string starting at [start] (a quote), or the text's end. */
    private fun stringEnd(text: String, start: Int): Int {
        var i = start + 1
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '"' -> return i + 1
                '\n' -> return i
                else -> i++
            }
        }
        return text.length
    }
}
