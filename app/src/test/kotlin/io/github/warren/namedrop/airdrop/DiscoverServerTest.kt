package io.github.warren.namedrop.airdrop

import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.plist.BinaryPlist
import io.github.warren.namedrop.tls.SelfSignedCert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyStore
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory

class DiscoverServerTest {

    @Test
    fun answersDiscoverOverTls() {
        val identity = Identity.generate()
        val cert = SelfSignedCert.create(identity.p256, "test.local")
        val handlers = AirDropHandlers(UUID.randomUUID(), "Pixel", "Pixel 10")
        val logs = mutableListOf<String>()
        DiscoverServer(identity.p256.private, cert, handlers, port = 0) { synchronized(logs) { logs += it } }.use { server ->
            val trust = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setCertificateEntry("peer", cert)
            }
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
            val tls = SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
            (tls.socketFactory.createSocket("localhost", server.localPort) as SSLSocket).use { s ->
                val body = BinaryPlist.encode(mapOf("SenderRecordData" to ByteArray(4)))
                s.outputStream.write(
                    ("POST /Discover HTTP/1.1\r\nContent-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\n\r\n")
                        .toByteArray() + body,
                )
                s.outputStream.flush()
                val response = s.inputStream.readBytes()
                val split = String(response, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
                val head = String(response, 0, split, Charsets.ISO_8859_1)
                assertTrue(head, head.startsWith("HTTP/1.1 200 OK"))
                val plist = BinaryPlist.decode(response.copyOfRange(split + 4, response.size)) as Map<*, *>
                assertEquals(true, plist["IsAirDropable"])
                assertEquals(0x1B3FBL, plist["DeviceSupportFlags"])
                assertEquals("Pixel", plist["ReceiverComputerName"])
            }
        }
    }
}
