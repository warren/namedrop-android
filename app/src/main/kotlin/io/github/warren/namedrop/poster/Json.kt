package io.github.warren.namedrop.poster

/**
 * A small JSON reader for the poster's Contents.json: objects become maps, arrays lists, numbers
 * Doubles. Written for untrusted input (depth-capped, no recursion past [MAX_DEPTH]).
 */
internal object Json {
    class JsonException(message: String) : Exception(message)

    private const val MAX_DEPTH = 32

    fun parse(text: String): Any? {
        val r = Reader(text)
        val v = r.value(0)
        r.space()
        if (r.i != text.length) throw JsonException("trailing data at ${r.i}")
        return v
    }

    private class Reader(val s: String) {
        var i = 0

        fun space() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw JsonException("too deep")
            space()
            if (i >= s.length) throw JsonException("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw JsonException("unexpected '$c' at $i")
            }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            i++
            val m = LinkedHashMap<String, Any?>()
            space()
            if (peek() == '}') { i++; return m }
            while (true) {
                space()
                if (peek() != '"') throw JsonException("expected a key at $i")
                val k = str()
                space()
                expect(':')
                m[k] = value(depth + 1)
                space()
                when (next()) {
                    ',' -> continue
                    '}' -> return m
                    else -> throw JsonException("expected , or } at ${i - 1}")
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            space()
            if (peek() == ']') { i++; return l }
            while (true) {
                l += value(depth + 1)
                space()
                when (next()) {
                    ',' -> continue
                    ']' -> return l
                    else -> throw JsonException("expected , or ] at ${i - 1}")
                }
            }
        }

        private fun str(): String {
            expect('"')
            val b = StringBuilder()
            while (true) {
                val c = next()
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> when (val e = next()) {
                        '"', '\\', '/' -> b.append(e)
                        'b' -> b.append('\b')
                        'f' -> b.append('\u000C')
                        'n' -> b.append('\n')
                        'r' -> b.append('\r')
                        't' -> b.append('\t')
                        'u' -> {
                            if (i + 4 > s.length) throw JsonException("bad \\u escape")
                            b.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> throw JsonException("bad escape \\$e")
                    }
                    else -> b.append(c)
                }
            }
        }

        private fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw JsonException("bad number at $start")
        }

        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw JsonException("unexpected token at $i")
            i += w.length
            return v
        }

        private fun peek() = if (i < s.length) s[i] else '\u0000'
        private fun next(): Char = if (i < s.length) s[i++] else throw JsonException("unexpected end")
        private fun expect(c: Char) {
            if (next() != c) throw JsonException("expected '$c' at ${i - 1}")
        }
    }
}
