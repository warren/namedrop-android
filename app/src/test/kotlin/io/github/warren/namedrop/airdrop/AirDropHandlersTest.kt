package io.github.warren.namedrop.airdrop

import io.github.warren.namedrop.plist.BinaryPlist
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class AirDropHandlersTest {
    private val listener = UUID.fromString("0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9")
    private val handlers = AirDropHandlers(listener, "Warren's Pixel", "Pixel 10")
    private val transfer = "11111111-2222-3333-4444-555555555555"

    private fun plist(vararg pairs: Pair<String, Any?>) = BinaryPlist.encode(linkedMapOf(*pairs))
    private fun decode(b: ByteArray) = BinaryPlist.decode(b) as Map<*, *>

    @Test
    fun helloReturnsOurListenerAndEchoes() {
        val ctx = linkedMapOf("unknown" to emptyMap<String, Any>())
        val res = decode(handlers.hello(plist("id" to linkedMapOf("id" to transfer), "featureFlags" to 3L, "contextType" to ctx)))
        assertEquals(mapOf("id" to "0A1B2C3D-4E5F-6071-8293-A4B5C6D7E8F9"), res["id"])
        assertEquals(3L, res["featureFlags"])
        assertEquals(ctx, res["contextType"])
    }

    @Test
    fun askAccepts() {
        val (id, body) = handlers.ask(
            plist(
                "TransferID" to linkedMapOf("id" to transfer),
                "TransferType" to linkedMapOf("exchange" to linkedMapOf("type" to "vcf")),
                "SenderModelName" to "iPhone",
                "Items" to emptyList<Any>(),
            ),
        )
        assertEquals(transfer, id)
        assertEquals(mapOf("ReceiverModelName" to "Pixel 10", "ReceiverComputerName" to "Warren's Pixel"), decode(body))
    }

    @Test
    fun exchangeReadsTheirCard() {
        val vcard = "BEGIN:VCARD\r\nFN:Christie\r\nEND:VCARD\r\n".toByteArray()
        val (id, card) = handlers.exchangeRequest(
            plist(
                "TransferID" to linkedMapOf("id" to transfer),
                "FullName" to "Christie",
                "Handle" to AirDropHandlers.phoneHandle("18325550100"),
                "VCardData" to vcard,
            ),
        )
        assertEquals(transfer, id)
        assertEquals("Christie", card!!.fullName)
        assertArrayEquals(vcard, card.vcard)
        assertEquals(mapOf("phone" to mapOf("_0" to "18325550100")), card.handle)
    }

    @Test
    fun receiveOnlyBothWays() {
        val (id, card) = handlers.exchangeRequest(plist("TransferID" to linkedMapOf("id" to transfer)))
        assertNull(card)
        assertEquals(mapOf("TransferID" to mapOf("id" to transfer)), decode(AirDropHandlers.exchangeResponse(id, null)))
    }

    @Test
    fun exchangeResponseCarriesOurCard() {
        val ours = OurCard("Warren", AirDropHandlers.emailHandle("w@example.com"), "BEGIN:VCARD\r\nEND:VCARD\r\n".toByteArray())
        val res = decode(AirDropHandlers.exchangeResponse(transfer, ours))
        assertEquals("Warren", res["FullName"])
        assertEquals(mapOf("email" to mapOf("_0" to "w@example.com")), res["Handle"])
        assertArrayEquals(ours.vcard, res["VCardData"] as ByteArray)
    }

    @Test(expected = AirDropHandlers.BadRequest::class)
    fun rejectsNonPlist() {
        handlers.hello("hello".toByteArray())
    }
}

class ShapeTest {
    @org.junit.Test
    fun showsKeysTypesAndVcardPropertiesButNoValues() {
        val vcard = "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Doe;Jane;;;\r\nFN:Jane Doe\r\nitem1.TEL;type=pref:5550100\r\nTEL:5550101\r\nEND:VCARD\r\n".toByteArray()
        val body = io.github.warren.namedrop.plist.BinaryPlist.encode(
            linkedMapOf("TransferID" to linkedMapOf("id" to "ABC"), "FullName" to "Jane Doe", "VCardData" to vcard),
        )
        val shape = AirDropHandlers.shape(body)
        org.junit.Assert.assertEquals("{TransferID: {id: str(3)}, FullName: str(8), VCardData: vcard(${vcard.size} B: VERSION, N, FN, TEL×2)}", shape)
        org.junit.Assert.assertFalse(shape.contains("Jane"))
    }
}
