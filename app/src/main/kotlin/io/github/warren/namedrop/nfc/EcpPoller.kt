package io.github.warren.namedrop.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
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

    private val turnOff: Runnable = Runnable {
        disable()
        if (running) handler.postDelayed(turnOn, OFF_MS)
    }

    fun start() {
        if (running) return
        running = true
        handler.post(turnOn)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(turnOn)
        handler.removeCallbacks(turnOff)
        disable()
        onStatus("stopped")
    }

    private fun enable() {
        val payload = Snap.ecpPayload()
        val extras = Bundle().apply { putByteArray(Snap.EXTRA_POLLING_LOOP_ANNOTATION, Snap.ecpFrame(payload)) }
        // NfcService ignores annotation changes when comparing configs, so vary the tech mask on
        // alternate bursts to force a real reconfiguration with the new payload.
        val flags = BASE_FLAGS or (if (bursts % 2 == 1) NfcAdapter.FLAG_READER_NFC_V else 0)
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

    private fun onTag(tag: Tag) {
        // An iPhone that stayed the card shows up here. Reader role is milestone 6.
        handler.post { AppLog.i("reader caught a tag (${tag.techList.joinToString { it.substringAfterLast('.') }}); reader role not built yet") }
    }

    companion object {
        const val ON_MS = 500L
        const val OFF_MS = 2_000L
        private const val BUSY_RECHECK_MS = 250L

        /** Hidden flag that the working tests also set (shows as flags=0x1181 in NfcService). */
        private const val FLAG_POLLING_DISABLE = 0x1000

        private const val BASE_FLAGS = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS or
            FLAG_POLLING_DISABLE
    }
}
