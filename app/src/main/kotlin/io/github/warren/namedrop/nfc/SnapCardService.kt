package io.github.warren.namedrop.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/**
 * Card emulation for Apple's boop applet (AID prefix A000000858, see res/xml/apduservice.xml).
 * All protocol logic lives in [io.github.warren.namedrop.snap.SnapCard].
 */
class SnapCardService : HostApduService() {
    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray =
        NfcState.card.process(commandApdu)

    override fun onDeactivated(reason: Int) = NfcState.card.onDeactivated(reason)
}
