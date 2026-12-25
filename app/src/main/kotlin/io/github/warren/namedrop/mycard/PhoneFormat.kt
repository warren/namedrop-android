package io.github.warren.namedrop.mycard

import android.content.Context
import android.telephony.PhoneNumberFormattingTextWatcher
import android.telephony.TelephonyManager
import android.text.Selection
import android.text.SpannableStringBuilder
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.insert
import java.util.Locale

/**
 * Phone numbers the way iPhone Contacts shows them. You type only the digits; the field adds the
 * rest as you go. US and Canadian numbers look like (234) 567-8901 or +1 (234) 567-8901; Android's
 * own formatter does every other country's, by the country code or else the phone's [region].
 * Numbers that fit no style, or hold more than digits (an extension, letters), stay as typed.
 */
object PhoneFormat {
    private val NORTH_AMERICA = setOf("US", "CA")
    private const val SEPARATORS = " ()-./\u00A0\u202F\u2011\u2013"

    /** Formats bare digits (with their "+") for a region. Android's; tests put their own here. */
    internal var byCountry: (digits: String, region: String) -> String = ::androidFormat

    /** The SIM's country code, or blank without a SIM. Asked each time: a SIM can come and go. */
    internal var simCountry: () -> String = { "" }

    fun init(context: Context) {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        // Throws on a device without telephony. Needs no permission.
        simCountry = { runCatching { telephony?.simCountryIso }.getOrNull().orEmpty() }
    }

    /**
     * Where the user's own number is likely from: the SIM's country, else the language setting's. Not
     * the network's, which is wherever they are now.
     */
    fun region(): String = simCountry().ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)

    /** Digits only, with a leading "+" kept. */
    fun compact(value: String): String {
        val t = value.trim()
        val digits = t.filter(Char::isDigit)
        return if (t.startsWith("+")) "+$digits" else digits
    }

    /** For showing a number anywhere outside the editor. */
    fun display(value: String, region: String = region()): String =
        formatted(value, region) ?: value.trim()

    /** What the editor holds for [value]: bare digits when the field will format it, else as it was. */
    fun editable(value: String, region: String = region()): String =
        if (formatted(value, region) != null) compact(value) else value

    /** [value] with its separators, or null when it should stay as typed. */
    private fun formatted(value: String, region: String): String? {
        val v = value.trim()
        if (!v.removePrefix("+").all { it.isDigit() || it in SEPARATORS }) return null
        val c = compact(v)
        val out = when {
            c.startsWith("+1") -> northAmerican("+1 ", c.drop(2))
            // "+44 (0)20 …": the brackets say to leave the 0 out, so they have to stay.
            c.startsWith("+") -> if ('(' in v) null else byCountry(c, region)
            region !in NORTH_AMERICA -> byCountry(c, region)
            c.startsWith("1") -> northAmerican("1 ", c.drop(1))
            else -> northAmerican("", c)
        }?.trim()
        return out?.takeIf { it != c && compact(it) == c }
    }

    private fun northAmerican(prefix: String, rest: String): String? {
        val n = rest.length
        return when {
            // No area code starts with 0 or 1, so this is another country's number.
            n == 0 || rest[0] in "01" -> null
            prefix.isEmpty() && n <= 3 -> rest
            prefix.isEmpty() && n <= 7 -> rest.take(3) + "-" + rest.drop(3)
            n <= 2 -> "$prefix($rest"
            n == 3 -> "$prefix($rest)"
            n <= 6 -> "$prefix(${rest.take(3)}) ${rest.drop(3)}"
            n <= 10 -> "$prefix(${rest.take(3)}) ${rest.substring(3, 6)}-${rest.drop(6)}"
            else -> null
        }
    }

    /** Android's as-you-type formatter only comes as a text watcher, so hand it a text to watch. */
    private fun androidFormat(digits: String, region: String): String {
        val text = SpannableStringBuilder(digits)
        Selection.setSelection(text, text.length)
        PhoneNumberFormattingTextWatcher(region).afterTextChanged(text)
        return text.toString()
    }

    /** Drops the separators typed or pasted with a number that [output] will format. */
    val input = InputTransformation {
        val now = asCharSequence().toString()
        val bare = editable(now)
        if (bare != now) replace(0, length, bare)
    }

    /** Shows the bare digits formatted; the field's text (and the card) keep only the digits. */
    val output = OutputTransformation {
        val raw = asCharSequence().toString()
        if (raw == compact(raw)) insertFormatting(display(raw))
    }

    /** Turns the buffer's digits into [formatted] by inserting the characters in between. */
    private fun TextFieldBuffer.insertFormatting(formatted: String) {
        var pos = 0
        for (ch in formatted) {
            if (ch.isDigit() || ch == '+') pos++ else insert(pos++, ch.toString())
        }
    }
}
