package io.github.warren.namedrop.mycard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import io.github.warren.namedrop.airdrop.OurCard
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * Debug builds: a card with every field a contact can hold plus a photo, to see which fields an
 * iPhone keeps from NameDrop. All values are fictional (555-01xx numbers, example.com).
 */
object TestCard {
    @Volatile var enabled = false

    /** Our card with the test fields added, or [card] unchanged when the test is off. */
    fun apply(card: OurCard?): OurCard? {
        if (!enabled || card == null) return card
        return OurCard(card.fullName, card.handle, vcard(card.fullName, card.vcard))
    }

    private fun vcard(name: String, base: ByteArray): ByteArray {
        // Keep the user's own N/FN/TEL/EMAIL lines, then add the test fields before END.
        val own = String(base, Charsets.UTF_8).lines()
            .map { it.trimEnd('\r') }
            .filter { it.isNotEmpty() && !it.startsWith("END:VCARD", ignoreCase = true) }
        val extra = listOf(
            "NICKNAME:Tester",
            "ORG:Test Org;Test Dept",
            "TITLE:Test Title",
            "TEL;type=WORK;type=VOICE:+1 (555) 010-0199",
            "EMAIL;type=INTERNET;type=WORK:namedrop-test@example.com",
            "ADR;type=HOME:;;1 Test Street;Testville;CA;94000;United States",
            "BDAY:1990-01-02",
            "URL;type=HOME:https://example.com/namedrop-test",
            "X-SOCIALPROFILE;type=twitter:https://x.com/example",
            "NOTE:NameDrop field test",
        )
        val photo = fold("PHOTO;ENCODING=b;TYPE=JPEG:" + Base64.getEncoder().encodeToString(photoJpeg(name)))
        return (own + extra + photo + "END:VCARD").joinToString("\r\n", postfix = "\r\n").toByteArray(Charsets.UTF_8)
    }

    /** vCard 3.0 line folding: 75 octets, continuation lines start with a space. */
    private fun fold(line: String): String = line.chunked(74).joinToString("\r\n ")

    /** A landscape test image for the crop screen (debug builds). */
    fun testBitmap(): Bitmap {
        val w = 1600
        val h = 1000
        val bmp = createBitmap(w, h)
        val c = Canvas(bmp)
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF5AC8FA.toInt(), 0xFF5856D6.toInt(), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFCC00.toInt() }
        c.drawCircle(w * 0.7f, h * 0.4f, 160f, dot)
        return bmp
    }

    /** A 400 x 400 gradient square with initials, as a JPEG. */
    private fun photoJpeg(name: String): ByteArray {
        val size = 400
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), 0xFFFF9500.toInt(), 0xFFFF2D55.toInt(), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
        val initials = name.split(' ').filter { it.isNotBlank() }.let { if (it.size > 1) "${it.first()[0]}${it.last()[0]}" else name.take(1) }.uppercase()
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 170f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        c.drawText(initials, size / 2f, size / 2f - (text.descent() + text.ascent()) / 2, text)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }
}
