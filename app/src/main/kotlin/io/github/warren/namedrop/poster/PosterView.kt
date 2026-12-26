package io.github.warren.namedrop.poster

import android.graphics.ImageDecoder
import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.ui.theme.Ios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.ui.BigName

/**
 * Someone's Contact Poster, full screen, as an iPhone shows it: the photo filling the screen,
 * their name in the poster's style, and with depth on, the cut-out foreground over the name.
 * Without a [name], just the photo.
 * Draws nothing until the layers are decoded.
 */
@Composable
fun PosterBackdrop(poster: Poster, name: String?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val wPx = constraints.maxWidth
        val hPx = constraints.maxHeight
        val fit = remember(poster, wPx, hPx) { Fit(poster, wPx, hPx) }
        val layers by produceState<List<Placed>?>(null, fit) {
            value = withContext(Dispatchers.Default) { fit.decode() }
        }
        val placed = layers ?: return@BoxWithConstraints
        if (name == null) {
            Layers(placed)
            return@BoxWithConstraints
        }
        val behind = placed.filter { !(poster.depth && it.layer.inFront) }
        val front = placed.filter { poster.depth && it.layer.inFront }
        Layers(behind)
        val t = fit.toScreen(poster.title ?: defaultTitle(poster))
        val color = poster.titleColor?.let { Color(it) } ?: Color.White
        with(density) {
            Box(
                Modifier.offset { IntOffset(t.left, t.top) }.size(t.width().toDp(), t.height().toDp()),
                contentAlignment = Alignment.Center,
            ) {
                PosterName(name, t.height().toDp(), poster.titleWeight, color)
            }
        }
        Layers(front)
    }
}

/** The name on a poster, as large as fits its area, [height] tall. */
@Composable
fun PosterName(name: String, height: Dp, weight: Int = 510, color: Color = Color.White) {
    val largest = with(LocalDensity.current) { (height * 0.9f).toSp() }
    BasicText(
        name,
        style = Ios.type.largeTitle.copy(fontWeight = FontWeight(weight), color = color, textAlign = TextAlign.Center),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        // The smallest size has to stay below the largest, in a small preview too.
        autoSize = TextAutoSize.StepBased(minFontSize = minOf(20f, largest.value / 2).sp, maxFontSize = largest, stepSize = 1.sp),
    )
}

/**
 * The name over a poster on the swap screen, [height] tall: low, just above the [line] of what's shared
 * and the buttons (measured on an iPhone). The crop screen shows the same in small.
 */
@Composable
fun PosterCard(name: String, height: Dp, modifier: Modifier = Modifier, line: @Composable () -> Unit = {}) = Column(
    modifier.fillMaxSize().padding(bottom = height * 0.174f).padding(horizontal = 28.dp),
    verticalArrangement = Arrangement.Bottom,
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    BigName(name, largest = 60.sp)
    Spacer(Modifier.height(height * 0.016f))
    Box(Modifier.height(37.dp), contentAlignment = Alignment.Center) { line() }
}

/** Just the poster's photo, [width] wide, for a small preview. */
@Composable
fun PosterThumbnail(poster: Poster, width: Dp, modifier: Modifier = Modifier) {
    val height = width * (poster.visible.h / poster.visible.w).toFloat()
    val px = with(LocalDensity.current) { width.roundToPx() }
    val image by produceState<ImageBitmap?>(null, poster, px) {
        value = withContext(Dispatchers.Default) { runCatching { CallingCard.flatten(poster, px).asImageBitmap() }.getOrNull() }
    }
    Box(modifier.size(width, height)) { image?.let { Image(it, contentDescription = null, Modifier.fillMaxSize()) } }
}

@Composable
private fun Layers(list: List<Placed>) {
    if (list.isEmpty()) return
    Canvas(Modifier.fillMaxSize()) {
        for (p in list) drawImage(p.image, dstOffset = IntOffset(p.at.left, p.at.top), dstSize = IntSize(p.at.width(), p.at.height()))
    }
}

/** No name area in the bundle: across the top, as on a contact poster. */
private fun defaultTitle(p: Poster) = Poster.Rect(p.visible.x + p.visible.w * 0.1, p.visible.y + p.visible.h * 0.12, p.visible.w * 0.8, p.visible.h * 0.1)

private class Placed(val layer: Poster.Layer, val image: ImageBitmap, val at: AndroidRect)

/** Maps the poster photo onto the screen: its visible part fills the screen, centred. */
private class Fit(val poster: Poster, val w: Int, val h: Int) {
    val scale = max(w / poster.visible.w, h / poster.visible.h)
    val ox = w / 2.0 - (poster.visible.x + poster.visible.w / 2) * scale
    val oy = h / 2.0 - (poster.visible.y + poster.visible.h / 2) * scale

    fun toScreen(r: Poster.Rect) = AndroidRect(
        (ox + r.x * scale).roundToInt(),
        (oy + r.y * scale).roundToInt(),
        (ox + (r.x + r.w) * scale).roundToInt(),
        (oy + (r.y + r.h) * scale).roundToInt(),
    )

    /**
     * Each layer decoded at screen scale and cut to the screen, so none is bigger than the screen.
     * The layer images are the visible part of the photo (they're its exact size), so they go
     * there; their frames in the bundle are larger, for iOS's tilt motion.
     */
    fun decode(): List<Placed> = poster.layers.mapNotNull { layer ->
        val dst = toScreen(poster.visible)
        val shown = AndroidRect(dst).apply { if (!intersect(0, 0, w, h)) return@mapNotNull null }
        runCatching {
            val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(layer.heic))) { d, _, _ ->
                d.setTargetSize(dst.width().coerceAtLeast(1), dst.height().coerceAtLeast(1))
                d.crop = AndroidRect(shown.left - dst.left, shown.top - dst.top, shown.right - dst.left, shown.bottom - dst.top)
                d.allocator = ImageDecoder.ALLOCATOR_HARDWARE
            }
            Placed(layer, bmp.asImageBitmap(), shown)
        }.onFailure { AppLog.e("poster layer ${layer.id} didn't decode", it) }.getOrNull()
    }
}
