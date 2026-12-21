package io.github.warren.namedrop.setup

import android.content.Context
import android.provider.Settings

/**
 * The one-time adb step (PROTOCOL.md 3.3): our uid on `uids_allowed_on_restricted_networks`, so
 * we can use the mosey0 link. Apps can read the list, so we check it and build the command from it.
 */
object LinkAccess {
    private const val KEY = "uids_allowed_on_restricted_networks"

    private fun uids(context: Context): List<String> =
        Settings.Global.getString(context.contentResolver, KEY).orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }

    fun granted(context: Context) = android.os.Process.myUid().toString() in runCatching { uids(context) }.getOrDefault(emptyList())

    /**
     * Adds our uid and keeps everyone already on the list. With others on it, the `;` must reach
     * the device shell inside quotes; alone, no quotes, so it's easy to type.
     */
    fun command(context: Context): String {
        val list = (runCatching { uids(context) }.getOrDefault(emptyList()) + android.os.Process.myUid().toString()).distinct()
        return if (list.size == 1) "adb shell settings put global $KEY ${list[0]}"
        else "adb shell 'settings put global $KEY \"${list.joinToString(";")}\"'"
    }
}
