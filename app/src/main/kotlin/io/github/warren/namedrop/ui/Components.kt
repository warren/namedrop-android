package io.github.warren.namedrop.ui

import androidx.compose.animation.Crossfade
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import io.github.warren.namedrop.R
import io.github.warren.namedrop.ui.theme.Ios
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em

/** Standard iOS margins: 16 dp to the section, 16 dp inside rows. */
val ScreenMargin = 16.dp
private val RowCorner = 12.dp

/** A large left-aligned title with optional controls on the right, like an iOS navigation bar. */
@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = ScreenMargin)) {
        if (leading != null || trailing != null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                leading?.invoke()
                Box(Modifier.weight(1f))
                trailing?.invoke(this)
            }
        }
        Text(text, style = Ios.type.largeTitle, color = Ios.colors.label, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
    }
}

/** An inset grouped section: an optional header, rounded rows, an optional footer. */
@Composable
fun Section(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = ScreenMargin)) {
        if (header != null) {
            Text(
                header,
                style = Ios.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = Ios.colors.secondaryLabel,
                modifier = Modifier.padding(start = 16.dp, bottom = 7.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(RowCorner)).background(Ios.colors.rowBackground),
            content = content,
        )
        if (footer != null) {
            Text(
                footer,
                style = Ios.type.footnote,
                color = Ios.colors.secondaryLabel,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 7.dp),
            )
        }
    }
}

/** A warning, or another note with its own [symbol] and [color], in a tinted, outlined box. [action]: a button below the text. */
@Composable
fun Callout(
    text: String,
    modifier: Modifier = Modifier,
    @DrawableRes symbol: Int = R.drawable.ic_warning,
    color: Color = Ios.colors.warning,
    action: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(RowCorner)
    Row(
        modifier.fillMaxWidth()
            .background(color.copy(alpha = 0.14f), shape).border(1.dp, color.copy(alpha = 0.5f), shape)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Symbol(symbol, color, Modifier.size(26.dp))
        Column {
            Text(text, style = Ios.type.subheadline, color = Ios.colors.label)
            action?.invoke()
        }
    }
}

/** One row in a [Section]. [divider] draws the hairline below it, inset like iOS. */
@Composable
fun SectionRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    divider: Boolean = false,
    dividerInset: Dp = 16.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val sep = Ios.colors.separator
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
    if (divider) {
        Canvas(Modifier.fillMaxWidth().padding(start = dividerInset).heightIn(min = 0.5.dp, max = 0.5.dp)) {
            drawLine(sep, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1f)
        }
    }
}

