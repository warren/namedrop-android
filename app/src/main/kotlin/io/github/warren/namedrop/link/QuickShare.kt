package io.github.warren.namedrop.link

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.warren.namedrop.MainActivity

/**
 * Apps can't ask Google's mosey stack for the AWDL link, but Quick Share raises it whenever its
 * send sheet is open. So "opening the link" means opening that sheet (under our cover), and
 * closing it means bringing our own activity back to the front.
 */
object QuickShare {
    private const val GMS = "com.google.android.gms"

    fun find(context: Context): ComponentName? {
        val probe = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(GMS)
        return context.packageManager
            .queryIntentActivities(probe, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo }
            .firstOrNull { it.exported && ("nearby" in it.name || "sharing" in it.name) && "gestureexchange" !in it.name }
            ?.let { ComponentName(it.packageName, it.name) }
    }

    /** Opens the Quick Share sheet; returns false if it isn't installed. */
    fun open(context: Context): Boolean {
        val component = find(context) ?: return false
        context.startActivity(
            Intent(Intent.ACTION_SEND)
                .setComponent(component)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "NameDrop")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }

    /**
     * Brings our activity back in front of Quick Share, which makes mosey drop the link. From the
     * background this only works with "Display over other apps" (Android blocks other background
     * activity launches).
     */
    fun close(context: Context) {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }
}
