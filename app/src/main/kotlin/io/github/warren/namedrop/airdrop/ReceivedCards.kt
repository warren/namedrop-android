package io.github.warren.namedrop.airdrop

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.core.content.FileProvider
import io.github.warren.namedrop.poster.CallingCard
import io.github.warren.namedrop.poster.Poster
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Cards received from iPhones, kept in app-private storage until the user saves them to Contacts. */
object ReceivedCards {
    class Saved(val name: String, val file: File)

    /** Only the newest this many cards are kept; older ones are deleted as new ones arrive. */
    const val KEEP = 20

    private val _latest = MutableStateFlow<Saved?>(null)
    val latest: StateFlow<Saved?> = _latest.asStateFlow()

    fun dir(context: Context) = File(context.filesDir, "cards").apply { mkdirs() }

    fun save(context: Context, card: ReceivedCard): Saved {
        // iOS's FullName can contain a line break (seen: "First\nLast").
        val name = card.fullName?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() } ?: "Contact"
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60)
        val file = File(dir(context), "${System.currentTimeMillis()}-$safe.vcf")
        file.writeBytes(card.vcard)
        prune(dir(context))
        return Saved(name, file).also { _latest.value = it }
    }

    /** Deletes all but the newest [keep] cards in [dir]. */
    fun prune(dir: File, keep: Int = KEEP) {
        newestFirst(dir).drop(keep).forEach { it.delete() }
    }

    /**
     * Hands a kept card to Contacts as the .vcf itself, so everything in it (the photo too) is
     * imported; a filled-in "new contact" screen drops the photo.
     */
    fun openIntent(context: Context, file: File): Intent = contactsIntent(context, file) ?: viewIntent(context, file)

    private fun viewIntent(context: Context, file: File) = Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.cards", file), "text/x-vcard")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * [file] opened in the phone's Contacts app, to review and save; null if no contacts app takes
     * vCards. A card with a Contact Poster goes with the poster as a calling card instead (see
     * [forContacts]).
     */
    fun contactsIntent(context: Context, file: File): Intent? {
        val view = viewIntent(context, forContacts(context, file))
        // Straight to a contacts app that imports vCards (the phone's own first); otherwise Android lets the user pick.
        val pm = context.packageManager
        val contactsApps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS), 0)
            .map { it.activityInfo.applicationInfo }
        val importers = pm.queryIntentActivities(view, 0).map { it.activityInfo.packageName }.toSet()
        val contacts = contactsApps.filter { it.packageName in importers }
            .sortedByDescending { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .firstOrNull()?.packageName
        return contacts?.let { Intent(view).setPackage(it) }?.takeIf { it.resolveActivity(pm) != null }
    }

    /**
     * [file], or for a card with a Contact Poster, a copy for Contacts: the Apple poster data taken
     * out (Contacts can't read it, and reading past it, most of a 4 MB card, kept its import sheet
     * blank for 20 s) and the poster put back as a Google calling card (X-CALL-BACKGROUND).
     * Made once per card (about half a second): [prepare] makes it ahead of time.
     */
    @Synchronized
    fun forContacts(context: Context, file: File): File {
        val dir = File(context.filesDir, "for-contacts").apply { mkdirs() }
        val copy = File(dir, file.name)
        if (copy.exists()) return copy
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return file
        val stripped = Poster.withoutPoster(bytes) ?: return file
        val card = Poster.fromVCard(bytes)?.let { CallingCard.jpeg(it) }?.let { CallingCard.addTo(stripped, it) } ?: stripped
        // Copies of cards no longer kept go.
        val kept = dir(context).list().orEmpty().toSet()
        dir.listFiles()?.filter { it.name !in kept }?.forEach { it.delete() }
        val tmp = File(dir, "${file.name}.tmp")
        tmp.writeBytes(card)
        return if (tmp.renameTo(copy)) copy else file
    }

    /** Makes [file]'s copy for Contacts in the background, so it's ready when Contacts opens. */
    fun prepare(context: Context, file: File) {
        Thread({
            try {
                forContacts(context, file)
            } catch (_: Exception) {
                // Contacts makes it then, or gets the card as it is.
            }
        }, "contacts-copy").start()
    }

    /** Deletes every kept card. */
    fun clear(context: Context) {
        all(context).forEach { it.delete() }
        File(context.filesDir, "for-contacts").deleteRecursively()
        _latest.value = null
    }

    /** Every card kept, newest first. */
    fun all(context: Context): List<File> = newestFirst(dir(context))

    // File names start with the time received, so they break ties between equal modified times.
    private fun newestFirst(dir: File): List<File> = dir.listFiles { f -> f.name.endsWith(".vcf") }.orEmpty()
        .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name.substringBefore('-').toLongOrNull() ?: 0L })
}
