package io.github.warren.namedrop.cbor

import java.io.ByteArrayOutputStream

/**
 * The small subset of CBOR (RFC 8949) that SNAP uses: unsigned and negative integers, byte and
 * text strings, arrays, maps, booleans and null. Definite lengths only.
 *
 * Decoded values: integers -> [Long], byte strings -> [ByteArray], text -> [String],
 * arrays -> [List], maps -> [LinkedHashMap] (keys keep their order), simple -> Boolean / null.
 */
object Cbor {

    class CborException(message: String) : Exception(message)

    private const val MAJOR_UINT = 0
    private const val MAJOR_NINT = 1
    private const val MAJOR_BYTES = 2
    private const val MAJOR_TEXT = 3
    private const val MAJOR_ARRAY = 4
    private const val MAJOR_MAP = 5
    private const val MAJOR_SIMPLE = 7

    /** Encodes [value]. Maps are written in their iteration order, so use ordered maps. */
    fun encode(value: Any?): ByteArray = ByteArrayOutputStream().also { write(it, value) }.toByteArray()

    private fun write(out: ByteArrayOutputStream, value: Any?) {
        when (value) {
            null -> out.write(0xF6)
            is Boolean -> out.write(if (value) 0xF5 else 0xF4)
            is Int -> writeInt(out, value.toLong())
            is Long -> writeInt(out, value)
            is ByteArray -> {
                writeHead(out, MAJOR_BYTES, value.size.toLong())
                out.write(value)
            }
            is String -> {
                val utf8 = value.toByteArray(Charsets.UTF_8)
                writeHead(out, MAJOR_TEXT, utf8.size.toLong())
                out.write(utf8)
            }
            is List<*> -> {
                writeHead(out, MAJOR_ARRAY, value.size.toLong())
                value.forEach { write(out, it) }
            }
            is Map<*, *> -> {
                writeHead(out, MAJOR_MAP, value.size.toLong())
                value.forEach { (k, v) ->
                    write(out, k)
                    write(out, v)
                }
            }
            else -> throw CborException("can't encode ${value::class.java.simpleName}")
        }
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Long) =
        if (v >= 0) writeHead(out, MAJOR_UINT, v) else writeHead(out, MAJOR_NINT, -1 - v)

    /** Writes a major type with its argument in the shortest form. [arg] is treated as unsigned. */
    private fun writeHead(out: ByteArrayOutputStream, major: Int, arg: Long) {
        val mt = major shl 5
        when {
            arg in 0..23 -> out.write(mt or arg.toInt())
            arg in 24..0xFF -> {
                out.write(mt or 24)
                out.write(arg.toInt())
            }
            arg in 0x100..0xFFFF -> {
                out.write(mt or 25)
                writeBigEndian(out, arg, 2)
            }
            arg in 0x10000..0xFFFFFFFFL -> {
                out.write(mt or 26)
                writeBigEndian(out, arg, 4)
            }
            else -> {
                out.write(mt or 27)
                writeBigEndian(out, arg, 8)
            }
        }
    }

    private fun writeBigEndian(out: ByteArrayOutputStream, v: Long, bytes: Int) {
        for (i in bytes - 1 downTo 0) out.write((v ushr (8 * i)).toInt() and 0xFF)
    }

    /** Decodes exactly one item that must fill [bytes]. */
    fun decode(bytes: ByteArray): Any? {
        val reader = Reader(bytes)
        val value = reader.read()
        if (reader.pos != bytes.size) throw CborException("${bytes.size - reader.pos} trailing bytes")
        return value
    }

    private class Reader(private val b: ByteArray) {
        var pos = 0

        private fun byte(): Int {
            if (pos >= b.size) throw CborException("truncated at $pos")
            return b[pos++].toInt() and 0xFF
        }

        private fun arg(info: Int): Long = when (info) {
            in 0..23 -> info.toLong()
            24 -> byte().toLong()
            25 -> bigEndian(2)
            26 -> bigEndian(4)
            27 -> bigEndian(8)
            else -> throw CborException("unsupported length encoding $info at ${pos - 1}")
        }

        private fun bigEndian(n: Int): Long {
            var v = 0L
            repeat(n) { v = (v shl 8) or byte().toLong() }
            return v
        }

        private fun length(info: Int): Int {
            val n = arg(info)
            if (n < 0 || n > b.size - pos) throw CborException("length $n too long at $pos")
            return n.toInt()
        }

        fun read(): Any? {
            val head = byte()
            val major = head ushr 5
            val info = head and 0x1F
            return when (major) {
                MAJOR_UINT -> arg(info)
                MAJOR_NINT -> -1 - arg(info)
                MAJOR_BYTES -> length(info).let { n -> b.copyOfRange(pos, pos + n).also { pos += n } }
                MAJOR_TEXT -> length(info).let { n -> String(b, pos, n, Charsets.UTF_8).also { pos += n } }
                MAJOR_ARRAY -> List(count(info)) { read() }
                MAJOR_MAP -> LinkedHashMap<Any?, Any?>().apply { repeat(count(info)) { put(read(), read()) } }
                MAJOR_SIMPLE -> when (info) {
                    20 -> false
                    21 -> true
                    22, 23 -> null
                    else -> throw CborException("unsupported simple/float value $info at ${pos - 1}")
                }
                else -> throw CborException("unsupported major type $major at ${pos - 1}")
            }
        }

        // Each item takes at least one byte, which bounds a hostile count.
        private fun count(info: Int): Int {
            val n = arg(info)
            if (n < 0 || n > b.size - pos) throw CborException("count $n too large at $pos")
            return n.toInt()
        }
    }
}
