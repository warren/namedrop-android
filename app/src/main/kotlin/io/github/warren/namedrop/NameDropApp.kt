package io.github.warren.namedrop

import android.app.Application
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.identity.IdentityStore
import io.github.warren.namedrop.link.LinkController
import io.github.warren.namedrop.mycard.MyCard
import io.github.warren.namedrop.mycard.MyPoster
import io.github.warren.namedrop.mycard.PhoneFormat
import io.github.warren.namedrop.nfc.NfcState
import io.github.warren.namedrop.ui.theme.AppTheme
import io.github.warren.namedrop.ui.theme.InterfaceColor

class NameDropApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Runs before the HCE service can be created, so the card is ready for the first SELECT.
        val identity = IdentityStore.loadOrCreate(this)
        LinkController.init(this, identity)
        InterfaceColor.load(this)
        AppTheme.load(this)
        PhoneFormat.init(this)
        MyCard.load(this)
        MyPoster.load(this)
        NfcState.init(this, identity)
        // Debug builds: keep the iPhone's requests as files (Contact Poster research).
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            io.github.warren.namedrop.airdrop.Capture.dir = java.io.File(filesDir, "capture")
        }
        // Cards kept before the cap existed: trim to the newest few, off the main thread.
        kotlin.concurrent.thread(name = "prune-cards") { ReceivedCards.prune(ReceivedCards.dir(this)) }
    }
}
