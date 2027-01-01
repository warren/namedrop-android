package io.github.warren.namedrop

import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import androidx.core.net.toUri
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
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
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.State
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.style.TextAlign
import io.github.warren.namedrop.ui.Chevron
import io.github.warren.namedrop.ui.BumpHeader
import io.github.warren.namedrop.ui.Monogram
import io.github.warren.namedrop.ui.NearGlow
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
import io.github.warren.namedrop.link.QuickShare
import io.github.warren.namedrop.mycard.MyCard
import io.github.warren.namedrop.mycard.MyCardSection
import io.github.warren.namedrop.setup.LinkAccess
import io.github.warren.namedrop.setup.SetupScreen
import io.github.warren.namedrop.setup.SetupStep
import io.github.warren.namedrop.setup.WIRELESS_DEBUGGING
import io.github.warren.namedrop.setup.sideways
import kotlinx.coroutines.delay
import io.github.warren.namedrop.nfc.EcpPoller
import io.github.warren.namedrop.tile.NameDropTile
import io.github.warren.namedrop.nfc.NfcState
import io.github.warren.namedrop.nfc.SnapCardService
import io.github.warren.namedrop.nfc.TouchHaptic
import io.github.warren.namedrop.snap.SnapCard
import io.github.warren.namedrop.ui.theme.AppTheme
import io.github.warren.namedrop.ui.theme.InterfaceColor
import io.github.warren.namedrop.ui.theme.NameDropTheme

class MainActivity : ComponentActivity() {

    private companion object {
        /** How long a screen takes to slide in or out, about as long as an iOS push. */
        const val PUSH_MS = 380
        const val SETTINGS = "com.android.settings"
        /** About how long the system's own screens take to close over ours. */
        const val SETTLE_MS = 400L
        const val ACTION_DEBUG_OPEN_LINK = "io.github.warren.namedrop.DEBUG_OPEN_LINK"
        const val ACTION_DEBUG_QUIC = "io.github.warren.namedrop.DEBUG_QUIC"
        const val ACTION_DEBUG_PROMPT = "io.github.warren.namedrop.DEBUG_PROMPT"
        const val ACTION_DEBUG_HAPTIC = "io.github.warren.namedrop.DEBUG_HAPTIC"
        const val ACTION_DEBUG_SETUP = "io.github.warren.namedrop.DEBUG_SETUP"
        const val ACTION_DEBUG_READER = "io.github.warren.namedrop.DEBUG_READER"
        const val ACTION_DEBUG_TEST_CARD = "io.github.warren.namedrop.DEBUG_TEST_CARD"
        const val ACTION_DEBUG_CROP = "io.github.warren.namedrop.DEBUG_CROP"
        const val ACTION_DEBUG_POSTER_ECHO = "io.github.warren.namedrop.DEBUG_POSTER_ECHO"

        private const val PREFS_UI = "ui"
        private const val KEY_DETAILS = "show_details"
        private const val KEY_HIDE_RIPPLE = "hide_ripple"
        private const val SOURCE_URL = "https://github.com/warren/namedrop-android"
    }

    private enum class NfcStatus { MISSING, OFF, READY }

    private val adapter: NfcAdapter? by lazy { NfcAdapter.getDefaultAdapter(this) }
    private var poller: EcpPoller? = null
    private var nfcStatus by mutableStateOf(NfcStatus.MISSING)
    private var pollStatus by mutableStateOf("stopped")
    private var canOverlay by mutableStateOf(false)
    private var linkGranted by mutableStateOf(false)
    private var previewStep by mutableStateOf<SetupStep?>(null) // debug builds: show one setup step
    private var previewSentToSettings = false // debug builds: coming back from there with the permission on goes on to the next preview step
    private var previewUnsupported = false // debug builds: show the unsupported phone line
    private var debugCrop by mutableStateOf<android.graphics.Bitmap?>(null) // debug builds: the crop screen on a test image
    private var debugCropPoster = false
    private val uiPrefs by lazy { getSharedPreferences(PREFS_UI, MODE_PRIVATE) }
    /** Status rows and the log. Hidden by default; a switch in Settings shows them. */
    private var showDetails by mutableStateOf(false)
    private var hideRipple by mutableStateOf(false)
    private var vibrate by mutableStateOf(true)
    private var settingsOpen by mutableStateOf(false)
    private var receivedOpen by mutableStateOf(false)
    /** This phone seems to lack the AirDrop link; see [QuickShare.reachesIphones]. */
    private var warning by mutableStateOf<Int?>(null)
    private var tileAdded by mutableStateOf(false)

