package io.github.warren.namedrop.mycard

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/** Just enough vCard (2.1, 3.0, 4.0) to show a card and pick its AirDrop handle, plus a 3.0 builder. */
object VCard {
    class Parsed(val fullName: String?, val phones: List<String>, val emails: List<String>)

    private class Line(val name: String, val params: List<String>, val value: String)

    fun parse(bytes: ByteArray): Parsed {
        var fn: String? = null
        var n: String? = null
        val phones = mutableListOf<String>()
        val emails = mutableListOf<String>()
        var inCard = false
        for (line in logicalLines(String(bytes, Charsets.UTF_8))) {
            val l = split(line) ?: continue
            when {
                l.name == "BEGIN" && l.value.equals("VCARD", ignoreCase = true) -> inCard = true
                l.name == "END" && l.value.equals("VCARD", ignoreCase = true) -> if (inCard) break
                !inCard -> Unit
                l.name == "FN" -> if (fn == null) fn = decode(l).trim()
                l.name == "N" -> if (n == null) n = decode(l)
                l.name == "TEL" -> decode(l).trim().removePrefix("tel:").takeIf { it.any(Char::isDigit) }?.let(phones::add)
                l.name == "EMAIL" -> decode(l).trim().takeIf { '@' in it }?.let(emails::add)
            }
        }
        val name = fn?.takeIf { it.isNotEmpty() } ?: n?.let(::nameFromN)
        return Parsed(name, phones, emails)
    }

    /** A vCard 3.0 with a name and at least one of phone and email. */
    fun build(fullName: String, phone: String?, email: String?): ByteArray {
        val name = fullName.trim()
        val parts = name.split(Regex("\\s+"))
        val family = if (parts.size > 1) parts.last() else ""
        val given = if (parts.size > 1) parts.dropLast(1).joinToString(" ") else name
        val lines = buildList {
            add("BEGIN:VCARD")
            add("VERSION:3.0")
            add("N:${escape(family)};${escape(given)};;;")
            add("FN:${escape(name)}")
            phone?.trim()?.takeIf { it.isNotEmpty() }?.let { add("TEL;TYPE=CELL:${escape(it)}") }
            email?.trim()?.takeIf { it.isNotEmpty() }?.let { add("EMAIL;TYPE=INTERNET:${escape(it)}") }
            add("END:VCARD")
        }
        return lines.joinToString("\r\n", postfix = "\r\n").toByteArray(Charsets.UTF_8)
    }

    /** What iOS expects in a phone handle: the digits only. */
    fun phoneDigits(phone: String) = phone.filter(Char::isDigit)

    private fun logicalLines(text: String): List<String> {
        val out = mutableListOf<String>()
        for (raw in text.split(Regex("\r\n|\n|\r"))) {
            val last = out.lastOrNull()
            when {
                // RFC 2425 folding: a continuation line starts with a space or tab.
                last != null && (raw.startsWith(" ") || raw.startsWith("\t")) -> out[out.lastIndex] = last + raw.substring(1)
                // vCard 2.1 quoted-printable soft line break.
                last != null && last.endsWith("=") && isQuotedPrintable(last) -> out[out.lastIndex] = last.dropLast(1) + raw
                else -> out += raw
            }
        }
        return out
    }

    private fun isQuotedPrintable(line: String) = line.substringBefore(':').uppercase().contains("QUOTED-PRINTABLE")

    private fun split(line: String): Line? {
        val colon = line.indexOf(':').takeIf { it > 0 } ?: return null
        val head = line.substring(0, colon).split(';')
        val name = head[0].substringAfter('.').uppercase() // "item1.TEL" -> "TEL"
        return Line(name, head.drop(1), line.substring(colon + 1))
    }

    private fun decode(l: Line): String {
        val params = l.params.map { it.uppercase() }
        if (params.any { it == "ENCODING=QUOTED-PRINTABLE" || it == "QUOTED-PRINTABLE" }) {
            val charset = l.params.firstOrNull { it.uppercase().startsWith("CHARSET=") }?.substringAfter('=')
            return String(quotedPrintable(l.value), runCatching { Charset.forName(charset ?: "UTF-8") }.getOrDefault(Charsets.UTF_8))
        }
        return unescape(l.value)
    }

    private fun quotedPrintable(s: String): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val hex = if (s[i] == '=' && i + 3 <= s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) {
                out.write(hex)
                i += 3
            } else {
                out.write(s[i].code and 0xFF)
                i++
            }
        }
        return out.toByteArray()
    }

    private fun nameFromN(n: String): String? {
        val f = n.split(';').map { unescape(it).trim() }
        return listOfNotNull(f.getOrNull(3), f.getOrNull(1), f.getOrNull(2), f.getOrNull(0), f.getOrNull(4))
            .filter { it.isNotEmpty() }.joinToString(" ").takeIf { it.isNotEmpty() }
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")

    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                val next = s[i + 1]
                sb.append(if (next == 'n' || next == 'N') '\n' else next)
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
