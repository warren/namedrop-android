package io.github.warren.namedrop

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.link.LinkController
import io.github.warren.namedrop.mycard.MyCard
import io.github.warren.namedrop.mycard.MyCardSection
import io.github.warren.namedrop.nfc.EcpPoller
import io.github.warren.namedrop.nfc.NfcState
import io.github.warren.namedrop.nfc.SnapCardService
import io.github.warren.namedrop.snap.SnapCard
import io.github.warren.namedrop.ui.theme.NameDropTheme

class MainActivity : ComponentActivity() {

    private companion object {
        const val ACTION_DEBUG_OPEN_LINK = "io.github.warren.namedrop.DEBUG_OPEN_LINK"
        const val ACTION_DEBUG_QUIC = "io.github.warren.namedrop.DEBUG_QUIC"
        const val ACTION_DEBUG_PROMPT = "io.github.warren.namedrop.DEBUG_PROMPT"
    }

    private enum class NfcStatus { MISSING, OFF, READY }

    private val adapter: NfcAdapter? by lazy { NfcAdapter.getDefaultAdapter(this) }
    private var poller: EcpPoller? = null
    private var nfcStatus by mutableStateOf(NfcStatus.MISSING)
    private var pollStatus by mutableStateOf("stopped")
    private var canOverlay by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        adapter?.let { a -> poller = EcpPoller(this, a).also { it.onStatus = { s -> pollStatus = s } } }
        handleDebugIntent(intent)
        setContent {
            NameDropTheme {
                HomeScreen(
                    nfcStatus = nfcStatus,
                    pollStatus = pollStatus,
                    onOpenNfcSettings = { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) },
                    onOpenCard = ::openCard,
                    onGrantOverlay = {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebugIntent(intent)
    }

    /**
     * Debug builds only, via `adb shell am start -n <pkg>/.MainActivity -a <action>`:
     * <pkg>.DEBUG_OPEN_LINK opens the link as if an NFC handshake had just finished;
     * <pkg>.DEBUG_QUIC runs [io.github.warren.namedrop.airdrop.QuicSelfTest] on loopback.
     */
    private fun handleDebugIntent(intent: Intent?) {
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!debuggable || intent == null) return
        when (intent.action) {
            ACTION_DEBUG_OPEN_LINK -> {
                AppLog.i("debug: opening the link without NFC")
                LinkController.onHandshakeDone(java.util.UUID.randomUUID())
            }
            ACTION_DEBUG_PROMPT -> LinkController.debugShowPrompt()
            ACTION_DEBUG_QUIC -> kotlin.concurrent.thread(name = "quic-self-test") {
                val identity = io.github.warren.namedrop.identity.IdentityStore.loadOrCreate(this)
                runCatching { AppLog.i(io.github.warren.namedrop.airdrop.QuicSelfTest.run(identity)) }
                    .onFailure { AppLog.e("QUIC self-test failed", it) }
            }
            else -> return
        }
        intent.action = null // don't fire again on recreation
    }

    override fun onResume() {
        super.onResume()
        canOverlay = Settings.canDrawOverlays(this)
        val a = adapter
        nfcStatus = when {
            a == null || !packageManager.hasSystemFeature("android.hardware.nfc.hce") -> NfcStatus.MISSING
            !a.isEnabled -> NfcStatus.OFF
            else -> NfcStatus.READY
        }
        if (nfcStatus != NfcStatus.READY || a == null) return
        // Be the card iOS reaches when it selects the boop applet while we're on screen.
        CardEmulation.getInstance(a).setPreferredService(this, ComponentName(this, SnapCardService::class.java))
        poller?.start()
    }

    override fun onPause() {
        poller?.stop()
        adapter?.takeIf { nfcStatus == NfcStatus.READY }?.let { CardEmulation.getInstance(it).unsetPreferredService(this) }
        super.onPause()
    }

    @Composable
    private fun HomeScreen(
        nfcStatus: NfcStatus,
        pollStatus: String,
        onOpenNfcSettings: () -> Unit,
        onGrantOverlay: () -> Unit,
        onOpenCard: (ReceivedCards.Saved) -> Unit,
    ) {
        LocalView.current.keepScreenOn = true // reader mode only runs while we're on screen
        val phase by NfcState.phase.collectAsState()
        val log by AppLog.lines.collectAsState()
        val link by LinkController.state.collectAsState()
        val card by ReceivedCards.latest.collectAsState()

        Scaffold(modifier = Modifier.fillMaxSize()) { insets ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(insets)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                MyCardSection(onSave = { MyCard.save(this@MainActivity, it); AppLog.i("your card is now ${it.fullName}'s (typed)") })
                when (nfcStatus) {
                    NfcStatus.MISSING -> Text(stringResource(R.string.nfc_missing))
                    NfcStatus.OFF -> {
                        Text(stringResource(R.string.nfc_off))
                        Button(onClick = onOpenNfcSettings) { Text(stringResource(R.string.nfc_settings)) }
                    }
                    NfcStatus.READY -> Text(stringResource(R.string.hold_near))
                }
                StatusRow(stringResource(R.string.status_nfc), pollStatus)
                StatusRow(stringResource(R.string.status_handshake), phase.label())
                StatusRow(stringResource(R.string.status_link), link.name.lowercase())
                card?.let { c ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.card_received, c.name), style = MaterialTheme.typography.titleMedium)
                        Button(onClick = { onOpenCard(c) }) { Text(stringResource(R.string.card_open)) }
                    }
                }
                if (!canOverlay) {
                    Text(stringResource(R.string.overlay_needed))
                    Button(onClick = onGrantOverlay) { Text(stringResource(R.string.overlay_grant)) }
                }
                Text(stringResource(R.string.link_access, android.os.Process.myUid()), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.log_title), style = MaterialTheme.typography.titleSmall)
                val listState = rememberLazyListState()
                LaunchedEffect(log.size) { if (log.isNotEmpty()) listState.animateScrollToItem(log.lastIndex) }
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
                    items(log) { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }

    /** Hands the card to the Contacts app (or whatever handles vCards) to view and save. */
    private fun openCard(card: ReceivedCards.Saved) {
        val uri = FileProvider.getUriForFile(this, "$packageName.cards", card.file)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "text/x-vcard")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(view) }.onFailure { AppLog.e("no app to open the card", it) }
    }

    @Composable
    private fun StatusRow(label: String, value: String) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }

    private fun SnapCard.Phase.label() = when (this) {
        SnapCard.Phase.IDLE -> "waiting for an iPhone"
        SnapCard.Phase.SELECTED -> "iPhone connected"
        SnapCard.Phase.SERVER_INFO_SENT -> "keys swapped"
        SnapCard.Phase.REDIRECTED -> "waiting for the iPhone to come back"
        SnapCard.Phase.RESUMING -> "iPhone back, resuming"
        SnapCard.Phase.RESUMED -> "done"
    }
}
