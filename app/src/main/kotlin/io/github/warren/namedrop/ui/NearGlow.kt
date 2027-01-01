package io.github.warren.namedrop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.ui.theme.Ios
import kotlin.math.pow
import kotlin.math.sin

/**
 * Something is close: light gathers at the top edge, where the phones touch, runs down both sides
 * and meets at the bottom, then breathes. The middle stays clear for the text. Fills its bounds.
 */
@Composable
fun NearGlow(on: Boolean, modifier: Modifier = Modifier) {
    val tint = Ios.colors.tint
    val shown by animateFloatAsState(if (on) 1f else 0f, tween(400), label = "near glow")
    val visible by remember { derivedStateOf { shown > 0f } }
    /** Seconds since the light set off. */
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        // Animations turned off in Android's settings: the finished glow, standing still.
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale == 0f) {
            time.floatValue = STILL_S
            return@LaunchedEffect
        }
        if (shown == 0f) time.floatValue = 0f // else it was still fading out: carry on from there
        val before = time.floatValue
        val start = withFrameMillis { it }
        while (true) withFrameMillis { time.floatValue = before + (it - start) / 1000f / scale }
    }
    if (visible) Canvas(modifier) { glow(tint, shown, time.floatValue) }
}

private fun DrawScope.glow(tint: Color, shown: Float, t: Float) {
    val breath = 0.5f + 0.5f * sin(3f * t)
    val alpha = (0.68f + 0.17f * breath) * shown

    val top = Offset(size.width / 2, -0.03f * size.height)
    drawRect(fading(tint, 0.64f * shown) { Brush.radialGradient(*it, center = top, radius = 0.96f * size.width) })

    // How far down the sides the light has come; its front end is soft.
    val down = easeOut(t / 1.1f) * (t / 0.4f).coerceIn(0f, 1f)
    val side = (0.26f * size.width).coerceAtMost(SIDE_MAX.toPx())
    val sides = {
        drawRect(fading(tint, alpha) { Brush.horizontalGradient(*it, startX = 0f, endX = side) }, size = Size(side, size.height))
        drawRect(
            fading(tint, alpha) { Brush.horizontalGradient(*it, startX = size.width, endX = size.width - side) },
            topLeft = Offset(size.width - side, 0f),
            size = Size(side, size.height),
        )
    }
    if (down >= 1f) sides()
    else if (down > 0f) drawIntoCanvas { canvas ->
        val front = FRONT.toPx()
        val y = down * (size.height + front)
        canvas.saveLayer(Rect(Offset.Zero, size), Paint())
        sides()
        drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = y - front, endY = y), blendMode = BlendMode.DstIn)
        canvas.restore()
    }

    val met = easeOut((t - 0.85f) / 0.5f)
    if (met > 0f) {
        val h = 0.185f * size.height
        drawRect(
            fading(tint, alpha * met) { Brush.verticalGradient(*it, startY = size.height, endY = size.height - h) },
            topLeft = Offset(0f, size.height - h),
            size = Size(size.width, h),
        )
    }
}

/** From [alpha] at the edge to nothing, dropping fast at first. */
private fun fading(tint: Color, alpha: Float, brush: (Array<Pair<Float, Color>>) -> Brush) = brush(
    arrayOf(0f to tint.copy(alpha = alpha), 0.45f to tint.copy(alpha = alpha * 0.37f), 1f to tint.copy(alpha = 0f)),
)

private fun easeOut(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

/** On a tablet or an unfolded phone the sides don't grow with the screen. */
private val SIDE_MAX = 124.dp
private val FRONT = 120.dp
/** Late enough for the light to have met at the bottom. */
private const val STILL_S = 2f
