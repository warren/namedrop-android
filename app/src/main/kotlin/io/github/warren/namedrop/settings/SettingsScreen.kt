package io.github.warren.namedrop.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.warren.namedrop.ui.CheckCircle
import io.github.warren.namedrop.ui.Chevron
import io.github.warren.namedrop.ui.IosSwitch
import io.github.warren.namedrop.ui.LargeTitle
import io.github.warren.namedrop.ui.MenuChevrons
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.Symbol
import io.github.warren.namedrop.ui.ValueRow
import io.github.warren.namedrop.ui.theme.AppTheme
import io.github.warren.namedrop.ui.theme.InterfaceColor
import io.github.warren.namedrop.ui.theme.Ios
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.R

@Composable
fun SettingsScreen(
    ripple: Boolean,
    onRipple: (Boolean) -> Unit,
    vibrate: Boolean,
    onVibrate: (Boolean) -> Unit,
    theme: AppTheme,
    onTheme: (AppTheme) -> Unit,
    color: InterfaceColor,
    onColor: (InterfaceColor) -> Unit,
    showDetails: Boolean,
    onShowDetails: (Boolean) -> Unit,
    /** e.g. "1.0.0 (1)". */
    version: String,
    onOpenSource: () -> Unit,
    onOpenReceived: () -> Unit,
    /** The Quick Settings tile is in place. Until then a row offers the system's "Add tile" prompt. */
    tileAdded: Boolean,
    onAddTile: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Ready before "Recently received contacts" is tapped, so it opens filled in.
    val context = LocalContext.current
    LaunchedEffect(Unit) { ReceivedList.load(context) }
    Column(
        modifier.fillMaxSize().background(Ios.colors.groupedBackground).systemBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        LargeTitle(stringResource(R.string.settings), leading = { BackButton(stringResource(R.string.app_name), onBack) })
        Section {
            SectionRow(onClick = onOpenReceived) {
                HistoryIcon(Modifier.padding(end = 12.dp))
                Text(stringResource(R.string.received_title), style = Ios.type.body, color = Ios.colors.label, modifier = Modifier.weight(1f))
                Chevron()
            }
        }
        Section(header = stringResource(R.string.settings_effects)) {
            SectionRow(divider = true) {
                Text(stringResource(R.string.settings_ripple), style = Ios.type.body, color = Ios.colors.label, modifier = Modifier.weight(1f))
                IosSwitch(checked = ripple, onCheckedChange = onRipple)
            }
            SectionRow(divider = true) {
                Text(stringResource(R.string.settings_vibrate), style = Ios.type.body, color = Ios.colors.label, modifier = Modifier.weight(1f))
                IosSwitch(checked = vibrate, onCheckedChange = onVibrate)
            }
            ChoiceRow(R.string.settings_theme, AppTheme.entries, theme, { it.label }, onTheme, divider = true)
            ChoiceRow(R.string.settings_color, InterfaceColor.entries, color, { it.label }, onColor) { ColorDot(it) }
        }
        if (!tileAdded) Section(header = stringResource(R.string.settings_quick)) {
            SectionRow(onClick = onAddTile) {
                Text(stringResource(R.string.settings_add_tile), style = Ios.type.body, color = Ios.colors.tint, modifier = Modifier.weight(1f))
            }
        }
        Section(header = stringResource(R.string.settings_developer)) {
            SectionRow(divider = true) {
                Text(stringResource(R.string.settings_details), style = Ios.type.body, color = Ios.colors.label, modifier = Modifier.weight(1f))
                IosSwitch(checked = showDetails, onCheckedChange = onShowDetails)
            }
            ValueRow(stringResource(R.string.settings_version), version, divider = true)
            SectionRow(onClick = onOpenSource) {
                // The symbol follows the text, as in the setup's links.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(R.string.settings_source), style = Ios.type.body, color = Ios.colors.tint)
                    Symbol(R.drawable.ic_open_external, Ios.colors.tint, Modifier.size(18.dp))
                }
            }
        }
    }
}

