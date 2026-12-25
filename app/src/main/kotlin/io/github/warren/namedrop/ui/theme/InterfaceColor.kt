package io.github.warren.namedrop.ui.theme

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.edit
import io.github.warren.namedrop.R

/**
 * The colours to choose from in Settings for buttons, links and the ripple: the iOS system colours,
 * but with a pinker pink (iOS's is nearly its red) and, in light mode, a yellow dark enough to read.
 */
enum class InterfaceColor(@param:StringRes val label: Int, val light: Color, val dark: Color) {
    RED(R.string.color_red, Color(0xFFFF3B30), Color(0xFFFF453A)),
    ORANGE(R.string.color_orange, Color(0xFFFF9500), Color(0xFFFF9F0A)),
    YELLOW(R.string.color_yellow, Color(0xFFD9A300), Color(0xFFFFD60A)),
    GREEN(R.string.color_green, Color(0xFF34C759), Color(0xFF30D158)),
    BLUE(R.string.color_blue, Color(0xFF007AFF), Color(0xFF0A84FF)),
    PURPLE(R.string.color_purple, Color(0xFFAF52DE), Color(0xFFBF5AF2)),
    PINK(R.string.color_pink, Color(0xFFF0479F), Color(0xFFFF69B4)),
    ;

    companion object {
        private const val PREFS = "interface"
        private const val KEY_COLOR = "color"

        /** The user's choice. Every screen reads it through [NameDropTheme], so a change shows at once. */
        var current by mutableStateOf(BLUE)
            private set

        fun load(context: Context) {
            current = named(prefs(context).getString(KEY_COLOR, null))
        }

        fun choose(context: Context, color: InterfaceColor) {
            current = color
            prefs(context).edit { putString(KEY_COLOR, color.name) }
        }

        /** The colour stored as [name]; blue when nothing was, or it's one we no longer have. */
        internal fun named(name: String?) = entries.find { it.name == name } ?: BLUE

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}
