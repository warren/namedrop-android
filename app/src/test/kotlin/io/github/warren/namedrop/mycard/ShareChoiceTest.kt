package io.github.warren.namedrop.mycard

import io.github.warren.namedrop.mycard.ContactCard.Label
import io.github.warren.namedrop.mycard.ContactCard.Labeled
import io.github.warren.namedrop.mycard.ShareChoice.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier
import java.time.LocalDate

/**
 * The "Information to Share" picker and the card a swap sends must never disagree: what's ticked
 * goes, and nothing else does (bar the name and photo, which are the swap screen itself).
 */
class ShareChoiceTest {
    /** Every field filled in, every item kind present, two of each handle, custom labels too. */
    private val full = ContactCard(
        firstName = "Ada", lastName = "Lovelace", photo = byteArrayOf(-1, -40, -1, -32) + ByteArray(60) { it.toByte() },
        phones = listOf(Labeled(Label.MOBILE, "(415) 555-0100"), Labeled(Label("studio"), "(415) 555-0101")),
        emails = listOf(Labeled(Label.HOME, "ada@example.com"), Labeled(Label.ICLOUD, "ada@icloud.example"), Labeled(Label("lab"), "ada@lab.example")),
        company = "Analytical Engines",
        urls = listOf(Labeled(Label.HOMEPAGE, "https://ada.example"), Labeled(Label("blog"), "https://blog.ada.example")),
        addresses = listOf(ContactCard.Address("1 Test St", "Testville", "CA", "94000", "United States", Label.HOME)),
        birthday = LocalDate.of(1815, 12, 10),
        socials = listOf(ContactCard.Social("twitter", "ada"), ContactCard.Social("mastodon", "ada@example.social")),
        note = "line one\nline two",
    )

    private fun keys(card: ContactCard) = ShareChoice.items(card).map { it.key }

    /** What the iPhone gets: the card as sent over the link, read back. */
    private fun sent(leftOut: Set<String>) = VCard.read(VCard.write(ShareChoice.apply(full, leftOut)))

    @Test
    fun everyCardFieldIsEitherAlwaysSentOrAnItem() {
        val fields = ContactCard::class.java.declaredFields.filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }.map { it.name }.toSet()
        assertEquals("classify new ContactCard fields in ShareChoice.FIELDS", fields, ShareChoice.FIELDS.keys)
    }

    @Test
    fun theFullCardSurvivesSavingWithEveryItem() {
        assertTrue(full.isComplete)
        assertEquals(full, MyCard.stored(full))
        assertEquals(keys(full), keys(MyCard.stored(full)))
    }

    @Test
    fun theTestCardHasEveryKindOfItem() {
        assertEquals(Kind.entries.toSet(), ShareChoice.items(full).map { it.kind }.toSet())
        assertEquals(keys(full).size, keys(full).toSet().size) // keys are unique
    }

    @Test
    fun nothingLeftOutSendsTheWholeCard() {
        assertEquals(full, ShareChoice.apply(full, emptySet()))
        assertEquals(keys(full), keys(sent(emptySet())))
    }

    @Test
    fun leavingOutOneItemDropsExactlyThatItem() {
        for (k in keys(full)) {
            assertEquals("leaving out $k", keys(full) - k, keys(ShareChoice.apply(full, setOf(k))))
            assertEquals("leaving out $k, as sent", keys(full) - k, keys(sent(setOf(k))))
        }
    }

    @Test
    fun onlyTheTickedItemsGo() {
        // The bug this guards against: a phone ticked, an email and a social profile sent anyway.
        val phone = keys(full).first()
        val out = keys(full).toSet() - phone
        assertEquals(listOf(phone), keys(sent(out)))
        val card = ShareChoice.apply(full, out)
        assertTrue(card.emails.isEmpty() && card.socials.isEmpty() && card.urls.isEmpty() && card.note.isEmpty())
    }

    @Test
    fun leavingOutEverythingClearsEveryItemFieldButKeepsNamePhotoAndOneHandle() {
        val card = ShareChoice.apply(full, keys(full).toSet())
        // An iPhone drops a card with no phone or email, so the first one still goes.
        assertEquals(listOf(keys(full).first()), keys(card))
        val blank = ContactCard()
        for ((name, kind) in ShareChoice.FIELDS) {
            val f = ContactCard::class.java.getDeclaredField(name).apply { isAccessible = true }
            when (kind) {
                null -> assertTrue("$name always goes", f.get(card).let { it == f.get(full) || (it is ByteArray && it.contentEquals(full.photo)) })
                Kind.PHONE -> Unit
                else -> assertEquals("$name is left out", f.get(blank), f.get(card))
            }
        }
    }

    @Test
    fun aHandleCanBeLeftOutWhileAnotherGoes() {
        val (p1, p2) = full.phones.map { ShareChoice.phoneKey(it.value) }
        val emails = full.emails.map { ShareChoice.emailKey(it.value) }.toSet()
        assertEquals(listOf(p2), keys(sent(keys(full).toSet() - p2)))
        assertEquals(listOf(p1), keys(sent(keys(full).toSet() - p1)))
        assertEquals(emails.toList(), keys(sent(keys(full).toSet() - emails)))
    }
}

