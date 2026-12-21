package io.github.warren.namedrop.tls

import java.math.BigInteger
import java.security.KeyPair
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * The TLS certificate for the QUIC link (PROTOCOL.md 4.2): self-signed X.509 whose public key is
 * "SNAP key 1", the P-256 key the iPhone received over NFC. That match is what makes iOS trust it;
 * no CA is involved. The same certificate serves as our client certificate in the reader role.
 *
 * An iPhone's own leaf has an empty subject and issuer, but Java's certificate parser rejects an
 * empty issuer, so both name the host (CN=<uuid>.local). iOS only checks the key.
 */
object SelfSignedCert {
    private const val OID_ECDSA_SHA256 = "1.2.840.10045.4.3.2"
    private const val OID_SAN = "2.5.29.17"
    private const val OID_KEY_USAGE = "2.5.29.15"
    private const val OID_EKU = "2.5.29.37"
    private const val OID_SERVER_AUTH = "1.3.6.1.5.5.7.3.1"
    private const val OID_CLIENT_AUTH = "1.3.6.1.5.5.7.3.2"
    private const val OID_COMMON_NAME = "2.5.4.3"

    private val utc = DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")

    fun create(keys: KeyPair, dnsName: String, now: ZonedDateTime = ZonedDateTime.now(ZoneOffset.UTC)): X509Certificate {
        val sigAlg = Der.seq(Der.oid(OID_ECDSA_SHA256))
        val name = Der.seq(Der.set(Der.seq(Der.oid(OID_COMMON_NAME), Der.tlv(0x0C, dnsName.toByteArray(Charsets.UTF_8)))))
        val serial = BigInteger(1, ByteArray(16).also { SecureRandom().nextBytes(it) }).setBit(120)
        val validity = Der.seq(
            Der.utcTime(now.minusDays(1).format(utc)),
            Der.utcTime(now.plusYears(10).format(utc)),
        )
        val extensions = Der.seq(
            Der.seq(Der.oid(OID_SAN), Der.octets(Der.seq(Der.implicit(2, dnsName.toByteArray(Charsets.US_ASCII))))),
            // digitalSignature only (bit 0): 03 02 07 80
            Der.seq(Der.oid(OID_KEY_USAGE), Der.bool(true), Der.octets(Der.tlv(0x03, byteArrayOf(7, 0x80.toByte())))),
            Der.seq(Der.oid(OID_EKU), Der.octets(Der.seq(Der.oid(OID_SERVER_AUTH), Der.oid(OID_CLIENT_AUTH)))),
        )
        val tbs = Der.seq(
            Der.explicit(0, Der.int(2)), // v3
            Der.int(serial),
            sigAlg,
            name,
            validity,
            name,
            keys.public.encoded, // SubjectPublicKeyInfo, as-is
            Der.explicit(3, extensions),
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private)
            update(tbs)
            sign()
        }
        val der = Der.seq(tbs, sigAlg, Der.bits(signature))
        return CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
    }
}
