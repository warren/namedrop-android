package io.github.warren.namedrop.snap

import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.snap.Snap.toHex
import java.util.UUID

/**
 * Reader side of the SNAP handshake (PROTOCOL.md 2.4), for when our poll catches an iPhone that
 * stays the card. Two activations: the first swaps ServerInfo and capabilities and ends with the
 * card's redirect; the caller then drops the tag so it's found again, and the second resumes.
 *
 * No Android imports: [transceive] is IsoDep's on the phone and a [SnapCard] in tests.
 */
class SnapReader(private val identity: Identity, private val clock: () -> Long = System::currentTimeMillis) {

    sealed interface Result {
        /** Activation 1 done: drop the tag and come back within [RESUME_WINDOW_MS]. */
        class Redirected(val sessionId: Int, val peer: UUID, val label: String) : Result
        /** Handshake done: the peer listens at [peer]._asquic; [ours] is the UUID we gave it. */
        class Resumed(val peer: UUID, val ours: UUID, val msAfterRedirect: Long) : Result
        class Failed(val step: String, val detail: String) : Result
    }

    private class Pending(val sessionId: Int, val peer: UUID, val ours: UUID, val at: Long)

    private var pending: Pending? = null

    /** True while a redirect is waiting for activation 2. */
    fun awaitingResume(now: Long = clock()): Boolean = pending?.let { now - it.at <= RESUME_WINDOW_MS } ?: false

    /** Runs whichever activation is due. [listener] goes in our ServerInfo (activation 1 only). */
    fun onTag(transceive: (ByteArray) -> ByteArray, listener: UUID): Result {
        val now = clock()
        val p = pending?.takeIf { now - it.at <= RESUME_WINDOW_MS }
        pending = null
        return if (p != null) activation2(transceive, p) else activation1(transceive, listener, now)
    }

    private fun activation1(transceive: (ByteArray) -> ByteArray, listener: UUID, now: Long): Result {
        val sel = transceive(Snap.SELECT_BOOP)
        if (!sel.endsWith(Snap.SW_OK)) return Result.Failed("select", sel.toHex())

        val uuid = Snap.uuidBytes(listener)
        val ours = Snap.serverInfo(
            Snap.LABEL_SNAP, Snap.cfTimestamp(now), identity.spki, uuid, identity.token, identity.sign(uuid),
        )
        val r1 = transceive(Snap.getData(0x03, ours))
        if (!r1.endsWith(Snap.SW_OK)) return Result.Failed("server info", r1.toHex())
        val theirs = Snap.parseServerInfo(r1.body()) ?: return Result.Failed("server info", "unparseable (${r1.size} B)")

        val r2 = transceive(Snap.getData(0x03, Snap.capabilities()))
        if (!r2.endsWith(Snap.SW_REDIRECT)) return Result.Failed("capabilities", "expected 6A88, got ${r2.toHex()}")
        val sid = Snap.parseRedirect(r2.body()) ?: return Result.Failed("capabilities", "redirect without a session id")

        val peer = Snap.uuidOf(theirs.listenerUuid)
        pending = Pending(sid, peer, listener, clock())
        return Result.Redirected(sid, peer, theirs.label)
    }

    private fun activation2(transceive: (ByteArray) -> ByteArray, p: Pending): Result {
        val sel = transceive(Snap.SELECT_BOOP)
        if (!sel.endsWith(Snap.SW_OK)) return Result.Failed("resume select", sel.toHex())
        val r = transceive(Snap.getData(0x04, Snap.resume(p.sessionId)))
        if (!r.endsWith(Snap.SW_OK)) return Result.Failed("resume", r.toHex())
        return Result.Resumed(p.peer, p.ours, clock() - p.at)
    }

    private fun ByteArray.endsWith(sw: ByteArray) = size >= 2 && this[size - 2] == sw[0] && this[size - 1] == sw[1]
    private fun ByteArray.body() = copyOfRange(0, size - 2)

    companion object {
        /** The iPhone keeps card emulation up about 1 s after its 6A88. */
        const val RESUME_WINDOW_MS = 1_500L
    }
}
