package io.github.warren.namedrop.mycard

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.Base64

/** Reads vCard 2.1, 3.0 and 4.0 into a [ContactCard]; writes vCard 3.0, as iOS does. */
object VCard {
    /** One property; [group] is the "item1" in "item1.TEL", which ties it to an X-ABLabel. */
    private class Line(val name: String, val params: List<String>, val value: String, val group: String? = null) {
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
        var org: List<String>? = null
        var title = ""
        var nickname = ""
        var maiden = ""
        var phFirst = ""
        var phMiddle = ""
        var phLast = ""
        var phOrg = ""
        val phones = mutableListOf<ContactCard.Labeled>()
        val emails = mutableListOf<ContactCard.Labeled>()
        val urls = mutableListOf<ContactCard.Labeled>()
        val addresses = mutableListOf<ContactCard.Address>()
        val socials = mutableListOf<ContactCard.Social>()
        var birthday: LocalDate? = null
        var note = ""
        var photo: ByteArray? = null
        var inCard = false
        val lines = logicalLines(String(bytes, Charsets.UTF_8)).mapNotNull(::split)
        // iOS labels many entries ("homepage", "school", custom ones) with a grouped X-ABLabel line instead of a TYPE.
        val abLabels = lines.filter { it.name == "X-ABLABEL" && it.group != null }.associate { it.group!! to decode(it).trim() }
        fun labelOf(l: Line, default: ContactCard.Label = ContactCard.Label.fromTypes(l.types)): ContactCard.Label =
            l.group?.let(abLabels::get)?.takeIf { it.isNotEmpty() }?.let(::fromAbLabel) ?: default
        for (l in lines) {
            when {
                l.name == "BEGIN" && l.value.equals("VCARD", ignoreCase = true) -> inCard = true
                l.name == "END" && l.value.equals("VCARD", ignoreCase = true) -> if (inCard) break
                !inCard -> Unit
                l.name == "FN" -> if (fn == null) fn = decode(l).trim()
                l.name == "N" -> if (n == null) n = components(l).map(String::trim)
                l.name == "ORG" -> if (org == null) org = components(l).map(String::trim)
                l.name == "TITLE" -> if (title.isEmpty()) title = decode(l).trim()
                l.name == "NICKNAME" -> if (nickname.isEmpty()) nickname = decode(l).trim()
                l.name == "X-MAIDENNAME" -> if (maiden.isEmpty()) maiden = decode(l).trim()
                l.name == "X-PHONETIC-FIRST-NAME" -> if (phFirst.isEmpty()) phFirst = decode(l).trim()
                l.name == "X-PHONETIC-MIDDLE-NAME" -> if (phMiddle.isEmpty()) phMiddle = decode(l).trim()
                l.name == "X-PHONETIC-LAST-NAME" -> if (phLast.isEmpty()) phLast = decode(l).trim()
                l.name == "X-PHONETIC-ORG" -> if (phOrg.isEmpty()) phOrg = decode(l).trim()
                l.name == "TEL" -> decode(l).trim().removePrefix("tel:").takeIf { it.isNotEmpty() }
                    ?.let { phones += ContactCard.Labeled(labelOf(l), it) }
                l.name == "EMAIL" -> decode(l).trim().takeIf { it.isNotEmpty() }
                    ?.let { emails += ContactCard.Labeled(labelOf(l), it) }
                l.name == "URL" -> decode(l).trim().takeIf { it.isNotEmpty() }
                    ?.let { urls += ContactCard.Labeled(labelOf(l), it) }
                l.name == "ADR" -> {
                    val c = components(l).map(String::trim)
                    ContactCard.Address(
                        street = c.getOrNull(2).orEmpty(), city = c.getOrNull(3).orEmpty(), region = c.getOrNull(4).orEmpty(),
                        postcode = c.getOrNull(5).orEmpty(), country = c.getOrNull(6).orEmpty(),
                        label = labelOf(l),
                    ).takeUnless { it.isEmpty }?.let { addresses += it }
                }
                l.name == "X-SOCIALPROFILE" -> social(l)?.let { socials += it }
                l.name == "BDAY" -> if (birthday == null) birthday = parseDate(decode(l).trim())
                l.name == "NOTE" -> if (note.isEmpty()) note = decode(l).trim()
                l.name == "PHOTO" -> if (photo == null) photo = photoBytes(l)
            }
        }
        // N: last; first; middle; prefix; suffix. Without one, split FN.
        val name = n?.takeIf { it.any(String::isNotBlank) }
        val (first, last) = if (name != null) name.getOrElse(1) { "" } to name[0] else fn?.let(::splitName) ?: ("" to "")
        return ContactCard(
            firstName = first, lastName = last,
            company = org?.firstOrNull().orEmpty(), jobTitle = title,
            phones = phones, emails = emails, urls = urls, addresses = addresses, socials = socials,
            birthday = birthday, note = note, photo = photo,
            prefix = name?.getOrNull(3).orEmpty(), middleName = name?.getOrNull(2).orEmpty(), suffix = name?.getOrNull(4).orEmpty(),
            nickname = nickname, maidenName = maiden,
            phoneticFirst = phFirst, phoneticMiddle = phMiddle, phoneticLast = phLast, phoneticCompany = phOrg,
            department = org?.drop(1)?.firstOrNull { it.isNotEmpty() }.orEmpty(),
        )
    }

