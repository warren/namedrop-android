package io.github.warren.namedrop.poster

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.heifwriter.HeifWriter
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

/** HEIC images, which is what a Contact Poster holds. Slow: not on the main thread. */
object Heic {
    // The Pixel 10's encoder sometimes leaves a dark patch in a smooth area, at some sizes and
    // qualities and not others. So each image is read back, and a damaged one is tried again.
    private val QUALITIES = listOf(85, 80, 90)
    private const val BLOCK = 16
    private const val DAMAGED = 22.0

    /** [bitmap] as HEIC; an odd edge loses a pixel. [tempDir] holds the file while it's written. */
    fun encode(bitmap: Bitmap, tempDir: File): ByteArray {
        val w = bitmap.width / 2 * 2
        val h = bitmap.height / 2 * 2
        val even = if (w == bitmap.width && h == bitmap.height) bitmap else Bitmap.createBitmap(bitmap, 0, 0, w, h)
        var best: Pair<ByteArray, Double>? = null
        for (quality in QUALITIES) {
            val heic = write(even, quality, tempDir)
            val off = worstBlock(even, heic)
            if (best == null || off < best.second) best = heic to off
            if (off <= DAMAGED) break
        }
        return best!!.first
    }

    private fun write(bitmap: Bitmap, quality: Int, tempDir: File): ByteArray {
        val f = File.createTempFile("poster", ".heic", tempDir)
        try {
            HeifWriter.Builder(f.path, bitmap.width, bitmap.height, HeifWriter.INPUT_MODE_BITMAP)
                .setQuality(quality).setMaxImages(1).build().use {
                    it.start()
                    it.addBitmap(bitmap)
                    it.stop(20_000)
                }
            return f.readBytes()
        } finally {
            f.delete()
        }
    }

    /** How far the worst [BLOCK] px square of [heic] is from [original]: mean difference per channel, 0-255. */
    private fun worstBlock(original: Bitmap, heic: ByteArray): Double {
        val back = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(heic))) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val w = original.width
        val a = IntArray(w * BLOCK)
        val b = IntArray(w * BLOCK)
        var worst = 0
        for (top in 0..original.height - BLOCK step BLOCK) {
            original.getPixels(a, 0, w, 0, top, w, BLOCK)
            back.getPixels(b, 0, w, 0, top, w, BLOCK)
            for (left in 0..w - BLOCK step BLOCK) {
                var sum = 0
                for (y in 0 until BLOCK) for (x in 0 until BLOCK) {
                    val p = a[y * w + left + x]
                    val q = b[y * w + left + x]
                    sum += abs((p shr 16 and 255) - (q shr 16 and 255)) + abs((p shr 8 and 255) - (q shr 8 and 255)) + abs((p and 255) - (q and 255))
                }
                if (sum > worst) worst = sum
            }
        }
        back.recycle()
        return worst / (3.0 * BLOCK * BLOCK)
    }
}
