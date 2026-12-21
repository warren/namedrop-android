package io.github.warren.namedrop.snap

import io.github.warren.namedrop.identity.Identity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Our reader against our own card: the two halves of the handshake must agree. */
class SnapReaderTest {
    private var now = 1_000_000L
    private val cardEvents = mutableListOf<SnapEvent>()
    private val card = SnapCard(Identity.generate(), background = { it.run() }, clock = { now }, onEvent = { cardEvents += it })
    private val reader = SnapReader(Identity.generate(), clock = { now })

    @Test
    fun capabilitiesAre85Bytes() = assertEquals(85, Snap.capabilities().size)

    @Test
    fun twoActivationsResume() {
        val ours = UUID.randomUUID()
        val r1 = reader.onTag(card::process, ours)
        assertTrue("$r1", r1 is SnapReader.Result.Redirected)
        r1 as SnapReader.Result.Redirected
        assertEquals(card.listenerUuid, r1.peer)
        assertEquals(Snap.LABEL_SNAP, r1.label)
        assertTrue(reader.awaitingResume())

        now += 950
        val r2 = reader.onTag(card::process, ours)
        assertTrue("$r2", r2 is SnapReader.Result.Resumed)
        assertEquals(950L, (r2 as SnapReader.Result.Resumed).msAfterRedirect)
        assertTrue(cardEvents.any { it is SnapEvent.Resumed && it.sessionMatches })
    }

    @Test
    fun lateSecondActivationStartsOver() {
        reader.onTag(card::process, UUID.randomUUID())
        now += SnapReader.RESUME_WINDOW_MS + 1
        assertTrue(reader.onTag(card::process, UUID.randomUUID()) is SnapReader.Result.Redirected)
    }

    @Test
    fun notABoopCard() {
        val r = reader.onTag({ Snap.SW_FILE_NOT_FOUND }, UUID.randomUUID())
        assertTrue(r is SnapReader.Result.Failed && r.step == "select")
    }
}
