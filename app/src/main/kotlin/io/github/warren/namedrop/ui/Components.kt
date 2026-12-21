package io.github.warren.namedrop.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.compose.material3.Text
import io.github.warren.namedrop.ui.theme.Ios

/** Standard iOS margins: 16 dp to the section, 16 dp inside rows. */
val ScreenMargin = 16.dp
private val RowCorner = 12.dp

/** A large left-aligned title with optional controls on the right, like an iOS navigation bar. */
@Composable
fun LargeTitle(
    text: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    /** Drawn after the text, its bottom on the text's baseline (e.g. a logo). */
    after: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = ScreenMargin)) {
        if (leading != null || trailing != null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                leading?.invoke()
                Box(Modifier.weight(1f))
                trailing?.invoke(this)
            }
        }
        Row(Modifier.padding(top = 2.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text, style = Ios.type.largeTitle, color = Ios.colors.label, modifier = Modifier.alignByBaseline())
            after?.invoke(this)
        }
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
fun ValueRow(label: String, value: String, divider: Boolean = false) = SectionRow(divider = divider) {
    Text(label, style = Ios.type.body, color = Ios.colors.label, modifier = Modifier.weight(1f))
    Text(value, style = Ios.type.body, color = Ios.colors.secondaryLabel, textAlign = TextAlign.End)
}

/** The chevron at the end of a row that opens something. */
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
        Text(text, style = Ios.type.headline, color = if (filled) Color.White else tint)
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
) {
    val style = Ios.type.body.copy(color = Ios.colors.label)
    BasicTextField(
        state = state,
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
    if (bitmap == null) return Monogram(name, size, modifier)
    Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.size(size).clip(CircleShape))
}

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
