package io.github.warren.namedrop.mycard

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.warren.namedrop.R
import io.github.warren.namedrop.poster.PosterMaker
import io.github.warren.namedrop.poster.PosterName
import io.github.warren.namedrop.ui.theme.Ios
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Crop a picked photo: drag and pinch it under a circle, then Choose. Fills the whole screen, with
 * the sheet's Cancel / title / Choose bar on top. [onChoose] gets the square of [bitmap] (in its own
 * pixels) that the circle covers. With a [posterName], the crop is a poster instead: the shape of an
 * iPhone's screen, with the name where the iPhone puts it.
 */
@Composable
fun PhotoCropper(bitmap: Bitmap, posterName: String? = null, onChoose: (Rect) -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // A dialog window is inset and dimmed by default; make it the whole screen, edge to edge.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.apply {
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setDimAmount(0f)
                WindowCompat.setDecorFitsSystemWindows(this, false)
            }
        }
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        var zoom by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) } // image centre from the circle's centre, px
        var frame by remember { mutableStateOf(Size(1f, 1f)) } // the crop: the circle's square, or the poster, px
        val poster = posterName != null
        val margin = with(LocalDensity.current) { (if (poster) 40.dp else 16.dp).toPx() }
        val corner = with(LocalDensity.current) { 32.dp.toPx() }

        // At zoom 1 the photo just covers the crop.
        fun scale() = max(frame.width / bitmap.width, frame.height / bitmap.height) * zoom
        // Keep the crop covered by the photo.
        fun clamp(o: Offset): Offset {
            val s = scale()
            val maxX = max(0f, (bitmap.width * s - frame.width) / 2)
            val maxY = max(0f, (bitmap.height * s - frame.height) / 2)
            return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        zoom = (zoom * gestureZoom).coerceIn(1f, MAX_ZOOM)
                        offset = clamp(offset + pan)
                    }
                },
            ) {
                frame = if (poster) {
                    val w = min(size.width - 2 * margin, (size.height - 6.5f * margin) * MyPoster.WIDTH / MyPoster.HEIGHT)
                    Size(w, w * MyPoster.HEIGHT / MyPoster.WIDTH)
                } else {
                    (min(size.width, size.height) - 2 * margin).let { Size(it, it) }
                }
                val s = scale()
                val drawn = Size(bitmap.width * s, bitmap.height * s)
                val topLeft = center + offset - Offset(drawn.width / 2, drawn.height / 2)
                drawImage(
                    image,
                    dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
                    dstSize = IntSize(drawn.width.roundToInt(), drawn.height.roundToInt()),
                )
                // Shade the whole screen except the crop.
                val hole = androidx.compose.ui.geometry.Rect(center - Offset(frame.width / 2, frame.height / 2), frame)
                val shade = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                    if (poster) addRoundRect(RoundRect(hole, CornerRadius(corner))) else addOval(hole)
                }
                drawPath(shade, Color.Black.copy(alpha = 0.65f))
                val line = Color.White.copy(alpha = 0.6f)
                if (poster) {
                    drawRoundRect(line, hole.topLeft, hole.size, CornerRadius(corner), Stroke(1.dp.toPx()))
                } else {
                    drawCircle(line, radius = frame.width / 2, center = center, style = Stroke(1.dp.toPx()))
                }
            }
            if (posterName != null) {
                with(LocalDensity.current) {
                    // The name's area is measured from the bottom left of the poster.
                    val fromCentre = frame.height * (0.5 - PosterMaker.TITLE_Y - PosterMaker.TITLE_H / 2)
                    val height = (frame.height * PosterMaker.TITLE_H).toFloat().toDp()
                    Box(
                        Modifier.align(Alignment.Center).offset { IntOffset(0, fromCentre.roundToInt()) }
                            .size((frame.width * PosterMaker.TITLE_W).toFloat().toDp(), height),
                        contentAlignment = Alignment.Center,
                    ) { if (height > 10.dp) PosterName(posterName, height) }
                }
            }
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.mycard_cancel), style = Ios.type.body, color = Ios.colors.tint)
                }
                Text(
                    stringResource(if (poster) R.string.mycard_crop_poster else R.string.mycard_crop),
                    style = Ios.type.headline,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val s = scale()
                    val w = (frame.width / s).roundToInt().coerceIn(1, bitmap.width)
                    val h = (frame.height / s).roundToInt().coerceIn(1, bitmap.height)
                    val cx = bitmap.width / 2f - offset.x / s
                    val cy = bitmap.height / 2f - offset.y / s
                    val left = (cx - w / 2f).roundToInt().coerceIn(0, bitmap.width - w)
                    val top = (cy - h / 2f).roundToInt().coerceIn(0, bitmap.height - h)
                    // The photo picture has to be exactly square; rounding can leave it a pixel off.
                    if (poster) onChoose(Rect(left, top, left + w, top + h)) else min(w, h).let { onChoose(Rect(left, top, left + it, top + it)) }
                }) {
                    Text(stringResource(R.string.mycard_choose), style = Ios.type.headline, color = Ios.colors.tint)
                }
            }
        }
    }
}

private const val MAX_ZOOM = 5f
