package io.github.warren.namedrop.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.cardemulation.CardEmulation
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.link.LinkController
import io.github.warren.namedrop.snap.Snap
import io.github.warren.namedrop.snap.Snap.toHex

/**
 * Sends the NameDrop ECP frame by switching reader mode on and off.
 *
 * Reader mode on ([ON_MS]): the controller polls with our annotation, which makes a nearby iPhone
 * start NameDrop. Reader mode off ([OFF_MS]): we're a card the iPhone can poll and SELECT.
 * Reader mode belongs to the resumed activity, so call [start] from onResume and [stop] from onPause.
 */
class EcpPoller(private val activity: Activity, private val adapter: NfcAdapter) {

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var readerOn = false
    private var bursts = 0

    var onStatus: (String) -> Unit = {}

    private val turnOn: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (LinkController.isActive) {
                onStatus("paused: link open")
                handler.postDelayed(this, BUSY_RECHECK_MS)
                return
            }
            if (NfcState.card.isBusy()) {
                // Mid-handshake: reader mode would end card emulation. Check again shortly.
                onStatus("paused: handshake in progress")
                handler.postDelayed(this, BUSY_RECHECK_MS)
                return
            }
            enable()
            handler.postDelayed(turnOff, ON_MS)
        }
    }

    private val turnOff: Runnable = object : Runnable {
        override fun run() {
            if (ReaderRole.holdsReaderMode()) {
                // Reading an iPhone, or waiting for it to come back for the resume.
                handler.postDelayed(this, BUSY_RECHECK_MS)
                return
            }
            disable()
            if (running) handler.postDelayed(turnOn, OFF_MS)
        }
    }

    private val cardEmulation = runCatching { CardEmulation.getInstance(adapter) }.getOrNull()
    private val fieldListener = object : CardEmulation.NfcEventCallback {
        override fun onRemoteFieldChanged(isDetected: Boolean) {
            if (running) NfcState.onRemoteField(isDetected)
        }
    }

    fun start() {
        if (running) return
        running = true
        // Only for the hint on the home screen, so a phone that can't do this loses nothing else.
        runCatching { cardEmulation?.registerNfcEventCallback(activity.mainExecutor, fieldListener) }
            .onFailure { AppLog.i("no news of nearby NFC fields: $it") }
        handler.post(turnOn)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(turnOn)
        handler.removeCallbacks(turnOff)
        disable()
        runCatching { cardEmulation?.unregisterNfcEventCallback(fieldListener) }
        NfcState.clearNear()
        onStatus("stopped")
    }

    private fun enable() {
        val payload = Snap.ecpPayload(if (debugWeRead) Snap.BIAS_WE_READ else Snap.BIAS_IPHONE_READS)
        val extras = Bundle().apply { putByteArray(Snap.EXTRA_POLLING_LOOP_ANNOTATION, Snap.ecpFrame(payload)) }
        // NfcService ignores annotation changes when comparing configs, so vary the tech mask on
        // alternate bursts to force a real reconfiguration with the new payload.
        // 0x1000 sends our frames but finds no tags; without it the reader can catch an iPhone card.
        val base = if (debugWeRead) BASE_FLAGS and FLAG_POLLING_DISABLE.inv() else BASE_FLAGS
        val flags = base or (if (bursts % 2 == 1) NfcAdapter.FLAG_READER_NFC_V else 0)
        try {
            adapter.enableReaderMode(activity, ::onTag, flags, extras)
            readerOn = true
            bursts++
            onStatus("polling (burst $bursts, payload ${payload.toHex()})")
        } catch (e: Exception) {
            AppLog.i("enableReaderMode failed: $e")
            onStatus("error: $e")
        }
    }

    private fun disable() {
        if (!readerOn) return
        readerOn = false
        try {
            adapter.disableReaderMode(activity)
        } catch (_: Exception) {
            // Activity already gone; nothing to undo.
        }
    }

    /**
     * An iPhone that stayed the card. Only reachable in the debug reader experiment: normally
     * 0x1000 keeps our poll from finding tags and the FF FF bias makes the iPhone read us.
     */
    private fun onTag(tag: Tag) = ReaderRole.onTag(tag, adapter)

    companion object {
        /** Debug builds: 00 FF bias and tag polling on, to try reading an iPhone (PROTOCOL.md 2.4). */
        @Volatile var debugWeRead = false

        /**
         * Whether the NFC chip can send our frame. Only Android 17 and later can say, and only with
         * NFC on; otherwise this assumes it can.
         */
        fun isSupported(adapter: NfcAdapter): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN || !adapter.isEnabled ||
                runCatching { adapter.isReaderModeAnnotationSupported }.getOrDefault(true)

        const val ON_MS = 500L
        /**
         * An iPhone that first read us as a plain tag needs this long to come back for NameDrop:
         * with 2 s, 11 of 20 bumps worked; with 3 s, 19 of 20 (PROTOCOL.md 2.1).
         */
        const val OFF_MS = 3_000L
        private const val BUSY_RECHECK_MS = 250L

        /**
         * Hidden flag: the annotated frames still go out, but the poll finds no tags (seen on the
         * Pixel 10). Fine for us, since the iPhone always reads (flags=0x1181 in NfcService).
         */
        private const val FLAG_POLLING_DISABLE = 0x1000

        private const val BASE_FLAGS = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS or
            FLAG_POLLING_DISABLE
    }
}
