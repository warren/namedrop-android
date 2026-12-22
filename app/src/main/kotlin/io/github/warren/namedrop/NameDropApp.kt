package io.github.warren.namedrop

import android.app.Application
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.identity.IdentityStore
import io.github.warren.namedrop.link.LinkController
import io.github.warren.namedrop.mycard.MyCard
import io.github.warren.namedrop.nfc.NfcState

class NameDropApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Runs before the HCE service can be created, so the card is ready for the first SELECT.
        val identity = IdentityStore.loadOrCreate(this)
        LinkController.init(this, identity)
        MyCard.load(this)
        NfcState.init(this, identity)
        // Cards kept before the cap existed: trim to the newest few, off the main thread.
        kotlin.concurrent.thread(name = "prune-cards") { ReceivedCards.prune(ReceivedCards.dir(this)) }
    }
}
