package io.github.warren.namedrop.ui.theme

import android.app.UiModeManager
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import io.github.warren.namedrop.R

/** Light, dark, or whatever the phone is set to; chosen in Settings. The swap screen is always dark. */
enum class AppTheme(@param:StringRes val label: Int, private val nightMode: Int) {
    LIGHT(R.string.theme_light, UiModeManager.MODE_NIGHT_NO),
    DARK(R.string.theme_dark, UiModeManager.MODE_NIGHT_YES),
    SYSTEM(R.string.theme_system, UiModeManager.MODE_NIGHT_AUTO),
    ;

    companion object {
        private const val PREFS = "interface"
        private const val KEY_THEME = "theme"

        /** The user's choice, to show in Settings. */
        var current by mutableStateOf(SYSTEM)
            private set

        fun load(context: Context) {
            current = named(prefs(context).getString(KEY_THEME, null))
        }

        /** Android keeps this per app and changes our configuration, which every screen's colours follow. */
        fun choose(context: Context, theme: AppTheme) {
            current = theme
            prefs(context).edit { putString(KEY_THEME, theme.name) }
            context.getSystemService(UiModeManager::class.java).setApplicationNightMode(theme.nightMode)
        }

        /** The theme stored as [name]; the phone's when nothing was. */
        internal fun named(name: String?) = entries.find { it.name == name } ?: SYSTEM

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}
