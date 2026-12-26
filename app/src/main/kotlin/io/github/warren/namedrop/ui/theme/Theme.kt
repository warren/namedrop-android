package io.github.warren.namedrop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import io.github.warren.namedrop.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * The app's look: iPhone-style grouped screens.
 * Colours follow the iOS system palette's published values; the type scale follows iOS sizes.
 */
@Immutable
data class Palette(
    /** Screen background behind grouped sections. */
    val groupedBackground: Color,
    /** Rows and cards. */
    val rowBackground: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    /** Buttons and links: the user's [InterfaceColor]. */
    val tint: Color,
    val destructive: Color,
    /** A [Callout][io.github.warren.namedrop.ui.Callout]'s box. */
    val warning: Color,
    val success: Color,
    /** Unselected switch track, field fills. */
    val fill: Color,
) {
    /** Text and ticks on [tint]: white, or black on a colour as bright as yellow. */
    val onTint: Color get() = if (tint.luminance() > 0.6f) Color.Black else Color.White
}

private val Light = Palette(
    groupedBackground = Color(0xFFF2F2F7),
    rowBackground = Color.White,
    label = Color.Black,
    secondaryLabel = Color(0x993C3C43),
    tertiaryLabel = Color(0x4D3C3C43),
    separator = Color(0x4A3C3C43),
    tint = InterfaceColor.BLUE.light,
    destructive = Color(0xFFFF3B30),
    warning = Color(0xFFFF9500),
    success = Color(0xFF34C759),
    fill = Color(0x29787880),
)

private val Dark = Palette(
    groupedBackground = Color.Black,
    rowBackground = Color(0xFF1C1C1E),
    label = Color.White,
    secondaryLabel = Color(0x99EBEBF5),
    tertiaryLabel = Color(0x4DEBEBF5),
    separator = Color(0x99545458),
    tint = InterfaceColor.BLUE.dark,
    destructive = Color(0xFFFF453A),
    warning = Color(0xFFFF9F0A),
    success = Color(0xFF30D158),
    fill = Color(0x5C787880),
)

/** Inter at one optical size, in the weights the app uses (one variable font file). */
@OptIn(ExperimentalTextApi::class)
private fun inter(opticalSize: Float) = FontFamily(
    listOf(400, 500, 600, 700, 800).map { w ->
        Font(
            R.font.inter_variable,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("opsz", opticalSize)),
        )
    },
)

/** Inter for text (optical size 14) and for big titles (32: tighter, like a display face). */
val AppFont: FontFamily = inter(14f)
private val DisplayFont: FontFamily = inter(32f)

/** iOS text styles: sizes and weights from the iOS type scale, with SF-like tight tracking. */
@Immutable
data class TextStyles(
    val largeTitle: TextStyle,
    val title2: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val callout: TextStyle,
    val subheadline: TextStyle,
    val footnote: TextStyle,
    val caption: TextStyle,
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double) = TextStyle(
    fontFamily = if (size >= 22) DisplayFont else AppFont,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    letterSpacing = tracking.em,
)

private val Styles = TextStyles(
    largeTitle = style(34, 41, FontWeight.Bold, -0.012),
    title2 = style(22, 28, FontWeight.Bold, -0.012),
    headline = style(17, 22, FontWeight.SemiBold, -0.025),
    body = style(17, 22, FontWeight.Normal, -0.025),
    callout = style(16, 21, FontWeight.Normal, -0.02),
    subheadline = style(15, 20, FontWeight.Normal, -0.015),
    footnote = style(13, 18, FontWeight.Normal, -0.006),
    caption = style(12, 16, FontWeight.Normal, 0.0),
)

private val LocalPalette = staticCompositionLocalOf { Light }
private val LocalTextStyles = staticCompositionLocalOf { Styles }

/**
 * Colours for a sheet over the screen. In dark mode iOS lifts a sheet a step (its background is the
 * row grey, its rows one step lighter) so it stands apart from the screen behind; light mode is unchanged.
 */
@Composable
fun SheetColors(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val sheet = if (p.groupedBackground == Dark.groupedBackground) p.copy(groupedBackground = p.rowBackground, rowBackground = Color(0xFF2C2C2E)) else p
    CompositionLocalProvider(LocalPalette provides sheet, content = content)
}

object Ios {
    val colors: Palette @Composable get() = LocalPalette.current
    val type: TextStyles @Composable get() = LocalTextStyles.current
}

@Composable
fun NameDropTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val color = InterfaceColor.current
    val p = if (darkTheme) Dark.copy(tint = color.dark) else Light.copy(tint = color.light)
    // Material components that remain (text fields' cursor, dialogs) pick up the same colours.
    val scheme = (if (darkTheme) darkColorScheme() else lightColorScheme()).copy(
        primary = p.tint,
        onPrimary = p.onTint,
        background = p.groupedBackground,
        onBackground = p.label,
        surface = p.groupedBackground,
        onSurface = p.label,
        surfaceVariant = p.rowBackground,
        onSurfaceVariant = p.secondaryLabel,
        error = p.destructive,
        outline = p.separator,
    )
    val typography = Typography().run {
        copy(
            headlineMedium = Styles.largeTitle,
            titleLarge = Styles.title2,
            titleMedium = Styles.headline,
            bodyLarge = Styles.body,
            bodyMedium = Styles.subheadline,
            bodySmall = Styles.footnote,
            labelLarge = Styles.headline,
        )
    }
    CompositionLocalProvider(LocalPalette provides p, LocalTextStyles provides Styles) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