/** A setting with a few values: the current one, and a menu of them all, each with its [icon] if there is one. */
@Composable
private fun <T> ChoiceRow(
    @StringRes title: Int,
    choices: List<T>,
    current: T,
    label: (T) -> Int,
    onPick: (T) -> Unit,
    divider: Boolean = false,
    icon: (@Composable (T) -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    SectionRow(onClick = { open = true }, divider = divider) {
        Text(stringResource(title), style = Ios.type.body, color = Ios.colors.label, modifier = Modifier.weight(1f))
        // The menu hangs from the value, at the right edge.
        Box {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                icon?.invoke(current)
                Text(stringResource(label(current)), style = Ios.type.body, color = Ios.colors.secondaryLabel)
                MenuChevrons()
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (c in choices) {
                    DropdownMenuItem(
                        text = { Text(stringResource(label(c)), style = Ios.type.body) },
                        leadingIcon = icon?.let { { it(c) } },
                        trailingIcon = { if (c == current) CheckCircle(checked = true) },
                        onClick = { open = false; onPick(c) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorDot(color: InterfaceColor) =
    Box(Modifier.size(16.dp).background(if (isSystemInDarkTheme()) color.dark else color.light, CircleShape))

/** iOS back button: a chevron and the previous screen's title, in the tint colour. */
@Composable
internal fun BackButton(title: String, onBack: () -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(end = 8.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    CompositionLocalProvider(LocalContentColor provides Ios.colors.tint) { BackIcon(stringResource(R.string.settings_back)) }
    Text(title, style = Ios.type.body, color = Ios.colors.tint)
}

/** A gear, drawn here so the app needs no icon library. */
@Composable
fun SettingsIcon(description: String) {
    val color = LocalContentColor.current
    Canvas(
        Modifier.size(24.dp)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .semantics { contentDescription = description },
    ) {
        val c = center
        val r = size.minDimension / 2
        repeat(8) { i ->
            rotate(i * 45f, c) {
                drawRoundRect(
                    color,
                    topLeft = Offset(c.x - r * 0.17f, c.y - r * 0.92f),
                    size = Size(r * 0.34f, r * 0.4f),
                    cornerRadius = CornerRadius(r * 0.06f),
                )
            }
        }
        drawCircle(color, radius = r * 0.66f, center = c)
        drawCircle(Color.Black, radius = r * 0.28f, center = c, blendMode = BlendMode.Clear) // the hole
    }
}

/** A quiet history glyph for the row: a clock with a backward arrow round it, in grey, no tile. */
@Composable
private fun HistoryIcon(modifier: Modifier = Modifier) {
    val ink = Ios.colors.secondaryLabel
    Canvas(modifier.size(24.dp)) {
        val c = center
        val r = size.minDimension * 0.36f
        val w = size.minDimension * 0.075f
        // The ring, open at nine o'clock; angles run clockwise from three o'clock.
        drawArc(
            ink, startAngle = 215f, sweepAngle = 300f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r),
            style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round),
        )
        // Arrowhead at the upper-left end, pointing back (anticlockwise), as in a history symbol.
        val a = Math.toRadians(215.0)
        val p = Offset(c.x + r * kotlin.math.cos(a).toFloat(), c.y + r * kotlin.math.sin(a).toFloat())
        val dir = Offset(kotlin.math.sin(a).toFloat(), -kotlin.math.cos(a).toFloat())
        val n = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
        val h = w * 2.1f
        drawPath(
            androidx.compose.ui.graphics.Path().apply {
                moveTo(p.x + dir.x * h, p.y + dir.y * h)
                lineTo(p.x + n.x * h, p.y + n.y * h)
                lineTo(p.x - n.x * h, p.y - n.y * h)
                close()
            },
            ink,
        )
        // Hands: twelve and about four o'clock.
        drawLine(ink, c, Offset(c.x, c.y - r * 0.58f), w, StrokeCap.Round)
        drawLine(ink, c, Offset(c.x + r * 0.42f, c.y + r * 0.26f), w, StrokeCap.Round)
    }
}

@Composable
private fun BackIcon(description: String) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp).semantics { contentDescription = description }) {
        val w = size.width
        val stroke = w * 0.09f
        drawLine(color, Offset(w * 0.62f, w * 0.2f), Offset(w * 0.32f, w * 0.5f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.32f, w * 0.5f), Offset(w * 0.62f, w * 0.8f), stroke, StrokeCap.Round)
    }
}
