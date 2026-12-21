package io.github.warren.namedrop.link

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.airdrop.AirDropHandlers
import io.github.warren.namedrop.airdrop.DiscoverServer
import io.github.warren.namedrop.airdrop.QuicServer
import io.github.warren.namedrop.airdrop.ReceivedCard
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.tls.SelfSignedCert
import io.github.warren.namedrop.quietly
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.cert.X509Certificate
import java.util.UUID

/**
 * Opens and closes the AirDrop link after an NFC handshake (PROTOCOL.md 3 and 5):
 * Quick Share under our cover -> mosey0 appears -> bind the process to it -> announce our
 * listener over mDNS every 2 s. Ends on cancel or timeout by bringing our app back to the front.
 *
 * State lives on the "link" thread; UI work (cover, activity launches) goes to the main thread.
 */
@SuppressLint("StaticFieldLeak") // holds the application context only
object LinkController {

    enum class State { IDLE, OPENING, UP, CLOSING }

    /** Milestone 3 has no exchange to wait for; milestone 5 raises this above the consent wait. */
    private const val LINK_TIMEOUT_MS = 30_000L
    private const val ANNOUNCE_EVERY_MS = 2_000L
    private const val NO_LINK_HINT_MS = 8_000L
    private const val AFTER_EXCHANGE_MS = 3_000L

    private lateinit var app: Context
    private lateinit var cm: ConnectivityManager
    private lateinit var identity: Identity
    private lateinit var cert: X509Certificate
    private val main = Handler(Looper.getMainLooper())
    private val link: Handler by lazy { Handler(HandlerThread("link").apply { start() }.looper) }

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()
    val isActive get() = _state.value != State.IDLE

    private var listener: UUID? = null
    private var watcher: MoseyWatcher? = null
    private var network: Network? = null
    private var ifName: String? = null
    private var announcer: MdnsAnnouncer? = null
    private var quic: QuicServer? = null
    private var discover: DiscoverServer? = null
    private var openedAt = 0L
    private var linkSeen = false
    private var announcements = 0
    private val cover by lazy { Cover(app) { link.post { close("cancelled") } } }

    fun init(context: Context, identity: Identity) {
        app = context.applicationContext
        cm = app.getSystemService(ConnectivityManager::class.java)
        this.identity = identity
        // iOS doesn't check the name (there's no SNI), so a fresh one per launch is fine.
        cert = SelfSignedCert.create(identity.p256, "${UUID.randomUUID()}.local")
    }

