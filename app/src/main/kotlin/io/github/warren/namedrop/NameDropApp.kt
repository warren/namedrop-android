package io.github.warren.namedrop

import android.app.Application
import io.github.warren.namedrop.identity.IdentityStore
import io.github.warren.namedrop.nfc.NfcState

class NameDropApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Runs before the HCE service can be created, so the card is ready for the first SELECT.
        NfcState.init(IdentityStore.loadOrCreate(this))
    }
}
