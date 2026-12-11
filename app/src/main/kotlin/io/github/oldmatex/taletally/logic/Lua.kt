package io.github.oldmatex.taletally.logic

/**
 * Reads the small Lua data files KOReader writes ("return { ... }"): metadata.*.lua and custom_metadata.lua.
 * Values come back as String, Long, Double, Boolean, null or a Map (a Lua table; keys are String or Long).
 */
object Lua {

    fun parse(text: String): Map<Any, Any?> = Reader(text).root()

    /** Walks nested tables: table.at("doc_props", "title"). */
    fun Map<*, *>.at(vararg path: Any): Any? {
        var cur: Any? = this
        for (key in path) {
            cur = (cur as? Map<*, *>)?.get(key) ?: return null
        }
        return cur
    }

    fun Map<*, *>.string(vararg path: Any): String? = at(*path) as? String

    fun Map<*, *>.number(vararg path: Any): Double? = when (val v = at(*path)) {
        is Long -> v.toDouble()
        is Double -> v
        else -> null
    }

    private class Reader(private val s: String) {
        private var i = 0

        fun root(): Map<Any, Any?> {
            ws()
            if (!s.startsWith("return", i)) fail("expected 'return'")
            i += 6
            val v = value()
            @Suppress("UNCHECKED_CAST")
            return v as? Map<Any, Any?> ?: fail("expected a table")
        }

        private fun fail(msg: String): Nothing = throw IllegalArgumentException("Lua: $msg at $i")

        private fun ws() {
            while (i < s.length) {
                val c = s[i]
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    i++
                } else if (s.startsWith("--", i)) {
                    while (i < s.length && s[i] != '\n') i++
                } else {
                    break
                }
            }
        }

        private fun value(): Any? {
            ws()
            if (i >= s.length) fail("unexpected end")
            val c = s[i]
            return when {
                c == '{' -> table()
                c == '"' || c == '\'' -> string()
                c == '-' || c.isDigit() -> number()
                s.startsWith("true", i) -> { i += 4; true }
                s.startsWith("false", i) -> { i += 5; false }
                s.startsWith("nil", i) -> { i += 3; null }
                else -> fail("unexpected '$c'")
            }
        }

        private fun number(): Any {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && s[i].isDigit()) i++
            var isFloat = false
            if (i < s.length && s[i] == '.') {
                isFloat = true
                i++
                while (i < s.length && s[i].isDigit()) i++
            }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                isFloat = true
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                while (i < s.length && s[i].isDigit()) i++
            }
            val t = s.substring(start, i)
            return if (isFloat) t.toDouble() else (t.toLongOrNull() ?: t.toDouble())
        }

        private fun string(): String {
            val quote = s[i++]
            val out = StringBuilder()
            while (true) {
                if (i >= s.length) fail("unterminated string")
                val c = s[i]
                if (c == quote) {
                    i++
                    return out.toString()
                }
                if (c == '\\') {
                    i++
                    if (i >= s.length) fail("unterminated string")
                    val e = s[i]
                    when {
                        e == 'n' -> out.append('\n')
                        e == 't' -> out.append('\t')
                        e == 'r' -> out.append('\r')
                        e == '\n' -> out.append('\n')
                        e.isDigit() -> {
                            var j = i
                            while (j < s.length && j < i + 3 && s[j].isDigit()) j++
                            out.append(s.substring(i, j).toInt().toChar())
                            i = j - 1
                        }
                        else -> out.append(e)
                    }
                } else {
                    out.append(c)
                }
                i++
            }
        }

        private fun table(): Map<Any, Any?> {
            i++ // {
            val map = LinkedHashMap<Any, Any?>()
            var next = 1L
            while (true) {
                ws()
                if (i >= s.length) fail("unterminated table")
                if (s[i] == '}') {
                    i++
                    return map
                }
                if (s[i] == '[') {
                    i++
                    val key = value() ?: fail("nil key")
                    ws()
                    if (s[i] != ']') fail("expected ']'")
                    i++
                    ws()
                    if (s[i] != '=') fail("expected '='")
                    i++
                    map[key] = value()
                } else {
                    val name = identifierAt()
                    if (name != null) {
                        i += name.length
                        ws()
                        i++ // '='
                        map[name] = value()
                    } else {
                        map[next++] = value()
                    }
                }
                ws()
                if (i < s.length && (s[i] == ',' || s[i] == ';')) i++
            }
        }

        /** An identifier directly followed by a single '=' (a "name = value" entry), or null. */
        private fun identifierAt(): String? {
            if (i >= s.length || !(s[i].isLetter() || s[i] == '_')) return null
            var j = i
            while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '_')) j++
            val name = s.substring(i, j)
            var k = j
            while (k < s.length && (s[k] == ' ' || s[k] == '\t' || s[k] == '\r' || s[k] == '\n')) k++
            return if (k < s.length && s[k] == '=' && !(k + 1 < s.length && s[k + 1] == '=')) name else null
        }
    }
}