/** A row with a label on the left and a value (or control) on the right. */
@Composable
fun ValueRow(label: String, value: String, divider: Boolean = false, valueColor: Color = Ios.colors.secondaryLabel) = SectionRow(divider = divider) {
    // The label keeps its width; a long value wraps instead (it used to squeeze the label to one letter a line).
    Text(label, style = Ios.type.body, color = Ios.colors.label, softWrap = false)
    Text(value, style = Ios.type.body, color = valueColor, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
}

/** The chevron at the end of a row that leads to another screen; one that opens a menu has [MenuChevrons]. */
@Composable
fun Chevron() {
    val c = Ios.colors.tertiaryLabel
    Canvas(Modifier.size(width = 8.dp, height = 14.dp)) {
        val w = size.width
        val h = size.height
        drawLine(c, Offset(w * 0.15f, h * 0.1f), Offset(w * 0.85f, h * 0.5f), 2.dp.toPx(), StrokeCap.Round)
        drawLine(c, Offset(w * 0.85f, h * 0.5f), Offset(w * 0.15f, h * 0.9f), 2.dp.toPx(), StrokeCap.Round)
    }
}

/** The up and down chevrons after a value that opens a menu of others, as on iOS's pop-up buttons. */
@Composable
fun MenuChevrons() {
    val c = Ios.colors.secondaryLabel
    Canvas(Modifier.size(width = 9.dp, height = 15.dp)) {
        val w = size.width
        val h = size.height
        val middle = Offset(w * 0.5f, h * 0.08f)
        for (x in listOf(0.1f, 0.9f)) {
            drawLine(c, middle, Offset(w * x, h * 0.34f), 1.6.dp.toPx(), StrokeCap.Round)
            drawLine(c, Offset(middle.x, h - middle.y), Offset(w * x, h * 0.66f), 1.6.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** A selection circle: filled with a tick when [checked], an empty ring when not; grey when [dimmed]. */
@Composable
fun CheckCircle(checked: Boolean, dimmed: Boolean = false) {
    val tint = if (dimmed) Ios.colors.tertiaryLabel else Ios.colors.tint
    val tickColor = if (dimmed) Color.White else Ios.colors.onTint
    val ring = Ios.colors.tertiaryLabel
    Canvas(Modifier.size(22.dp)) {
        if (checked) {
            drawCircle(tint)
            val w = size.width
            val tick = Path().apply {
                moveTo(w * 0.28f, w * 0.52f)
                lineTo(w * 0.44f, w * 0.67f)
                lineTo(w * 0.72f, w * 0.36f)
            }
            drawPath(tick, tickColor, style = Stroke(w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(ring, radius = size.minDimension / 2 - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** A sheet's top bar, as on iOS: [cancel] on the left, [title] in the middle, [confirm] in bold on the right. */
@Composable
fun SheetBar(title: String, cancel: String, onCancel: () -> Unit, confirm: String, confirmEnabled: Boolean, onConfirm: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onCancel) {
            Text(cancel, style = Ios.type.body, color = Ios.colors.tint)
        }
        Text(title, style = Ios.type.headline, color = Ios.colors.label, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        TextButton(enabled = confirmEnabled, onClick = onConfirm) {
            Text(confirm, style = Ios.type.headline, color = if (confirmEnabled) Ios.colors.tint else Ios.colors.tertiaryLabel)
        }
    }
}

/** A pencil in the tint colour: this row opens an editor. */
@Composable
fun PencilIcon() {
    val c = Ios.colors.tint
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val stroke = Stroke(w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Drawn lying flat, then turned so the tip points down-left.
        rotate(-45f) {
            val top = w * 0.38f
            val bottom = w * 0.62f
            val body = Path().apply {
                moveTo(w * 0.08f, w * 0.5f) // tip
                lineTo(w * 0.28f, top)
                lineTo(w * 0.92f, top)
                lineTo(w * 0.92f, bottom)
                lineTo(w * 0.28f, bottom)
                close()
            }
            drawPath(body, c, style = stroke)
            drawLine(c, Offset(w * 0.28f, top), Offset(w * 0.28f, bottom), stroke.width) // where the wood starts
            drawLine(c, Offset(w * 0.78f, top), Offset(w * 0.78f, bottom), stroke.width) // the eraser band
        }
    }
}

/** A capsule button: filled for the main action, tinted for the other. Shrinks a little when pressed. */
@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.96f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    val tint = Ios.colors.tint
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .scale(scale)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(if (filled) tint else tint.copy(alpha = 0.15f))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onClick()
            }
            .heightIn(min = 50.dp)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Ios.type.headline, color = if (filled) Ios.colors.onTint else tint)
    }
}

/** A text-only button in the tint colour (iOS "plain" buttons, like Edit or Cancel). */
@Composable
fun PlainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, bold: Boolean = false) {
    Text(
        text,
        style = if (bold) Ios.type.headline else Ios.type.body,
        color = Ios.colors.tint,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** A small line drawing beside text, or alone with a [description]. */
@Composable
fun Symbol(@DrawableRes symbol: Int, color: Color, modifier: Modifier = Modifier, description: String? = null) =
    Image(painterResource(symbol), description, modifier.size(20.dp), colorFilter = ColorFilter.tint(color))

/** An iOS-style switch: 51 x 31, green when on, a white knob that springs across. */
@Composable
fun IosSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val track by animateColorAsState(if (checked) Ios.colors.success else Ios.colors.fill, label = "track")
    val x by animateDpAsState(
        if (checked) 22.dp else 2.dp,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "knob",
    )
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(CircleShape)
            .background(track)
            .toggleable(value = checked, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                onCheckedChange(it)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset { IntOffset(x.roundToPx(), 0) }
                .size(27.dp)
                .shadow(2.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

/** A round avatar with initials on the grey gradient iOS Contacts uses for people without a photo. */
@Composable
fun Monogram(name: String, size: Dp, modifier: Modifier = Modifier) {
    val initials = name.split(' ', '\n').filter { it.isNotBlank() }.let { parts ->
        when {
            parts.isEmpty() -> ""
            parts.size == 1 -> parts[0].take(1)
            else -> parts.first().take(1) + parts.last().take(1)
        }
    }.uppercase()
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0xFFA6ABB8), Color(0xFF858A96)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials,
            color = Color.White,
            style = TextStyle(
                fontFamily = io.github.warren.namedrop.ui.theme.AppFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.42f).sp,
            ),
        )
    }
}

/** A borderless one-line text field for use inside a [SectionRow], with a placeholder. */
@Composable
fun RowTextField(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = true,
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
) {
    val style = Ios.type.body.copy(color = Ios.colors.label)
    BasicTextField(
        state = state,
        inputTransformation = inputTransformation,
        outputTransformation = outputTransformation,
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minHeightInLines = 3),
        textStyle = style,
        cursorBrush = SolidColor(Ios.colors.tint),
        keyboardOptions = keyboardOptions,
        modifier = modifier.fillMaxWidth(),
        decorator = { inner ->
            Box {
                if (state.text.isEmpty()) Text(placeholder, style = style.copy(color = Ios.colors.tertiaryLabel))
                inner()
            }
        },
    )
}

/** The contact photo in a circle, or the [Monogram] when there is none. */
@Composable
fun Avatar(name: String, photo: ByteArray?, size: Dp, modifier: Modifier = Modifier) {
    val bitmap = remember(photo) {
        photo?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
    }
    Avatar(name, bitmap, size, modifier)
}

/** [Avatar] for a photo already decoded (off the main thread, for lists). */
@Composable
fun Avatar(name: String, bitmap: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    if (bitmap == null) return Monogram(name, size, modifier)
    Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.size(size).clip(CircleShape))
}

/** A JPEG or PNG decoded at roughly [px] pixels across, for a small avatar; null if it won't decode. */
fun smallPhoto(photo: ByteArray, px: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(photo, 0, photo.size, bounds)
    var sample = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
    BitmapFactory.decodeByteArray(photo, 0, photo.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

/** iOS's red minus and green plus circles, as in Contacts' edit mode. */
@Composable
fun EditCircle(add: Boolean, modifier: Modifier = Modifier, description: String? = null, onClick: (() -> Unit)? = null) {
    val fill = if (add) Ios.colors.success else Ios.colors.destructive
    Canvas(
        modifier
            .size(22.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = description, onClick = onClick) else Modifier),
    ) {
        drawCircle(fill)
        val bar = size.width * 0.5f
        val w = size.width * 0.1f
        drawLine(Color.White, Offset(center.x - bar / 2, center.y), Offset(center.x + bar / 2, center.y), strokeWidth = w, cap = StrokeCap.Round)
        if (add) drawLine(Color.White, Offset(center.x, center.y - bar / 2), Offset(center.x, center.y + bar / 2), strokeWidth = w, cap = StrokeCap.Round)
    }
}

/**
 * The home screen's top: [title] centred, a settings button on the right, and, when [hint] is
 * set, rings that slowly spread down from the top edge, where the iPhone touches.
 */
@Composable
fun BumpHeader(
    title: String,
    hint: String?,
    modifier: Modifier = Modifier,
    /** False while a swap is under way: the rings fade out, and start afresh when it's true again. */
    animating: Boolean = true,
    /** The rings; off leaves the glow, title and hint. */
    showRipple: Boolean = true,
    /** The hint matters right now: it stands out. */
    strongHint: Boolean = false,
    trailing: @Composable () -> Unit,
) {
    val tint = Ios.colors.tint
    // Ring clock in periods; it only runs while animating, and restarts from 0 each time.
    val clock = remember { Animatable(0f) }
    LaunchedEffect(animating) {
        if (!animating) return@LaunchedEffect
        clock.snapTo(0f)
        clock.animateTo(RING_RUN_PERIODS, tween(RING_PERIOD_MS * RING_RUN_PERIODS.toInt(), easing = LinearEasing))
    }
    val fade by animateFloatAsState(if (animating) 1f else 0f, tween(400), label = "fade")
    val ringPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE } }
    // Drawn from the very top of the screen (behind the status bar); the content sits below it.
    Box(modifier.fillMaxWidth()) {
        if (hint != null && fade > 0f) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .clipToBounds()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        // Fade the rings out towards the bottom instead of cutting them off.
                        drawRect(Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    },
            ) {
                val origin = Offset(size.width / 2, -40.dp.toPx())
                // A soft glow from the top edge, breathing once per ring period.
                val glow = (0.22f + 0.08f * sin(2f * PI.toFloat() * clock.value)) * fade
                drawRect(Brush.radialGradient(listOf(tint.copy(alpha = glow), Color.Transparent), center = origin, radius = size.height * 1.1f))
                val maxR = size.height * 1.35f
                for (i in 0 until (if (showRipple) RINGS else 0)) {
                    // Ring i starts i/RINGS of a period later, so after a restart they come out one by one.
                    val age = clock.value - i.toFloat() / RINGS
                    if (age < 0f) continue
                    val p = age % 1f
                    // Bright as it leaves the top edge, fading as it grows.
                    val alpha = (1f - p) * 0.7f * fade
                    // Sharp as it leaves the top edge, softer and softer as it spreads and fades.
                    ringPaint.color = tint.copy(alpha = alpha).toArgb()
                    ringPaint.strokeWidth = 3.dp.toPx()
                    val blur = p * RING_MAX_BLUR.toPx()
                    ringPaint.maskFilter = if (blur >= 0.5f) BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) else null
                    drawIntoCanvas { it.nativeCanvas.drawCircle(origin.x, origin.y, 40.dp.toPx() + p * maxR, ringPaint) }
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 4.dp)) { trailing() }
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 40.dp, bottom = if (hint != null) 96.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = Ios.type.largeTitle, color = Ios.colors.label)
            if (hint != null) Crossfade(hint to strongHint, label = "hint") { (text, strong) ->
                Text(
                    text,
                    style = Ios.type.callout,
                    color = if (strong) Ios.colors.label else Ios.colors.secondaryLabel,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                )
            }
        }
    }
}

