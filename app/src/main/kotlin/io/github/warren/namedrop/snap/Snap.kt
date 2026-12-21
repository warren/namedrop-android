package io.github.warren.namedrop.snap

import io.github.warren.namedrop.cbor.Cbor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.random.Random

/** Byte layouts for the NFC side of NameDrop. See docs/PROTOCOL.md section 2. */
object Snap {

    /** AID of Apple's boop applet, which carries com.apple.boop.SNAP. */
    val BOOP_AID = hex("A000000858044F53452E43482E01")

    const val LABEL_SNAP = "com.apple.boop.SNAP"
    const val VERSION = "1.1"

    /** Our answer to SELECT boop, status word included. */
    val SELECT_RESPONSE = hex("A503CE0101" + "9000")

    val SW_OK = hex("9000")
    val SW_REDIRECT = hex("6A88")
    val SW_FILE_NOT_FOUND = hex("6A82")
    val SW_WRONG_LENGTH = hex("6700")
    val SW_INS_NOT_SUPPORTED = hex("6D00")

    /** Seconds between the Unix epoch and CFAbsoluteTime's epoch (2001-01-01 UTC). */
    private const val CF_EPOCH_OFFSET_S = 978_307_200L

    /** CFAbsoluteTime as 4 bytes, uint32 little-endian: the ServerInfo timestamp format. */
    fun cfTimestamp(unixMillis: Long): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt((unixMillis / 1000 - CF_EPOCH_OFFSET_S).toInt()).array()

    fun uuidBytes(uuid: UUID): ByteArray =
        ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array()

    fun uuidOf(bytes: ByteArray): UUID = ByteBuffer.wrap(bytes).let { UUID(it.long, it.long) }

    /** ServerInfo map; 238 bytes with the default label. */
    fun serverInfo(
        label: String,
        timestamp: ByteArray,
        spki: ByteArray,
        listenerUuid: ByteArray,
        token: ByteArray,
        signature: ByteArray,
    ): ByteArray = Cbor.encode(
        linkedMapOf(
            0 to VERSION,
            1 to label,
            2 to listOf(linkedMapOf(0 to "Bonjour", 1 to 0)),
            3 to linkedMapOf(
                0 to timestamp,
                1 to spki,
                2 to listenerUuid,
                3 to token,
                4 to signature,
                5 to 1,
            ),
        ),
    )

    /** The fields of a peer's ServerInfo we use. */
    class PeerInfo(val label: String, val timestamp: ByteArray, val listenerUuid: ByteArray)

    /** Parses a peer's ServerInfo, or returns null if it doesn't look like one. */
    fun parseServerInfo(bytes: ByteArray): PeerInfo? = runCatching {
        val top = Cbor.decode(bytes) as Map<*, *>
        val info = top[3L] as Map<*, *>
        PeerInfo(
            label = top[1L] as String,
            timestamp = (info[0L] as ByteArray).also { require(it.size == 4) },
            listenerUuid = (info[2L] as ByteArray).also { require(it.size == 16) },
        )
    }.getOrNull()

    /** The redirect body sent with 6A88: {1: 719, 2: session id}. */
    fun redirect(sessionId: Int): ByteArray = Cbor.encode(linkedMapOf(1 to 719, 2 to sessionId))

    /** Session id from a resume request {0: "1.1", 4: session id}, or null. */
    fun parseResume(bytes: ByteArray): Int? = runCatching {
        ((Cbor.decode(bytes) as Map<*, *>)[4L] as Long).toInt()
    }.getOrNull()

    // --- Reader side ---

    /** SELECT the boop applet. */
    val SELECT_BOOP: ByteArray = hex("00A404000E") + BOOP_AID + hex("00")

    /** GET DATA push (`00 CA 01 <p2> Lc data 00`): P2 03 = ServerInfo or capabilities, 04 = resume. */
    fun getData(p2: Int, data: ByteArray): ByteArray {
        require(data.size in 1..255) { "push of ${data.size} bytes doesn't fit a short APDU" }
        return hex("00CA01") + byteArrayOf(p2.toByte(), data.size.toByte()) + data + hex("00")
    }

    /** The reader's capabilities (85 bytes), which the card hands back on resume. */
    fun capabilities(label: String = LABEL_SNAP): ByteArray = Cbor.encode(
        linkedMapOf(
            0 to VERSION,
            1 to label,
            2 to emptyList<Any>(),
            3 to linkedMapOf(5 to 2, "RPKnownIdentityKey" to 0, "RPSupportsApplicationLabelKey" to 1),
        ),
    )

    /** Session id from a redirect body {1: 719, 2: session id}, or null. */
    fun parseRedirect(bytes: ByteArray): Int? = runCatching {
        ((Cbor.decode(bytes) as Map<*, *>)[2L] as Long).toInt()
    }.getOrNull()

    /** Resume request body {0: "1.1", 4: session id}. */
    fun resume(sessionId: Int): ByteArray = Cbor.encode(linkedMapOf(0 to VERSION, 4 to sessionId))

    // --- ECP (Enhanced Contactless Polling) ---

    /** Reader-mode extra that makes the controller send a custom frame in its NFC-A poll. */
    const val EXTRA_POLLING_LOOP_ANNOTATION = "android.nfc.extra.READER_TECH_A_POLLING_LOOP_ANNOTATION"

    private val ECP_NAMEDROP_HEADER = hex("6A02890500" + "010001")

    /**
     * Role bias, the payload's first two bytes. The iPhone compares the payload with its own
     * random value: higher makes it the reader (we're the card).
     *
     * FF FF: the iPhone always reads us (PROTOCOL.md 2.5). Without root our poll can't find an
     * iPhone that stays the card, so a bump where we'd have to read it would hang.
     */
    val BIAS_IPHONE_READS = hex("FFFF")

    /** Asks the iPhone to stay the card so we read it (debug: reader-role experiments). */
    val BIAS_WE_READ = hex("00FF")

    /** A fresh 6-byte payload. It must change on every burst or iOS ignores the frame. */
    fun ecpPayload(bias: ByteArray = BIAS_IPHONE_READS, random: Random = Random.Default): ByteArray =
        bias + random.nextBytes(6 - bias.size)

    /** The 14-byte NameDrop ECP frame (the controller appends CRC_A). */
    fun ecpFrame(payload: ByteArray): ByteArray {
        require(payload.size == 6)
        return ECP_NAMEDROP_HEADER + payload
    }

    fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }
}
