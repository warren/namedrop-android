package io.github.warren.namedrop.mycard

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.Base64

/** Reads vCard 2.1, 3.0 and 4.0 into a [ContactCard]; writes vCard 3.0, as iOS does. */
object VCard {
    private class Line(val name: String, val params: List<String>, val value: String) {
        /** TYPE values, lowercase: "TYPE=CELL,VOICE", "type=pref" and bare 2.1 "CELL" all count. */
        val types: List<String> by lazy {
            params.flatMap { p ->
                val eq = p.indexOf('=')
                when {
                    eq < 0 -> listOf(p)
                    p.substring(0, eq).equals("TYPE", ignoreCase = true) -> p.substring(eq + 1).split(',')
                    else -> emptyList()
                }
            }.map { it.trim('"').lowercase() }
        }

        fun param(key: String) = params.firstOrNull { it.substringBefore('=').equals(key, ignoreCase = true) }?.substringAfter('=')
    }

    fun read(bytes: ByteArray): ContactCard {
        var fn: String? = null
        var n: List<String>? = null
        var company = ""
        var title = ""
        val phones = mutableListOf<ContactCard.Labeled>()
        val emails = mutableListOf<ContactCard.Labeled>()
        var url = ""
        var address: ContactCard.Address? = null
        var birthday: LocalDate? = null
        var note = ""
        var photo: ByteArray? = null
        var inCard = false
        for (raw in logicalLines(String(bytes, Charsets.UTF_8))) {
            val l = split(raw) ?: continue
            when {
                l.name == "BEGIN" && l.value.equals("VCARD", ignoreCase = true) -> inCard = true
                l.name == "END" && l.value.equals("VCARD", ignoreCase = true) -> if (inCard) break
                !inCard -> Unit
                l.name == "FN" -> if (fn == null) fn = decode(l).trim()
                l.name == "N" -> if (n == null) n = components(l)
                l.name == "ORG" -> if (company.isEmpty()) company = components(l).firstOrNull().orEmpty().trim()
                l.name == "TITLE" -> if (title.isEmpty()) title = decode(l).trim()
                l.name == "TEL" -> decode(l).trim().removePrefix("tel:").takeIf { it.any(Char::isDigit) }
                    ?.let { phones += ContactCard.Labeled(ContactCard.Label.fromTypes(l.types), it) }
                l.name == "EMAIL" -> decode(l).trim().takeIf { '@' in it }
                    ?.let { emails += ContactCard.Labeled(ContactCard.Label.fromTypes(l.types), it) }
                l.name == "URL" -> if (url.isEmpty()) url = decode(l).trim()
                l.name == "ADR" -> if (address == null) {
                    val c = components(l).map(String::trim)
                    address = ContactCard.Address(
                        street = c.getOrNull(2).orEmpty(), city = c.getOrNull(3).orEmpty(), region = c.getOrNull(4).orEmpty(),
                        postcode = c.getOrNull(5).orEmpty(), country = c.getOrNull(6).orEmpty(),
                    ).takeUnless { it.isEmpty }
                }
                l.name == "BDAY" -> if (birthday == null) birthday = parseDate(decode(l).trim())
                l.name == "NOTE" -> if (note.isEmpty()) note = decode(l).trim()
                l.name == "PHOTO" -> if (photo == null) photo = photoBytes(l)
            }
        }
        val (first, last) = when {
            n != null && (n[0].isNotBlank() || n.getOrNull(1)?.isNotBlank() == true) ->
                listOfNotNull(n.getOrNull(3), n.getOrNull(1), n.getOrNull(2)).map(String::trim).filter { it.isNotEmpty() }.joinToString(" ") to
                    listOfNotNull(n.getOrNull(0), n.getOrNull(4)).map(String::trim).filter { it.isNotEmpty() }.joinToString(" ")
            fn != null -> splitName(fn)
            else -> "" to ""
        }
        return ContactCard(first, last, company, title, phones, emails, url, address, birthday, note, photo)
    }

