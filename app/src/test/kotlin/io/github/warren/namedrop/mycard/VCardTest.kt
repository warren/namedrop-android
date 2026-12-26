package io.github.warren.namedrop.mycard

import io.github.warren.namedrop.mycard.ContactCard.Label
import io.github.warren.namedrop.mycard.ContactCard.Labeled
import io.github.warren.namedrop.poster.CallingCard
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class VCardTest {
    private val full = ContactCard(
        firstName = "Ada Byron", lastName = "Lovelace", company = "Analytical; Engines",
        phones = listOf(Labeled(Label.MOBILE, "+1 (555) 010-2030"), Labeled(Label.WORK, "555 0199")),
        emails = listOf(Labeled(Label.HOME, "ada@example.com"), Labeled(Label.WORK, "ada@work.example")),
        urls = listOf(Labeled(Label.HOMEPAGE, "https://example.com/ada"), Labeled(Label.WORK, "https://work.example/ada")),
        addresses = listOf(
            ContactCard.Address("1 Test St, Apt 2", "Testville", "CA", "94000", "United States"),
            ContactCard.Address("2 Work Rd", "Worktown", "NY", "10001", "United States", Label.WORK),
        ),
        socials = listOf(ContactCard.Social("twitter", "ada"), ContactCard.Social("instagram", "ada.codes")),
        birthday = LocalDate.of(1815, 12, 10), note = "line one\nline two",
        photo = ByteArray(3000) { (it * 7).toByte() }.also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() },
    )

    @Test
    fun everyFieldRoundTrips() {
        val bytes = VCard.write(full)
        val text = String(bytes)
        val unfolded = text.replace("\r\n ", "")
        assertTrue(text, text.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Lovelace;Ada Byron;;;\r\nFN:Ada Byron Lovelace\r\n"))
        assertTrue(text, "TEL;type=CELL;type=VOICE;type=pref:+1 (555) 010-2030\r\n" in text)
        assertTrue(text, "ADR;type=HOME;type=pref:;;1 Test St\\, Apt 2;Testville;CA;94000;United States\r\n" in unfolded)
        assertTrue(text, "ADR;type=WORK:;;2 Work Rd;Worktown;NY;10001;United States\r\n" in text)
        assertTrue(text, "item1.URL;type=pref:https://example.com/ada\r\nitem1.X-ABLabel:_\$!<HomePage>!\$_\r\n" in text)
        assertTrue(text, "X-SOCIALPROFILE;type=twitter;x-user=ada:https://x.com/ada\r\n" in text)
        assertTrue(text, text.lines().all { it.toByteArray().size <= 76 }) // 75 + the \r
        assertFalse(text, "NICKNAME" in text) // an iPhone shows NICKNAME as the big name
        val back = VCard.read(bytes)
        assertEquals(full, back)
        assertArrayEquals(full.photo, back.photo)
    }

    @Test
    fun yearlessBirthdayAsIosWritesIt() {
        val card = full.copy(birthday = LocalDate.of(VCard.NO_YEAR, 3, 4))
        val text = String(VCard.write(card))
        assertTrue(text, "BDAY;X-APPLE-OMIT-YEAR=1604:1604-03-04\r\n" in text)
        assertEquals(card.birthday, VCard.read(text.toByteArray()).birthday)
        assertEquals(LocalDate.of(1604, 3, 4), VCard.read("BEGIN:VCARD\nFN:A\nBDAY:--0304\nEND:VCARD\n".toByteArray()).birthday)
    }

    @Test
    fun iPhoneCardWithLabelsAndPhoto() {
        val card = "BEGIN:VCARD\r\nVERSION:3.0\r\nPRODID:-//Apple Inc.//iPhone OS 27.2.1//EN\r\nN:Doe;Jane;;;\r\nFN:Jane Doe\r\n" +
            "item1.TEL;type=pref:(555) 010-0100\r\nTEL;type=IPHONE;type=CELL;type=VOICE:555 0101\r\n" +
            "PHOTO;ENCODING=b;TYPE=JPEG:/9j/4AAQSkZJRgABAQAASABIAAD/4QBMRXhpZgAATU0AKgAAAAgAAYdpAAQAAAABAAAAGgAAAAAAA6ABAAMAAAAB\r\n" +
            " AAEAAKACAAQAAAABAAAA\r\nEND:VCARD\r\n"
        val p = VCard.read(card.toByteArray())
        assertEquals("Jane", p.firstName)
        assertEquals("Doe", p.lastName)
        assertEquals(listOf(Labeled(Label.OTHER, "(555) 010-0100"), Labeled(Label.IPHONE, "555 0101")), p.phones)
        assertEquals(0xFF.toByte(), p.photo!![0])
    }

    @Test
    fun androidStyle21WithQuotedPrintableAndFolding() {
        val card = "BEGIN:VCARD\r\nVERSION:2.1\r\n" +
            "N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:M=C3=BCller;J=C3=B6=\r\nrg;;;\r\n" +
            "FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:J=C3=B6rg M=C3=BCller\r\n" +
            "item1.TEL;CELL:555 0100\r\n" +
            "NOTE:a long\r\n  folded note\r\n" +
            "END:VCARD\r\n"
        val p = VCard.read(card.toByteArray())
        assertEquals("Jörg Müller", p.fullName)
        assertEquals(listOf(Labeled(Label.MOBILE, "555 0100")), p.phones)
        assertEquals("a long folded note", p.note)
    }

    @Test
    fun nameFromNOrFnAndEscapes() {
        val card = "BEGIN:VCARD\nVERSION:3.0\nN:Doe;Jane;;Dr.;\nEMAIL;TYPE=INTERNET:jane@example.com\nEND:VCARD\n"
        assertEquals("Jane Doe", VCard.read(card.toByteArray()).fullName) // prefixes aren't kept
        val escaped = "BEGIN:VCARD\nFN:Smith\\, John\nEND:VCARD\n"
        assertEquals("Smith, John", VCard.read(escaped.toByteArray()).fullName)
    }

    @Test
    fun foldingKeepsEmojiWhole() {
        val card = full.copy(note = "🙂".repeat(60), photo = null)
        assertEquals(card.note, VCard.read(VCard.write(card)).note)
    }

    @Test
    fun myCardNeedsOnlyAName() {
        assertNull(MyCard.fromVCard(VCard.write(ContactCard(firstName = "", phones = listOf(Labeled(Label.MOBILE, "555"))))))
        // An iPhone takes a card with only a name, as long as it comes with a handle, even an empty one.
        val nameOnly = MyCard.fromVCard(VCard.write(ContactCard(firstName = "Ada", emails = listOf(Labeled(Label.HOME, " ")))))!!
        assertEquals("Ada", nameOnly.fullName)
        assertTrue(ContactCard(photo = byteArrayOf(1)).isBlank)
        assertTrue(!nameOnly.isBlank)
        assertEquals(mapOf("phone" to mapOf("_0" to "")), nameOnly.toOurCard().handle)
        // Whatever is typed is kept, "@" or not.
        assertEquals("not an email", MyCard.fromVCard(VCard.write(ContactCard(firstName = "Ada", emails = listOf(Labeled(Label.HOME, "not an email")))))?.emails?.single()?.value)
        val phoneOnly = ContactCard(firstName = "Ada", phones = listOf(Labeled(Label.MOBILE, "555-0100")))
        assertEquals(mapOf("phone" to mapOf("_0" to "5550100")), phoneOnly.toOurCard().handle)
        val emailOnly = ContactCard(firstName = "Ada", emails = listOf(Labeled(Label.HOME, "ada@example.com")))
        assertEquals(mapOf("email" to mapOf("_0" to "ada@example.com")), emailOnly.toOurCard().handle)
        assertEquals("Ada", emailOnly.toOurCard().fullName)
    }

    @Test
    fun callingCardFromASharedContact() {
        val image = ByteArray(5_000) { (it * 7).toByte() }
        val plain = VCard.write(ContactCard(firstName = "Ada"))
        assertNull(VCard.callingCard(plain))
        val shared = CallingCard.addTo(plain, image)
        assertArrayEquals(image, VCard.callingCard(shared))
        assertEquals("Ada", VCard.read(shared).fullName)
        // As vCard 2.1 writes it, with the look of the name first.
        val old = "BEGIN:VCARD\r\nVERSION:2.1\r\nFN:Ada\r\nX-CALL-BACKGROUND-METADATA:{\"weight\":400}\r\n" +
            "X-CALL-BACKGROUND;ENCODING=BASE64;JPEG:" + java.util.Base64.getEncoder().encodeToString(image).chunked(70).joinToString("\r\n ") + "\r\n\r\nEND:VCARD\r\n"
        assertArrayEquals(image, VCard.callingCard(old.toByteArray()))
    }

    @Test
    fun iPhoneSocialProfilesAndHomepage() {
        val card = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Jane Doe\r\n" +
            "item2.URL;type=pref:https://jane.example\r\nitem2.X-ABLabel:_\$!<HomePage>!\$_\r\n" +
            "item3.URL:https://blog.example\r\nitem3.X-ABLabel:blog\r\n" +
            "X-SOCIALPROFILE;type=twitter:http://twitter.com/janedoe\r\n" +
            "X-SOCIALPROFILE;type=linkedin;x-user=jane-doe:http://www.linkedin.com/in/jane-doe\r\n" +
            "END:VCARD\r\n"
        val p = VCard.read(card.toByteArray())
        assertEquals(listOf(Labeled(Label.HOMEPAGE, "https://jane.example"), Labeled(Label("blog"), "https://blog.example")), p.urls)
        assertEquals(listOf(ContactCard.Social("twitter", "janedoe"), ContactCard.Social("linkedin", "jane-doe")), p.socials)
    }

    @Test
    fun theRestOfIosFieldsRoundTrip() {
        val card = ContactCard(
            firstName = "Ada", lastName = "Lovelace", company = "Engines",
            phones = listOf(Labeled(Label.HOME_FAX, "555 0100"), Labeled(Label("studio"), "555 0101"), Labeled(Label.SCHOOL, "555 0102")),
            emails = listOf(Labeled(Label.ICLOUD, "ada@icloud.example")),
            socials = listOf(ContactCard.Social("mastodon", "ada@example.social")),
        )
        val text = String(VCard.write(card)).replace("\r\n ", "")
        assertTrue(text, "N:Lovelace;Ada;;;\r\n" in text)
        assertTrue(text, "FN:Ada Lovelace\r\n" in text)
        assertTrue(text, "ORG:Engines\r\n" in text)
        assertTrue(text, "TEL;type=HOME;type=FAX;type=pref:555 0100\r\n" in text)
        assertTrue(text, "X-ABLabel:studio\r\n" in text)
        assertEquals(card, VCard.read(text.toByteArray()))
    }

    @Test
    fun fieldsTheEditorDoesntOfferAreLeftOut() {
        // Not in the editor, so an imported card's ones aren't kept (or sent) either.
        val card = VCard.read(("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Lovelace;Ada;Augusta;Dr.;PhD\r\nFN:Dr. Ada Augusta Lovelace PhD\r\n" +
            "NICKNAME:Countess\r\nX-MAIDENNAME:Byron\r\nX-PHONETIC-FIRST-NAME:AY-duh\r\nTITLE:Programmer\r\n" +
            "ORG:Engines;Research\r\nX-PHONETIC-ORG:EN-jins\r\nTEL:555 0100\r\n" +
            "item1.X-ABDATE:1835-07-08\r\nitem1.X-ABLabel:_\$!<Anniversary>!\$_\r\n" +
            "item2.X-ABRELATEDNAMES:Anne\r\nitem2.X-ABLabel:_\$!<Mother>!\$_\r\n" +
            "IMPP;X-SERVICE-TYPE=Skype:skype:ada.l\r\nEND:VCARD\r\n").toByteArray())
        assertEquals(ContactCard(firstName = "Ada", lastName = "Lovelace", company = "Engines", phones = listOf(Labeled(Label.OTHER, "555 0100"))), card)
    }
}
