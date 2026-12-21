package io.github.warren.namedrop.mycard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VCardTest {
    @Test
    fun builtCardParsesBack() {
        val bytes = VCard.build("Ada Byron Lovelace", "+1 (555) 010-2030", "ada@example.com")
        val text = String(bytes)
        assert(text.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Lovelace;Ada Byron;;;\r\nFN:Ada Byron Lovelace\r\n")) { text }
        val p = VCard.parse(bytes)
        assertEquals("Ada Byron Lovelace", p.fullName)
        assertEquals(listOf("+1 (555) 010-2030"), p.phones)
        assertEquals(listOf("ada@example.com"), p.emails)
        assertEquals("15550102030", VCard.phoneDigits(p.phones[0]))
    }

    @Test
    fun androidStyle21WithQuotedPrintableAndFolding() {
        val card = "BEGIN:VCARD\r\nVERSION:2.1\r\n" +
            "N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:M=C3=BCller;J=C3=B6=\r\nrg;;;\r\n" +
            "FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:J=C3=B6rg M=C3=BCller\r\n" +
            "item1.TEL;CELL:555 0100\r\n" +
            "NOTE:a long\r\n  folded note\r\n" +
            "END:VCARD\r\n"
        val p = VCard.parse(card.toByteArray())
        assertEquals("Jörg Müller", p.fullName)
        assertEquals(listOf("555 0100"), p.phones)
    }

    @Test
    fun nameFromNWhenNoFnAndEscapes() {
        val card = "BEGIN:VCARD\nVERSION:3.0\nN:Doe;Jane;;Dr.;\nEMAIL;TYPE=INTERNET:jane@example.com\nEND:VCARD\n"
        assertEquals("Dr. Jane Doe", VCard.parse(card.toByteArray()).fullName)
        val escaped = "BEGIN:VCARD\nFN:Smith\\, John\nEND:VCARD\n"
        assertEquals("Smith, John", VCard.parse(escaped.toByteArray()).fullName)
    }

    @Test
    fun myCardNeedsNameAndPhoneOrEmail() {
        assertNull(MyCard.typed("", "555", ""))
        assertNull(MyCard.typed("Ada", "", "not an email"))
        val phoneOnly = MyCard.typed("Ada", "555-0100", "")
        assertNotNull(phoneOnly)
        assertEquals(mapOf("phone" to mapOf("_0" to "5550100")), phoneOnly!!.toOurCard().handle)
        val emailOnly = MyCard.typed("Ada", "", "ada@example.com")!!
        assertEquals(mapOf("email" to mapOf("_0" to "ada@example.com")), emailOnly.toOurCard().handle)
        assertEquals("Ada", emailOnly.toOurCard().fullName)
    }
}
