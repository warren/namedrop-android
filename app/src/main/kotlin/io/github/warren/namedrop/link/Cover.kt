package io.github.warren.namedrop.link

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.warren.namedrop.R
import io.github.warren.namedrop.mycard.ContactCard
import io.github.warren.namedrop.mycard.MyCard
import io.github.warren.namedrop.mycard.MyPoster
import io.github.warren.namedrop.mycard.PhoneFormat
import io.github.warren.namedrop.mycard.ShareChoice
import io.github.warren.namedrop.poster.Poster
import io.github.warren.namedrop.poster.PosterBackdrop
import io.github.warren.namedrop.mycard.formatBirthday
import io.github.warren.namedrop.mycard.SocialService
import io.github.warren.namedrop.mycard.labelText
import io.github.warren.namedrop.quietly
import io.github.warren.namedrop.ui.Avatar
import io.github.warren.namedrop.ui.CheckCircle
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.theme.Ios
import io.github.warren.namedrop.ui.theme.NameDropTheme
import io.github.warren.namedrop.ui.theme.SheetColors

/**
 * A full-screen overlay over the Quick Share sheet, so the user can't pick a device in it (PROTOCOL.md
 * 5.3: our activity is hidden during a swap). Laid out like the iPhone's NameDrop screen: your photo
 * and name, the number or email you'll share (the arrow picks which), then Receive Only and Share.
 * Needs "Display over other apps"; without it, [show] does nothing. Main thread only.
 */
class Cover(private val context: Context, private val onClose: (reason: String) -> Unit) {
    private companion object {
        const val MAX_SHOWN_MS = 45_000L
        const val CANCELED_SHOWN_MS = 3_000L
    }

    private class Peer(val name: String, val card: ContactCard?, val poster: Poster?)

    private val wm = context.getSystemService(WindowManager::class.java)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Failsafe: the cover covers the whole phone, so it never stays up longer than this. */
    private val expire = Runnable {
        if (root != null) {
            io.github.warren.namedrop.AppLog.i("cover up for ${MAX_SHOWN_MS / 1000} s: closing it")
            close(cancelled = true)
        }
    }

    /** "Sharing Canceled" closes by itself after a moment, so the phone isn't left blocked. */
    private val autoDone = Runnable { if (root != null && nobodyShared) close(cancelled = false) }
    private var root: View? = null
    private var owner: OverlayOwner? = null

    private var status by mutableStateOf("")
    private var theirs by mutableStateOf<Peer?>(null)
    private var asking by mutableStateOf(false)
    private var finished by mutableStateOf(false)
    /** Share or Receive Only was pressed: the two buttons have become one Cancel. */
    private var chosen by mutableStateOf(false)
    /** Both sides chose Receive Only: "Sharing cancelled" and Done, until the user closes it. */
    private var nobodyShared by mutableStateOf(false)

    /** True while the "Sharing cancelled" screen waits for Done: the link closing leaves it up. */
    val staysOpen get() = root != null && nobodyShared
    private var picking by mutableStateOf(false)
    private var leftOutState by mutableStateOf(emptySet<String>())
    private var leftOut: Set<String>
        get() = leftOutState
        set(v) {
            leftOutState = v
            sharing = v
        }

    /** What the user has chosen to leave out, for the link thread to read when it sends our card. */
    @Volatile var sharing: Set<String> = emptySet()
        private set
    private var pickedHere = false
    private var onShare: (() -> Unit)? = null
    private var onReceiveOnly: (() -> Unit)? = null

    val isAsking get() = onShare != null

