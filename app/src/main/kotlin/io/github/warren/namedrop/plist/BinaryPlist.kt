package io.github.warren.namedrop.plist

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Apple's binary property list format ("bplist00"), which AirDrop uses for every HTTP body.
 *
 * Values: [Map] with String keys, [List], [String], [ByteArray] (data), [Long] / [Int] (integer),
 * [Double] (real), [Boolean], [PlistDate], [PlistUid] and null. Decoding returns ordered maps and
 * Long integers. The decoder is written for untrusted input: every offset, length and reference is
 * bounds-checked and nesting depth is capped.
 */
object BinaryPlist {

    class PlistException(message: String) : Exception(message)

    /** A date: seconds since 2001-01-01 UTC. */
    data class PlistDate(val secondsSince2001: Double)

    /** A keyed-archiver object reference. */
    data class PlistUid(val value: Long)

    private val MAGIC = "bplist00".toByteArray(Charsets.US_ASCII)
    private const val TRAILER_SIZE = 32
    private const val MAX_DEPTH = 64
    private const val MAX_OBJECTS = 1_000_000

    // ---------------------------------------------------------------- encoding

    private sealed interface Node {
        class Leaf(val value: Any?) : Node
        class Array(val refs: IntArray) : Node
        class Dict(val keys: IntArray, val values: IntArray) : Node
    }

    fun encode(root: Any?): ByteArray {
        val nodes = ArrayList<Node?>()
        fun flatten(v: Any?): Int {
            val index = nodes.size
            nodes.add(null)
            nodes[index] = when (v) {
                is Map<*, *> -> {
                    val entries = v.entries.toList()
                    val keys = IntArray(entries.size) { i ->
                        val k = entries[i].key as? String ?: throw PlistException("dictionary keys must be strings")
                        flatten(k)
                    }
                    Node.Dict(keys, IntArray(entries.size) { i -> flatten(entries[i].value) })
                }
                is List<*> -> Node.Array(IntArray(v.size) { i -> flatten(v[i]) })
                else -> Node.Leaf(v)
            }
            return index
        }
        flatten(root)

        val refSize = bytesFor(nodes.size.toLong() - 1)
        val out = ByteArrayOutputStream()
        out.write(MAGIC)
        val offsets = LongArray(nodes.size)
        nodes.forEachIndexed { i, n ->
            offsets[i] = out.size().toLong()
            when (val node = n!!) {
                is Node.Leaf -> writeLeaf(out, node.value)
                is Node.Array -> {
                    writeMarker(out, 0xA, node.refs.size)
                    node.refs.forEach { writeUInt(out, it.toLong(), refSize) }
                }
                is Node.Dict -> {
                    writeMarker(out, 0xD, node.keys.size)
                    node.keys.forEach { writeUInt(out, it.toLong(), refSize) }
                    node.values.forEach { writeUInt(out, it.toLong(), refSize) }
                }
            }
        }
        val offsetTableStart = out.size().toLong()
        val offsetSize = bytesFor(offsetTableStart)
        offsets.forEach { writeUInt(out, it, offsetSize) }
        out.write(ByteArray(6)) // 5 unused bytes + sort version
        out.write(offsetSize)
        out.write(refSize)
        writeUInt(out, nodes.size.toLong(), 8)
        writeUInt(out, 0, 8) // top object
        writeUInt(out, offsetTableStart, 8)
        return out.toByteArray()
    }

    private fun writeLeaf(out: ByteArrayOutputStream, v: Any?) {
        when (v) {
            null -> out.write(0x00)
            false -> out.write(0x08)
            true -> out.write(0x09)
            is Int -> writeInt(out, v.toLong())
            is Long -> writeInt(out, v)
            is Double -> {
                out.write(0x23)
                writeUInt(out, v.toRawBits(), 8)
            }
            is Float -> writeLeaf(out, v.toDouble())
            is PlistDate -> {
                out.write(0x33)
                writeUInt(out, v.secondsSince2001.toRawBits(), 8)
            }
            is PlistUid -> {
                val n = bytesFor(v.value)
                out.write(0x80 or (n - 1))
                writeUInt(out, v.value, n)
            }
            is ByteArray -> {
                writeMarker(out, 0x4, v.size)
                out.write(v)
            }
            is String -> if (v.all { it.code < 0x80 }) {
                writeMarker(out, 0x5, v.length)
                out.write(v.toByteArray(Charsets.US_ASCII))
            } else {
                writeMarker(out, 0x6, v.length) // length in UTF-16 code units
                out.write(v.toByteArray(Charsets.UTF_16BE))
            }
            else -> throw PlistException("can't encode ${v::class.java.simpleName}")
        }
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Long) {
        // Negative integers are always 8 bytes; non-negative ones use the smallest size.
        val n = if (v < 0) 8 else bytesFor(v).let { if (it == 3) 4 else if (it in 5..7) 8 else it }
        out.write(0x10 or Integer.numberOfTrailingZeros(n))
        writeUInt(out, v, n)
    }

    private fun writeMarker(out: ByteArrayOutputStream, type: Int, count: Int) {
        if (count < 15) {
            out.write((type shl 4) or count)
        } else {
            out.write((type shl 4) or 0xF)
            writeInt(out, count.toLong())
        }
    }

    private fun writeUInt(out: ByteArrayOutputStream, v: Long, n: Int) {
        for (i in n - 1 downTo 0) out.write((v ushr (8 * i)).toInt() and 0xFF)
    }

