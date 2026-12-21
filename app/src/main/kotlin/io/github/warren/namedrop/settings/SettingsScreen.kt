package io.github.warren.namedrop.settings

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import io.github.warren.namedrop.ui.IosSwitch
import io.github.warren.namedrop.ui.LargeTitle
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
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
fun SettingsScreen(showDetails: Boolean, onShowDetails: (Boolean) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().background(Ios.colors.groupedBackground).systemBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        LargeTitle(stringResource(R.string.settings), leading = {
            // iOS back button: a chevron and the previous screen's title, in the tint colour.
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides Ios.colors.tint) { BackIcon(stringResource(R.string.settings_back)) }
                Text(stringResource(R.string.app_name), style = Ios.type.body, color = Ios.colors.tint)
            }
        })
        Section {
            SectionRow {
                Text(stringResource(R.string.settings_details), style = Ios.type.body, color = Ios.colors.label, modifier = Modifier.weight(1f))
                IosSwitch(checked = showDetails, onCheckedChange = onShowDetails)
            }
        }
    }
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
