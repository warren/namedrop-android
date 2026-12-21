package io.github.warren.namedrop.airdrop

import tech.kwik.core.QuicConnection
import tech.kwik.flupke.impl.DataFrame
import tech.kwik.flupke.impl.HeadersFrame
import tech.kwik.flupke.impl.Http3ConnectionImpl
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.http.HttpHeaders

/**
 * A minimal HTTP/3 client for AirDrop's POSTs, on Flupke's shared connection base (control stream,
 * SETTINGS, QPACK). Flupke's own client needs java.net.http, which Android lacks.
 *
 * Create it before [QuicConnection] connects (it registers for the server's streams), then call
 * [start] once connected.
 */
class H3Client(quic: QuicConnection) : Http3ConnectionImpl(quic, false) {

    class Response(val status: Int, val body: ByteArray)

    init {
        quic.setPeerInitiatedStreamCallback { stream -> handleIncomingStream(stream) }
    }

    fun start() = startControlStream()

    /**
     * POSTs [body] to [path] and waits for the whole response. iOS sends no `:authority`, and a
     * scoped link-local address isn't a valid one, so we send none either (PROTOCOL.md 4.3).
     */
    fun post(path: String, body: ByteArray): Response {
        val stream = quicConnection.createStream(true)
        val headers = HeadersFrame(
            HttpHeaders.of(
                mapOf("content-type" to listOf("application/octet-stream"), "user-agent" to listOf("AirDrop/1.0")),
            ) { _, _ -> true },
            mapOf(
                HeadersFrame.PSEUDO_HEADER_METHOD to "POST",
                HeadersFrame.PSEUDO_HEADER_SCHEME to "https",
                HeadersFrame.PSEUDO_HEADER_PATH to path,
            ),
        )
        stream.outputStream.use { out ->
            out.write(headers.toBytes(qpackEncoder))
            out.write(DataFrame(body).toBytes())
        }
        return readResponse(stream.inputStream)
    }

    private fun readResponse(input: InputStream): Response {
        var status: Int? = null
        val body = ByteArrayOutputStream()
        while (true) {
            val type = readVarint(input) ?: break
            val length = readVarint(input) ?: throw EOFException("frame without a length")
            if (length > MAX_FRAME) throw IOException("frame of $length bytes")
            val payload = input.readNBytes(length.toInt())
            if (payload.size.toLong() != length) throw EOFException("short frame")
            when (type) {
                FRAME_TYPE_HEADERS.toLong() -> if (status == null) {
                    val h = HeadersFrame().parsePayload(payload, qpackDecoder, MAX_HEADERS)
                    status = h.getPseudoHeader(HeadersFrame.PSEUDO_HEADER_STATUS)?.toIntOrNull()
                } // a second HEADERS is trailers: ignore
                FRAME_TYPE_DATA.toLong() -> body.write(payload)
                else -> Unit // unknown frame types must be ignored (RFC 9114 9)
            }
        }
        return Response(status ?: throw IOException("response without :status"), body.toByteArray())
    }

    /** QUIC variable-length integer; null at a clean end of stream. */
    private fun readVarint(input: InputStream): Long? {
        val first = input.read()
        if (first < 0) return null
        val len = 1 shl (first shr 6)
        var v = (first and 0x3F).toLong()
        repeat(len - 1) {
            val b = input.read()
            if (b < 0) throw EOFException("truncated varint")
            v = (v shl 8) or b.toLong()
        }
        return v
    }

    private companion object {
        const val MAX_FRAME = 8L * 1024 * 1024
        const val MAX_HEADERS = 16L * 1024
    }
}
