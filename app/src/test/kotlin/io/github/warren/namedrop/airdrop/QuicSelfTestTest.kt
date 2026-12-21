package io.github.warren.namedrop.airdrop

import io.github.warren.namedrop.identity.Identity
import org.junit.Assert.assertTrue
import org.junit.Test

class QuicSelfTestTest {
    @Test
    fun handshakeSucceedsOnLoopback() {
        val result = QuicSelfTest.run(Identity.generate(), port = 60194)
        println(result)
        assertTrue(result, result.startsWith("QUIC self-test OK"))
    }

    @Test
    fun iphoneLikeX25519ShareGetsHelloRetryRequest() {
        val result = QuicSelfTest.run(Identity.generate(), port = 60195, likeIphone = true)
        println(result)
        assertTrue(result, result.startsWith("QUIC self-test OK"))
    }
}
