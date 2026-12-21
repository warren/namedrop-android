package io.github.warren.namedrop.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet6Address
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.UUID

class MdnsPacketTest {

    private val uuid = UUID.fromString("0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9")
    private val address = InetAddress.getByName("fe80::1234:5678:9abc:def0") as Inet6Address

    /** A minimal DNS reader: returns (owner, type, class, ttl, rdata) per answer. */
    private fun answers(packet: ByteArray): List<List<Any>> {
        val buf = ByteBuffer.wrap(packet)
        assertEquals(0, buf.short.toInt())
        assertEquals(0x8400, buf.short.toInt() and 0xFFFF)
        assertEquals(0, buf.short.toInt())
        val count = buf.short.toInt()
        buf.short
        buf.short
        return List(count) {
            val owner = readName(buf)
            val type = buf.short.toInt() and 0xFFFF
            val cls = buf.short.toInt() and 0xFFFF
            val ttl = buf.int
            val data = ByteArray(buf.short.toInt()).also { buf.get(it) }
            listOf(owner, type, cls, ttl, data)
        }.also { assertEquals("no trailing bytes", packet.size, buf.position()) }
    }

    private fun readName(buf: ByteBuffer): String {
        val labels = mutableListOf<String>()
        while (true) {
            val n = buf.get().toInt()
            if (n == 0) return labels.joinToString(".")
            labels += String(ByteArray(n).also { buf.get(it) })
        }
    }

    @Test
    fun announcesAllSevenRecords() {
        val a = answers(MdnsPacket.announce(uuid, address))
        assertEquals(
            listOf(
                "_asquic._udp.local",
                "0A1B2C3D-4E5F-6071-8293-A4B5C6D7E8F9._asquic._udp.local",
                "0A1B2C3D-4E5F-6071-8293-A4B5C6D7E8F9._asquic._udp.local",
                "_airdrop._tcp.local",
                "0a1b2c3d4e5f._airdrop._tcp.local",
                "0a1b2c3d4e5f._airdrop._tcp.local",
                "0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9.local",
            ),
            a.map { it[0] },
        )
        assertEquals(listOf(12, 33, 16, 12, 33, 16, 28), a.map { it[1] })
        assertEquals(listOf(1, 0x8001, 0x8001, 1, 0x8001, 0x8001, 0x8001), a.map { it[2] })
        assertEquals(listOf(4500, 120, 4500, 4500, 120, 4500, 120), a.map { it[3] })

        val srv = ByteBuffer.wrap(a[1][4] as ByteArray)
        assertEquals(0, srv.short.toInt())
        assertEquals(0, srv.short.toInt())
        assertEquals(60192, srv.short.toInt() and 0xFFFF)
        assertEquals("0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9.local", readName(srv))

        assertEquals(1, (a[2][4] as ByteArray).size)
        assertEquals("flags=1019", String(a[5][4] as ByteArray, 1, 10))
        assertTrue(address.address.contentEquals(a[6][4] as ByteArray))
    }

    @Test
    fun goodbyeZeroesEveryTtl() {
        assertEquals(List(7) { 0 }, answers(MdnsPacket.announce(uuid, address, goodbye = true)).map { it[3] })
    }
}
