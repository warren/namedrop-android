package io.github.warren.namedrop.nfc

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.snap.SnapCard
import io.github.warren.namedrop.snap.SnapEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Process-wide NFC state: the SNAP card (shared by the HCE service and the poller) and a log for the UI. */
object NfcState {
    private const val TAG = "NameDrop"
    private const val MAX_LOG = 60

    lateinit var card: SnapCard
        private set

    private val main = Handler(Looper.getMainLooper())
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val _phase = MutableStateFlow(SnapCard.Phase.IDLE)
    val phase: StateFlow<SnapCard.Phase> = _phase.asStateFlow()

    fun init(identity: Identity) {
        card = SnapCard(identity, Executors.newSingleThreadExecutor()) { event ->
            // Called inside processCommandApdu: defer logging until the response has gone out.
            main.post { onEvent(event) }
        }
        log("identity ready (ed25519 ${if (identity.hasEd25519) "yes" else "no, random signature"})")
    }

    private fun onEvent(event: SnapEvent) {
        _phase.value = card.phase
        log(
            when (event) {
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
            },
        )
    }

    /** Appends a line to the UI log and logcat. Main thread only. */
    fun log(line: String) {
        Log.i(TAG, line)
        val stamped = "${time.format(Date())}  $line"
        _log.update { (it + stamped).takeLast(MAX_LOG) }
    }
}
