package io.github.warren.namedrop.mycard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AtomicFile
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.airdrop.OurCard
import io.github.warren.namedrop.poster.Heic
import io.github.warren.namedrop.poster.Poster
import io.github.warren.namedrop.poster.PosterMaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.concurrent.thread

/**
 * The user's own Contact Poster, sent with their card. Kept apart from the card (it's far bigger, and
 * other apps can't read it), as the very vCard lines a swap sends; what the app shows is read back
 * from them, so it's what the iPhone gets.
 */
class MyPoster private constructor(val lines: String, val poster: Poster) {
    companion object {
        /** An iPhone's screen, and a photo a little larger, for its motion effect as the phone tilts. */
        private val SHAPE = PosterMaker.Shape(width = 1320, height = 2796, visibleWidth = 1206, visibleHeight = 2622)
        const val WIDTH = 1206
        const val HEIGHT = 2622

        private val _current = MutableStateFlow<MyPoster?>(null)
        val current: StateFlow<MyPoster?> = _current.asStateFlow()

        private fun file(context: Context) = AtomicFile(File(context.filesDir, "myposter.txt"))

        /** Reads the saved poster in the background. */
        fun load(context: Context) {
            thread(name = "load-poster") {
                val lines = runCatching { String(file(context).readFully(), Charsets.US_ASCII) }.getOrNull() ?: return@thread
                read(lines)?.let { _current.compareAndSet(null, it) }
            }
        }

        /** Shown and sent from now on, or no poster when null. The file is written in the background. */
        fun save(context: Context, poster: MyPoster?) {
            _current.value = poster
            thread(name = "save-poster") { write(context.applicationContext) }
        }

        /** Debug builds: shown and sent until the app restarts, never saved. */
        fun preview(poster: MyPoster) { _current.value = poster }

        @Synchronized
        private fun write(context: Context) {
            val f = file(context)
            val latest = _current.value
            if (latest == null) return f.delete()
            val out = runCatching { f.startWrite() }.onFailure { AppLog.e("couldn't save the poster", it) }.getOrNull() ?: return
            runCatching { out.write(latest.lines.toByteArray(Charsets.US_ASCII)) }
                .onSuccess { f.finishWrite(out) }
                .onFailure { f.failWrite(out); AppLog.e("couldn't save the poster", it) }
        }

        /** A poster of the middle of [image], as much of it as fills the screen (a contact's calling card, say). */
        suspend fun make(context: Context, image: ByteArray): MyPoster = withContext(Dispatchers.Default) {
            val photo = Photos.decodeToFill(image, WIDTH, HEIGHT)
            val scale = minOf(photo.width.toDouble() / WIDTH, photo.height.toDouble() / HEIGHT)
            val w = (WIDTH * scale).toInt().coerceIn(1, photo.width)
            val h = (HEIGHT * scale).toInt().coerceIn(1, photo.height)
            val left = (photo.width - w) / 2
            val top = (photo.height - h) / 2
            make(context, photo, Rect(left, top, left + w, top + h))
        }

        /** A poster of the [crop] part of [photo], which fills the screen. Takes about 2 s. */
        suspend fun make(context: Context, photo: Bitmap, crop: Rect): MyPoster = withContext(Dispatchers.Default) {
            val s = SHAPE
            val whole = createBitmap(s.width, s.height)
            val onScreen = RectF(s.x.toFloat(), s.y.toFloat(), (s.x + s.visibleWidth).toFloat(), (s.y + s.visibleHeight).toFloat())
            // Around the crop goes the rest of the photo; where it ends, its mirror image.
            val shader = BitmapShader(photo, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
                setLocalMatrix(Matrix().apply { setRectToRect(RectF(crop), onScreen, Matrix.ScaleToFit.FILL) })
            }
            Canvas(whole).drawPaint(Paint(Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
            val visible = Bitmap.createBitmap(whole, s.x.toInt(), s.y.toInt(), s.visibleWidth, s.visibleHeight)
            val watchHeight = WIDTH * WATCH_HEIGHT / WATCH_WIDTH
            val watch = Bitmap.createBitmap(visible, 0, (HEIGHT - watchHeight) / 2, WIDTH, watchHeight).scale(WATCH_WIDTH, WATCH_HEIGHT)
            val (screen, around, still) = listOf(visible, whole.scale(s.width / 2, s.height / 2), watch)
                .map { async { Heic.encode(it, context.cacheDir) } }.awaitAll()
            val lines = PosterMaker.vcardLines(PosterMaker.wallpaper(PosterMaker.bundle(s, screen, around)), still).joinToString("\r\n")
            checkNotNull(read(lines)) { "the poster doesn't read back" }
        }

        // Multiples of 32: the Pixel 10 garbles a small HEIC of some other sizes (396 x 484, say).
        private const val WATCH_WIDTH = 416
        private const val WATCH_HEIGHT = 512

        internal fun read(lines: String): MyPoster? =
            Poster.fromVCard("BEGIN:VCARD\r\n$lines\r\nEND:VCARD\r\n".toByteArray(Charsets.US_ASCII))?.let { MyPoster(lines, it) }
    }

    /** [card] with this poster in it. */
    fun addTo(card: OurCard): OurCard {
        val own = String(card.vcard, Charsets.UTF_8).trimEnd().removeSuffix("END:VCARD")
        return OurCard(card.fullName, card.handle, "$own$lines\r\nEND:VCARD\r\n".toByteArray(Charsets.UTF_8))
    }
}
