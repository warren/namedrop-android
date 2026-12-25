package io.github.warren.namedrop.poster

import io.github.warren.namedrop.mycard.ContactCard
import io.github.warren.namedrop.mycard.MyPoster
import io.github.warren.namedrop.mycard.VCard
import io.github.warren.namedrop.mycard.toOurCard
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class PosterMakerTest {
    @Test fun ourReaderOpensWhatWeMake() {
        val shape = PosterMaker.Shape(1320, 2796, 1206, 2622)
        val photo = byteArrayOf(1, 2, 3)
        val lines = PosterMaker.vcardLines(PosterMaker.wallpaper(PosterMaker.bundle(shape, photo, byteArrayOf(4))), byteArrayOf(5))
        val vcard = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Ada Lovelace\r\n${lines.joinToString("\r\n")}\r\nEND:VCARD\r\n"
        val poster = Poster.fromVCard(vcard.toByteArray())!!
        assertArrayEquals(photo, poster.layers.single().heic)
        assertEquals(Poster.Rect(57.0, 87.0, 1206.0, 2622.0), poster.visible)
        assertEquals(510, poster.titleWeight)
        assertFalse(poster.depth)
    }

    @Test fun theCardWeSendCarriesOurPosterAndKeepsItsFields() {
        val shape = PosterMaker.Shape(1320, 2796, 1206, 2622)
        val lines = PosterMaker.vcardLines(PosterMaker.wallpaper(PosterMaker.bundle(shape, byteArrayOf(1), byteArrayOf(2))), byteArrayOf(3))
        val card = ContactCard(firstName = "Ada", lastName = "Lovelace", phones = listOf(ContactCard.Labeled(ContactCard.Label.MOBILE, "(555) 010-2030")))
        val sent = MyPoster.read(lines.joinToString("\r\n"))!!.addTo(card.toOurCard())
        assertNotNull(Poster.fromVCard(sent.vcard))
        assertEquals("Ada Lovelace", VCard.read(sent.vcard).fullName)
        assertEquals(String(card.toOurCard().vcard), String(Poster.withoutPoster(sent.vcard)!!))
    }
}
