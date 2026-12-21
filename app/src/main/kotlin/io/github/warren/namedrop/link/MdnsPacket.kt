package io.github.warren.namedrop.link

import java.io.ByteArrayOutputStream
import java.net.Inet6Address
import java.util.Locale
import java.util.UUID

/**
 * The unsolicited mDNS response that lets the iPhone find our QUIC listener (PROTOCOL.md 4.1):
 * `<UUID>._asquic._udp.local` on [QUIC_PORT], plus a classic `_airdrop._tcp` service on
 * [AIRDROP_PORT], both pointing at `<uuid>.local`, whose AAAA is mosey0's link-local address.
 */
object MdnsPacket {
    const val QUIC_PORT = 60192
    const val AIRDROP_PORT = 8770

    private const val TYPE_AAAA = 28
    private const val TYPE_PTR = 12
    private const val TYPE_SRV = 33
    private const val TYPE_TXT = 16
    private const val TYPE_ANY = 255
    private const val CLASS_IN = 1
    private const val CLASS_IN_FLUSH = 0x8001

    private const val TTL_LONG = 4500
    private const val TTL_SHORT = 120

    /** The response announcing [listener] at [address]. With [goodbye], every TTL is 0. */
    fun announce(listener: UUID, address: Inet6Address, goodbye: Boolean = false): ByteArray {
        val upper = listener.toString().uppercase(Locale.US)
        val lower = listener.toString().lowercase(Locale.US)
        val airdropId = lower.replace("-", "").take(12)
        val host = "$lower.local"
        val quicService = "_asquic._udp.local"
        val quicInstance = "$upper.$quicService"
        val airdropService = "_airdrop._tcp.local"
        val airdropInstance = "$airdropId.$airdropService"
        fun ttl(t: Int) = if (goodbye) 0 else t

        val records = listOf(
            Record(quicService, TYPE_PTR, CLASS_IN, ttl(TTL_LONG), name(quicInstance)),
            Record(quicInstance, TYPE_SRV, CLASS_IN_FLUSH, ttl(TTL_SHORT), srv(QUIC_PORT, host)),
            Record(quicInstance, TYPE_TXT, CLASS_IN_FLUSH, ttl(TTL_LONG), byteArrayOf(0)),
            Record(airdropService, TYPE_PTR, CLASS_IN, ttl(TTL_LONG), name(airdropInstance)),
            Record(airdropInstance, TYPE_SRV, CLASS_IN_FLUSH, ttl(TTL_SHORT), srv(AIRDROP_PORT, host)),
            Record(airdropInstance, TYPE_TXT, CLASS_IN_FLUSH, ttl(TTL_LONG), txt("flags=1019")),
            Record(host, TYPE_AAAA, CLASS_IN_FLUSH, ttl(TTL_SHORT), address.address),
        )

        return ByteArrayOutputStream().apply {
            u16(0) // id
            u16(0x8400) // response, authoritative
            u16(0) // questions
            u16(records.size) // answers
            u16(0) // authority
            u16(0) // additional
            for (r in records) {
                write(name(r.owner))
                u16(r.type)
                u16(r.cls)
                u32(r.ttl)
                u16(r.data.size)
                write(r.data)
            }
        }.toByteArray()
    }

    private class Record(val owner: String, val type: Int, val cls: Int, val ttl: Int, val data: ByteArray)

    // --- Reader role: asking for the iPhone's listener and reading the answers ---

    /** A multicast (QM) query for [name], type ANY. Sent from port 5353, so answers come multicast. */
    fun query(name: String): ByteArray = ByteArrayOutputStream().apply {
        u16(0) // id
        u16(0) // flags: standard query
        u16(1) // questions
        u16(0)
        u16(0)
        u16(0)
        write(name(name))
        u16(TYPE_ANY)
        u16(CLASS_IN)
    }.toByteArray()

    /** One resource record from a response; [srvPort]/[srvTarget] for SRV, [address] for AAAA. */
    class Answer(val name: String, val type: Int, val srvPort: Int? = null, val srvTarget: String? = null, val address: ByteArray? = null)

    /**
     * The answer, authority and additional records of an mDNS response (questions skipped), with
     * name compression. Returns an empty list for a query or anything malformed.
     */
    fun parse(packet: ByteArray): List<Answer> = runCatching {
        val r = Reader(packet)
        r.u16() // id
        val flags = r.u16()
        if (flags and 0x8000 == 0) return emptyList() // a query, not a response
        val qd = r.u16()
        val total = r.u16() + r.u16() + r.u16()
        repeat(qd) {
            r.name()
            r.skip(4)
        }
        buildList {
            repeat(total) {
                val name = r.name()
                val type = r.u16()
                r.skip(2 + 4) // class, ttl
                val len = r.u16()
                val start = r.pos
                when (type) {
                    TYPE_SRV -> {
                        r.skip(4)
                        val port = r.u16()
                        add(Answer(name, type, srvPort = port, srvTarget = r.name()))
                    }
                    TYPE_AAAA -> if (len == 16) add(Answer(name, type, address = packet.copyOfRange(start, start + 16)))
                    else -> add(Answer(name, type))
                }
                r.pos = start + len
            }
        }
    }.getOrDefault(emptyList())

    private class Reader(val b: ByteArray) {
        var pos = 0

        fun u8(): Int {
            if (pos >= b.size) throw IndexOutOfBoundsException("past the end")
            return b[pos++].toInt() and 0xFF
        }

        fun u16() = (u8() shl 8) or u8()

        fun skip(n: Int) {
            pos += n
            if (pos > b.size) throw IndexOutOfBoundsException("past the end")
        }

        /** A name, following compression pointers (at most 32, so loops end). */
        fun name(): String {
            val labels = mutableListOf<String>()
            var at = pos
            var jumped = false
            var jumps = 0
            while (true) {
                if (at >= b.size) throw IndexOutOfBoundsException("name past the end")
                val len = b[at].toInt() and 0xFF
                when {
                    len == 0 -> {
                        if (!jumped) pos = at + 1
                        return labels.joinToString(".")
                    }
                    len and 0xC0 == 0xC0 -> {
                        if (at + 1 >= b.size || ++jumps > 32) throw IllegalStateException("bad pointer")
                        val target = ((len and 0x3F) shl 8) or (b[at + 1].toInt() and 0xFF)
                        if (!jumped) pos = at + 2
                        jumped = true
                        at = target
                    }
                    else -> {
                        if (at + 1 + len > b.size) throw IndexOutOfBoundsException("label past the end")
                        labels += String(b, at + 1, len, Charsets.UTF_8)
                        at += 1 + len
                    }
                }
            }
        }
    }

    /** A DNS name as length-prefixed labels, uncompressed. */
    fun name(dotted: String): ByteArray = ByteArrayOutputStream().apply {
        for (label in dotted.split('.')) {
            val b = label.toByteArray(Charsets.UTF_8)
            require(b.size in 1..63) { "bad label '$label'" }
            write(b.size)
            write(b)
        }
        write(0)
    }.toByteArray()

    private fun srv(port: Int, target: String) = ByteArrayOutputStream().apply {
        u16(0) // priority
        u16(0) // weight
        u16(port)
        write(name(target))
    }.toByteArray()

    private fun txt(entry: String): ByteArray {
        val b = entry.toByteArray(Charsets.UTF_8)
        return byteArrayOf(b.size.toByte()) + b
    }

    private fun ByteArrayOutputStream.u16(v: Int) {
        write(v ushr 8 and 0xFF)
        write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.u32(v: Int) {
        u16(v ushr 16)
        u16(v and 0xFFFF)
    }
}
