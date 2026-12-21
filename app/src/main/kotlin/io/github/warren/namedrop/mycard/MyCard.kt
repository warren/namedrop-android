package io.github.warren.namedrop.mycard

import android.content.Context
import android.util.AtomicFile
import io.github.warren.namedrop.airdrop.AirDropHandlers
import io.github.warren.namedrop.airdrop.OurCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** The user's own card, sent to iPhones when they tap Share. Kept in app-private storage. */
object MyCard {
    /** Large enough for a contact photo; far below the QUIC stream buffer. */
    const val MAX_BYTES = 2 * 1024 * 1024

    class Card(val fullName: String, val phone: String?, val email: String?, val vcard: ByteArray) {
        /** iOS drops a card that comes without a handle; a phone number is preferred. */
        fun toOurCard() = OurCard(
            fullName,
            phone?.let { AirDropHandlers.phoneHandle(VCard.phoneDigits(it)) } ?: AirDropHandlers.emailHandle(email!!),
            vcard,
        )
    }

    private val _card = MutableStateFlow<Card?>(null)
    val card: StateFlow<Card?> = _card.asStateFlow()

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "mycard.vcf"))

    fun load(context: Context) {
        val bytes = runCatching { file(context).readFully() }.getOrNull() ?: return
        _card.value = fromVCard(bytes)
    }

    /** A card from vCard bytes, or null if it lacks a name or both a phone number and an email. */
    fun fromVCard(bytes: ByteArray): Card? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val p = VCard.parse(bytes)
        val name = p.fullName ?: return null
        val phone = p.phones.firstOrNull { VCard.phoneDigits(it).isNotEmpty() }
        val email = p.emails.firstOrNull()
        if (phone == null && email == null) return null
        return Card(name, phone, email, bytes)
    }

    fun typed(name: String, phone: String, email: String): Card? =
        fromVCard(VCard.build(name, phone.takeIf { VCard.phoneDigits(it).isNotEmpty() }, email.takeIf { '@' in it }))

    fun save(context: Context, card: Card) {
        val f = file(context)
        val out = f.startWrite()
        try {
            out.write(card.vcard)
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
        _card.value = card
    }
}
