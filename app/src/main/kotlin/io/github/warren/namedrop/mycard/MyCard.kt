package io.github.warren.namedrop.mycard

import android.content.Context
import android.util.AtomicFile
import io.github.warren.namedrop.airdrop.AirDropHandlers
import io.github.warren.namedrop.airdrop.OurCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** The user's own card, sent to iPhones when they tap Share. Kept in app-private storage as a vCard. */
object MyCard {
    /** Large enough for a contact photo; far below the QUIC stream buffer. */
    const val MAX_BYTES = 2 * 1024 * 1024

    private val _card = MutableStateFlow<ContactCard?>(null)
    val card: StateFlow<ContactCard?> = _card.asStateFlow()

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "mycard.vcf"))

    fun load(context: Context) {
        val bytes = runCatching { file(context).readFully() }.getOrNull() ?: return
        _card.value = fromVCard(bytes)
    }

    /** A card from vCard bytes, or null if it lacks a name or both a phone number and an email. */
    fun fromVCard(bytes: ByteArray): ContactCard? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        return VCard.read(bytes).takeIf { it.isComplete }
    }

    fun save(context: Context, card: ContactCard) {
        val f = file(context)
        val out = f.startWrite()
        try {
            out.write(VCard.write(card))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
        _card.value = card
    }
}

/** What we send: iOS drops a card that comes without a handle; a phone number is preferred. */
fun ContactCard.toOurCard(): OurCard {
    val handle = usablePhones.firstOrNull()?.let { AirDropHandlers.phoneHandle(VCard.phoneDigits(it.value)) }
        ?: AirDropHandlers.emailHandle(usableEmails.first().value.trim())
    return OurCard(fullName, handle, VCard.write(this))
}
