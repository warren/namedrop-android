package io.github.warren.namedrop.airdrop

import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.tls.SelfSignedCert
import tech.kwik.agent15.TlsConstants
import tech.kwik.core.QuicClientConnection
import java.net.InetAddress
import java.net.URI
import java.security.KeyStore
import java.time.Duration
import java.util.UUID

/**
 * Loopback check of the QUIC server's TLS setup: a Kwik client that trusts only our certificate
 * connects with ALPN h3 and a ClientHello padded past one Initial packet, like an iPhone's
 * post-quantum one. Returns a one-line result. Used by a unit test and a debug action.
 */
object QuicSelfTest {
    /**
     * [likeIphone]: the client's key share is X25519 only (P-256 merely listed as supported), so the
     * server must answer with a HelloRetryRequest. Android can't create X25519 keys the way Agent15
     * does, so that variant only runs on the JVM.
     */
    fun run(identity: Identity, port: Int = 60193, likeIphone: Boolean = false): String {
        val cert = SelfSignedCert.create(identity.p256, "${UUID.randomUUID()}.local")
        val handlers = AirDropHandlers(UUID.randomUUID(), "self-test", "self-test")
        QuicServer(null, identity.p256.private, cert, handlers, events = object : QuicServer.Events {
            override fun onExchange(transferId: String?, card: ReceivedCard?) = AirDropHandlers.exchangeResponse(transferId, null)
        }, log = {}, port = port).use {
            val trust = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setCertificateEntry("server", cert)
            }
            val builder = QuicClientConnection.newBuilder()
                .uri(URI("https://localhost:$port"))
                .applicationProtocol("h3")
                .customTrustStore(trust)
                .noServerHostnameVerification()
                .quantumReadinessTest(1300) // ClientHello spans two Initials
                .connectTimeout(Duration.ofSeconds(5))
            if (likeIphone) {
                builder.preferredGroups(listOf(TlsConstants.NamedGroup.x25519))
                builder.supportedGroups(listOf(TlsConstants.NamedGroup.x25519, TlsConstants.NamedGroup.secp256r1))
            }
            val client = builder.build()
            val start = System.nanoTime()
            client.connect()
            val ms = (System.nanoTime() - start) / 1_000_000
            client.close()
            val variant = if (likeIphone) ", X25519 share -> HelloRetryRequest" else ""
            return "QUIC self-test OK: TLS 1.3 handshake with our P-256 cert, split ClientHello$variant, $ms ms"
        }
    }

    /** Reader role: our [AirDropClient] does /Hello, /Ask, /Exchange against our own server. */
    fun runClient(identity: Identity, port: Int = 60194): String {
        val cert = SelfSignedCert.create(identity.p256, "${UUID.randomUUID()}.local")
        val handlers = AirDropHandlers(UUID.randomUUID(), "self-test", "self-test")
        val card = OurCard("Self Test", AirDropHandlers.phoneHandle("15550100"), "BEGIN:VCARD\r\nFN:Self Test\r\nEND:VCARD\r\n".toByteArray())
        val reply = OurCard("Reply", AirDropHandlers.emailHandle("r@example.com"), "BEGIN:VCARD\r\nFN:Reply\r\nEND:VCARD\r\n".toByteArray())
        var got: ReceivedCard? = null
        QuicServer(null, identity.p256.private, cert, handlers, events = object : QuicServer.Events {
            override fun onExchange(transferId: String?, card: ReceivedCard?): ByteArray {
                got = card
                return AirDropHandlers.exchangeResponse(transferId, reply)
            }
        }, log = {}, port = port).use {
            val start = System.nanoTime()
            AirDropClient(InetAddress.getByName("::1"), port, null, identity.p256.private, cert, UUID.randomUUID(), "self-test", "self-test").use { c ->
                c.connect()
                c.hello()
                c.ask()
                val back = c.exchange(card)
                check(got?.fullName == "Self Test") { "server didn't get our card" }
                check(back?.vcard?.contentEquals(reply.vcard) == true) { "no card in the response" }
            }
            return "reader client self-test OK: /Hello /Ask /Exchange both ways over ::1, ${(System.nanoTime() - start) / 1_000_000} ms"
        }
    }
}
