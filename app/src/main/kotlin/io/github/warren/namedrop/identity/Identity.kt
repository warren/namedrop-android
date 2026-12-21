package io.github.warren.namedrop.identity

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Properties

/**
 * This install's NameDrop identity, generated on the device once.
 *
 * - [p256]: its public key (SPKI, 91 bytes) is "SNAP key 1" in ServerInfo; later the TLS
 *   certificate is self-signed with the same key.
 * - [ed25519]: only fills ServerInfo key 3.4. Nothing on the iPhone verifies it; if this Android
 *   build has no Ed25519, [sign] returns random bytes instead.
 * - [token]: 6 random bytes for ServerInfo key 3.3 (meaning unknown).
 */
class Identity(
    val p256: KeyPair,
    private val ed25519: PrivateKey?,
    val token: ByteArray,
) {
    /** DER SubjectPublicKeyInfo of the P-256 key. */
    val spki: ByteArray = p256.public.encoded

    val hasEd25519: Boolean get() = ed25519 != null

    /** 64-byte signature over SPKI || listener UUID || token. */
    fun sign(listenerUuid: ByteArray): ByteArray {
        val key = ed25519 ?: return ByteArray(64).also { random.nextBytes(it) }
        return Signature.getInstance("Ed25519").run {
            initSign(key)
            update(spki)
            update(listenerUuid)
            update(token)
            sign()
        }
    }

    fun toProperties(): Properties = Properties().apply {
        setProperty(KEY_P256_PRIVATE, b64(p256.private.encoded))
        setProperty(KEY_P256_PUBLIC, b64(spki))
        ed25519?.let { setProperty(KEY_ED25519_PRIVATE, b64(it.encoded)) }
        setProperty(KEY_TOKEN, b64(token))
    }

    companion object {
        private const val KEY_P256_PRIVATE = "p256.private.pkcs8"
        private const val KEY_P256_PUBLIC = "p256.public.spki"
        private const val KEY_ED25519_PRIVATE = "ed25519.private.pkcs8"
        private const val KEY_TOKEN = "token"

        private val random = SecureRandom()

        fun generate(): Identity {
            val p256 = KeyPairGenerator.getInstance("EC").run {
                initialize(ECGenParameterSpec("secp256r1"), random)
                generateKeyPair()
            }
            val ed25519 = runCatching { KeyPairGenerator.getInstance("Ed25519").generateKeyPair().private }.getOrNull()
            return Identity(p256, ed25519, ByteArray(6).also { random.nextBytes(it) })
        }

        fun fromProperties(p: Properties): Identity {
            val ec = KeyFactory.getInstance("EC")
            val p256 = KeyPair(
                ec.generatePublic(X509EncodedKeySpec(unb64(p.getProperty(KEY_P256_PUBLIC)))),
                ec.generatePrivate(PKCS8EncodedKeySpec(unb64(p.getProperty(KEY_P256_PRIVATE)))),
            )
            val ed25519 = p.getProperty(KEY_ED25519_PRIVATE)?.let { enc ->
                runCatching { KeyFactory.getInstance("Ed25519").generatePrivate(PKCS8EncodedKeySpec(unb64(enc))) }.getOrNull()
            }
            return Identity(p256, ed25519, unb64(p.getProperty(KEY_TOKEN)))
        }

        private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
        private fun unb64(s: String?) = Base64.getDecoder().decode(requireNotNull(s) { "identity file incomplete" })
    }
}