    /** e.g. "1.0.0 (1)"; read once, not in the middle of a slide. */
    private val version by lazy { packageManager.getPackageInfo(packageName, 0).let { "${it.versionName} (${it.longVersionCode})" } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showDetails = uiPrefs.getBoolean(KEY_DETAILS, false)
        hideRipple = uiPrefs.getBoolean(KEY_HIDE_RIPPLE, false)
        vibrate = TouchHaptic.isOn(this)
        enableEdgeToEdge()
        adapter?.let { a -> poller = EcpPoller(this, a).also { it.onStatus = { s -> pollStatus = s } } }
        handleDebugIntent(intent)
        setContent {
            NameDropTheme {
                val pending = buildList {
                    if (!canOverlay) add(SetupStep.OVERLAY)
                    if (!linkGranted) add(SetupStep.LINK)
                }
                // Someone who has done part of it before goes straight to what's left.
                var started by rememberSaveable { mutableStateOf(pending.size < 2) }
                val next = previewStep ?: when {
                    nfcStatus == NfcStatus.MISSING || pending.isEmpty() -> null
                    !started -> SetupStep.WELCOME
                    else -> pending.first()
                }
                var step by remember { mutableStateOf(next) } // null: all set up
                var lastStep by remember { mutableStateOf(next ?: SetupStep.WELCOME) } // stays up while it slides away
                LaunchedEffect(next) {
                    // Back from the system's settings: let their screen close first, or nobody sees the slide.
                    if (step != null && step != SetupStep.WELCOME && next != SetupStep.WELCOME) delay(SETTLE_MS)
                    step = next
                    if (next != null) lastStep = next
                }
                AnimatedContent(step == null, transitionSpec = { sideways(forward = targetState, PUSH_MS) }, label = "setup") { ready ->
                    if (ready) Main() else Setup(lastStep, onStart = { if (previewStep != null) previewStep = SetupStep.OVERLAY else started = true })
                    BackHandler(enabled = !ready && step == SetupStep.OVERLAY) { if (previewStep != null) previewStep = SetupStep.WELCOME else started = false }
                }
            }
        }
    }

