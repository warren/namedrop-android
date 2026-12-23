package io.github.warren.namedrop.airdrop

import android.net.Network
import io.github.warren.namedrop.quietly
import tech.kwik.agent15.TlsConstants
import tech.kwik.core.QuicConnection
import tech.kwik.core.server.ApplicationProtocolConnection
import tech.kwik.core.server.ApplicationProtocolConnectionFactory
import tech.kwik.core.server.ServerConnectionConfig
import tech.kwik.core.server.ServerConnector
import tech.kwik.flupke.server.Http3ApplicationProtocolFactory
import tech.kwik.flupke.server.HttpServerRequest
import tech.kwik.flupke.server.HttpServerResponse
import java.net.DatagramSocket
import kotlin.concurrent.thread
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate

/**
 * The AirDrop receiver the iPhone connects to after finding our `_asquic` listener: QUIC on UDP
 * [PORT], ALPN h3, TLS with our self-signed certificate (PROTOCOL.md 4.2, 4.3).
 *
 * [events] run on HTTP worker threads (or Kwik's, for [Events.onDisconnected]);
 * [Events.onExchange] may block while the user chooses Share or Receive Only.
 */
class QuicServer(
    network: Network?,
    key: PrivateKey,
    cert: X509Certificate,
    private val handlers: AirDropHandlers,
    private val events: Events,
    private val log: (String) -> Unit,
    port: Int = PORT,
) : AutoCloseable {

    private val socket = DatagramSocket(null).apply {
        reuseAddress = true
        network?.bindSocket(this)
        bind(InetSocketAddress(port))
    }
    private val connector: ServerConnector

    init {
        // The iPhone's ClientHello spans two Initials (post-quantum key share); Kwik would otherwise
        // drop a first Initial with under 700 bytes of CRYPTO data. See third_party/README.md.
        System.setProperty("tech.kwik.core.min-crypto-data-check", "disabled")

        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(ALIAS, key, CHARS, arrayOf(cert))
        }
        val config = ServerConnectionConfig.builder()
            .maxIdleTimeoutInSeconds(IDLE_TIMEOUT_S) // must outlast the wait for the user's Share/Receive Only
            .retryRequired(false)
            .maxOpenPeerInitiatedUnidirectionalStreams(3) // HTTP/3 control + QPACK encoder/decoder
            .maxOpenPeerInitiatedBidirectionalStreams(16)
            .maxUnidirectionalStreamBufferSize(1024)
            .maxBidirectionalStreamBufferSize(4L * 1024 * 1024) // a card with a photo is ~60 KB
            .maxConnectionBufferSize(8L * 1024 * 1024)
            .build()
        connector = ServerConnector.builder()
            .withSocket(socket)
            .withKeyStore(keyStore, ALIAS, CHARS, "secp256r1")
            .withConfiguration(config)
            // Agent15 creates X25519 keys with NamedParameterSpec, which Android's provider rejects
            // (InvalidAlgorithmParameterException -> RuntimeException). With P-256 only, an iPhone
            // that offers an X25519 share gets a HelloRetryRequest and sends a P-256 one instead.
            .withSupportedGroups(listOf(TlsConstants.NamedGroup.secp256r1))
            .withLogger(KwikLog())
            .build()
        connector.registerApplicationProtocol(Http3ApplicationProtocolFactory.HTTP3_PROTOCOL_ID, WatchedH3(Http3ApplicationProtocolFactory(::handle)))
        connector.start()
    }

    private fun handle(request: HttpServerRequest, response: HttpServerResponse) {
        val path = request.path().substringBefore('?')
        val body = request.body().readAllBytes()
        val from = request.remoteAddress()
        val (status, out) = try {
            when {
                request.method() != "POST" -> 405 to ByteArray(0)
                path == "/Hello" -> 200 to handlers.hello(body).also { events.onHello() }
                path == "/Ask" -> 200 to handlers.ask(body).second
                path == "/Exchange" -> {
                    val (id, card) = handlers.exchangeRequest(body)
                    200 to events.onExchange(id, card)
                }
                else -> 404 to ByteArray(0)
            }
        } catch (e: AirDropHandlers.BadRequest) {
            log("h3 ${request.method()} $path: bad request: ${e.message}")
            400 to ByteArray(0)
        }
        log("h3 ${request.method()} $path (${body.size} B) from $from -> $status (${out.size} B)")
        Capture.save("h3", request.method(), path, runCatching { request.headers().map().toString() }.getOrDefault("?"), body, status, out)
        if (path == "/Hello" || path == "/Ask" || path == "/Exchange") log("  $path shape: ${AirDropHandlers.shape(body)}")
        response.setStatus(status)
        response.addHeader("content-type", "application/octet-stream")
        try {
            response.outputStream.use { it.write(out) }
        } finally {
            // Even if the write failed (the peer already gone): the swap is over either way.
            if (path == "/Exchange" && status == 200) events.onExchangeSent()
        }
    }

    interface Events {
        /** The iPhone connected and said hello: time to ask our user. */
        fun onHello() {}

        /** Their card (null: they chose Receive Only). Returns the response body. */
        fun onExchange(transferId: String?, card: ReceivedCard?): ByteArray

        /** Our /Exchange response is written; the iPhone acks it and then closes the connection. */
        fun onExchangeSent() {}

        fun onDisconnected(byPeer: Boolean) {}
    }

    /** Flupke's HTTP/3 factory, plus a listener on each connection so we know when it ends. */
    private inner class WatchedH3(private val h3: Http3ApplicationProtocolFactory) : ApplicationProtocolConnectionFactory {
        // Spelled out: Kotlin's `by` doesn't forward Java default methods, and Kwik checks for overrides.
        override fun maxConcurrentPeerInitiatedUnidirectionalStreams() = h3.maxConcurrentPeerInitiatedUnidirectionalStreams()
        override fun maxTotalPeerInitiatedUnidirectionalStreams() = h3.maxTotalPeerInitiatedUnidirectionalStreams()
        override fun maxConcurrentPeerInitiatedBidirectionalStreams() = h3.maxConcurrentPeerInitiatedBidirectionalStreams()
        override fun maxTotalPeerInitiatedBidirectionalStreams() = h3.maxTotalPeerInitiatedBidirectionalStreams()
        override fun minUnidirectionalStreamReceiverBufferSize() = h3.minUnidirectionalStreamReceiverBufferSize()
        override fun maxUnidirectionalStreamReceiverBufferSize() = h3.maxUnidirectionalStreamReceiverBufferSize()
        override fun minBidirectionalStreamReceiverBufferSize() = h3.minBidirectionalStreamReceiverBufferSize()
        override fun maxBidirectionalStreamReceiverBufferSize() = h3.maxBidirectionalStreamReceiverBufferSize()
        override fun enableDatagramExtension() = h3.enableDatagramExtension()
        override fun enableReliableStreamReset() = h3.enableReliableStreamReset()

        override fun createConnection(protocol: String, quicConnection: QuicConnection): ApplicationProtocolConnection {
            quicConnection.setConnectionListener { e ->
                log("QUIC connection closed (${e.closeReason()}${if (e.closedByPeer()) ", by the iPhone" else ""})")
                events.onDisconnected(e.closedByPeer())
            }
            return h3.createConnection(protocol, quicConnection)
        }
    }

    /**
     * Doesn't block. Kwik's close waits up to 30 s for each peer to confirm, which never comes once
     * mosey0 is gone; that stalled the link thread (and the cover's Cancel) for 30 s. So close in
     * the background, and free the port after [PORT_RELEASE_MS] whatever Kwik is still waiting for.
     */
    override fun close() {
        thread(name = "quic-close", isDaemon = true) {
            quietly { connector.close() }
            quietly { socket.close() }
        }
        thread(name = "quic-port", isDaemon = true) {
            quietly { Thread.sleep(PORT_RELEASE_MS) }
            quietly { socket.close() }
        }
    }

    companion object {
        const val PORT = 60192
        const val IDLE_TIMEOUT_S = 120
        private const val PORT_RELEASE_MS = 1_500L
        private const val ALIAS = "airdrop"
        private val CHARS = "airdrop".toCharArray() // in-memory key store only
    }
}