private const val RINGS = 3
private const val RING_PERIOD_MS = 6300
private val RING_MAX_BLUR = 10.dp
/** One long run (about 17 hours) stands in for "forever"; the screen is never on that long. */
private const val RING_RUN_PERIODS = 10_000f

/** iOS's activity indicator: eight rounded spokes, the bright one stepping round once a second. */
@Composable
fun Spinner(color: Color, size: Dp = 18.dp) {
    val turn by rememberInfiniteTransition(label = "spinner")
        .animateFloat(0f, SPOKES.toFloat(), infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "step")
    Canvas(Modifier.size(size)) {
        val lead = turn.toInt() % SPOKES // whole steps, not a smooth spin, as on the iPhone
        val r = this.size.minDimension / 2
        val w = r * 0.22f
        for (i in 0 until SPOKES) {
            val behind = (lead - i + SPOKES) % SPOKES
            rotate(i * 360f / SPOKES) {
                drawLine(
                    color.copy(alpha = color.alpha * (1f - behind * 0.11f)),
                    Offset(center.x, center.y - r * 0.5f),
                    Offset(center.x, center.y - r + w / 2),
                    w,
                    StrokeCap.Round,
                )
            }
        }
    }
}

private const val SPOKES = 8

/** The name as the iPhone shows it: very large and bold, on up to two lines, smaller only if it won't fit. */
@Composable
fun BigName(name: String, largest: TextUnit = 64.sp) {
    BasicText(
        name,
        style = Ios.type.largeTitle.copy(
            fontWeight = FontWeight.ExtraBold,
            color = Ios.colors.label,
            textAlign = TextAlign.Center,
            lineHeight = 1.05.em,
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 26.sp, maxFontSize = largest, stepSize = 2.sp),
    )
}
