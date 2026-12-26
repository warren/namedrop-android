package io.github.warren.namedrop.mycard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Contact photos: a square JPEG, about the size an iPhone sends. */
object Photos {
    private const val SIDE = 600
    private const val QUALITY = 85
    private const val MAX_PIXELS = 20e6 // a bitmap over 100 MB can't be drawn

    /** Decodes [uri] (from the photo picker), shrunk so the short side stays at least twice [SIDE] px, for cropping. */
    fun decode(context: Context, uri: Uri): Bitmap = decode(ImageDecoder.createSource(context.contentResolver, uri))

    /** Decodes [uri] for a poster: up to 1.5 times what filling a [width] x [height] screen takes, to leave room to zoom. */
    fun decodeToFill(context: Context, uri: Uri, width: Int, height: Int): Bitmap =
        decodeToFill(ImageDecoder.createSource(context.contentResolver, uri), width, height)

    fun decodeToFill(image: ByteArray, width: Int, height: Int): Bitmap =
        decodeToFill(ImageDecoder.createSource(ByteBuffer.wrap(image)), width, height)

    private fun decodeToFill(source: ImageDecoder.Source, width: Int, height: Int): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width.toDouble()
            val h = info.size.height.toDouble()
            val scale = minOf(1.0, 1.5 * max(width / w, height / h), sqrt(MAX_PIXELS / (w * h)))
            if (scale < 1) decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
        }

    /** Decodes, crops the middle square and scales to [SIDE] px (an imported contact's photo, say). */
    fun squareJpeg(image: ByteArray): ByteArray = jpeg(decode(ImageDecoder.createSource(ByteBuffer.wrap(image))))

    /** The [crop] square of [bitmap] (the middle square when null), scaled to [SIDE] px, as JPEG. */
    fun jpeg(bitmap: Bitmap, crop: Rect? = null): ByteArray {
        val short = min(bitmap.width, bitmap.height)
        val r = crop ?: Rect((bitmap.width - short) / 2, (bitmap.height - short) / 2, (bitmap.width + short) / 2, (bitmap.height + short) / 2)
        val square = Bitmap.createBitmap(bitmap, r.left, r.top, r.width(), r.height())
        val side = min(r.width(), SIDE)
        val scaled = if (r.width() == side && r.height() == side) square else square.scale(side, side)
        return ByteArrayOutputStream(max(side * side / 8, 1024)).also { scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray()
    }

    private fun decode(source: ImageDecoder.Source): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val short = min(info.size.width, info.size.height)
        if (short > SIDE * 4) decoder.setTargetSampleSize(short / (SIDE * 2))
    }
}
