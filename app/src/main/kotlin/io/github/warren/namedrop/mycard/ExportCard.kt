package io.github.warren.namedrop.mycard

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** "Export contact card to…": the card as a .vcf, handed to Android's share sheet. */
object ExportCard {
    fun share(context: Context, card: ContactCard) {
        val dir = File(context.filesDir, "export").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // only the latest export is kept
        val name = card.fullName.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60).ifBlank { "Contact" }
        val file = File(dir, "$name.vcf").apply { writeBytes(VCard.write(card)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.cards", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/x-vcard")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null))
    }
}
