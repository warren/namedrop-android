package io.github.warren.namedrop.tls

import io.github.warren.namedrop.identity.Identity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfSignedCertTest {

    private val identity = Identity.generate()
    private val cert = SelfSignedCert.create(identity.p256, "0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9.local")

    @Test
    fun publicKeyIsSnapKey1() {
        assertArrayEquals(identity.spki, cert.publicKey.encoded)
    }

    @Test
    fun selfSignedAndCurrentlyValid() {
        cert.verify(identity.p256.public)
        cert.checkValidity()
        assertEquals(3, cert.version)
        assertEquals("SHA256withECDSA", cert.sigAlgName)
    }

    @Test
    fun hasSanAndBothExtendedKeyUsages() {
        assertEquals(listOf(listOf(2, "0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9.local")), cert.subjectAlternativeNames.map { it.toList() })
        assertEquals(listOf("1.3.6.1.5.5.7.3.1", "1.3.6.1.5.5.7.3.2"), cert.extendedKeyUsage)
        assertEquals("CN=0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9.local", cert.subjectX500Principal.name)
        assertEquals(cert.subjectX500Principal, cert.issuerX500Principal)
        assertTrue(cert.keyUsage[0])
    }
}