    /** Bytes needed for a non-negative value: 1, 2, 4 or 8 for refs/offsets (others rounded by callers). */
    private fun bytesFor(v: Long): Int = when {
        v <= 0xFF -> 1
        v <= 0xFFFF -> 2
        v <= 0xFFFFFFFFL -> 4
        else -> 8
    }

    // ---------------------------------------------------------------- decoding

    fun decode(bytes: ByteArray): Any? {
        if (bytes.size < MAGIC.size + TRAILER_SIZE || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw PlistException("not a bplist00")
        }
        val t = ByteBuffer.wrap(bytes, bytes.size - TRAILER_SIZE, TRAILER_SIZE)
        t.position(t.position() + 6)
        val offsetSize = t.get().toInt() and 0xFF
        val refSize = t.get().toInt() and 0xFF
        val numObjects = t.long
        val top = t.long
        val tableStart = t.long
        if (offsetSize !in 1..8 || refSize !in 1..8) throw PlistException("bad trailer sizes")
        if (numObjects !in 1..MAX_OBJECTS || top !in 0 until numObjects) throw PlistException("bad object count")
        val tableEnd = bytes.size - TRAILER_SIZE
        if (tableStart < MAGIC.size || tableStart + numObjects * offsetSize > tableEnd) {
            throw PlistException("offset table out of range")
        }
        return Reader(bytes, offsetSize, refSize, numObjects.toInt(), tableStart.toInt(), tableEnd).read(top.toInt(), 0)
    }

    private class Reader(
        val b: ByteArray,
        val offsetSize: Int,
        val refSize: Int,
        val numObjects: Int,
        val tableStart: Int,
        val dataEnd: Int,
    ) {
        fun uint(pos: Int, n: Int): Long {
            if (pos < 0 || pos + n > b.size) throw PlistException("read past end at $pos")
            var v = 0L
            for (i in 0 until n) v = (v shl 8) or (b[pos + i].toLong() and 0xFF)
            return v
        }

        fun offsetOf(obj: Int): Int {
            val off = uint(tableStart + obj * offsetSize, offsetSize)
            if (off < MAGIC.size || off >= tableStart) throw PlistException("object $obj offset out of range")
            return off.toInt()
        }

        /** Returns (count, position after the count). */
        fun count(pos: Int, info: Int): Pair<Int, Int> {
            if (info != 0xF) return info to pos + 1
            val marker = uint(pos + 1, 1).toInt()
            if (marker ushr 4 != 0x1) throw PlistException("bad length marker at $pos")
            val n = 1 shl (marker and 0xF)
            if (n > 8) throw PlistException("bad length size at $pos")
            val v = uint(pos + 2, n)
            if (v < 0 || v > dataEnd) throw PlistException("length $v too large at $pos")
            return v.toInt() to pos + 2 + n
        }

        fun need(pos: Int, len: Long) {
            if (len < 0 || pos + len > tableStart) throw PlistException("object at $pos runs past the data")
        }

        fun read(obj: Int, depth: Int): Any? {
            if (depth > MAX_DEPTH) throw PlistException("nested too deeply")
            if (obj !in 0 until numObjects) throw PlistException("bad reference $obj")
            val pos = offsetOf(obj)
            val marker = b[pos].toInt() and 0xFF
            val type = marker ushr 4
            val info = marker and 0xF
            return when (type) {
                0x0 -> when (info) {
                    0x0 -> null
                    0x8 -> false
                    0x9 -> true
                    else -> throw PlistException("unsupported simple value $info")
                }
                0x1 -> {
                    val n = 1 shl info
                    if (n > 16) throw PlistException("int too wide")
                    need(pos + 1, n.toLong())
                    // 16-byte ints hold unsigned 64-bit values in the low 8 bytes.
                    if (n == 16) uint(pos + 9, 8) else uint(pos + 1, n)
                }
                0x2 -> when (info) {
                    2 -> Float.fromBits(uint(pos + 1, 4).toInt()).toDouble()
                    3 -> Double.fromBits(uint(pos + 1, 8))
                    else -> throw PlistException("unsupported real size")
                }
                0x3 -> PlistDate(Double.fromBits(uint(pos + 1, 8)))
                0x4 -> {
                    val (n, start) = count(pos, info)
                    need(start, n.toLong())
                    b.copyOfRange(start, start + n)
                }
                0x5 -> {
                    val (n, start) = count(pos, info)
                    need(start, n.toLong())
                    String(b, start, n, Charsets.US_ASCII)
                }
                0x6 -> {
                    val (n, start) = count(pos, info)
                    need(start, 2L * n)
                    String(b, start, 2 * n, Charsets.UTF_16BE)
                }
                0x8 -> PlistUid(uint(pos + 1, info + 1))
                0xA -> {
                    val (n, start) = count(pos, info)
                    need(start, n.toLong() * refSize)
                    List(n) { i -> read(uint(start + i * refSize, refSize).toInt(), depth + 1) }
                }
                0xD -> {
                    val (n, start) = count(pos, info)
                    need(start, 2L * n * refSize)
                    LinkedHashMap<String, Any?>(n).apply {
                        for (i in 0 until n) {
                            val key = read(uint(start + i * refSize, refSize).toInt(), depth + 1)
                            val value = read(uint(start + (n + i) * refSize, refSize).toInt(), depth + 1)
                            put(key as? String ?: throw PlistException("non-string key"), value)
                        }
                    }
                }
                else -> throw PlistException("unsupported object type $type")
            }
        }
    }
}
