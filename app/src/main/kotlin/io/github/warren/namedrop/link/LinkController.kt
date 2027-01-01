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
import io.github.warren.namedrop.R
import io.github.warren.namedrop.airdrop.AirDropClient
import io.github.warren.namedrop.airdrop.AirDropHandlers
import io.github.warren.namedrop.airdrop.DiscoverServer
import io.github.warren.namedrop.airdrop.OurCard
import io.github.warren.namedrop.airdrop.QuicServer
import io.github.warren.namedrop.airdrop.ReceivedCard
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.identity.Identity
import io.github.warren.namedrop.mycard.ContactCard
import io.github.warren.namedrop.mycard.MyCard
import io.github.warren.namedrop.mycard.MyPoster
import io.github.warren.namedrop.mycard.PosterEcho
import io.github.warren.namedrop.mycard.ShareChoice
import io.github.warren.namedrop.mycard.TestCard
import io.github.warren.namedrop.mycard.VCard
import io.github.warren.namedrop.mycard.toOurCard
import io.github.warren.namedrop.poster.Poster
import io.github.warren.namedrop.quietly
import io.github.warren.namedrop.tls.SelfSignedCert
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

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

    /** Until the iPhone says hello; then [AFTER_HELLO_MS]; then the consent wait plus a margin. */
    /** Short: the cover blocks the phone the whole time (and itself gives up at 45 s). */
    private const val LINK_TIMEOUT_MS = 20_000L
    private const val AFTER_HELLO_MS = 30_000L
    /** How long /Exchange waits for Share / Receive Only (the iPhone waits for the response). */
    private const val CONSENT_WAIT_MS = 25_000L
    /** After answering /Exchange, the link closes within this long whatever else happens. */
    private const val AFTER_ANSWER_MS = 3_000L
    /** After our /Exchange response: wait for the iPhone to close QUIC (it has acked by then), capped. */
    /**
     * After our /Exchange reply: the iPhone acks it (69-495 ms seen) but never closes, so close after
     * this long. Short, so Contacts comes up with their card while the swap still feels immediate.
     */
    private const val ACK_CAP_MS = 1_200L
    private const val AFTER_PEER_CLOSE_MS = 1_500L
    private const val ANNOUNCE_EVERY_MS = 2_000L
    private const val NO_LINK_HINT_MS = 8_000L
    /** The cover of [expect] goes again if no handshake follows: a bit after NfcState's own fallback. */
    private const val EXPECT_MS = 3_500L
    /** Reader role: how long to look for the iPhone's listener over mDNS. */
    private const val FIND_BUDGET_MS = 15_000L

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
    /** Reader role: the iPhone's listener, which we connect to as the client (PROTOCOL.md 4.4). */
    @Volatile private var peer: UUID? = null
    @Volatile private var client: Thread? = null
    private var watcher: MoseyWatcher? = null
    private var network: Network? = null
    private var ifName: String? = null
    private var announcer: MdnsAnnouncer? = null
    private var quic: QuicServer? = null
    private var discover: DiscoverServer? = null
    private var openedAt = 0L
    private var linkSeen = false
    private var announcements = 0
    private var timeoutMs = LINK_TIMEOUT_MS
    private var asked = false
    private var exchangeSent = false
    /** Our user's answer: true = Share. Completed by the cover, a timeout, or the link closing. */
    @Volatile private var choice = CompletableFuture<Boolean>()
    private val cover by lazy {
        Cover(app) { reason ->
            if (expecting) dismissed = true
            stopExpecting()
            link.post { close(reason) }
        }
    }

    /** The cover is up, but the NFC handshake isn't finished yet. Main thread only, as is [dismissed]. */
    private var expecting = false
    /** The user cancelled while [expecting]: the handshake that follows opens no link. */
    private var dismissed = false
    private val expectOver = Runnable {
        if (!expecting) return@Runnable
        stopExpecting()
        AppLog.i("the iPhone didn't come back: closing the cover")
        cover.hide()
    }

    fun init(context: Context, identity: Identity) {
        app = context.applicationContext
        cm = app.getSystemService(ConnectivityManager::class.java)
        this.identity = identity
        // iOS doesn't check the name (there's no SNI), so a fresh one per launch is fine.
        cert = SelfSignedCert.create(identity.p256, "${UUID.randomUUID()}.local")
    }

    private fun deviceName(): String =
        Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME) ?: android.os.Build.MODEL

    /**
     * Card role: an iPhone is halfway through the handshake and comes back in about a second. Shows
     * the cover already, so the phone reacts as soon as the iPhone does. Main thread.
     */
    fun expect() {
        dismissed = false
        if (isActive || (cover.isShown && !expecting)) return // a swap is still on screen
        expecting = true
        main.removeCallbacks(expectOver)
        main.postDelayed(expectOver, EXPECT_MS)
        cover.show(app.getString(R.string.cover_connecting))
    }

    private fun stopExpecting() {
        expecting = false
        main.removeCallbacks(expectOver)
    }

    /** Card role: the iPhone resumed the SNAP session, so NFC is finished and the link can open. Main thread. */
    fun onHandshakeDone(listenerUuid: UUID?) {
        if (dismissed) {
            dismissed = false
            return AppLog.i("cancelled during the handshake; not opening the link")
        }
        if (listenerUuid == null) {
            if (expecting) cover.hide()
            stopExpecting()
            return AppLog.e("handshake done but no listener UUID; not opening the link")
        }
        stopExpecting()
        link.post { open(listenerUuid, null) }
    }

    /**
     * Reader role: the iPhone resumed as the card. We open the link the same way and keep our
     * server and announcements up ([ours] is the listener UUID we gave it, so it may connect to us
     * too), and also connect to its listener [theirs] as the client.
     */
    fun onReaderHandshakeDone(ours: UUID, theirs: UUID) = link.post { open(ours, theirs) }

    private fun open(listenerUuid: UUID, peerUuid: UUID?) {
        if (_state.value != State.IDLE) return
        listener = listenerUuid
        peer = peerUuid
        openedAt = System.currentTimeMillis()
        announcements = 0
        linkSeen = false
        asked = false
        exchangeSent = false
        replyExtraMs = 0
        received = null
        choice = CompletableFuture()
        _state.value = State.OPENING

        // Watch before opening Quick Share, so the first (often short-lived) mosey0 isn't missed.
        watcher = MoseyWatcher(cm, link, ::onLinkUp, ::onLinkDown).also { it.start() }
        main.post {
            if (!Settings.canDrawOverlays(app)) AppLog.e("no \"Display over other apps\": no cover, and the app can't close Quick Share by itself")
            cover.show(app.getString(R.string.cover_connecting))
            if (QuickShare.open(app)) AppLog.i("Quick Share opened (listener $listenerUuid)")
            else link.post { close("Quick Share not found") }
        }
        link.postDelayed(noLinkHint, NO_LINK_HINT_MS)
        rescheduleTimeout(LINK_TIMEOUT_MS)
        if (peerUuid != null) startClient(peerUuid)
    }

    private val noLinkHint = Runnable {
        if (_state.value == State.OPENING && !linkSeen) {
            AppLog.e("no mosey0 after ${NO_LINK_HINT_MS / 1000} s: is uid ${android.os.Process.myUid()} on uids_allowed_on_restricted_networks?")
        }
    }

    private val timeout = Runnable { close("timeout (${timeoutMs / 1000} s)") }

    private fun onLinkUp(n: Network, lp: LinkProperties) {
        if (_state.value != State.OPENING && _state.value != State.UP) return
        if (n == network) return // address or route update on the same network; announce re-reads it
        stopServices()
        network = n
        ifName = lp.interfaceName
        linkSeen = true
        val bound = cm.bindProcessToNetwork(n)
        publishLink(n)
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
            QuicServer(n, identity.p256.private, cert, handlers, events, log = { AppLog.i(it) })
        }.onFailure { AppLog.e("QUIC server on UDP ${QuicServer.PORT} (is another app holding it?)", it) }.getOrNull()
        _state.value = State.UP
        if (!asked) main.post { cover.setText(app.getString(R.string.cover_linked)) }
        link.removeCallbacks(announce)
        link.post(announce)
    }

    private fun onLinkDown(n: Network) {
        if (n != network) return
        AppLog.i("$ifName gone (network $n) +${since()} ms; waiting for it to come back")
        stopServices()
        publishLink(null)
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

    private val events = object : QuicServer.Events {
        override fun onHello() {
            link.post(::askUser)
        }

        override fun onExchange(transferId: String?, card: ReceivedCard?) = this@LinkController.onExchange(transferId, card)

        override fun onExchangeSent() {
            link.post {
                exchangeSent = true
                // Written is not delivered: a big reply (a photo, a poster) is still in flight.
                link.postDelayed(ackCap, ACK_CAP_MS + replyExtraMs)
            }
        }

        override fun onDisconnected(byPeer: Boolean) {
            link.post {
                if ((!exchangeSent && received == null) || _state.value == State.CLOSING) return@post
                link.removeCallbacks(ackCap)
                link.removeCallbacks(finish)
                link.postDelayed(finish, AFTER_PEER_CLOSE_MS)
            }
        }
    }

    /**
     * Debug builds: shows the cover with the Share / Receive only prompt, no link, then plays out
     * the rest as if the iPhone sent a card ([theyShare]) or chose Receive Only.
     */
    fun debugShowPrompt(theyShare: Boolean = true, withPoster: Boolean = false) = link.post {
        if (_state.value != State.IDLE) return@post
        asked = false
        choice = CompletableFuture()
        val giveUp = Runnable { main.post { cover.hide() } } // nobody answered
        main.post { cover.show(app.getString(R.string.cover_connecting)) }
        link.postDelayed(::askUser, 2_000) // "Connecting…" first, as in a real swap
        choice.thenAccept { share ->
            link.removeCallbacks(giveUp)
            link.postDelayed({
                // With a poster: the newest received card that has one (debug builds only).
                val withOne = if (withPoster) {
                    ReceivedCards.all(app).firstNotNullOfOrNull { f ->
                        val bytes = f.readBytes()
                        Poster.fromVCard(bytes)?.let { p -> Triple(VCard.read(bytes), p, f) }
                    }
                } else null
                if (withPoster && withOne == null) AppLog.i("debug: no received card with a poster")
                if (withOne != null) {
                    val (c, p, _) = withOne
                    main.post { cover.setTheirs(c.fullName.ifBlank { "Contact" }, c, p) }
                } else if (theyShare) {
                    main.post { cover.setTheirs("Christie", ContactCard(firstName = "Christie", phones = listOf(ContactCard.Labeled(ContactCard.Label.MOBILE, "(415) 555-0123")))) }
                }
                showResult(nobodyShared = !share && !theyShare)
                link.postDelayed({ main.post { if (!cover.staysOpen) cover.hide() } }, if (withPoster) 15_000 else ACK_CAP_MS)
            }, 2_500) // the iPhone's user takes a moment: "Waiting…" shows meanwhile
        }
        link.postDelayed(giveUp, 20_000)
    }

    /** The iPhone connected: ask our user now, on the cover (PROTOCOL.md 5.3). Link thread. */
    private fun askUser() {
        if (asked || _state.value == State.CLOSING) return
        asked = true
        rescheduleTimeout(AFTER_HELLO_MS)
        val c = choice
        main.post {
            cover.ask(
                share = { c.complete(true); AppLog.i("user chose Share") },
                receiveOnly = { c.complete(false); AppLog.i("user chose Receive Only") },
            )
        }
    }

    /**
     * The iPhone's /Exchange request: keep its card, then hold the response until our user chooses
     * (PROTOCOL.md 4.3, 5.2). Runs on an HTTP worker thread.
     */
    private fun onExchange(transferId: String?, card: ReceivedCard?): ByteArray {
        link.post { rescheduleTimeout(CONSENT_WAIT_MS + 5_000) }
        card?.let { PosterEcho.remember(it.vcard) }
        val name = card?.let {
            val saved = ReceivedCards.save(app, it)
            AppLog.i("RECEIVED their card (${it.vcard.size} B)")
            received = saved.file
            ReceivedCards.prepare(app, saved.file) // ready by the time Contacts opens
            saved.name
        }
        if (card == null) AppLog.i("/Exchange: the iPhone chose Receive Only")
        val theirCard = card?.let { runCatching { VCard.read(it.vcard) }.getOrNull() }
        val poster = card?.let { Poster.fromVCard(it.vcard) }
        if (poster != null) AppLog.i("their card has a Contact Poster (${poster.layers.size} layers)")
        if (name != null) {
            val before = theirCard?.let { ShareChoice.leftOutFor(app, it) }
            main.post {
                cover.setTheirs(name, theirCard, poster)
                before?.let(cover::suggest)
            }
        }
        val share = waitForChoice()
        val sharing = cover.sharing
        val ours = if (share) PosterEcho.apply(TestCard.apply(shareCard(sharing))) else null
        if (ours != null && theirCard != null) ShareChoice.rememberFor(app, theirCard, sharing)
        AppLog.i(if (ours != null) "sending our card (${ours.vcard.size} B)" else "answering Receive Only")
        showResult(nobodyShared = name == null && ours == null)
        val reply = AirDropHandlers.exchangeResponse(transferId, ours)
        replyExtraMs = sendTimeMs(reply.size)
        // Backstop: if the reply never gets out (the iPhone hung up first), close anyway, so their
        // card still goes to Contacts and the cover doesn't sit there. Longer for a big reply.
        link.post { rescheduleTimeout(AFTER_ANSWER_MS + replyExtraMs) }
        return reply
    }

    // --- Reader role: the client side ---

    private val linkLock = java.util.concurrent.locks.ReentrantLock()
    private val linkChanged = linkLock.newCondition()
    @Volatile private var clientNetwork: Network? = null

    /** Tells the client thread which mosey0 to search on (null: none right now). */
    private fun publishLink(n: Network?) {
        clientNetwork = n
        linkLock.lock()
        try { linkChanged.signalAll() } finally { linkLock.unlock() }
    }

    private fun startClient(theirs: UUID) {
        client = Thread({ runClient(theirs) }, "airdrop-client").apply { start() }
    }

    /**
     * Finds the iPhone's listener on mosey0 and does /Hello, /Ask, /Exchange. Rides out flaps:
     * when mosey0 changes, searches again on the new one. A failure here only logs: the card
     * side may still be working, and the link timeout ends everything (PROTOCOL.md 5.4).
     */
    private fun runClient(theirs: UUID) {
        val start = android.os.SystemClock.uptimeMillis()
        val deadline = start + FIND_BUDGET_MS
        fun now() = android.os.SystemClock.uptimeMillis()
        fun alive() = peer == theirs && _state.value != State.CLOSING && _state.value != State.IDLE
        while (alive() && now() < deadline) {
            val n = clientNetwork
            val ifn = ifName
            if (n == null || ifn == null) {
                linkLock.lock()
                try { linkChanged.await(250, TimeUnit.MILLISECONDS) } finally { linkLock.unlock() }
                continue
            }
            val found = try {
                MdnsBrowser(n, ifn).use { it.find(theirs, deadline, ::now) { alive() && clientNetwork == n } }
            } catch (e: Exception) {
                AppLog.e("reader: mDNS browse on $ifn", e)
                Thread.sleep(250)
                continue
            } ?: continue
            AppLog.i("reader: found ${theirs.toString().uppercase()} at ${found.address.hostAddress} port ${found.port} +${since()} ms")
            if (exchangeAsClient(found, n)) return
        }
        if (alive()) AppLog.i("reader: gave up after ${(now() - start) / 1000} s (the card side may still finish)")
    }

    /** True when done (swapped, or failed past the point where retrying makes sense). */
    private fun exchangeAsClient(found: MdnsBrowser.Found, n: Network): Boolean {
        val c = AirDropClient(found.address, found.port, n, identity.p256.private, cert, listener!!, deviceName(), android.os.Build.MODEL)
        var helloDone = false
        try {
            c.connect()
            c.hello()
            helloDone = true
            AppLog.i("reader: /Hello OK +${since()} ms")
            link.post(::askUser)
            c.ask()
            AppLog.i("reader: /Ask accepted by the iPhone +${since()} ms")
            link.post { rescheduleTimeout(CONSENT_WAIT_MS + 5_000) }
            val share = waitForChoice()
            val ours = if (share) TestCard.apply(shareCard(cover.sharing)) else null
            AppLog.i(if (ours != null) "reader: sending our card (${ours.vcard.size} B)" else "reader: sending Receive Only")
            val theirs = c.exchange(ours)
            val name = theirs?.let {
                val saved = ReceivedCards.save(app, it)
                AppLog.i("RECEIVED their card (${it.vcard.size} B) as the reader")
                received = saved.file
                ReceivedCards.prepare(app, saved.file) // ready by the time Contacts opens
                saved.name
            }
            if (theirs == null) AppLog.i("reader: the iPhone chose Receive Only")
            if (name != null) {
                val card = runCatching { VCard.read(theirs.vcard) }.getOrNull()
                main.post { cover.setTheirs(name, card) }
            }
            showResult(nobodyShared = name == null && ours == null)
            link.postDelayed(finish, AFTER_PEER_CLOSE_MS)
            return true
        } catch (e: Exception) {
            AppLog.e("reader: exchange failed${if (helloDone) " after /Hello" else ""}", e)
            return helloDone
        } finally {
            c.close()
        }
    }

    private fun waitForChoice(): Boolean = try {
        choice.get(CONSENT_WAIT_MS, TimeUnit.MILLISECONDS)
    } catch (_: TimeoutException) {
        AppLog.i("no answer in ${CONSENT_WAIT_MS / 1000} s: Receive Only")
        false
    } catch (_: Exception) {
        false
    }

    /** Our card as it goes out: only the numbers and emails picked in "Information to Share". */
    /** Our card with only the numbers and emails the user chose on the cover. */
    private fun shareCard(leftOut: Set<String>): OurCard? {
        val card = MyCard.card.value?.let { ShareChoice.apply(it, leftOut) }?.toOurCard() ?: return null
        return MyPoster.current.value?.addTo(card) ?: card
    }

    /**
     * No words: their card (or ours, if they chose Receive Only) says how it went. If both chose
     * Receive Only, "Sharing cancelled" and Done, as on the iPhone; that stays up until Done.
     */
    private fun showResult(nobodyShared: Boolean) = main.post { cover.finish(nobodyShared) }

    /** The card the iPhone sent in this swap (its .vcf), handed to Contacts once the link closes. */
    @Volatile private var received: java.io.File? = null

    /** Extra wait for our /Exchange reply to reach the iPhone: ~1 s per 512 KB beyond the first. */
    @Volatile private var replyExtraMs = 0L
    private fun sendTimeMs(bytes: Int) = (bytes / (512 * 1024)) * 1_000L

    private val finish = Runnable { close("exchange done") }
    private val ackCap = Runnable { close("exchange done (the iPhone didn't close within ${ACK_CAP_MS / 1000} s)") }

    private fun rescheduleTimeout(ms: Long) {
        link.removeCallbacks(timeout)
        timeoutMs = ms
        link.postDelayed(timeout, ms)
    }

    /** Ends the link: goodbye over mDNS, release mosey0, close Quick Share. */
    fun close(reason: String) {
        if (Looper.myLooper() != link.looper) return run { link.post { close(reason) } }
        if (_state.value == State.IDLE || _state.value == State.CLOSING) return
        _state.value = State.CLOSING
        AppLog.i("closing link: $reason (+${since()} ms)")
        link.removeCallbacks(timeout)
        link.removeCallbacks(noLinkHint)
        link.removeCallbacks(finish)
        link.removeCallbacks(ackCap)
        choice.complete(false) // unblock an /Exchange still waiting for an answer
        listener?.let { uuid -> quietly { announcer?.send(uuid, goodbye = true) } }
        stopServices()
        watcher?.stop()
        watcher = null
        cm.bindProcessToNetwork(null)
        listener = null
        peer = null
        client = null
        clientNetwork = null
        val toSave = received
        received = null
        main.post {
            if (!cover.staysOpen) cover.hide()
            runCatching { QuickShare.close(app) }.onFailure { AppLog.e("couldn't bring the app back", it) }
            // As on the iPhone, their card comes up ready to save (Contacts' "add contact" screen, over the app).
            toSave?.let { runCatching { app.startActivity(ReceivedCards.openIntent(app, it)) }.onFailure { e -> AppLog.e("no Contacts app to save to", e) } }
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