    fun write(card: ContactCard): ByteArray {
        val lines = buildList {
            add("BEGIN:VCARD")
            add("VERSION:3.0")
            add("N:${escape(card.lastName.trim())};${escape(card.firstName.trim())};;;")
            add("FN:${escape(card.fullName)}")
            if (card.company.isNotBlank()) add("ORG:${escape(card.company.trim())};")
            if (card.jobTitle.isNotBlank()) add("TITLE:${escape(card.jobTitle.trim())}")
            card.usablePhones.forEachIndexed { i, p ->
                add("TEL;type=${p.label.vcardType.uppercase()};type=VOICE${if (i == 0) ";type=pref" else ""}:${escape(p.value.trim())}")
            }
            card.usableEmails.forEachIndexed { i, e ->
                add("EMAIL;type=INTERNET;type=${e.label.vcardType.uppercase()}${if (i == 0) ";type=pref" else ""}:${escape(e.value.trim())}")
            }
            card.address?.takeUnless { it.isEmpty }?.let { a ->
                add("ADR;type=HOME:;;" + listOf(a.street, a.city, a.region, a.postcode, a.country).joinToString(";") { escape(it.trim()) })
            }
            if (card.url.isNotBlank()) add("URL:${escape(card.url.trim())}")
            card.birthday?.let { add(if (it.year == NO_YEAR) "BDAY;X-APPLE-OMIT-YEAR=$NO_YEAR:$it" else "BDAY:$it") }
            if (card.note.isNotBlank()) add("NOTE:${escape(card.note.trim())}")
            card.photo?.let { add("PHOTO;ENCODING=b;TYPE=${imageType(it)}:${Base64.getEncoder().encodeToString(it)}") }
            add("END:VCARD")
        }
        return lines.joinToString("\r\n", postfix = "\r\n") { fold(it) }.toByteArray(Charsets.UTF_8)
    }

    /** What iOS expects in a phone handle: the digits only. */
    fun phoneDigits(phone: String) = phone.filter(Char::isDigit)

    /** iOS's year for a birthday without one (with X-APPLE-OMIT-YEAR). */
    const val NO_YEAR = 1604

    private fun splitName(full: String): Pair<String, String> {
        val parts = full.trim().split(Regex("\\s+"))
        return if (parts.size > 1) parts.dropLast(1).joinToString(" ") to parts.last() else full.trim() to ""
    }

    /** "1990-01-02", "19900102", "--0102" / "--01-02" (no year). */
    private fun parseDate(s: String): LocalDate? = runCatching {
        val d = s.substringBefore('T')
        when {
            d.startsWith("--") -> d.removePrefix("--").filter(Char::isDigit).let { LocalDate.of(NO_YEAR, it.take(2).toInt(), it.drop(2).take(2).toInt()) }
            else -> d.filter(Char::isDigit).let { LocalDate.of(it.take(4).toInt(), it.substring(4, 6).toInt(), it.substring(6, 8).toInt()) }
        }
    }.getOrNull()

    private fun photoBytes(l: Line): ByteArray? = runCatching {
        val v = l.value.trim()
        val b64 = if (v.startsWith("data:", ignoreCase = true)) v.substringAfter(',') else v
        Base64.getMimeDecoder().decode(b64).takeIf { it.size > 16 }
    }.getOrNull()

    private fun imageType(b: ByteArray) = if (b.size > 3 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()) "PNG" else "JPEG"

    /** Structured values (N, ADR, ORG): split on unescaped ";", then unescape each part. */
    private fun components(l: Line): List<String> {
        val v = if (l.params.any { it.uppercase().contains("QUOTED-PRINTABLE") }) decodeRaw(l) else l.value
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < v.length) {
            when {
                v[i] == '\\' && i + 1 < v.length -> { sb.append(v, i, i + 2); i += 2; continue }
                v[i] == ';' -> { parts += unescape(sb.toString()); sb.clear() }
                else -> sb.append(v[i])
            }
            i++
        }
        parts += unescape(sb.toString())
        return parts
    }

    /** vCard 3.0 folding: lines of at most 75 octets; continuations start with a space. */
    private fun fold(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val out = StringBuilder()
        var count = 0
        for (ch in line) {
            val size = ch.toString().toByteArray(Charsets.UTF_8).size.let { if (Character.isSurrogate(ch)) 2 else it }
            if (count + size > 75 && !Character.isLowSurrogate(ch)) {
                out.append("\r\n ")
                count = 1
            }
            out.append(ch)
            count += size
        }
        return out.toString()
    }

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

    private fun decode(l: Line): String =
        if (l.params.any { it.uppercase().contains("QUOTED-PRINTABLE") }) decodeRaw(l) else unescape(l.value)

    /** Quoted-printable (vCard 2.1) to text, in the line's charset. */
    private fun decodeRaw(l: Line): String {
        val charset = l.param("CHARSET")
        return String(quotedPrintable(l.value), runCatching { Charset.forName(charset ?: "UTF-8") }.getOrDefault(Charsets.UTF_8))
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