    private fun deviceName(): String =
        Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME) ?: android.os.Build.MODEL

    /** Card role: the iPhone resumed the SNAP session, so NFC is finished and the link can open. */
    fun onHandshakeDone(listenerUuid: UUID?) = link.post {
        if (_state.value != State.IDLE) return@post
        if (listenerUuid == null) return@post AppLog.e("handshake done but no listener UUID; not opening the link")
        listener = listenerUuid
        openedAt = System.currentTimeMillis()
        announcements = 0
        linkSeen = false
        _state.value = State.OPENING

        // Watch before opening Quick Share, so the first (often short-lived) mosey0 isn't missed.
        watcher = MoseyWatcher(cm, link, ::onLinkUp, ::onLinkDown).also { it.start() }
        main.post {
            if (!Settings.canDrawOverlays(app)) AppLog.e("no \"Display over other apps\": no cover, and the app can't close Quick Share by itself")
            cover.show("Connecting to the iPhone…")
            if (QuickShare.open(app)) AppLog.i("Quick Share opened (listener $listenerUuid)")
            else link.post { close("Quick Share not found") }
        }
        link.postDelayed(noLinkHint, NO_LINK_HINT_MS)
        link.postDelayed(timeout, LINK_TIMEOUT_MS)
    }

    private val noLinkHint = Runnable {
        if (_state.value == State.OPENING && !linkSeen) {
            AppLog.e("no mosey0 after ${NO_LINK_HINT_MS / 1000} s: is uid ${android.os.Process.myUid()} on uids_allowed_on_restricted_networks?")
        }
    }

    private val timeout = Runnable { close("timeout after ${LINK_TIMEOUT_MS / 1000} s") }

    private fun onLinkUp(n: Network, lp: LinkProperties) {
        if (_state.value != State.OPENING && _state.value != State.UP) return
        if (n == network) return // address or route update on the same network; announce re-reads it
        stopServices()
        network = n
        ifName = lp.interfaceName
        linkSeen = true
        val bound = cm.bindProcessToNetwork(n)
        AppLog.i("${lp.interfaceName} up (network $n) +${since()} ms; process bound: $bound")
        try {
            announcer = MdnsAnnouncer(n, lp.interfaceName!!)
        } catch (e: Exception) {
            AppLog.e("mDNS socket on ${lp.interfaceName}", e)
            stopServices()
            network = n // keep it, so we don't retry on every route update
            return
        }
        val handlers = AirDropHandlers(listener!!, deviceName(), android.os.Build.MODEL)
        discover = runCatching { DiscoverServer(identity.p256.private, cert, handlers) { AppLog.i(it) } }
            .onFailure { AppLog.e("/Discover server on port ${DiscoverServer.PORT}", it) }
            .getOrNull()
        quic = runCatching {
            QuicServer(n, identity.p256.private, cert, handlers, onExchange = { id, card -> onExchange(handlers, id, card) }, log = { AppLog.i(it) })
        }.onFailure { AppLog.e("QUIC server on UDP ${QuicServer.PORT} (is another app holding it?)", it) }.getOrNull()
        _state.value = State.UP
        main.post { cover.setText("Linked. Waiting for the iPhone…") }
        link.removeCallbacks(announce)
        link.post(announce)
    }

    private fun onLinkDown(n: Network) {
        if (n != network) return
        AppLog.i("$ifName gone (network $n) +${since()} ms; waiting for it to come back")
        stopServices()
        if (_state.value == State.UP) _state.value = State.OPENING
    }

    private val announce: Runnable = object : Runnable {
        override fun run() {
            val a = announcer ?: return
            val uuid = listener ?: return
            try {
                val address = a.send(uuid)
                announcements++
                if (address == null) AppLog.e("$ifName has no link-local address yet")
                else if (announcements == 1 || announcements % 5 == 0) AppLog.i("ANNOUNCING $uuid at $address (#$announcements)")
            } catch (e: Exception) {
                AppLog.e("mDNS send failed", e)
            }
            link.postDelayed(this, ANNOUNCE_EVERY_MS)
        }
    }

    /**
     * The iPhone's /Exchange request: keep its card, answer Receive Only for now (milestone 5 sends
     * ours). Runs on an HTTP worker thread.
     */
    private fun onExchange(handlers: AirDropHandlers, transferId: String?, card: ReceivedCard?): ByteArray {
        if (card == null) {
            AppLog.i("/Exchange: the iPhone chose Receive Only")
        } else {
            val saved = ReceivedCards.save(app, card)
            AppLog.i("RECEIVED ${saved.name}'s card (${card.vcard.size} B)")
            main.post { cover.setText("Got ${saved.name}'s card") }
        }
        // Give the response time to reach the iPhone and be acknowledged, then close.
        link.postDelayed({ close("exchange done") }, AFTER_EXCHANGE_MS)
        return handlers.exchangeResponse(transferId, null)
    }

    /** Ends the link: goodbye over mDNS, release mosey0, close Quick Share. */
    fun close(reason: String) {
        if (Looper.myLooper() != link.looper) return run { link.post { close(reason) } }
        if (_state.value == State.IDLE || _state.value == State.CLOSING) return
        _state.value = State.CLOSING
        AppLog.i("closing link: $reason (+${since()} ms)")
        link.removeCallbacks(timeout)
        link.removeCallbacks(noLinkHint)
        listener?.let { uuid -> quietly { announcer?.send(uuid, goodbye = true) } }
        stopServices()
        watcher?.stop()
        watcher = null
        cm.bindProcessToNetwork(null)
        listener = null
        main.post {
            cover.hide()
            runCatching { QuickShare.close(app) }.onFailure { AppLog.e("couldn't bring the app back", it) }
            link.post { _state.value = State.IDLE }
        }
    }

    private fun stopServices() {
        link.removeCallbacks(announce)
        announcer?.close()
        announcer = null
        quic?.close()
        quic = null
        discover?.close()
        discover = null
        network = null
    }

    private fun since() = System.currentTimeMillis() - openedAt
}
