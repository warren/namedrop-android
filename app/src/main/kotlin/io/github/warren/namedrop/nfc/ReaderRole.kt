package io.github.warren.namedrop.nfc

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.SystemClock
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.link.LinkController
import io.github.warren.namedrop.quietly
import io.github.warren.namedrop.snap.SnapReader
import java.util.UUID

/**
 * Reader role on the NFC side (PROTOCOL.md 2.4): our poll caught an iPhone that stayed the card.
 * Runs the SNAP reader on the tag; after the redirect, drops the tag with [NfcAdapter.ignore] so
 * polling restarts, and keeps reader mode on until the iPhone comes back for the resume.
 */
object ReaderRole {
    private const val TRANSCEIVE_TIMEOUT_MS = 1_500
    private const val IGNORE_DEBOUNCE_MS = 50

    private lateinit var reader: SnapReader

    @Volatile private var busy = false
    @Volatile private var holdUntil = 0L

    fun init(identity: Identity) {
        reader = SnapReader(identity)
    }

    /** True while reader mode must stay on: mid-exchange, or waiting for the resume. */
    fun holdsReaderMode() = busy || SystemClock.uptimeMillis() < holdUntil

    /** Called on the NFC thread for every tag our poll finds. */
    fun onTag(tag: Tag, adapter: NfcAdapter) {
        if (LinkController.isActive) return
        val iso = IsoDep.get(tag) ?: return AppLog.i("reader: tag without ISO-DEP (${tag.techList.joinToString { it.substringAfterLast('.') }})")
        busy = true
        try {
            iso.connect()
            iso.timeout = TRANSCEIVE_TIMEOUT_MS
            when (val r = reader.onTag(iso::transceive, UUID.randomUUID())) {
                is SnapReader.Result.Redirected -> {
                    AppLog.i("reader: swapped ServerInfo (${r.label}), redirect, session ${r.sessionId}")
                    holdUntil = SystemClock.uptimeMillis() + SnapReader.RESUME_WINDOW_MS
                    // Disconnect and poll again at once, so the iPhone is found for activation 2.
                    val ok = runCatching { adapter.ignore(tag, IGNORE_DEBOUNCE_MS, null, null) }.getOrDefault(false)
                    if (!ok) AppLog.e("reader: couldn't drop the tag for the resume")
                }
                is SnapReader.Result.Resumed -> {
                    holdUntil = 0
                    AppLog.i("reader: RESUMED ${r.msAfterRedirect} ms after redirect; NFC handshake done")
                    LinkController.onReaderHandshakeDone(r.ours, r.peer)
                }
                is SnapReader.Result.Failed -> AppLog.i("reader: ${r.step} failed: ${r.detail}")
            }
        } catch (e: Exception) {
            AppLog.i("reader: tag lost (${e.javaClass.simpleName}: ${e.message})")
        } finally {
            busy = false
            quietly { iso.close() }
        }
    }
}
