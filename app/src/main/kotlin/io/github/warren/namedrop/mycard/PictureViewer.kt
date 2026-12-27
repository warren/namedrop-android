package io.github.warren.namedrop.mycard

import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.warren.namedrop.R
import kotlinx.coroutines.launch

/** A small picture that [PictureViewer] shows large: its place on the screen, and whether it's out of it. */
@Stable
class PictureSpot {
    var open by mutableStateOf(false)
    /** The large one is showing, so the small one's place is empty. */
    var away by mutableStateOf(false)
    var coordinates: LayoutCoordinates? = null

    fun bounds(): Rect = coordinates?.takeIf { it.isAttached }?.let { Rect(it.positionOnScreen(), it.size.toSize()) } ?: Rect.Zero

    /** The part of [bounds] that shows: the editor may be scrolled with the picture half under its title. */
    fun visible(): Rect = coordinates?.takeIf { it.isAttached }
        ?.let { it.boundsInWindow().translate(it.positionOnScreen() - it.positionInWindow()) } ?: Rect.Zero
}

fun Modifier.pictureSpot(spot: PictureSpot) =
    onGloballyPositioned { spot.coordinates = it }.graphicsLayer { alpha = if (spot.away) 0f else 1f }

/**
 * The picture grows out of its [spot] to the middle of the screen; a tap anywhere, or Back, sends it
 * back. [aspect] is its height for its width. [corner] is the small one's, or null for a circle.
 */
@Composable
fun PictureViewer(spot: PictureSpot, image: ImageBitmap, aspect: Float, corner: Dp?, description: String) {
    val progress = remember { Animatable(0f) } // 0: in its place, 1: large
    var from by remember { mutableStateOf(spot.bounds()) }
    var fromVisible by remember { mutableStateOf(spot.visible()) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val closing = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { } // drawn over the small one before that one goes
        spot.away = true
        progress.animateTo(1f, Motion)
    }
    DisposableEffect(Unit) { onDispose { spot.away = false } }
    fun close() {
        if (closing.value) return
        closing.value = true
        scope.launch {
            from = spot.bounds() // it may have moved, as when the keyboard went away
            fromVisible = spot.visible()
            progress.animateTo(0f, Motion)
            spot.away = false
            repeat(2) { withFrameNanos { } } // the small one is drawn again before this one goes
            spot.open = false
        }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The whole screen, edge to edge, with no dimming or animation of its own.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.apply {
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setDimAmount(0f)
                setWindowAnimations(0)
                WindowCompat.setDecorFitsSystemWindows(this, false)
                // Without these the system paints both bars black from the first frame to the last.
                addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                @Suppress("DEPRECATION")
                statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                navigationBarColor = android.graphics.Color.TRANSPARENT
                isNavigationBarContrastEnforced = false
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionOnScreen() }
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = stringResource(R.string.mycard_close_picture), onClick = ::close),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = 0.92f * progress.value.coerceIn(0f, 1f)) }
            val width = min(maxWidth - 48.dp, maxHeight * 0.84f / aspect)
            val middle = Offset(constraints.maxWidth / 2f, constraints.maxHeight / 2f)
            Image(
                image, description, contentScale = ContentScale.Crop,
                modifier = Modifier.drawWithContent {
                    // Cut off where the small one is, and less and less on the way out.
                    val p = progress.value
                    val cut = fromVisible.translate(-origin)
                    val left = middle.x - size.width / 2 // of this picture on the screen, before it's moved
                    val top = middle.y - size.height / 2
                    clipRect(
                        lerp(cut.left, 0f, p) - left, lerp(cut.top, 0f, p) - top,
                        lerp(cut.right, middle.x * 2, p) - left, lerp(cut.bottom, middle.y * 2, p) - top,
                    ) { this@drawWithContent.drawContent() }
                }.size(width, width * aspect).graphicsLayer {
                    val p = progress.value
                    val scale = lerp((from.width / size.width).coerceAtLeast(0.01f), 1f, p)
                    val start = from.center - origin - middle
                    scaleX = scale
                    scaleY = scale
                    translationX = lerp(start.x, 0f, p)
                    translationY = lerp(start.y, 0f, p)
                    // The layer is scaled, so its corners have to be larger for the ones on screen.
                    shape = if (corner == null) CircleShape else RoundedCornerShape(lerp(corner.toPx(), 28.dp.toPx(), p) / scale)
                    clip = true
                },
            )
        }
    }
}

private val Motion = spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = 0.0005f)
