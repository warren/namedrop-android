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
    private const val MAX_BYTES = 2 * 1024 * 1024

    private val _card = MutableStateFlow<ContactCard?>(null)
    val card: StateFlow<ContactCard?> = _card.asStateFlow()

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "mycard.vcf"))

    fun load(context: Context) {
        val bytes = runCatching { file(context).readFully() }.getOrNull() ?: return
        _card.value = fromVCard(bytes)
    }

    /** A card from vCard bytes. Anything will do, a photo alone too. */
    fun fromVCard(bytes: ByteArray): ContactCard? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        return VCard.read(bytes)
    }

    /**
     * [card] as it comes back from the file: what the app holds after a save is what a restart
     * would load, so the card on screen, the share picker and what's sent can't drift apart.
     */
    fun stored(card: ContactCard): ContactCard = VCard.read(VCard.write(card))

    /** Puts [photo] on the saved card, or takes it off when null, and leaves the rest alone. Without a card yet, a photo starts one. */
    fun savePhoto(context: Context, photo: ByteArray?) {
        val card = _card.value ?: if (photo == null) return else ContactCard()
        save(context, card.copy(photo = photo))
    }

    /** Back to having no card: the photo and the poster go with it. */
    fun remove(context: Context) {
        file(context).delete()
        _card.value = null
        MyPoster.save(context, null)
    }

    fun save(context: Context, card: ContactCard) {
        val bytes = VCard.write(card)
        val f = file(context)
        val out = f.startWrite()
        try {
            out.write(bytes)
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
        _card.value = VCard.read(bytes)
    }
}

/**
 * What we send. An iPhone drops a card that comes without a handle, but takes an empty one, so a
 * card with only a name still arrives. A phone number is preferred.
 */
fun ContactCard.toOurCard(): OurCard {
    val digits = usablePhones.map { VCard.phoneDigits(it.value) }
    val handle = digits.firstOrNull { it.isNotEmpty() }?.let(AirDropHandlers::phoneHandle)
        ?: usableEmails.firstOrNull()?.let { AirDropHandlers.emailHandle(it.value.trim()) }
        ?: AirDropHandlers.phoneHandle(usablePhones.firstOrNull()?.value?.trim().orEmpty())
    return OurCard(fullName, handle, VCard.write(this))
}