    fun show(text: String) {
        status = text
        if (root != null) return
        if (!Settings.canDrawOverlays(context)) return
        theirs = null
        asking = false
        finished = false
        chosen = false
        nobodyShared = false
        picking = false
        pickedHere = false
        leftOut = ShareChoice.leftOut(context)
        // Frosted where the phone allows it (blur can be off, e.g. in battery saver), else near-opaque.
        val blur = wm.isCrossWindowBlurEnabled
        val o = OverlayOwner().also { it.start() }
        val compose = ComposeView(context).apply {
            setContent { NameDropTheme(darkTheme = true) { Screen(scrim = if (blur) 0.55f else 0.94f) } }
        }
        // Compose finds its lifecycle on the window's root view.
        val frame = BackKeyFrame(context) { back() }.apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            addView(compose)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
            PixelFormat.TRANSLUCENT,
        ).apply {
            blurBehindRadius = (60 * context.resources.displayMetrics.density).toInt()
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0 // draw under the status and navigation bars; the content pads itself
        }
        wm.addView(frame, params)
        frame.requestFocus()
        root = frame
        owner = o
        main.postDelayed(expire, MAX_SHOWN_MS)
    }

    /** Back closes the "Information to Share" panel if it's open, else cancels. */
    private fun back() {
        if (picking) picking = false else close(cancelled = true)
    }

    /** Gone at once, whatever the link is doing; the link closes behind it. */
    private fun close(cancelled: Boolean) {
        hide()
        onClose(if (cancelled) "cancelled" else "closed by the user")
    }

    /** The small line under the name: what's happening now. */
    fun setText(text: String) {
        status = text
    }

    /** Their card arrived: once our user has chosen, it takes the place of ours. */
    fun setTheirs(name: String, card: ContactCard?, poster: Poster? = null) {
        theirs = Peer(name, card, poster)
    }

    /** We've shared with this person before: start from what went then, unless the user already picked. */
    fun suggest(leftOut: Set<String>) {
        if (asking && !pickedHere) this.leftOut = leftOut
    }

    /** Shows Receive Only / Share; each handler runs once, then the buttons go. */
    fun ask(share: () -> Unit, receiveOnly: () -> Unit) {
        status = "" // the title and buttons say it all
        onShare = { chosen = true; endAsk(); share() }
        onReceiveOnly = { chosen = true; endAsk(); receiveOnly() }
        asking = true
    }

    fun endAsk() {
        onShare = null
        onReceiveOnly = null
        asking = false
        picking = false
    }

    /** The swap is over; the bottom button now just closes the screen (Done if [nobodyShared]). */
    fun finish(nobodyShared: Boolean) {
        endAsk()
        status = ""
        finished = true
        this.nobodyShared = nobodyShared
        if (nobodyShared) main.postDelayed(autoDone, CANCELED_SHOWN_MS)
    }

    fun hide() {
        main.removeCallbacks(expire)
        main.removeCallbacks(autoDone)
        root?.let { quietly { wm.removeView(it) } }
        owner?.stop()
        root = null
        owner = null
        onShare = null
        onReceiveOnly = null
    }

    /**
     * Receive Only and Share side by side; once one is pressed ([merged]) both slide to the middle
     * and become a single Cancel, as on the iPhone.
     */
    @Composable
    private fun Buttons(merged: Boolean) {
        val p by animateFloatAsState(if (merged) 1f else 0f, tween(380, easing = FastOutSlowInEasing), label = "merge")
        val cancel = stringResource(if (nobodyShared) R.string.cover_done else android.R.string.cancel)
        BoxWithConstraints(Modifier.fillMaxWidth().height(52.dp)) {
            val gap = 12.dp
            val w = (maxWidth - gap) / 2
            val mid = (maxWidth - w) / 2
            val onCancel = { close(cancelled = !finished) }
            WhitePill(
                if (merged) cancel else stringResource(R.string.cover_receive_only),
                Modifier.width(w).offset { IntOffset((mid * p).roundToPx(), 0) },
            ) { if (merged) onCancel() else onReceiveOnly?.invoke() }
            WhitePill(
                if (merged) cancel else stringResource(R.string.cover_share),
                Modifier.width(w).offset { IntOffset(((w + gap) + (mid - w - gap) * p).roundToPx(), 0) },
            ) { if (merged) onCancel() else onShare?.invoke() }
        }
    }

    @Composable
    private fun Screen(scrim: Float) {
        val me by MyCard.card.collectAsState()
        val myPoster by MyPoster.current.collectAsState()
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim))) {
            // Placed by share of the screen, as measured on an iPhone: title at 10.5 %, photo (60 % of
            // the width) from 22 %, the name well below it, the buttons ending 8 % above the bottom.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val h = maxHeight
                val w = maxWidth
                val other = theirs.takeIf { !asking }
                val card = me
                // As on the iPhone: our card flies up and blurs away, then theirs flies down into its place.
                val leave = remember { Animatable(0f) }
                val arrive = remember { Animatable(0f) }
                LaunchedEffect(other != null) {
                    if (other == null) return@LaunchedEffect
                    leave.animateTo(1f, tween(420, easing = FastOutLinearInEasing))
                    arrive.animateTo(1f, tween(520, easing = LinearOutSlowInEasing))
                }
                val travel = LocalWindowInfo.current.containerSize.height * 0.75f
                // Their Contact Poster, if they have one, fills the screen behind everything, as on the iPhone.
                other?.poster?.let { poster ->
                    PosterFace(poster, other.name, Modifier.graphicsLayer { alpha = arrive.value })
                }
                val leaving = Modifier.graphicsLayer {
                    translationY = -travel * leave.value
                    alpha = 1f - leave.value
                    val r = 40.dp.toPx() * leave.value
                    renderEffect = if (r > 0f) BlurEffect(r, r) else null
                }
                // Ours fills it until then.
                if (card != null) myPoster?.let { PosterFace(it.poster, card.fullName, leaving) }
                val titleStyle = Ios.type.headline.copy(fontSize = 20.sp)
                val titleAt = Modifier.align(Alignment.TopCenter).offset(y = h * 0.105f)
                when {
                    asking || nobodyShared -> Text(
                        stringResource(if (nobodyShared) R.string.cover_cancelled else R.string.cover_title),
                        style = titleStyle,
                        color = Ios.colors.label,
                        modifier = titleAt,
                    )
                    // Our user has answered; the iPhone's user hasn't yet.
                    chosen && !finished -> Row(
                        titleAt,
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Spinner(Ios.colors.label, 20.dp)
                        Text(stringResource(R.string.cover_waiting), style = titleStyle, color = Ios.colors.label)
                    }
                }
                @Composable
                fun Card(name: String, photo: ByteArray?, line: @Composable () -> Unit, layer: Modifier, face: Boolean = true) = Column(
                    layer.fillMaxWidth().padding(top = h * 0.22f).padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // With a poster, the poster is the face: photo and name stay laid out but unseen.
                    Column(Modifier.graphicsLayer { alpha = if (face) 1f else 0f }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(name, photo, w * 0.6f)
                        Spacer(Modifier.height(h * 0.10f))
                        BigName(name)
                    }
                    Spacer(Modifier.height(h * 0.04f))
                    line()
                    if (status.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        // Only "Connecting…" / "Waiting…" get here, so always with a spinner.
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Spinner(Ios.colors.secondaryLabel)
                            Text(status, style = Ios.type.subheadline, color = Ios.colors.secondaryLabel, textAlign = TextAlign.Center)
                        }
                    }
                }
                // Both stay laid out (one invisible), so nothing jumps mid-swap.
                if (card != null) {
                    Card(
                        card.fullName,
                        card.photo,
                        { SharedLine(ShareChoice.apply(card, leftOut), enabled = asking) { picking = true } },
                        leaving,
                        face = myPoster == null,
                    )
                }
                if (other != null) {
                    Card(
                        other.name,
                        other.card?.photo,
                        { other.card?.let { SharedLine(it, enabled = false, summary = false) {} } },
                        Modifier.graphicsLayer {
                            translationY = -travel * (1f - arrive.value)
                            alpha = arrive.value
                        },
                        face = other.poster == null,
                    )
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = h * 0.08f),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        // Their card is here and Contacts is about to open with it: nothing left to press.
                        finished && theirs != null -> Unit
                        asking || chosen -> Buttons(merged = chosen)
                        else -> Text(
                            stringResource(android.R.string.cancel),
                            style = Ios.type.body,
                            color = Ios.colors.label,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { close(cancelled = !finished) }
                                .padding(horizontal = 24.dp, vertical = 14.dp),
                        )
                    }
                }
            }
            // The panel's own dimming; tapping it closes the panel.
            AnimatedVisibility(picking, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
                        .clickable(remember { MutableInteractionSource() }, indication = null) { picking = false },
                )
            }
            AnimatedVisibility(
                picking,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                me?.let { card ->
                    SharePicker(card, leftOut) { chosen ->
                        leftOut = chosen
                        pickedHere = true
                        ShareChoice.setLeftOut(context, chosen)
                        picking = false
                    }
                }
            }
        }
    }
}

