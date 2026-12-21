package io.github.warren.namedrop.airdrop

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Cards received from iPhones, kept in app-private storage until the user saves them to Contacts. */
object ReceivedCards {
    class Saved(val name: String, val file: File)

    private val _latest = MutableStateFlow<Saved?>(null)
    val latest: StateFlow<Saved?> = _latest.asStateFlow()

    fun dir(context: Context) = File(context.filesDir, "cards").apply { mkdirs() }

    fun save(context: Context, card: ReceivedCard): Saved {
        // iOS's FullName can contain a line break (seen: "First\nLast").
        val name = card.fullName?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() } ?: "Contact"
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60)
        val file = File(dir(context), "${System.currentTimeMillis()}-$safe.vcf")
        file.writeBytes(card.vcard)
        return Saved(name, file).also { _latest.value = it }
    }
}
