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
import androidx.core.content.edit
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import io.github.warren.namedrop.settings.SettingsIcon
import io.github.warren.namedrop.settings.SettingsScreen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.style.TextAlign
import io.github.warren.namedrop.ui.Chevron
import io.github.warren.namedrop.ui.LargeTitle
import io.github.warren.namedrop.ui.Monogram
import io.github.warren.namedrop.ui.PillButton
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.ValueRow
import io.github.warren.namedrop.ui.theme.Ios
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.link.LinkController
import io.github.warren.namedrop.mycard.MyCard
import io.github.warren.namedrop.mycard.MyCardSection
import io.github.warren.namedrop.setup.LinkAccess
import io.github.warren.namedrop.setup.SetupScreen
import io.github.warren.namedrop.setup.SetupStep
import kotlinx.coroutines.delay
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
        const val ACTION_DEBUG_SETUP = "io.github.warren.namedrop.DEBUG_SETUP"
        const val ACTION_DEBUG_READER = "io.github.warren.namedrop.DEBUG_READER"
        const val ACTION_DEBUG_TEST_CARD = "io.github.warren.namedrop.DEBUG_TEST_CARD"

        private const val PREFS_UI = "ui"
        private const val KEY_DETAILS = "show_details"
    }

    private enum class NfcStatus { MISSING, OFF, READY }

    private val adapter: NfcAdapter? by lazy { NfcAdapter.getDefaultAdapter(this) }
    private var poller: EcpPoller? = null
    private var nfcStatus by mutableStateOf(NfcStatus.MISSING)
    private var pollStatus by mutableStateOf("stopped")
    private var canOverlay by mutableStateOf(false)
    private var linkGranted by mutableStateOf(false)
    private var previewStep by mutableStateOf<SetupStep?>(null) // debug builds: show one setup step
    private val uiPrefs by lazy { getSharedPreferences(PREFS_UI, MODE_PRIVATE) }
    /** Status rows and the log. Hidden by default; a switch in Settings shows them. */
    private var showDetails by mutableStateOf(false)
    private var settingsOpen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showDetails = uiPrefs.getBoolean(KEY_DETAILS, false)
        enableEdgeToEdge()
        adapter?.let { a -> poller = EcpPoller(this, a).also { it.onStatus = { s -> pollStatus = s } } }
        handleDebugIntent(intent)
        setContent {
            NameDropTheme {
                val card by MyCard.card.collectAsState()
                val pending = buildList {
                    if (!canOverlay) add(SetupStep.OVERLAY)
                    if (!linkGranted) add(SetupStep.LINK)
                }
                var total by rememberSaveable { mutableIntStateOf(0) }
                if (pending.size > total) total = pending.size
                val preview = previewStep
                if (preview != null || (nfcStatus != NfcStatus.MISSING && pending.isNotEmpty())) {
                    val step = preview ?: pending.first()
                    if (step == SetupStep.LINK) LaunchedEffect(Unit) {
                        // The command runs on a computer while we're on screen: watch for it.
                        while (true) {
                            delay(1_000)
                            linkGranted = LinkAccess.granted(this@MainActivity)
                        }
                    }
                    Scaffold(modifier = Modifier.fillMaxSize()) { insets ->
                        SetupScreen(
                            step = step,
                            stepNumber = if (preview != null) preview.ordinal + 1 else total - pending.size + 1,
                            stepCount = if (preview != null) SetupStep.entries.size else total,
                            linkCommand = LinkAccess.command(this@MainActivity),
                            onGrantOverlay = {
                                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
                            },
                            onShareCommand = ::shareCommand,
                            onCopyCommand = ::copyCommand,
                            modifier = Modifier.padding(insets),
                        )
                    }
                    return@NameDropTheme
                }
                if (settingsOpen) {
                    BackHandler { settingsOpen = false }
                    SettingsScreen(
                        showDetails = showDetails,
                        onShowDetails = {
                            showDetails = it
                            uiPrefs.edit { putBoolean(KEY_DETAILS, it) }
                        },
                        onBack = { settingsOpen = false },
                    )
                    return@NameDropTheme
                }
                HomeScreen(
                    nfcStatus = nfcStatus,
                    pollStatus = pollStatus,
                    onOpenNfcSettings = { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) },
                    onOpenCard = ::openCard,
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
            // --ez on true|false: keep the iPhone the card, so every bump tests our reader role
            // --ez on true|false: send our card with every contact field and a photo (field test)
            ACTION_DEBUG_TEST_CARD -> {
                io.github.warren.namedrop.mycard.TestCard.enabled = intent.getBooleanExtra("on", true)
                AppLog.i("debug: test card ${if (io.github.warren.namedrop.mycard.TestCard.enabled) "on" else "off"}")
            }
            ACTION_DEBUG_READER -> {
                EcpPoller.debugWeRead = intent.getBooleanExtra("on", true)
                AppLog.i("debug: reader bias ${if (EcpPoller.debugWeRead) "on (00FF)" else "off (FFFF)"}")
            }
            // --es step OVERLAY|LINK, or no extra to go back
            ACTION_DEBUG_SETUP -> previewStep = intent.getStringExtra("step")?.let { runCatching { SetupStep.valueOf(it) }.getOrNull() }
            ACTION_DEBUG_QUIC -> kotlin.concurrent.thread(name = "quic-self-test") {
                val identity = io.github.warren.namedrop.identity.IdentityStore.loadOrCreate(this)
                runCatching { AppLog.i(io.github.warren.namedrop.airdrop.QuicSelfTest.run(identity)) }
                    .onFailure { AppLog.e("QUIC self-test failed", it) }
                runCatching { AppLog.i(io.github.warren.namedrop.airdrop.QuicSelfTest.runClient(identity)) }
                    .onFailure { AppLog.e("reader client self-test failed", it) }
            }
            else -> return
        }
        intent.action = null // don't fire again on recreation
    }

    override fun onResume() {
        super.onResume()
        canOverlay = Settings.canDrawOverlays(this)
        linkGranted = LinkAccess.granted(this)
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
        onOpenCard: (ReceivedCards.Saved) -> Unit,
    ) {
        LocalView.current.keepScreenOn = true // reader mode only runs while we're on screen
        val phase by NfcState.phase.collectAsState()
        val log by AppLog.lines.collectAsState()
        val link by LinkController.state.collectAsState()
        val card by ReceivedCards.latest.collectAsState()

        Column(
            Modifier
                .fillMaxSize()
                .background(Ios.colors.groupedBackground)
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            LargeTitle(stringResource(R.string.title_on), after = {
                Image(
                    painterResource(R.drawable.android_head),
                    contentDescription = stringResource(R.string.title_android),
                    modifier = Modifier.height(30.dp).alignBy { it.measuredHeight }.offset(y = 4.dp),
                )
            }, trailing = {
                IconButton(onClick = { settingsOpen = true }) {
                    CompositionLocalProvider(LocalContentColor provides Ios.colors.tint) {
                        SettingsIcon(stringResource(R.string.settings))
                    }
                }
            })
            // With no card yet, the form is open right away (no extra tap).
            val hasCard = MyCard.card.collectAsState().value != null
            MyCardSection(
                onSave = { MyCard.save(this@MainActivity, it); AppLog.i("your card is now ${it.fullName}'s (typed)") },
                startTyping = !hasCard,
            )
            when (nfcStatus) {
                NfcStatus.MISSING -> Hint(stringResource(R.string.nfc_missing))
                NfcStatus.OFF -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        stringResource(R.string.nfc_off),
                        style = Ios.type.headline,
                        color = Ios.colors.destructive,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                    )
                    PillButton(
                        stringResource(R.string.nfc_settings),
                        onClick = onOpenNfcSettings,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
                NfcStatus.READY -> Hint(stringResource(R.string.hold_near))
            }
            card?.let { c ->
                Section(header = stringResource(R.string.received_title)) {
                    SectionRow(onClick = { onOpenCard(c) }) {
                        Monogram(c.name, 44.dp)
                        Text(c.name, style = Ios.type.headline, color = Ios.colors.label, modifier = Modifier.weight(1f))
                        Chevron()
                    }
                }
            }
            if (showDetails) {
                Section(header = stringResource(R.string.details_title)) {
                    ValueRow(stringResource(R.string.status_nfc), pollStatus, divider = true)
                    ValueRow(stringResource(R.string.status_handshake), phase.label(), divider = true)
                    ValueRow(stringResource(R.string.status_link), link.name.lowercase())
                }
                Section(header = stringResource(R.string.log_title)) {
                    SectionRow {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            log.forEach { line ->
                                Text(line, style = Ios.type.caption, fontFamily = FontFamily.Monospace, color = Ios.colors.secondaryLabel)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Centred secondary text, like an iOS empty-state hint. */
    @Composable
    private fun Hint(text: String) = Text(
        text,
        style = Ios.type.callout,
        color = Ios.colors.secondaryLabel,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
    )

    /** The command usually runs on a computer: send it there (email, Quick Share, a notes app…). */
    private fun shareCommand() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, LinkAccess.command(this))
        startActivity(Intent.createChooser(send, null))
    }

    private fun copyCommand() {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("adb", LinkAccess.command(this)))
    }

    /** Hands the card to the Contacts app (or whatever handles vCards) to view and save. */
    private fun openCard(card: ReceivedCards.Saved) {
        val uri = FileProvider.getUriForFile(this, "$packageName.cards", card.file)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "text/x-vcard")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(view) }.onFailure { AppLog.e("no app to open the card", it) }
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