/** A poster filling the screen, darkened toward the bottom so the line and buttons over it stay readable. */
@Composable
private fun PosterFace(poster: Poster, name: String, modifier: Modifier) = Box(modifier.fillMaxSize()) {
    PosterBackdrop(poster, name)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
}

/** The name as the iPhone shows it: very large and bold, on up to two lines, smaller only if it won't fit. */
@Composable
private fun BigName(name: String) {
    BasicText(
        name,
        style = Ios.type.largeTitle.copy(
            fontWeight = FontWeight.Bold,
            color = Ios.colors.label,
            textAlign = TextAlign.Center,
            lineHeight = 1.05.em,
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 26.sp, maxFontSize = 64.sp, stepSize = 2.sp),
    )
}

/** The first number or email that will go, "+2" when more will, and the circled arrow that picks them. */
@Composable
private fun SharedLine(card: ContactCard, enabled: Boolean, summary: Boolean = true, onClick: () -> Unit) {
    val values = ShareChoice.items(card).sortedByDescending { it.isHandle }
    val first = values.firstOrNull()?.let(::shownValue) ?: return
    // Ours says what kinds go ("Phone & Email"), as the iPhone does; theirs shows their number.
    val kinds = ShareChoice.kinds(values).map { kindName(it) }
    val lineStyle = Ios.type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium)
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (summary) {
            val andMore = stringResource(R.string.cover_and_more)
            Text(
                ShareChoice.joinNames(kinds) { andMore.format(it) },
                style = lineStyle, color = Ios.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(first, style = lineStyle, color = Ios.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (values.size > 1) Text(stringResource(R.string.cover_more, values.size - 1), style = lineStyle, color = Ios.colors.tertiaryLabel)
        }
        if (enabled) CircledChevron()
    }
}

