package io.github.warren.namedrop.cbor

import io.github.warren.namedrop.snap.Snap.hex
import io.github.warren.namedrop.snap.Snap.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class CborTest {

    @Test
    fun integersUseShortestForm() {
        assertEquals("00", Cbor.encode(0).toHex())
        assertEquals("17", Cbor.encode(23).toHex())
        assertEquals("1818", Cbor.encode(24).toHex())
        assertEquals("1902CF", Cbor.encode(719).toHex())
        assertEquals("1A00010000", Cbor.encode(65536).toHex())
        assertEquals("20", Cbor.encode(-1).toHex())
    }

    @Test
    fun redirectMatchesCapturedBytes() {
        // {1: 719, 2: 0x1234} as a real card sends it (PROTOCOL.md 2.3)
        assertEquals("A2011902CF02191234", Cbor.encode(linkedMapOf(1 to 719, 2 to 0x1234)).toHex())
    }

    @Test
    fun roundTripsNestedValues() {
        val value = linkedMapOf(
            0 to "1.1",
            "RPKnownIdentityKey" to 0,
            2 to listOf(linkedMapOf(0 to "Bonjour", 1 to 0)),
            3 to hex("DEADBEEF"),
            4 to true,
            5 to null,
        )
        val decoded = Cbor.decode(Cbor.encode(value)) as Map<*, *>
        assertEquals("1.1", decoded[0L])
        assertEquals(0L, decoded["RPKnownIdentityKey"])
        assertEquals(listOf(mapOf(0L to "Bonjour", 1L to 0L)), decoded[2L])
        assertArrayEquals(hex("DEADBEEF"), decoded[3L] as ByteArray)
        assertEquals(true, decoded[4L])
        assertEquals(null, decoded[5L])
    }

    @Test(expected = Cbor.CborException::class)
    fun rejectsTruncatedInput() {
        Cbor.decode(hex("A2011902"))
    }

    @Test(expected = Cbor.CborException::class)
    fun rejectsHugeLength() {
        Cbor.decode(hex("5AFFFFFFFF00"))
    }
}
