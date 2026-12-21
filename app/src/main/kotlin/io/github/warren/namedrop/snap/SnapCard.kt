package io.github.warren.namedrop.snap

import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.snap.Snap.toHex
import java.util.UUID
import java.util.concurrent.Executor
import kotlin.random.Random

/**
 * The card side of the SNAP handshake, as a state machine over raw APDUs.
 *
 * It must answer within the 38.66 ms frame waiting time, so [process] only decodes small CBOR maps
 * and copies bytes. The one slow step, signing a fresh listener UUID, runs on [background] ahead
 * of the next bump. Call it from one thread (HostApduService runs it on the main thread).
 */
class SnapCard(
    private val identity: Identity,
    private val background: Executor,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    private val onEvent: (SnapEvent) -> Unit,
) {
    enum class Phase { IDLE, SELECTED, SERVER_INFO_SENT, REDIRECTED, RESUMING, RESUMED }

    /** A listener UUID with its signature, made before it's needed. */
    private class Offer(val uuid: ByteArray, val signature: ByteArray)

    @Volatile private var offer: Offer? = null

    var phase = Phase.IDLE
        private set

    /** Listener UUID we gave the peer in this session; the link announces it later. */
    var listenerUuid: UUID? = null
        private set

    private var peerCapabilities: ByteArray? = null
    private var sessionId = 0
    private var lastApduAt = 0L
    private var redirectAt = 0L
    private var resumedAt = 0L

    init {
        prepareOffer()
    }

    private fun prepareOffer() = background.execute {
        val uuid = Snap.uuidBytes(UUID.randomUUID())
        offer = Offer(uuid, identity.sign(uuid))
    }

    /** True while a handshake is under way: reader mode must stay off or it kills card emulation. */
    fun isBusy(now: Long = clock()): Boolean = when (phase) {
        Phase.SELECTED, Phase.SERVER_INFO_SENT, Phase.RESUMING -> now - lastApduAt < SESSION_TIMEOUT_MS
        Phase.REDIRECTED -> now - redirectAt < RESUME_WINDOW_MS
        Phase.RESUMED -> now - resumedAt < AFTER_RESUME_HOLD_MS
        Phase.IDLE -> false
    }

    fun process(apdu: ByteArray): ByteArray {
        val now = clock()
        lastApduAt = now
        val cmd = Apdu.parse(apdu)
        return when {
            cmd == null && apdu.size in 1..3 -> onLoneBlock(now, apdu)
            cmd == null -> unknown(apdu)
            cmd.ins == INS_SELECT && cmd.p1 == 0x04 -> onSelect(now, cmd)
            cmd.ins == INS_GET_DATA && cmd.p1 == 0x01 && cmd.p2 == 0x03 && cmd.data.size >= SERVER_INFO_MIN ->
                onServerInfo(now, cmd.data)
            cmd.ins == INS_GET_DATA && cmd.p1 == 0x01 && cmd.p2 == 0x03 -> onCapabilities(now, cmd.data)
            cmd.ins == INS_GET_DATA && cmd.p1 == 0x01 && cmd.p2 == 0x04 -> onResume(now, cmd.data)
            else -> unknown(apdu)
        }
    }

    fun onDeactivated(reason: Int) = onEvent(SnapEvent.Deactivated(reason, phase))

    private fun onSelect(now: Long, cmd: Apdu): ByteArray {
        if (!cmd.data.contentEquals(Snap.BOOP_AID)) return Snap.SW_FILE_NOT_FOUND
        val resuming = phase == Phase.REDIRECTED && now - redirectAt < RESUME_WINDOW_MS
        if (resuming) {
            phase = Phase.RESUMING
        } else {
            phase = Phase.SELECTED
            peerCapabilities = null
            listenerUuid = null
        }
        onEvent(SnapEvent.Selected(resuming))
        return Snap.SELECT_RESPONSE
    }

    private fun onServerInfo(now: Long, data: ByteArray): ByteArray {
        val peer = Snap.parseServerInfo(data)
        val ours = ourServerInfo(
            label = peer?.label ?: Snap.LABEL_SNAP,
            timestamp = peer?.timestamp ?: Snap.cfTimestamp(now),
        )
        onEvent(SnapEvent.ServerInfoSwapped(data.size, ours.size - 2, peer?.label, peer?.listenerUuid?.let(Snap::uuidOf)))
        return ours
    }

    /** The reader sent a bare I-block instead of its ServerInfo: answer with ours unprompted. */
    private fun onLoneBlock(now: Long, block: ByteArray): ByteArray {
        if (phase != Phase.SELECTED) return unknown(block)
        val ours = ourServerInfo(Snap.LABEL_SNAP, Snap.cfTimestamp(now))
        onEvent(SnapEvent.ServerInfoUnprompted(block.toHex()))
        return ours
    }

    /** Builds our ServerInfo (with status word) and moves on to the next listener UUID. */
    private fun ourServerInfo(label: String, timestamp: ByteArray): ByteArray {
        val o = offer ?: Snap.uuidBytes(UUID.randomUUID()).let { Offer(it, identity.sign(it)) }
        offer = null
        prepareOffer()
        listenerUuid = Snap.uuidOf(o.uuid)
        phase = Phase.SERVER_INFO_SENT
        return Snap.serverInfo(label, timestamp, identity.spki, o.uuid, identity.token, o.signature) + Snap.SW_OK
    }

    private fun onCapabilities(now: Long, data: ByteArray): ByteArray {
        peerCapabilities = data
        sessionId = random.nextInt(0x100, 0x10000)
        phase = Phase.REDIRECTED
        redirectAt = now
        onEvent(SnapEvent.Redirected(data.size, sessionId))
        return Snap.redirect(sessionId) + Snap.SW_REDIRECT
    }

    private fun onResume(now: Long, data: ByteArray): ByteArray {
        val caps = peerCapabilities ?: return Snap.SW_FILE_NOT_FOUND.also {
            onEvent(SnapEvent.Unknown("resume without a session: ${data.toHex()}"))
        }
        val sid = Snap.parseResume(data)
        phase = Phase.RESUMED
        resumedAt = now
        onEvent(SnapEvent.Resumed(sid == sessionId, now - redirectAt, listenerUuid))
        return caps + Snap.SW_OK
    }

    private fun unknown(apdu: ByteArray): ByteArray {
        onEvent(SnapEvent.Unknown(apdu.toHex()))
        return Snap.SW_INS_NOT_SUPPORTED
    }

    /** A short or extended ISO 7816-4 command APDU. */
    private class Apdu(val ins: Int, val p1: Int, val p2: Int, val data: ByteArray) {
        companion object {
            fun parse(b: ByteArray): Apdu? {
                if (b.size < 4) return null
                fun u(i: Int) = b[i].toInt() and 0xFF
                val (ins, p1, p2) = Triple(u(1), u(2), u(3))
                if (b.size <= 5) return Apdu(ins, p1, p2, ByteArray(0)) // case 1 or 2: no data
                val extended = u(4) == 0 && b.size >= 7
                val lc = if (extended) (u(5) shl 8) or u(6) else u(4)
                val start = if (extended) 7 else 5
                if (start + lc > b.size) return null
                return Apdu(ins, p1, p2, b.copyOfRange(start, start + lc))
            }
        }
    }

    companion object {
        private const val INS_SELECT = 0xA4
        private const val INS_GET_DATA = 0xCA

        /** A GET DATA push at least this long is a ServerInfo; shorter is capabilities. */
        private const val SERVER_INFO_MIN = 150

        private const val SESSION_TIMEOUT_MS = 3_000L
        /** The reader re-selects ~1 s after the redirect. */
        private const val RESUME_WINDOW_MS = 3_000L
        /** Keep polling off after a resume so the link can come up (milestone 3 takes this over). */
        private const val AFTER_RESUME_HOLD_MS = 5_000L
    }
}

sealed interface SnapEvent {
    data class Selected(val resuming: Boolean) : SnapEvent
    data class ServerInfoSwapped(val theirSize: Int, val ourSize: Int, val label: String?, val peerListener: UUID?) : SnapEvent
    data class ServerInfoUnprompted(val block: String) : SnapEvent
    data class Redirected(val capabilitiesSize: Int, val sessionId: Int) : SnapEvent
    data class Resumed(val sessionMatches: Boolean, val msAfterRedirect: Long, val listener: UUID?) : SnapEvent
    data class Deactivated(val reason: Int, val phase: SnapCard.Phase) : SnapEvent
    data class Unknown(val detail: String) : SnapEvent
}