/** iOS's activity indicator: eight rounded spokes, the bright one stepping round once a second. */
@Composable
private fun Spinner(color: Color, size: Dp = 18.dp) {
    val turn by rememberInfiniteTransition(label = "spinner")
        .animateFloat(0f, SPOKES.toFloat(), infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "step")
    Canvas(Modifier.size(size)) {
        val lead = turn.toInt() % SPOKES // whole steps, not a smooth spin, as on the iPhone
        val r = this.size.minDimension / 2
        val w = r * 0.22f
        for (i in 0 until SPOKES) {
            val behind = (lead - i + SPOKES) % SPOKES
            rotate(i * 360f / SPOKES) {
                drawLine(
                    color.copy(alpha = color.alpha * (1f - behind * 0.11f)),
                    Offset(center.x, center.y - r * 0.5f),
                    Offset(center.x, center.y - r + w / 2),
                    w,
                    StrokeCap.Round,
                )
            }
        }
    }
}

private const val SPOKES = 8

@Composable
private fun CircledChevron() {
    val c = Ios.colors.secondaryLabel
    // A filled disc with the chevron cut out of it, as on the iPhone.
    Canvas(Modifier.size(18.dp).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val w = 1.8.dp.toPx()
        drawCircle(c)
        val x = size.width * 0.42f
        val h = size.height * 0.2f
        drawLine(Color.Black, Offset(x, center.y - h), Offset(x + h, center.y), w, StrokeCap.Round, blendMode = BlendMode.Clear)
        drawLine(Color.Black, Offset(x + h, center.y), Offset(x, center.y + h), w, StrokeCap.Round, blendMode = BlendMode.Clear)
    }
}

/** iOS's white capsule button, black text. */
@Composable
private fun WhitePill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(50)).background(Color.White).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Ios.type.body.copy(fontWeight = FontWeight.Medium), color = Color.Black)
    }
}

/**
 * "Information to Share": a row for each of your numbers and emails, ticked when it will go.
 * At least one has to stay ticked. Save keeps the choice for later swaps too.
 */
