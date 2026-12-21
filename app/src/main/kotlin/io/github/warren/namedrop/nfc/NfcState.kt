package io.github.warren.namedrop.nfc

import android.os.Handler
import android.os.Looper
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.link.LinkController
import io.github.warren.namedrop.snap.SnapCard
import io.github.warren.namedrop.snap.SnapEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/** Process-wide NFC state: the SNAP card, shared by the HCE service and the poller. */
object NfcState {
    /** Card role: open the link this long after the redirect if the iPhone never resumes. */
    private const val KICK_FALLBACK_MS = 2_500L

    lateinit var card: SnapCard
        private set

    private val main = Handler(Looper.getMainLooper())
    private val _phase = MutableStateFlow(SnapCard.Phase.IDLE)
    val phase: StateFlow<SnapCard.Phase> = _phase.asStateFlow()

    fun init(identity: Identity) {
        card = SnapCard(identity, Executors.newSingleThreadExecutor()) { event ->
            // Called inside processCommandApdu: defer logging until the response has gone out.
            main.post { onEvent(event) }
        }
        ReaderRole.init(identity)
        AppLog.i("identity ready (ed25519 ${if (identity.hasEd25519) "yes" else "no, random signature"})")
    }

    private fun onEvent(event: SnapEvent) {
        _phase.value = card.phase
        AppLog.i(describe(event))
        when (event) {
            is SnapEvent.Resumed -> LinkController.onHandshakeDone(event.listener)
            is SnapEvent.Redirected -> main.postDelayed({
                // No resume came back: the notes say to try the link anyway.
                if (card.phase == SnapCard.Phase.REDIRECTED) {
                    AppLog.i("no resume within $KICK_FALLBACK_MS ms; opening the link anyway")
                    LinkController.onHandshakeDone(card.listenerUuid)
                }
            }, KICK_FALLBACK_MS)
            else -> Unit
        }
    }

    private fun describe(event: SnapEvent) = when (event) {
        is SnapEvent.Selected -> if (event.resuming) "iPhone re-selected boop (resume)" else "iPhone selected boop"
        is SnapEvent.ServerInfoSwapped ->
            "ServerInfo swapped: theirs ${event.theirSize} B (${event.label}), ours ${event.ourSize} B"
        is SnapEvent.ServerInfoUnprompted -> "lone block ${event.block}: sent ServerInfo unprompted"
        is SnapEvent.Redirected -> "capabilities ${event.capabilitiesSize} B -> redirect 6A88, session ${event.sessionId}"
        is SnapEvent.Resumed ->
            "RESUMED ${event.msAfterRedirect} ms after redirect" +
                (if (event.sessionMatches) "" else " (session id mismatch)") + "; NFC handshake done"
        is SnapEvent.Deactivated -> "field off (reason ${event.reason}) in ${event.phase}"
        is SnapEvent.Unknown -> "unexpected: ${event.detail}"
    }
}
