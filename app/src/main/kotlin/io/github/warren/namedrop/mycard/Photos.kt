package io.github.warren.namedrop.mycard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/** Contact photos: a centre-cropped square JPEG, about the size an iPhone sends. */
object Photos {
    private const val SIDE = 600
    private const val QUALITY = 85

    /** Decodes [uri] (from the photo picker), crops the middle square, scales it to [SIDE] px. */
    fun squareJpeg(context: Context, uri: Uri): ByteArray {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val short = min(info.size.width, info.size.height)
            if (short > SIDE * 2) decoder.setTargetSampleSize(short / SIDE / 2 * 2)
        }
        val short = min(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - short) / 2, (decoded.height - short) / 2, short, short)
        val side = min(short, SIDE)
        val scaled = if (short == side) square else square.scale(side, side)
        return ByteArrayOutputStream(max(side * side / 8, 1024)).also { scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray()
    }
}
