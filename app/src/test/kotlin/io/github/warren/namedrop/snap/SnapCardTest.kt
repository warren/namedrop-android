package io.github.warren.namedrop.snap

import io.github.warren.namedrop.cbor.Cbor
import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.snap.Snap.hex
import io.github.warren.namedrop.snap.Snap.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Plays the iPhone (reader) side of the SNAP handshake from PROTOCOL.md 2.3 against [SnapCard]. */
class SnapCardTest {

    private val identity = Identity.generate()
    private var now = 1_766_000_000_000L
    private val events = mutableListOf<SnapEvent>()
    private val card = SnapCard(identity, background = { it.run() }, clock = { now }, onEvent = { events += it })

    private val readerUuid = UUID.randomUUID()
    private val readerTimestamp = hex("11223344")
    private val readerInfo = Snap.serverInfo(
        Snap.LABEL_SNAP, readerTimestamp, identity.spki /* any 91 bytes */, Snap.uuidBytes(readerUuid),
        ByteArray(6), ByteArray(64),
    )
    private val capabilities = Cbor.encode(
        linkedMapOf(
            0 to "1.1", 1 to Snap.LABEL_SNAP, 2 to emptyList<Any>(),
            3 to linkedMapOf(5 to 2, "RPKnownIdentityKey" to 0, "RPSupportsApplicationLabelKey" to 1),
        ),
    )

    private fun select() = hex("00A404000E") + Snap.BOOP_AID + hex("00")
    private fun getData(p2: Int, data: ByteArray) = hex("00CA01") + byteArrayOf(p2.toByte(), data.size.toByte()) + data + hex("00")

    @Test
    fun serverInfoIs238BytesWithKnownOffsets() {
        assertEquals(238, readerInfo.size)
        val anchor = readerInfo.toHex().indexOf("A60044") / 2
        assertTrue(anchor > 0)
        assertEquals("0250", readerInfo.copyOfRange(anchor + 101, anchor + 103).toHex())
        assertEquals(85, capabilities.size)
    }

    @Test
    fun fullHandshakeWithResume() {
        assertEquals("A503CE01019000", card.process(select()).toHex())

        val ours = card.process(getData(0x03, readerInfo))
        assertEquals("9000", ours.takeLast(2).toByteArray().toHex())
        val info = Snap.parseServerInfo(ours.copyOfRange(0, ours.size - 2))!!
        assertEquals(238, ours.size - 2)
        assertArrayEquals("echoes the reader's timestamp", readerTimestamp, info.timestamp)
        assertEquals(card.listenerUuid, Snap.uuidOf(info.listenerUuid))
        assertTrue(card.isBusy())

        val redirect = card.process(getData(0x03, capabilities))
        assertEquals("6A88", redirect.takeLast(2).toByteArray().toHex())
        val sid = ((Cbor.decode(redirect.copyOfRange(0, redirect.size - 2)) as Map<*, *>)[2L] as Long).toInt()

        card.onDeactivated(0)
        now += 1_000 // the iPhone comes back ~1 s later
        assertTrue("polling stays off between activations", card.isBusy())

        card.process(select())
        val resume = Cbor.encode(linkedMapOf(0 to "1.1", 4 to sid))
        val back = card.process(getData(0x04, resume))
        assertArrayEquals("hands the capabilities back verbatim", capabilities + Snap.SW_OK, back)
        assertEquals(SnapCard.Phase.RESUMED, card.phase)
        assertEquals(SnapEvent.Resumed(true, 1_000, card.listenerUuid), events.last())

        now += 10_000
        assertFalse(card.isBusy())
    }

    @Test
    fun freshSelectAfterResumeWindowStartsOver() {
        card.process(select())
        card.process(getData(0x03, readerInfo))
        card.process(getData(0x03, capabilities))
        now += 5_000
        card.process(select())
        assertEquals(SnapCard.Phase.SELECTED, card.phase)
        assertEquals("6A82", card.process(getData(0x04, hex("A20063312E3104190123"))).toHex())
    }

    @Test
    fun loneBlockGetsUnpromptedServerInfo() {
        card.process(select())
        val ours = card.process(hex("02"))
        assertEquals(240, ours.size)
        assertEquals(SnapCard.Phase.SERVER_INFO_SENT, card.phase)
    }

    @Test
    fun listenerUuidChangesEveryBump() {
        card.process(select())
        card.process(getData(0x03, readerInfo))
        val first = card.listenerUuid
        now += 10_000
        card.process(select())
        card.process(getData(0x03, readerInfo))
        assertTrue(first != card.listenerUuid)
    }

    @Test
    fun ecpFrameLayout() {
        val frame = Snap.ecpFrame(Snap.ecpPayload())
        assertEquals(14, frame.size)
        assertEquals("6A02890500010001C0FF", frame.copyOfRange(0, 10).toHex())
    }
}
