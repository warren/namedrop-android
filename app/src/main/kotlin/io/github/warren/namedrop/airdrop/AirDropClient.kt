package io.github.warren.namedrop.airdrop

import android.net.Network
import io.github.warren.namedrop.quietly
import tech.kwik.agent15.TlsConstants
import tech.kwik.core.QuicClientConnection
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.time.Duration
import java.util.Locale
import java.util.UUID

/**
 * Reader role: we're the AirDrop client and the iPhone (the card) is the server (PROTOCOL.md 4.4).
 * QUIC + HTTP/3 to its `_asquic` listener, then /Hello, /Ask, /Exchange. Blocking; one thread.
 */
class AirDropClient(
    address: InetAddress,
    port: Int,
    network: Network?,
    key: PrivateKey,
    cert: X509Certificate,
    private val ourListener: UUID,
    private val computerName: String,
    private val modelName: String,
) : AutoCloseable {

    class Rejected(path: String, status: Int) : IOException("$path -> HTTP $status")

    private val transferId = UUID.randomUUID().toString().uppercase(Locale.US)
    private val quic: QuicClientConnection = QuicClientConnection.newBuilder()
        .host(address.hostAddress!!) // keeps the %scope of a link-local address
        .port(port)
        .applicationProtocol("h3")
        .noServerCertificateCheck() // the iPhone's certificate is self-signed
        .clientCertificate(cert)
        .clientCertificateKey(key)
        // Agent15 can't make X25519 keys on Android; P-256 works on both ends.
        .preferredGroups(listOf(TlsConstants.NamedGroup.secp256r1))
        .supportedGroups(listOf(TlsConstants.NamedGroup.secp256r1))
        .connectTimeout(Duration.ofSeconds(8))
        .maxIdleTimeout(Duration.ofSeconds(QuicServer.IDLE_TIMEOUT_S.toLong()))
        .socketFactory { DatagramSocket().also { network?.bindSocket(it) } }
        .logger(KwikLog())
        .build()
    private val h3 = H3Client(quic)

    fun connect() {
        quic.connect()
        h3.start()
    }

    fun hello() = post("/Hello", AirDropHandlers.helloRequest(transferId))

    /** Waits while the iPhone's user chooses; returns normally once they've accepted. */
    fun ask() = post("/Ask", AirDropHandlers.askRequest(transferId, ourListener, computerName, modelName))

    /** Sends our card (or none: Receive Only) and returns theirs, if they shared it. */
    fun exchange(ours: OurCard?): ReceivedCard? {
        val body = post("/Exchange", AirDropHandlers.exchangeRequestBody(transferId, ours))
        return AirDropHandlers.parseExchange(body)
    }

    private fun post(path: String, body: ByteArray): ByteArray {
        val r = h3.post(path, body)
        if (r.status != 200) throw Rejected(path, r.status)
        return r.body
    }

    override fun close() {
        quietly { quic.close() }
    }
}