    fun write(card: ContactCard): ByteArray {
        val lines = buildList {
            add("BEGIN:VCARD")
            add("VERSION:3.0")
            add("N:" + listOf(card.lastName, card.firstName, card.middleName, card.prefix, card.suffix).joinToString(";") { escape(it.trim()) })
            add("FN:${escape(card.fullName)}")
            // An iPhone shows a nickname as the big name, as it does for its own contacts.
            text("NICKNAME", card.nickname)
            text("X-MAIDENNAME", card.maidenName)
            text("X-PHONETIC-FIRST-NAME", card.phoneticFirst)
            text("X-PHONETIC-MIDDLE-NAME", card.phoneticMiddle)
            text("X-PHONETIC-LAST-NAME", card.phoneticLast)
            if (card.company.isNotBlank() || card.department.isNotBlank()) add("ORG:${escape(card.company.trim())};${escape(card.department.trim())}")
            text("X-PHONETIC-ORG", card.phoneticCompany)
            text("TITLE", card.jobTitle)
            var item = 0
            // A labelled entry: TYPE values for the labels vCard has, else a grouped X-ABLabel line, as iOS writes it.
            fun entry(name: String, fixed: List<String>, label: ContactCard.Label, first: Boolean, value: String) {
                val pref = if (first) listOf("pref") else emptyList()
                val types = typesFor(name, label)
                if (types != null) {
                    add(name + (fixed + types + pref).joinToString("") { ";type=$it" } + ":" + value)
                } else {
                    item++
                    add("item$item.$name" + (fixed + pref).joinToString("") { ";type=$it" } + ":" + value)
                    add("item$item.X-ABLabel:${escape(abLabel(label))}")
                }
            }
            card.usablePhones.forEachIndexed { i, p -> entry("TEL", emptyList(), p.label, i == 0, escape(p.value.trim())) }
            card.usableEmails.forEachIndexed { i, e -> entry("EMAIL", listOf("INTERNET"), e.label, i == 0, escape(e.value.trim())) }
            card.addresses.filterNot { it.isEmpty }.forEachIndexed { i, a ->
                entry("ADR", emptyList(), a.label, i == 0, ";;" + listOf(a.street, a.city, a.region, a.postcode, a.country).joinToString(";") { escape(it.trim()) })
            }
            card.urls.filter { it.value.isNotBlank() }.forEachIndexed { i, u -> entry("URL", emptyList(), u.label, i == 0, escape(u.value.trim())) }
            card.birthday?.let { add(if (it.year == NO_YEAR) "BDAY;X-APPLE-OMIT-YEAR=$NO_YEAR:$it" else "BDAY:$it") }
            card.socials.filter { it.user.isNotBlank() }.forEach { s ->
                val user = paramSafe(s.user.trim().removePrefix("@"))
                val link = SocialService.of(s.service)?.link(user) ?: "x-apple:$user"
                add("X-SOCIALPROFILE;type=${paramSafe(s.service)};x-user=$user:${escape(link)}")
            }
            text("NOTE", card.note)
            card.photo?.let { add("PHOTO;ENCODING=b;TYPE=${imageType(it)}:${Base64.getEncoder().encodeToString(it)}") }
            add("END:VCARD")
        }
        return lines.joinToString("\r\n", postfix = "\r\n") { fold(it) }.toByteArray(Charsets.UTF_8)
    }