/**
 * Your card on screen, the card saved to disk, the share picker and the card sent must all agree.
 * The bug this guards against: an email typed without "@" ("adfg") was kept in memory but dropped
 * from the file and the picker, so it was neither shown nor sent. Whatever is typed is kept.
 */
class StoredCardTest {
    private val base = ContactCard(firstName = "Ada", phones = listOf(Labeled(Label.MOBILE, "(415) 555-0100")))

    @Test
    fun whateverIsTypedIsSavedAndCanBeShared() {
        val c = base.copy(
            phones = base.phones + Labeled(Label.HOME, "call me"),
            emails = listOf(Labeled(Label.HOME, "adfg")),
        )
        assertTrue(c.isComplete)
        assertEquals(c, MyCard.stored(c))
        assertEquals(listOf("(415) 555-0100", "call me", "adfg"), ShareChoice.items(MyCard.stored(c)).map { it.value })
        assertEquals(listOf("adfg"), VCard.read(VCard.write(ShareChoice.apply(c, emptySet()))).emails.map { it.value })
    }

    @Test
    fun anEmailAloneIsEnoughToSave() {
        val c = ContactCard(firstName = "Ada", emails = listOf(Labeled(Label.HOME, "adfg")))
        assertTrue(c.isComplete)
        assertEquals(c, MyCard.stored(c))
        assertEquals("adfg", (c.toOurCard().handle["email"] as Map<*, *>)["_0"])
    }

    @Test
    fun everySavableCardComesBackFromTheFileUnchanged() {
        val cards = listOf(
            base,
            base.copy(phones = emptyList(), emails = listOf(Labeled(Label.WORK, "ada@example.com"))),
            base.copy(emails = listOf(Labeled(Label.HOME, "a@b"), Labeled(Label("lab"), "ada@lab.example"))),
            base.copy(phones = base.phones + Labeled(Label("waka"), "241111111111")),
            base.copy(emails = listOf(Labeled(Label.HOME, "adfg"))),
            base.copy(socials = listOf(ContactCard.Social("owo", "xxx"))),
        )
        for (c in cards) {
            assertTrue(c.isComplete)
            assertEquals(c, MyCard.stored(c))
            assertEquals(ShareChoice.items(c), ShareChoice.items(MyCard.stored(c)))
        }
    }

    @Test
    fun everyPhoneAndEmailOnASavableCardIsInThePicker() {
        val c = base.copy(
            phones = base.phones + Labeled(Label("waka"), "241111111111"),
            emails = listOf(Labeled(Label.HOME, "ada@example.com")),
        )
        val shown = ShareChoice.items(MyCard.stored(c)).map { it.value }
        assertEquals((c.phones + c.emails).map { it.value }, shown.filter { v -> (c.phones + c.emails).any { it.value == v } })
        assertEquals(c.phones.size + c.emails.size, ShareChoice.items(c).count { it.isHandle })
    }

    @Test
    fun summaryNamesEachKindOnceInOrder() {
        val c = ContactCard(
            firstName = "A",
            emails = listOf(Labeled(Label.HOME, "a@b.c")),
            phones = listOf(Labeled(Label.MOBILE, "1"), Labeled(Label.WORK, "2")),
        )
        assertEquals(listOf(Kind.PHONE, Kind.EMAIL), ShareChoice.kinds(ShareChoice.items(c)))
        // Left out: the email goes, so does the line's mention of it.
        val phoneOnly = ShareChoice.apply(c, setOf(ShareChoice.items(c).first { it.kind == Kind.EMAIL }.key))
        assertEquals(listOf(Kind.PHONE), ShareChoice.kinds(ShareChoice.items(phoneOnly)))
    }

    @Test
    fun namesJoinAsTheIphoneWritesThem() {
        assertEquals("", ShareChoice.joinNames(emptyList()))
        assertEquals("Phone", ShareChoice.joinNames(listOf("Phone")))
        assertEquals("Phone & Email", ShareChoice.joinNames(listOf("Phone", "Email")))
        assertEquals("Phone, Email & Address", ShareChoice.joinNames(listOf("Phone", "Email", "Address")))
        // Past three: two, then "& N more".
        assertEquals("Phone, Email, & 3 more", ShareChoice.joinNames(listOf("Phone", "Email", "URL", "Address", "Notes")))
    }
}
