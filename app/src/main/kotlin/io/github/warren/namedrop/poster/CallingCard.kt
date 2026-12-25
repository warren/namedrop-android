package io.github.warren.namedrop.poster

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.roundToInt

/**
 * An Apple Contact Poster as a Google Contacts calling card. Google Contacts reads a calling card
 * from a vCard's X-CALL-BACKGROUND (a base64 image, like PHOTO), so the card handed to Contacts can
 * carry one: the poster's photo with its cut-out subject, without the name (Contacts draws that).
 */
object CallingCard {
    private const val WIDTH = 1080
    private const val QUALITY = 88

    /** The poster flattened to a phone-shaped JPEG, or null if its layers don't decode. */
    fun jpeg(poster: Poster, width: Int = WIDTH): ByteArray? = runCatching {
        val flat = flatten(poster, width)
        ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray().also { flat.recycle() }
    }.getOrNull()

    /** The poster's layers as one picture, [width] px wide. Throws if one doesn't decode. */
    fun flatten(poster: Poster, width: Int): Bitmap {
        val v = poster.visible
        val height = (width * v.h / v.w).roundToInt()
        require(poster.layers.isNotEmpty() && height > 0)
        val out = createBitmap(width, height)
        try {
            val canvas = Canvas(out)
            // Background, then the subject over it. The layer images are the visible part exactly.
            for (layer in poster.layers) {
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(layer.heic))) { d, _, _ ->
                    d.setTargetSize(width, height)
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                canvas.drawBitmap(bmp, null, Rect(0, 0, width, height), null)
                bmp.recycle()
            }
            return out
        } catch (e: Exception) {
            out.recycle()
            throw e
        }
    }

    /** [vcard] with [jpeg] added as its calling card, just before END:VCARD. */
    fun addTo(vcard: ByteArray, jpeg: ByteArray): ByteArray {
        val text = String(vcard, Charsets.ISO_8859_1)
        val end = Regex("(?im)^END:VCARD").findAll(text).lastOrNull()?.range?.first ?: return vcard
        val line = "X-CALL-BACKGROUND;ENCODING=B;TYPE=JPEG:" + Base64.getEncoder().encodeToString(jpeg)
        val folded = line.chunked(74).joinToString("\r\n ") + "\r\n"
        val before = text.substring(0, end).let { if (it.endsWith("\n")) it else it + "\r\n" }
        return (before + folded + text.substring(end)).toByteArray(Charsets.ISO_8859_1)
    }
}
