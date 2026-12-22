package io.github.warren.namedrop.mycard

import android.content.Context
import androidx.core.content.edit

/**
 * What a swap sends, as picked in "Information to Share". [items] is the one list of everything on
 * the card that can be shared: the picker shows it, and [apply] builds the card that goes from it,
 * so the two can't disagree. Your name and photo always go (they're the big name and picture on
 * the swap screen); every other field is an item. The choice is kept as the items left out, so
 * something added to the card later is shared until unticked.
 */
object ShareChoice {
    private const val PREFS = "share"
    private const val KEY_LEFT_OUT = "left_out"

    enum class Kind { PHONE, EMAIL, URL, ADDRESS, SOCIAL, BIRTHDAY, WORK, NOTE }

    /** The kinds that will go, once each, in [Kind] order: the cover's "Phone & Email" line. */
    fun kinds(items: List<Item>): List<Kind> = items.map { it.kind }.distinct().sorted()

    /** Up to this many names are written out; past it, two and "& N more". */
    const val SUMMARY_NAMES = 3

    /**
     * "Phone", "Phone & Email", "Phone, Email & Address", as the iPhone writes it. Past
     * [SUMMARY_NAMES] names: "Phone, Email, & 4 more", with [andMore] giving "& 4 more".
     */
    fun joinNames(names: List<String>, andMore: (Int) -> String = { "& $it more" }): String = when {
        names.size > SUMMARY_NAMES -> names.take(2).joinToString(", ") + ", " + andMore(names.size - 2)
        names.isEmpty() -> ""
        names.size == 1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " & " + names.last()
    }

    /**
     * One thing the picker lists. [key] identifies it across swaps; [label] is its entry label, if
     * any ("mobile", "home"); [service] a social profile's service; [value] what's shown.
     */
    data class Item(val key: String, val kind: Kind, val value: String, val label: ContactCard.Label? = null, val service: String? = null) {
        /** A phone number or an email: an iPhone needs at least one to keep the card. */
        val isHandle get() = kind == Kind.PHONE || kind == Kind.EMAIL
    }

    /**
     * How each of [ContactCard]'s fields is shared: always (name, photo), or as an item of a kind.
     * A test checks this lists every field, so a field added to the card can't be sent unseen.
     */
    val FIELDS: Map<String, Kind?> = mapOf(
        "firstName" to null, "lastName" to null, "photo" to null,
        "phones" to Kind.PHONE, "emails" to Kind.EMAIL, "urls" to Kind.URL, "addresses" to Kind.ADDRESS,
        "socials" to Kind.SOCIAL, "birthday" to Kind.BIRTHDAY, "company" to Kind.WORK, "note" to Kind.NOTE,
    )

    fun phoneKey(value: String) = "tel:" + VCard.phoneDigits(value).ifEmpty { value.trim().lowercase() }
    fun emailKey(value: String) = "email:" + value.trim().lowercase()
    private fun urlKey(value: String) = "url:" + value.trim().lowercase().substringAfter("://").removePrefix("www.").trimEnd('/')
    private fun addressKey(a: ContactCard.Address) = "adr:" + a.oneLine().lowercase()
    private fun socialKey(s: ContactCard.Social) = "social:" + s.service.lowercase() + ":" + s.user.trim().removePrefix("@").lowercase()
    private const val BIRTHDAY_KEY = "bday"
    private const val WORK_KEY = "work"
    private const val NOTE_KEY = "note"


    /** Everything on [card] that can be shared or left out, in the editor's order. */
    fun items(card: ContactCard): List<Item> = buildList {
        card.usablePhones.forEach { add(Item(phoneKey(it.value), Kind.PHONE, it.value.trim(), it.label)) }
        card.usableEmails.forEach { add(Item(emailKey(it.value), Kind.EMAIL, it.value.trim(), it.label)) }
        card.company.trim().takeIf { it.isNotEmpty() }?.let { add(Item(WORK_KEY, Kind.WORK, it)) }
        card.urls.filter { it.value.isNotBlank() }.forEach { add(Item(urlKey(it.value), Kind.URL, it.value.trim(), it.label)) }
        card.addresses.filterNot { it.isEmpty }.forEach { add(Item(addressKey(it), Kind.ADDRESS, it.oneLine(), it.label)) }
        card.birthday?.let { add(Item(BIRTHDAY_KEY, Kind.BIRTHDAY, it.toString())) }
        card.socials.filter { it.user.isNotBlank() }.forEach { add(Item(socialKey(it), Kind.SOCIAL, it.user.trim(), service = it.service)) }
        if (card.note.isNotBlank()) add(Item(NOTE_KEY, Kind.NOTE, card.note.trim()))
    }

    fun leftOut(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_LEFT_OUT, null).orEmpty()

    fun setLeftOut(context: Context, keys: Set<String>) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putStringSet(KEY_LEFT_OUT, keys) }

    /** Their numbers and emails, as keys: one person may be met by any of them. */
    private fun personKeys(theirs: ContactCard) =
        theirs.usablePhones.map { "p|" + phoneKey(it.value) } + theirs.usableEmails.map { "p|" + emailKey(it.value) }

    /** What was left out the last time we shared with this person, or null if we never have. */
    fun leftOutFor(context: Context, theirs: ContactCard): Set<String>? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return personKeys(theirs).firstNotNullOfOrNull { prefs.getStringSet(it, null) }
    }

    /** Next time we meet this person, [leftOut] is the default again (as on the iPhone). */
    fun rememberFor(context: Context, theirs: ContactCard, leftOut: Set<String>) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { personKeys(theirs).forEach { putStringSet(it, leftOut) } }

    /**
     * The card that goes: name and photo, plus exactly the items not in [leftOut]. If that leaves
     * no phone or email (an iPhone drops such a card), the first one goes too, and nothing else.
     */
    fun apply(card: ContactCard, leftOut: Set<String>): ContactCard {
        val keep = items(card).filter { it.key !in leftOut }.map { it.key }.toMutableSet()
        if (items(card).none { it.isHandle && it.key in keep }) items(card).firstOrNull { it.isHandle }?.let { keep += it.key }
        val work = WORK_KEY in keep
        return card.copy(
            phones = card.usablePhones.filter { phoneKey(it.value) in keep },
            emails = card.usableEmails.filter { emailKey(it.value) in keep },
            company = if (work) card.company else "",
            urls = card.urls.filter { urlKey(it.value) in keep },
            addresses = card.addresses.filter { addressKey(it) in keep },
            birthday = card.birthday?.takeIf { BIRTHDAY_KEY in keep },
            socials = card.socials.filter { socialKey(it) in keep },
            note = if (NOTE_KEY in keep) card.note else "",
        )
    }
}
