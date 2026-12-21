package io.github.warren.namedrop.tls

import java.io.ByteArrayOutputStream
import java.math.BigInteger

/** A tiny DER (ASN.1) writer: just enough to build an X.509 certificate. */
internal object Der {
    fun tlv(tag: Int, content: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(tag)
        val n = content.size
        when {
            n < 0x80 -> write(n)
            n <= 0xFF -> {
                write(0x81)
                write(n)
            }
            n <= 0xFFFF -> {
                write(0x82)
                write(n ushr 8)
                write(n and 0xFF)
            }
            else -> {
                write(0x83)
                write(n ushr 16)
                write(n ushr 8 and 0xFF)
                write(n and 0xFF)
            }
        }
        write(content)
    }.toByteArray()

    fun seq(vararg items: ByteArray) = tlv(0x30, concat(items))
    fun set(vararg items: ByteArray) = tlv(0x31, concat(items))
    fun int(v: BigInteger) = tlv(0x02, v.toByteArray())
    fun int(v: Long) = int(BigInteger.valueOf(v))
    fun bool(v: Boolean) = tlv(0x01, byteArrayOf(if (v) 0xFF.toByte() else 0))
    fun octets(v: ByteArray) = tlv(0x04, v)
    fun bits(v: ByteArray) = tlv(0x03, byteArrayOf(0) + v) // no unused bits
    fun utcTime(s: String) = tlv(0x17, s.toByteArray(Charsets.US_ASCII))
    fun generalizedTime(s: String) = tlv(0x18, s.toByteArray(Charsets.US_ASCII))

    /** Context-specific constructed tag [n], EXPLICIT. */
    fun explicit(n: Int, content: ByteArray) = tlv(0xA0 or n, content)

    /** Context-specific primitive tag [n], IMPLICIT. */
    fun implicit(n: Int, content: ByteArray) = tlv(0x80 or n, content)

    fun oid(dotted: String): ByteArray {
        val parts = dotted.split('.').map { it.toLong() }
        val body = ByteArrayOutputStream()
        body.write((parts[0] * 40 + parts[1]).toInt())
        for (p in parts.drop(2)) {
            val chunks = mutableListOf<Int>()
            var v = p
            do {
                chunks.add((v and 0x7F).toInt())
                v = v ushr 7
            } while (v > 0)
            for (i in chunks.indices.reversed()) body.write(chunks[i] or (if (i > 0) 0x80 else 0))
        }
        return tlv(0x06, body.toByteArray())
    }

    private fun concat(items: Array<out ByteArray>): ByteArray =
        ByteArrayOutputStream().apply { items.forEach { write(it) } }.toByteArray()
}
