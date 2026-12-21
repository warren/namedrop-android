package io.github.warren.namedrop.airdrop

import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.tls.SelfSignedCert
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.UUID

/** Reader role's client against our own card-role server, on loopback: a full swap both ways. */
class AirDropClientTest {
    private val serverId = Identity.generate()
    private val serverCert = SelfSignedCert.create(serverId.p256, "${UUID.randomUUID()}.local")
    private val clientId = Identity.generate()
    private val clientCert = SelfSignedCert.create(clientId.p256, "${UUID.randomUUID()}.local")
    private val serverCard = OurCard("Server Person", AirDropHandlers.phoneHandle("15550100"), "BEGIN:VCARD\r\nFN:Server Person\r\nEND:VCARD\r\n".toByteArray())
    private val clientCard = OurCard("Client Person", AirDropHandlers.emailHandle("c@example.com"), "BEGIN:VCARD\r\nFN:Client Person\r\nEND:VCARD\r\n".toByteArray())

    private fun swap(port: Int, ours: OurCard?): Pair<ReceivedCard?, ReceivedCard?> {
        var atServer: ReceivedCard? = null
        val handlers = AirDropHandlers(UUID.randomUUID(), "server", "iPhone")
        val events = object : QuicServer.Events {
            override fun onExchange(transferId: String?, card: ReceivedCard?): ByteArray {
                atServer = card
                return AirDropHandlers.exchangeResponse(transferId, serverCard)
            }
        }
        QuicServer(null, serverId.p256.private, serverCert, handlers, events, log = {}, port = port).use {
            AirDropClient(InetAddress.getLoopbackAddress(), port, null, clientId.p256.private, clientCert, UUID.randomUUID(), "client", "Pixel").use { c ->
                c.connect()
                c.hello()
                c.ask()
                return c.exchange(ours) to atServer
            }
        }
    }

    @Test
    fun shareBothWays() {
        val (atClient, atServer) = swap(60196, clientCard)
        assertEquals("Server Person", atClient?.fullName)
        assertArrayEquals(serverCard.vcard, atClient!!.vcard)
        assertEquals("Client Person", atServer?.fullName)
        assertEquals(mapOf("email" to mapOf("_0" to "c@example.com")), atServer!!.handle)
    }

    @Test
    fun receiveOnly() {
        val (atClient, atServer) = swap(60197, null)
        assertTrue(atClient != null)
        assertNull(atServer)
    }
}
