package io.github.warren.namedrop.mycard

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.insert
import java.util.Locale

/**
 * Phone numbers the way iPhone Contacts shows them in the US and Canada: (123) 456-7890,
 * 456-7890, 1 (123) 456-7890, +1 (123) 456-7890. You type only the digits; the field adds the
 * rest as you go. Numbers that don't fit (another country's, or too long) are left as typed.
 * Phones set to another region keep numbers exactly as typed.
 */
object PhoneFormat {
    private val REGIONS = setOf("US", "CA")

    fun enabled(region: String = Locale.getDefault().country) = region in REGIONS

    /** Digits only, with a leading "+" kept. */
    fun compact(value: String): String {
        val t = value.trim()
        val digits = t.filter(Char::isDigit)
        return if (t.startsWith("+")) "+$digits" else digits
    }

    /** [value] formatted, or unchanged if it isn't a number this style fits. */
    fun format(value: String): String {
        val c = compact(value)
        val (prefix, rest) = when {
            c.startsWith("+1") -> "+1 " to c.drop(2)
            c.startsWith("+") -> return value
            c.startsWith("1") && c.length > 1 -> "1 " to c.drop(1)
            else -> "" to c
        }
        if (rest.isEmpty()) return c
        val n = rest.length
        return when {
            prefix.isEmpty() && n <= 3 -> rest
            prefix.isEmpty() && n <= 7 -> rest.take(3) + "-" + rest.drop(3)
            n <= 2 -> "$prefix($rest"
            n == 3 -> "$prefix($rest)"
            n <= 6 -> "$prefix(${rest.take(3)}) ${rest.drop(3)}"
            n <= 10 -> "$prefix(${rest.take(3)}) ${rest.substring(3, 6)}-${rest.drop(6)}"
            else -> value
        }
    }

    /** Whether [value] is a number this style formats (so the field keeps it as bare digits). */
    fun fits(value: String): Boolean = format(compact(value)) != compact(value) || compact(value).length <= 3

    /** For showing a number anywhere outside the editor. */
    fun display(value: String, region: String = Locale.getDefault().country): String =
        if (enabled(region) && fits(value)) format(value) else value.trim()

    /** What the editor holds for [value]: bare digits when the field will format it, else as it was. */
    fun editable(value: String, region: String = Locale.getDefault().country): String =
        if (enabled(region) && fits(value)) compact(value) else value

    /** Drops anything typed or pasted besides digits (and a leading "+"), when the result fits. */
    val input = InputTransformation {
        val now = asCharSequence().toString()
        val c = compact(now)
        if (c != now && fits(c)) replace(0, length, c)
    }

    /** Shows the bare digits formatted; the field's text (and the card) keep only the digits. */
    val output = OutputTransformation {
        val raw = asCharSequence().toString()
        if (raw != compact(raw) || !fits(raw)) return@OutputTransformation
        insertFormatting(format(raw))
    }

    /** Turns the buffer's digits into [formatted] by inserting the characters in between. */
    private fun TextFieldBuffer.insertFormatting(formatted: String) {
        var pos = 0
        for (ch in formatted) {
            if (ch.isDigit() || ch == '+') pos++ else insert(pos++, ch.toString())
        }
    }
}