@Composable
private fun SharePicker(card: ContactCard, leftOut: Set<String>, onSave: (Set<String>) -> Unit) {
    var out by remember(leftOut) { mutableStateOf(leftOut) }
    // The same list the swap sends from: what's ticked here is exactly what goes.
    val rows = ShareChoice.items(card)
    val canSave = rows.any { it.isHandle && it.key !in out }
    SheetColors {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.7f)
                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                .background(Ios.colors.groupedBackground)
                // Taps on the panel stay in it.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding(),
        ) {
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
                Text(
                    stringResource(R.string.cover_info_title),
                    style = Ios.type.headline,
                    color = Ios.colors.label,
                    modifier = Modifier.align(Alignment.Center),
                )
                Box(
                    Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(50))
                        .background(if (canSave) Ios.colors.tint else Ios.colors.fill)
                        .clickable(enabled = canSave, role = Role.Button) { onSave(out) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                ) {
                    Text(stringResource(R.string.cover_save), style = Ios.type.headline, color = if (canSave) Ios.colors.onTint else Ios.colors.tertiaryLabel)
                }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) {
                Section {
                    rows.forEachIndexed { i, item ->
                        val chosen = item.key !in out
                        SectionRow(
                            onClick = { out = if (chosen) out + item.key else out - item.key },
                            divider = i < rows.lastIndex,
                            dividerInset = 54.dp,
                        ) {
                            CheckCircle(chosen)
                            Column(Modifier.weight(1f)) {
                                Text(itemLabel(item), style = Ios.type.footnote, color = Ios.colors.secondaryLabel)
                                Text(shownValue(item), style = Ios.type.body, color = Ios.colors.label, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The small line above an item in the picker: what kind of thing it is ("phone", "email"), as on
 * the iPhone, not its label on the card ("home", "mobile"). Socials show the service.
 */
@Composable
private fun itemLabel(item: ShareChoice.Item): String = when (item.kind) {
    ShareChoice.Kind.PHONE -> stringResource(R.string.share_phone)
    ShareChoice.Kind.EMAIL -> stringResource(R.string.share_email)
    ShareChoice.Kind.URL -> stringResource(R.string.share_url)
    ShareChoice.Kind.ADDRESS -> stringResource(R.string.share_address)
    ShareChoice.Kind.BIRTHDAY -> stringResource(R.string.share_birthday)
    ShareChoice.Kind.WORK -> stringResource(R.string.share_job)
    ShareChoice.Kind.NOTE -> stringResource(R.string.share_notes)
    ShareChoice.Kind.SOCIAL -> SocialService.title(item.service.orEmpty())
}

/** A kind as the summary line names it: "Phone", "Email", … */
@Composable
private fun kindName(kind: ShareChoice.Kind): String = stringResource(
    when (kind) {
        ShareChoice.Kind.PHONE -> R.string.kind_phone
        ShareChoice.Kind.EMAIL -> R.string.kind_email
        ShareChoice.Kind.URL -> R.string.kind_url
        ShareChoice.Kind.ADDRESS -> R.string.kind_address
        ShareChoice.Kind.SOCIAL -> R.string.kind_social
        ShareChoice.Kind.BIRTHDAY -> R.string.kind_birthday
        ShareChoice.Kind.WORK -> R.string.kind_company
        ShareChoice.Kind.NOTE -> R.string.kind_notes
    },
)

/** An item's value as the editor shows it: numbers formatted, dates written out. */
private fun shownValue(item: ShareChoice.Item): String = when (item.kind) {
    ShareChoice.Kind.PHONE -> PhoneFormat.display(item.value)
    ShareChoice.Kind.BIRTHDAY -> runCatching { formatBirthday(java.time.LocalDate.parse(item.value)) }.getOrDefault(item.value)
    else -> item.value
}

/** Catches Back for the overlay, which has no activity to send it to. Built in code, never inflated. */
@SuppressLint("ViewConstructor")
private class BackKeyFrame(context: Context, private val onBack: () -> Unit) : FrameLayout(context) {
    init {
        isFocusableInTouchMode = true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/** Compose needs a lifecycle and saved state even outside an activity. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}
