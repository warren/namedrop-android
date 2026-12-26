package io.github.warren.namedrop.setup

import android.content.Context
import android.os.Process
import android.provider.Settings

/**
 * The one-time adb step (PROTOCOL.md 3.3): our uid on `uids_allowed_on_restricted_networks`, so
 * we can use the mosey0 link. Apps can read the list, so we check it and build the command from it.
 */
object LinkAccess {
    private const val KEY = "uids_allowed_on_restricted_networks"

    private fun uids(context: Context): List<Int> = runCatching {
        Settings.Global.getString(context.contentResolver, KEY).orEmpty().split(';').mapNotNull { it.trim().toIntOrNull() }
    }.getOrDefault(emptyList())

    fun granted(context: Context) = Process.myUid() in uids(context)

    fun command(context: Context) = command(uids(context), Process.myUid())

    /**
     * Adds our uid and keeps everyone already [listed], as the command replaces the whole list. The `;`
     * must reach the phone's shell inside quotes: single ones within double ones suit every computer's shell.
     */
    fun command(listed: List<Int>, ours: Int): String {
        val all = (listed + ours).distinct()
        return if (all.size == 1) "adb shell settings put global $KEY $ours"
        else "adb shell \"settings put global $KEY '${all.joinToString(";")}'\""
    }

    /** The apps whose uids are in the command, ours last. */
    fun apps(context: Context) = (uids(context) + Process.myUid()).distinct().map { ListedApp(it, name(context, it)) }

    /** Null for an uninstalled app (its uid stays on the list) or one Android hides from us. */
    private fun name(context: Context, uid: Int): String? = runCatching {
        val packages = context.packageManager
        packages.getPackagesForUid(uid)?.map { packages.getApplicationInfo(it, 0).loadLabel(packages).toString() }?.distinct()?.joinToString()
    }.getOrNull()
}

/** An app on the restricted-network list; [name] is null if no app we can see has this uid. */
class ListedApp(val uid: Int, val name: String?)