    private fun MutableList<String>.text(name: String, value: String) {
        if (value.isNotBlank()) add("$name:${escape(value.trim())}")
    }

    private fun paramSafe(s: String) = s.filterNot { it in ";:,\"\\" }

    /** The TYPE values iOS writes for a label, or null when it writes an X-ABLabel instead. */
    private fun typesFor(property: String, label: ContactCard.Label): List<String>? {
        val l = ContactCard.Label
        return when (property) {
            "TEL" -> when (label) {
                l.MOBILE -> listOf("CELL", "VOICE")
                l.IPHONE -> listOf("IPHONE", "CELL", "VOICE")
                l.HOME -> listOf("HOME", "VOICE")
                l.WORK -> listOf("WORK", "VOICE")
                l.MAIN -> listOf("MAIN")
                l.HOME_FAX -> listOf("HOME", "FAX")
                l.WORK_FAX -> listOf("WORK", "FAX")
                l.PAGER -> listOf("PAGER")
                l.OTHER -> listOf("OTHER", "VOICE")
                else -> null
            }
            else -> when (label) {
                l.HOME -> listOf("HOME")
                l.WORK -> listOf("WORK")
                l.OTHER -> listOf("OTHER")
                else -> null
            }
        }
    }

    /** iOS's built-in labels go in X-ABLabel as "_$!<Name>!$_"; any other label is written as typed. */
    private val BUILT_IN = mapOf(
        "homepage" to "HomePage", "school" to "School", "other" to "Other",
        "home" to "Home", "work" to "Work", "mobile" to "Mobile",
    )

    private fun abLabel(label: ContactCard.Label) = BUILT_IN[label.text]?.let { "_\$!<$it>!\$_" } ?: label.text

    private fun fromAbLabel(text: String): ContactCard.Label {
        val token = Regex("^_\\\$!<(.+)>!\\\$_\$").find(text)?.groupValues?.get(1) ?: return ContactCard.Label(text)
        return ContactCard.Label(BUILT_IN.entries.firstOrNull { it.value == token }?.key ?: token.lowercase())
    }

    /** What iOS expects in a phone handle: the digits only. */
    fun phoneDigits(phone: String) = phone.filter(Char::isDigit)

    /** iOS's year for a birthday without one (with X-APPLE-OMIT-YEAR). */
    const val NO_YEAR = 1604

    /** "X-SOCIALPROFILE;type=twitter;x-user=ada:https://x.com/ada": the username from x-user, else from the link. */
    private fun social(l: Line): ContactCard.Social? {
        val service = l.types.firstOrNull { it.isNotBlank() && it != "pref" } ?: return null
        val value = decode(l).trim()
        val user = l.param("x-user")?.trim('"')?.trim()?.takeIf { it.isNotEmpty() }
            ?: value.removePrefix("x-apple:").substringAfter("://").trimEnd('/').substringAfterLast('/').removePrefix("@")
        return user.takeIf { it.isNotBlank() }?.let { ContactCard.Social(service, it) }
    }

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
        val group = head[0].substringBefore('.', "").takeIf { it.isNotEmpty() }?.lowercase()
        return Line(name, head.drop(1), line.substring(colon + 1), group)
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
