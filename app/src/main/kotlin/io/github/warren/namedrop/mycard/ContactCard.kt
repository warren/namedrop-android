package io.github.warren.namedrop.mycard

import java.time.LocalDate

/**
 * A contact as the app edits and sends it: the fields an iPhone keeps from NameDrop (PROTOCOL.md
 * 4.5). Stored and sent as a vCard 3.0; see [VCard.read] and [VCard.write].
 */
data class ContactCard(
    val firstName: String = "",
    val lastName: String = "",
    val company: String = "",
    val jobTitle: String = "",
    val phones: List<Labeled> = emptyList(),
    val emails: List<Labeled> = emptyList(),
    val url: String = "",
    val address: Address? = null,
    val birthday: LocalDate? = null,
    val note: String = "",
    /** A square JPEG, or null. */
    val photo: ByteArray? = null,
) {
    data class Labeled(val label: Label, val value: String)

    data class Address(
        val street: String = "",
        val city: String = "",
        val region: String = "",
        val postcode: String = "",
        val country: String = "",
    ) {
        val isEmpty get() = listOf(street, city, region, postcode, country).all { it.isBlank() }
    }

    /** vCard TYPE values (lowercase) mapped to the labels iOS shows. */
    enum class Label(val vcardType: String) {
        MOBILE("cell"), HOME("home"), WORK("work"), OTHER("other");

        companion object {
            fun fromTypes(types: List<String>): Label = when {
                types.any { it == "cell" || it == "iphone" || it == "mobile" } -> MOBILE
                "home" in types -> HOME
                "work" in types -> WORK
                else -> OTHER
            }
        }
    }

    val fullName: String get() = listOf(firstName.trim(), lastName.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    /** Phone numbers with at least one digit, emails with an @: the ones worth sending. */
    val usablePhones get() = phones.filter { VCard.phoneDigits(it.value).isNotEmpty() }
    val usableEmails get() = emails.filter { '@' in it.value }

    /** A name, and a phone number or an email to use as the AirDrop handle. */
    val isComplete get() = fullName.isNotEmpty() && (usablePhones.isNotEmpty() || usableEmails.isNotEmpty())

    /** Data classes compare ByteArray by reference; compare the photo by content. */
    override fun equals(other: Any?): Boolean = other is ContactCard && fields() == other.fields() &&
        (photo?.contentEquals(other.photo) ?: (other.photo == null))

    override fun hashCode(): Int = fields().hashCode() * 31 + (photo?.contentHashCode() ?: 0)

    private fun fields() = listOf(firstName, lastName, company, jobTitle, phones, emails, url, address, birthday, note)
}
