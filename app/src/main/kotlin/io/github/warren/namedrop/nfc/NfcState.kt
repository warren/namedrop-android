package io.github.warren.namedrop.nfc

import android.annotation.SuppressLint
import android.content.Context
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
@SuppressLint("StaticFieldLeak") // holds only the application context, which lives as long as the process
object NfcState {
    /** Card role: open the link this long after the redirect if the iPhone never resumes. */
    private const val KICK_FALLBACK_MS = 2_500L

    /** Covers the handshake until the link opens (about 1 s after the resume). */
    private const val TAP_HOLD_MS = 6_000L

    /** An iPhone's field comes and goes; up to 2.5 s apart was seen before it selected us. */
    private const val NEAR_HOLD_MS = 3_000L

    lateinit var card: SnapCard
        private set

    private val main = Handler(Looper.getMainLooper())
    private val _phase = MutableStateFlow(SnapCard.Phase.IDLE)
    val phase: StateFlow<SnapCard.Phase> = _phase.asStateFlow()

    /**
     * True from the moment an iPhone selects us until [TAP_HOLD_MS] later. With the link's own
     * state (up until the exchange is over) this tells the UI a swap is under way.
     */
    private val _tapping = MutableStateFlow(false)
    val tapping: StateFlow<Boolean> = _tapping.asStateFlow()
    private val endTap = Runnable { _tapping.value = false }

    /**
     * True while another device's NFC field reaches us: often an iPhone, a few seconds before it
     * selects us, but it can be any reader. Only good for a hint on the screen.
     */
    private val _near = MutableStateFlow(false)
    val near: StateFlow<Boolean> = _near.asStateFlow()
    private val endNear = Runnable { _near.value = false }

    /** Main thread. */
    fun onRemoteField(on: Boolean) {
        main.removeCallbacks(endNear)
        if (!on) main.postDelayed(endNear, NEAR_HOLD_MS)
        else if (!_near.value) {
            _near.value = true
            AppLog.i("an NFC field is near")
        }
    }

    /** Nobody listens for fields any more (the app left the screen). */
    fun clearNear() {
        main.removeCallbacks(endNear)
        _near.value = false
    }

    private lateinit var app: Context

    fun init(context: Context, identity: Identity) {
        app = context.applicationContext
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
        if (event is SnapEvent.Selected && !event.resuming) {
            // A light tick as an iPhone first touches us, once per touch (repeat selects keep the hold going).
            if (!_tapping.value) TouchHaptic.play(app)
            _tapping.value = true
            main.removeCallbacks(endTap)
            main.postDelayed(endTap, TAP_HOLD_MS)
        }
        when (event) {
            is SnapEvent.Resumed -> LinkController.onHandshakeDone(event.listener)
            is SnapEvent.Redirected -> {
                main.postDelayed({
                    // No resume came back: the notes say to try the link anyway.
                    if (card.phase == SnapCard.Phase.REDIRECTED) {
                        AppLog.i("no resume within $KICK_FALLBACK_MS ms; opening the link anyway")
                        LinkController.onHandshakeDone(card.listenerUuid)
                    }
                }, KICK_FALLBACK_MS)
                // Not at the first select: drawing the cover blocks the thread that answers the
                // iPhone. Here it's quiet for the ~0.9 s until the resume.
                LinkController.expect()
            }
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