    @Composable
    private fun Setup(step: SetupStep, onStart: () -> Unit) {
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
                slideMs = PUSH_MS,
                linkCommand = LinkAccess.command(this@MainActivity),
                linkApps = remember(step) { LinkAccess.apps(this@MainActivity) },
                warning = warning,
                onStart = onStart,
                onGrantOverlay = {
                    previewSentToSettings = previewStep != null
                    // Lists every app, whatever package it's given: our own switch's page opens for system apps only.
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
                },
                onShareCommand = ::shareCommand,
                onCopy = ::copy,
                onOpenSettings = ::openSettings,
                modifier = Modifier.padding(insets),
            )
        }
    }

    /** Opens the settings screen of [action] as an app of its own: inside NameDrop's task, split screen wouldn't list Settings. */
    private fun openSettings(action: String) {
        val developerOptions = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        val intent = when (action) {
            // It has no action of its own, but holding its Quick Settings tile leads there, and apps may ask for the same.
            WIRELESS_DEBUGGING -> Intent(TileService.ACTION_QS_TILE_PREFERENCES).setPackage(SETTINGS)
                .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(SETTINGS, "$SETTINGS.development.qstile.AdbWirelessDebuggingDevelopmentTile"))
            else -> Intent(action)
        }
        runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { startActivity(developerOptions.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** The app once it's set up: home, with Settings and the received cards sliding over it. */
    @Composable
    private fun Main() {
        // iOS push navigation: a deeper screen slides in from the right over the one before, which
        // stays built underneath (shifted left and dimmed), so going back costs no rebuild.
        val ease = tween<Float>(PUSH_MS, easing = FastOutSlowInEasing)
        val slide = tween<IntOffset>(PUSH_MS, easing = FastOutSlowInEasing)
        val homeCover = animateFloatAsState(if (settingsOpen) 1f else 0f, ease, label = "home cover")
        val settingsCover = animateFloatAsState(if (receivedOpen) 1f else 0f, ease, label = "settings cover")
        Box(Modifier.fillMaxSize()) {
            Pushed(homeCover) {
                HomeScreen(
                    nfcStatus = nfcStatus,
                    pollStatus = pollStatus,
                    onOpenNfcSettings = { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) },
                    // The ripple stops as Settings starts to slide over it: less to draw each frame.
                    covered = settingsOpen,
                )
            }
            AnimatedVisibility(settingsOpen, enter = slideInHorizontally(slide) { it }, exit = slideOutHorizontally(slide) { it }) {
                BackHandler(enabled = !receivedOpen) { settingsOpen = false }
                Pushed(settingsCover) {
                    SettingsScreen(
                        ripple = !hideRipple,
                        onRipple = {
                            hideRipple = !it
                            uiPrefs.edit { putBoolean(KEY_HIDE_RIPPLE, !it) } // stored as "hide", as before
                        },
                        vibrate = vibrate,
                        onVibrate = {
                            vibrate = it
                            TouchHaptic.setOn(this@MainActivity, it)
                            if (it) TouchHaptic.play(this@MainActivity) // what it feels like
                        },
                        theme = AppTheme.current,
                        onTheme = { AppTheme.choose(this@MainActivity, it) },
                        color = InterfaceColor.current,
                        onColor = { InterfaceColor.choose(this@MainActivity, it) },
                        showDetails = showDetails,
                        version = version,
                        // Opens the browser; the app itself goes online for nothing but the AirDrop link.
                        onOpenSource = { startActivity(Intent(Intent.ACTION_VIEW, SOURCE_URL.toUri())) },
                        onShowDetails = {
                            showDetails = it
                            uiPrefs.edit { putBoolean(KEY_DETAILS, it) }
                        },
                        onOpenReceived = { receivedOpen = true },
                        tileAdded = tileAdded,
                        onAddTile = { NameDropTile.requestAdd(this@MainActivity) { tileAdded = it || tileAdded } },
                        onBack = { settingsOpen = false },
                    )
                }
            }
            AnimatedVisibility(receivedOpen, enter = slideInHorizontally(slide) { it }, exit = slideOutHorizontally(slide) { it }) {
                BackHandler { receivedOpen = false }
                io.github.warren.namedrop.settings.ReceivedScreen(onOpen = ::openCard, onBack = { receivedOpen = false })
            }
        }
        debugCrop?.let { bmp ->
            io.github.warren.namedrop.mycard.PhotoCropper(
                bmp,
                posterName = if (debugCropPoster) "Ada Lovelace" else null,
                onChoose = { crop ->
                    AppLog.i("debug: crop $crop"); debugCrop = null
                    if (debugCropPoster) kotlin.concurrent.thread(name = "debug-poster") {
                        val start = System.nanoTime()
                        runCatching { kotlinx.coroutines.runBlocking { io.github.warren.namedrop.mycard.MyPoster.make(this@MainActivity, bmp, crop) } }
                            .onSuccess {
                                io.github.warren.namedrop.mycard.MyPoster.preview(it)
                                AppLog.i("debug: poster made in ${(System.nanoTime() - start) / 1_000_000} ms, ${it.lines.length} B")
                            }
                            .onFailure { AppLog.e("debug: poster failed", it) }
                    }
                },
                onCancel = { debugCrop = null },
            )
        }
    }

    /** Light or dark changed (the manifest has us stay open for it): the status bar's icons follow. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == NameDropTile.ACTION_READY) {
            receivedOpen = false
            settingsOpen = false
        }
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
            ACTION_DEBUG_PROMPT -> LinkController.debugShowPrompt(
                theyShare = !intent.getBooleanExtra("they_receive_only", false),
                withPoster = intent.getBooleanExtra("poster", false),
            )
            // For screenshots: a made-up card instead of yours until the app restarts.
            ACTION_DEBUG_HAPTIC -> android.os.Handler(mainLooper).postDelayed({ TouchHaptic.play(this) }, 4_000) // background it meanwhile
            // The crop screen on a generated image, so it can be checked without anyone's photos.
            // --ez poster true: as a poster, used until the app restarts
            ACTION_DEBUG_CROP -> {
                debugCropPoster = intent.getBooleanExtra("poster", false)
                debugCrop = io.github.warren.namedrop.mycard.TestCard.testBitmap()
            }
            // --ez on true|false: keep the iPhone the card, so every bump tests our reader role
            // --ez on true|false: send our card with every contact field and a photo (field test)
            ACTION_DEBUG_TEST_CARD -> {
                io.github.warren.namedrop.mycard.TestCard.enabled = intent.getBooleanExtra("on", true)
                AppLog.i("debug: test card ${if (io.github.warren.namedrop.mycard.TestCard.enabled) "on" else "off"}")
            }
            ACTION_DEBUG_POSTER_ECHO -> {
                io.github.warren.namedrop.mycard.PosterEcho.enabled = intent.getBooleanExtra("on", true)
                AppLog.i("debug: poster echo ${if (io.github.warren.namedrop.mycard.PosterEcho.enabled) "on" else "off"}")
            }
            ACTION_DEBUG_READER -> {
                EcpPoller.debugWeRead = intent.getBooleanExtra("on", true)
                AppLog.i("debug: reader bias ${if (EcpPoller.debugWeRead) "on (00FF)" else "off (FFFF)"}")
            }
            // --es step WELCOME|OVERLAY|LINK, or no extra to go back; --ez unsupported true for that line
            ACTION_DEBUG_SETUP -> {
                previewStep = intent.getStringExtra("step")?.let { runCatching { SetupStep.valueOf(it) }.getOrNull() }
                previewUnsupported = intent.getBooleanExtra("unsupported", false) // onResume, next, reads it
            }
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
        if (previewSentToSettings && canOverlay && previewStep == SetupStep.OVERLAY) previewStep = SetupStep.LINK
        previewSentToSettings = false
        linkGranted = LinkAccess.granted(this)
        tileAdded = NameDropTile.isAdded(this)
        warning = when {
            previewUnsupported || !QuickShare.reachesIphones(this) -> R.string.link_unsupported
            adapter?.let(EcpPoller::isSupported) == false -> R.string.nfc_unsupported
            else -> null
        }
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

    /**
     * A screen that a deeper one can cover: as [cover] goes 0 to 1 it slides a third of the way left
     * and darkens. Both are read only while drawing, so the screen itself isn't rebuilt each frame.
     */
    @Composable
    private fun Pushed(cover: State<Float>, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = -size.width / 3 * cover.value }) {
            content()
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.35f * cover.value) })
        }
    }

    @Composable
    private fun HomeScreen(
        nfcStatus: NfcStatus,
        pollStatus: String,
        onOpenNfcSettings: () -> Unit,
        /** Under Settings (or on its way there): the ripple stops, as nobody can see it. */
        covered: Boolean,
    ) {
        LocalView.current.keepScreenOn = true // reader mode only runs while we're on screen
        val phase by NfcState.phase.collectAsState()
        val log by AppLog.lines.collectAsState()
        val link by LinkController.state.collectAsState()
        val tapping by NfcState.tapping.collectAsState()
        val near by NfcState.near.collectAsState()

        // At least a screen tall, so the card can sit at the very bottom; scrolls when the editor is open.
        BoxWithConstraints(Modifier.fillMaxSize().background(Ios.colors.groupedBackground)) {
        val screen = maxHeight
        // Until the swap screen has taken over.
        val detected = near && nfcStatus == NfcStatus.READY && link == LinkController.State.IDLE && !covered
        NearGlow(on = detected && !hideRipple, Modifier.matchParentSize())
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .heightIn(min = screen)
                .navigationBarsPadding() // the header handles the status bar
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            BumpHeader(
                stringResource(R.string.app_name),
                hint = if (nfcStatus == NfcStatus.READY) stringResource(if (detected) R.string.device_detected else R.string.touch_iphone) else null,
                // Still while a swap runs: from the tap until the link has closed. NearGlow takes over before that.
                animating = !tapping && link == LinkController.State.IDLE && !covered && !(detected && !hideRipple),
                showRipple = !hideRipple,
                strongHint = detected,
            ) {
                IconButton(onClick = { settingsOpen = true }) {
                    // The glow has the tint's color: the icon would vanish in it.
                    CompositionLocalProvider(LocalContentColor provides if (detected && !hideRipple) Ios.colors.label else Ios.colors.tint) {
                        SettingsIcon(stringResource(R.string.settings))
                    }
                }
            }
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
                // The header says it, unless the phone looks unable to reach an iPhone.
                NfcStatus.READY -> warning?.let { Hint(stringResource(it)) }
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
            Spacer(Modifier.weight(1f))
            MyCardSection(
                onSave = { MyCard.save(this@MainActivity, it); AppLog.i("your card was saved (typed)") },
            )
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

    private fun copy(command: String) {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("adb", command))
    }

    /** Hands a received card to Contacts to save, as after a swap. */
    private fun openCard(file: java.io.File) {
        // The copy for Contacts can take a moment to make (a card with a poster): off the main thread.
        Thread({
            val intent = runCatching { ReceivedCards.openIntent(this, file) }.getOrNull()
            runOnUiThread {
                runCatching { startActivity(intent!!) }.onFailure { AppLog.e("no app to open the card", it) }
            }
        }, "open-card").start()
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
