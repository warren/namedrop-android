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
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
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
import io.github.warren.namedrop.ui.theme.Ios
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Crop a picked photo: drag and pinch it under a circle, then Choose. Fills the whole screen, with
 * the sheet's Cancel / title / Choose bar on top. [onChoose] gets the square of [bitmap] (in its own
 * pixels) that the circle covers.
 */
@Composable
fun PhotoCropper(bitmap: Bitmap, onChoose: (Rect) -> Unit, onCancel: () -> Unit) {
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
        var circle by remember { mutableFloatStateOf(1f) } // the circle's diameter, px
        val margin = with(LocalDensity.current) { 16.dp.toPx() }

        // At zoom 1 the photo's short side just fills the circle.
        fun scale() = circle / min(bitmap.width, bitmap.height) * zoom
        // Keep the circle covered by the photo.
        fun clamp(o: Offset): Offset {
            val s = scale()
            val maxX = max(0f, (bitmap.width * s - circle) / 2)
            val maxY = max(0f, (bitmap.height * s - circle) / 2)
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
                circle = min(size.width, size.height) - 2 * margin
                val s = scale()
                val drawn = Size(bitmap.width * s, bitmap.height * s)
                val topLeft = center + offset - Offset(drawn.width / 2, drawn.height / 2)
                drawImage(
                    image,
                    dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
                    dstSize = IntSize(drawn.width.roundToInt(), drawn.height.roundToInt()),
                )
                // Shade the whole screen except the circle.
                val shade = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                    addOval(androidx.compose.ui.geometry.Rect(center, circle / 2))
                }
                drawPath(shade, Color.Black.copy(alpha = 0.65f))
                drawCircle(Color.White.copy(alpha = 0.6f), radius = circle / 2, center = center, style = Stroke(1.dp.toPx()))
            }
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.mycard_cancel), style = Ios.type.body, color = Ios.colors.tint)
                }
                Text(
                    stringResource(R.string.mycard_crop),
                    style = Ios.type.headline,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val s = scale()
                    val side = (circle / s).roundToInt().coerceAtMost(min(bitmap.width, bitmap.height))
                    val cx = bitmap.width / 2f - offset.x / s
                    val cy = bitmap.height / 2f - offset.y / s
                    val left = (cx - side / 2f).roundToInt().coerceIn(0, bitmap.width - side)
                    val top = (cy - side / 2f).roundToInt().coerceIn(0, bitmap.height - side)
                    onChoose(Rect(left, top, left + side, top + side))
                }) {
                    Text(stringResource(R.string.mycard_choose), style = Ios.type.headline, color = Ios.colors.tint)
                }
            }
        }
    }
}

private const val MAX_ZOOM = 5f
