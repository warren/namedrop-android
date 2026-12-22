package io.github.warren.namedrop.mycard

import java.time.LocalDate

/**
 * A contact as the app edits and sends it: the fields iPhone Contacts has (PROTOCOL.md 4.5).
 * Stored and sent as a vCard 3.0; see [VCard.read] and [VCard.write].
 */
data class ContactCard(
    val firstName: String = "",
    val lastName: String = "",
    val company: String = "",
    val jobTitle: String = "",
    val phones: List<Labeled> = emptyList(),
    val emails: List<Labeled> = emptyList(),
    val urls: List<Labeled> = emptyList(),
    val addresses: List<Address> = emptyList(),
    val socials: List<Social> = emptyList(),
    val birthday: LocalDate? = null,
    val note: String = "",
    /** A square JPEG, or null. */
    val photo: ByteArray? = null,
    // The fields iOS keeps behind "add field", and the rarer lists.
    val prefix: String = "",
    val middleName: String = "",
    val suffix: String = "",
    val nickname: String = "",
    val maidenName: String = "",
    val phoneticFirst: String = "",
    val phoneticMiddle: String = "",
    val phoneticLast: String = "",
    val phoneticCompany: String = "",
    val department: String = "",
) {
    data class Labeled(val label: Label, val value: String)

    data class Address(
        val street: String = "",
        val city: String = "",
        val region: String = "",
        val postcode: String = "",
        val country: String = "",
        val label: Label = Label.HOME,
    ) {
        val isEmpty get() = listOf(street, city, region, postcode, country).all { it.isBlank() }

        /** "1 Test St, Testville, CA, 94000", for showing and comparing. */
        fun oneLine() = listOf(street, city, region, postcode, country).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
    }

    /** A social profile: the service as vCard names it, and the username. */
    data class Social(val service: String, val user: String)

    /**
     * An entry's label, as iOS shows it: one of iOS's own ("mobile", "home fax", "anniversary", ...)
     * or any text the user typed (a custom label).
     */
    @JvmInline
    value class Label(val text: String) {
        companion object {
            val MOBILE = Label("mobile")
            val HOME = Label("home")
            val WORK = Label("work")
            val SCHOOL = Label("school")
            val IPHONE = Label("iPhone")
            val APPLE_WATCH = Label("Apple Watch")
            val MAIN = Label("main")
            val HOME_FAX = Label("home fax")
            val WORK_FAX = Label("work fax")
            val PAGER = Label("pager")
            val OTHER = Label("other")
            val HOMEPAGE = Label("homepage")
            val ICLOUD = Label("iCloud")

            /** The labels each kind of entry offers, in iOS Contacts' order; the first is a new entry's. */
            val PHONE = listOf(MOBILE, HOME, WORK, SCHOOL, IPHONE, APPLE_WATCH, MAIN, HOME_FAX, WORK_FAX, PAGER, OTHER)
            val EMAIL = listOf(HOME, WORK, SCHOOL, ICLOUD, OTHER)
            val URL = listOf(HOMEPAGE, HOME, WORK, SCHOOL, OTHER)
            val ADDRESS = listOf(HOME, WORK, SCHOOL, OTHER)

            /** From vCard TYPE values (lowercase), as other phones and older iPhones write them. */
            fun fromTypes(types: List<String>): Label = when {
                "fax" in types && "work" in types -> WORK_FAX
                "fax" in types -> HOME_FAX
                "iphone" in types -> IPHONE
                types.any { it == "cell" || it == "mobile" } -> MOBILE
                "main" in types -> MAIN
                "pager" in types -> PAGER
                "home" in types -> HOME
                "work" in types -> WORK
                "school" in types -> SCHOOL
                else -> OTHER
            }
        }
    }

    /** The name as iOS shows it: prefix, first, middle, last, suffix. */
    val fullName: String
        get() = listOf(prefix, firstName, middleName, lastName, suffix).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** Phone numbers and emails with anything in them: whatever was typed is kept and can be sent. */
    val usablePhones get() = phones.filter { it.value.isNotBlank() }
    val usableEmails get() = emails.filter { it.value.isNotBlank() }

    /** A name, and a phone number or an email to use as the AirDrop handle. */
    val isComplete get() = fullName.isNotEmpty() && (usablePhones.isNotEmpty() || usableEmails.isNotEmpty())

    /** Data classes compare ByteArray by reference; compare the photo by content. */
    override fun equals(other: Any?): Boolean = other is ContactCard && fields() == other.fields() &&
        (photo?.contentEquals(other.photo) ?: (other.photo == null))

    override fun hashCode(): Int = fields().hashCode() * 31 + (photo?.contentHashCode() ?: 0)

    private fun fields() = listOf(
        firstName, lastName, company, jobTitle, phones, emails, urls, addresses, socials, birthday, note,
        prefix, middleName, suffix, nickname, maidenName, phoneticFirst, phoneticMiddle, phoneticLast, phoneticCompany,
        department,
    )
}
