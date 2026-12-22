package io.github.warren.namedrop.mycard

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.warren.namedrop.airdrop.ReceivedCards
import java.io.File

/** "Export contact card to…": the card as a .vcf, to the phone's Contacts app or any other app. */
object ExportCard {
    /** Whether the phone has a contacts app that opens a .vcf to save. */
    fun canSaveToContacts(context: Context) = ReceivedCards.contactsIntent(context, File(context.filesDir, "export/x.vcf")) != null

    /** Opens the card in Contacts' own preview to save, as after a swap. */
    fun toContacts(context: Context, card: ContactCard) {
        ReceivedCards.contactsIntent(context, write(context, card))?.let(context::startActivity)
    }

    /** Android's share sheet. */
    fun toOtherApp(context: Context, card: ContactCard) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.cards", write(context, card))
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/x-vcard")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null))
    }

    private fun write(context: Context, card: ContactCard): File {
        val dir = File(context.filesDir, "export").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // only the latest export is kept
        val name = card.fullName.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60).ifBlank { "Contact" }
        return File(dir, "$name.vcf").apply { writeBytes(VCard.write(card)) }
    }
}
