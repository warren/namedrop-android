package io.github.warren.namedrop.tile

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.edit
import io.github.warren.namedrop.MainActivity
import io.github.warren.namedrop.R

/**
 * The Quick Settings tile: one tap opens NameDrop on its main screen, ready to touch an iPhone
 * (the iPhone only finds us while our activity is in front).
 */
class NameDropTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.app_name)
            icon = Icon.createWithResource(this@NameDropTile, R.drawable.ic_tile)
            updateTile()
        }
    }

    override fun onTileAdded() = setAdded(this, true)

    override fun onTileRemoved() = setAdded(this, false)

    override fun onClick() {
        val open = PendingIntent.getActivity(
            this, 0, readyIntent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Swapping needs the phone unlocked anyway; ask for it first, then open.
        if (isLocked) unlockAndRun { startActivityAndCollapse(open) } else startActivityAndCollapse(open)
    }

    companion object {
        /** The main screen, ready to touch an iPhone (MainActivity closes Settings for it). */
        const val ACTION_READY = "io.github.warren.namedrop.READY"
        private const val PREFS = "tile"
        private const val KEY_ADDED = "added"

        /** Opens the app on its main screen (closing Settings if it was open). */
        fun readyIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_READY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /** Whether the tile is in the user's Quick Settings, as last reported by the system. */
        fun isAdded(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ADDED, false)

        private fun setAdded(context: Context, added: Boolean) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_ADDED, added) }

        /** The system's own "Add tile?" prompt. [onResult] gets true once the tile is in place. */
        fun requestAdd(context: Context, onResult: (Boolean) -> Unit) {
            val sbm = context.getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(
                ComponentName(context, NameDropTile::class.java),
                context.getString(R.string.app_name),
                Icon.createWithResource(context, R.drawable.ic_tile),
                context.mainExecutor,
            ) { result ->
                val added = result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                    result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                if (added) setAdded(context, true)
                onResult(added)
            }
        }
    }
}
