package io.github.warren.namedrop.setup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.warren.namedrop.R
import io.github.warren.namedrop.ui.Callout
import io.github.warren.namedrop.ui.IosSheet
import io.github.warren.namedrop.ui.PillButton
import io.github.warren.namedrop.ui.PlainButton
import io.github.warren.namedrop.ui.ScreenMargin
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.Symbol
import io.github.warren.namedrop.ui.rememberIosSheetState
import io.github.warren.namedrop.ui.theme.Ios
import io.github.warren.namedrop.ui.theme.SheetColors

/** The setup's pages, in order; a dot at the bottom for each. */
enum class SetupStep { WELCOME, OVERLAY, LINK }

/** One page at a time, as little text as possible. The pages slide sideways; the dots stay put. */
@Composable
fun SetupScreen(
    step: SetupStep,
    slideMs: Int,
    linkCommand: String,
    /** The apps whose ids are in the command: more than one, and it says why. */
    linkApps: List<ListedApp>,
    /** This phone seems to lack the AirDrop link: say so before anyone does the setup. */
    @StringRes warning: Int?,
    onStart: () -> Unit,
    onGrantOverlay: () -> Unit,
    onShareCommand: () -> Unit,
    onCopy: (String) -> Unit,
    /** Opens one of Android's own settings screens, by its intent action. */
    onOpenSettings: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        AnimatedContent(
            step,
            Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { sideways(forward = targetState > initialState, slideMs) },
            label = "setup page",
        ) { page ->
            when (page) {
                SetupStep.WELCOME -> Page(stringResource(R.string.setup_start), onStart) {
                    Middle(warning) {
                        AppIcon()
                        Spacer(Modifier.height(28.dp))
                        Title(stringResource(R.string.setup_welcome), Modifier.padding(horizontal = 32.dp))
                    }
                }
                SetupStep.OVERLAY -> Column(Modifier.fillMaxSize()) {
                    Middle(warning) {
                        Title(stringResource(R.string.setup_overlay), Modifier.padding(horizontal = 32.dp))
                        Why(R.string.setup_why_overlay)
                        Section(Modifier.padding(top = 16.dp)) { Steps(OverlaySteps, onOpenSettings = { onGrantOverlay() }) }
                    }
                }
                SetupStep.LINK -> LinkPage(linkCommand, linkApps, warning, onShareCommand, onCopy, onOpenSettings)
            }
        }
        Dots(step.ordinal, SetupStep.entries.size)
    }
}

/** Forward: the next page comes in from the right as this one leaves to the left. Back: the other way. */
fun sideways(forward: Boolean, ms: Int) = tween<androidx.compose.ui.unit.IntOffset>(ms, easing = FastOutSlowInEasing).let { slide ->
    slideInHorizontally(slide) { if (forward) it else -it } togetherWith slideOutHorizontally(slide) { if (forward) -it else it }
}

/** A page's content above its one button. */
@Composable
private fun Page(button: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        PillButton(button, onClick, Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp))
    }
}

@Composable
private fun ColumnScope.Middle(@StringRes warning: Int?, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
        if (warning != null) Warning(warning, Modifier.padding(top = 20.dp).padding(horizontal = 32.dp), TextAlign.Center)
    }
}

/**
 * One thing to do: what, and the [code] to run for it. [copy]: what its copy button takes; without it,
 * the button shares the code. [apps]: the apps whose ids are in the code, explained if there are several.
 */
private class Todo(@param:StringRes val text: Int, val code: String? = null, val copy: String? = null, val apps: List<ListedApp> = emptyList())

private val OverlaySteps = listOf(Todo(R.string.setup_overlay_open), Todo(R.string.setup_overlay_find), Todo(R.string.setup_overlay_allow))

/** Things to do in order, numbered; for inside a [Section]. */
@Composable
private fun Steps(todos: List<Todo>, onOpenSettings: (String) -> Unit, onShare: () -> Unit = {}, onCopy: (String) -> Unit = {}) {
    todos.forEachIndexed { i, todo ->
        SectionRow(divider = i < todos.lastIndex, dividerInset = 44.dp) {
            Text("${i + 1}", style = Ios.type.headline, color = Ios.colors.tint, modifier = Modifier.size(width = 16.dp, height = 22.dp).align(Alignment.Top))
            Column(Modifier.weight(1f)) {
                MarkedText(stringResource(todo.text), onOpenSettings)
                // A computer needs the command sent to it; a terminal on this phone can paste it.
                if (todo.code != null) CodeBlock(
                    todo.code,
                    symbol = if (todo.copy != null) R.drawable.ic_copy else R.drawable.ic_share,
                    description = stringResource(if (todo.copy != null) R.string.setup_copy else R.string.setup_share),
                    onClick = { if (todo.copy != null) onCopy(todo.copy) else onShare() },
                    modifier = Modifier.padding(top = 8.dp, bottom = 3.dp),
                )
                if (todo.apps.size > 1) SeveralApps(todo.apps)
            }
        }
    }
}

@Composable
private fun LinkPage(command: String, apps: List<ListedApp>, @StringRes warning: Int?, onShare: () -> Unit, onCopy: (String) -> Unit, onOpenSettings: (String) -> Unit) {
    var onPhone by rememberSaveable { mutableStateOf(false) }
    val todos = if (!onPhone) {
        listOf(
            Todo(R.string.setup_computer_install),
            Todo(R.string.setup_dev_options),
            Todo(R.string.setup_usb_debugging),
            Todo(R.string.setup_usb_connect),
            Todo(R.string.setup_run_computer, command, apps = apps),
        )
    } else {
        listOf(
            Todo(R.string.setup_terminal_app),
            // A fresh Termux's libraries are too old for its newest adb, which then doesn't start.
            Todo(R.string.setup_terminal_upgrade, "pkg upgrade -y", "pkg upgrade -y"),
            Todo(R.string.setup_terminal_install, "pkg install -y android-tools", "pkg install -y android-tools"),
            Todo(R.string.setup_dev_options),
            Todo(R.string.setup_wireless_debugging),
            Todo(R.string.setup_terminal_split),
            // The ports are only on their screen: copy the rest, to type them after.
            Todo(R.string.setup_terminal_pair, "adb pair localhost:<<PAIRING_PORT>>", "adb pair localhost:"),
            Todo(R.string.setup_terminal_connect, "adb connect localhost:<<DEBUG_PORT>>", "adb connect localhost:"),
            Todo(R.string.setup_run, command, command, apps),
        )
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 32.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Title(stringResource(R.string.setup_link), Modifier.padding(horizontal = 24.dp), Ios.type.largeTitle.copy(fontSize = 28.sp, lineHeight = 34.sp))
        Why(R.string.setup_why_link)
        if (warning != null) Warning(warning, Modifier.padding(horizontal = 32.dp, vertical = 8.dp), TextAlign.Center)
        Routes(onPhone, { onPhone = it }, Modifier.padding(horizontal = ScreenMargin).padding(top = 16.dp))
        Section(Modifier.padding(top = 16.dp)) {
            Steps(todos, onOpenSettings, onShare, onCopy)
        }
    }
}

/** Why the command has other apps' ids in it, and a sheet with whose they are. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeveralApps(apps: List<ListedApp>) {
    var open by rememberSaveable { mutableStateOf(false) }
    Callout(stringResource(R.string.setup_several_apps), Modifier.padding(top = 8.dp, bottom = 3.dp), R.drawable.ic_info, Ios.colors.tint) {
        Text(
            stringResource(R.string.setup_see_apps),
            style = Ios.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
            color = Ios.colors.tint,
            modifier = Modifier.clickable(role = Role.Button) { open = true }.padding(vertical = 8.dp),
        )
    }
    if (open) SheetColors {
        IosSheet(rememberIosSheetState(), onDismissRequest = { open = false }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 20.dp, bottom = 32.dp)) {
                Text(stringResource(R.string.setup_apps_title), style = Ios.type.title2, color = Ios.colors.label, modifier = Modifier.padding(horizontal = 24.dp))
                Section(Modifier.padding(top = 14.dp)) {
                    apps.forEachIndexed { i, app ->
                        SectionRow(divider = i < apps.lastIndex) {
                            Column(Modifier.weight(1f)) {
                                Text(app.name ?: stringResource(R.string.setup_app_unknown), style = Ios.type.body, color = Ios.colors.label)
                                if (app.name == null) Text(stringResource(R.string.setup_app_unknown_note), style = Ios.type.footnote, color = Ios.colors.secondaryLabel)
                            }
                            Text("${app.uid}", style = Ios.type.body.copy(fontFamily = FontFamily.Monospace), color = Ios.colors.secondaryLabel)
                        }
                    }
                }
            }
        }
    }
}

/** "Why?", which opens a sheet with the reason. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Why(@StringRes reason: Int) {
    var open by rememberSaveable { mutableStateOf(false) }
    PlainButton(stringResource(R.string.setup_why), { open = true }, Modifier.padding(top = 4.dp))
    if (open) SheetColors {
        IosSheet(rememberIosSheetState(), onDismissRequest = { open = false }) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(stringResource(R.string.setup_why), style = Ios.type.title2, color = Ios.colors.label)
                Text(stringResource(reason), style = Ios.type.body, color = Ios.colors.label)
            }
        }
    }
}

/**
 * Text with our strings' marks: `code` in monospace, **bold**, and [text](address) as a link ([**text**]
 * for a bold one). An address is a web page's, which gets the symbol for leaving the app, or the
 * action of one of Android's settings screens (or [WIRELESS_DEBUGGING]), which doesn't.
 */
@Composable
private fun MarkedText(text: String, onOpenSettings: (String) -> Unit) {
    val mono = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.88.em, letterSpacing = 0.em)
    val bold = SpanStyle(fontWeight = FontWeight.SemiBold)
    val tint = Ios.colors.tint
    val codes = mutableListOf<IntRange>()
    val marked = buildAnnotatedString {
        var at = 0
        for (m in Mark.findAll(text)) {
            append(text.substring(at, m.range.first))
            val (code, strong, stars, name, address) = m.destructured
            if (code.isNotEmpty()) {
                val start = length
                withStyle(mono) { append("\u202F$code\u202F") } // thin spaces: room at the sides
                codes += start until length
            } else if (strong.isNotEmpty()) withStyle(bold) { append(strong) }
            else {
                val style = TextLinkStyles(SpanStyle(color = tint).let { if (stars.isEmpty()) it else it.merge(bold) })
                val settings = address.startsWith("android.settings.")
                val link = if (settings) LinkAnnotation.Clickable(address, style) { onOpenSettings(address) }
                else LinkAnnotation.Url(address, style)
                withLink(link) {
                    append(name)
                    if (!settings) {
                        append("\u202F") // doesn't break, so the symbol stays with its link
                        appendInlineContent(OUT)
                    }
                }
            }
            at = m.range.last + 1
        }
        append(text.substring(at))
    }
    val out = InlineTextContent(Placeholder(1.05.em, 1.05.em, PlaceholderVerticalAlign.TextCenter)) {
        Symbol(R.drawable.ic_open_external, tint, Modifier.fillMaxSize())
    }
    // A text style's own background has square corners, so the code's is drawn here.
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val background = Ios.colors.groupedBackground
    Text(
        marked,
        style = Ios.type.body,
        color = Ios.colors.label,
        inlineContent = mapOf(OUT to out),
        onTextLayout = { layout = it },
        modifier = Modifier.drawBehind {
            val laidOut = layout ?: return@drawBehind
            for (code in codes) {
                if (code.last >= laidOut.layoutInput.text.length) continue // the layout of an earlier text
                val first = laidOut.getBoundingBox(code.first)
                val last = laidOut.getBoundingBox(code.last)
                // The letters sit low in their line: a little more below evens out the room around them.
                drawRoundRect(background, first.topLeft, Size(last.right - first.left, first.height + 2.dp.toPx()), CornerRadius(6.dp.toPx()))
            }
        },
    )
}

private const val OUT = "out"

/** Stands for the Wireless Debugging screen in the texts' links: Android has no action for it. */
const val WIRELESS_DEBUGGING = "android.settings.WIRELESS_DEBUGGING"
private val Mark = Regex("""`([^`]+)`|\*\*([^*]+)\*\*|\[(\*\*)?([^]*]+)(?:\*\*)?]\(([^)]+)\)""")

/** A command in monospace on its own background, with a button in the corner to copy or share it. */
@Composable
private fun CodeBlock(code: String, @DrawableRes symbol: Int, description: String, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Ios.colors.groupedBackground)) {
        SelectionContainer {
            Text(
                code,
                style = Ios.type.subheadline.copy(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp),
                color = Ios.colors.label,
                modifier = Modifier.padding(start = 12.dp, end = 36.dp, top = 11.dp, bottom = 11.dp),
            )
        }
        Box(
            Modifier.align(Alignment.TopEnd).size(38.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Symbol(symbol, Ios.colors.tint, description = description) }
    }
}

/** Where to run the command, side by side as in iOS's segmented control: the highlight slides to the one picked. */
@Composable
private fun Routes(onPhone: Boolean, onPick: (Boolean) -> Unit, modifier: Modifier) {
    val at by animateFloatAsState(if (onPhone) 1f else 0f, tween(250, easing = FastOutSlowInEasing), label = "route")
    val dark = Ios.colors.groupedBackground.luminance() < 0.5f
    val thumb = if (dark) Color(0xFF636366) else Color.White
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(11.dp)).background(Ios.colors.fill).padding(2.dp)
            .drawBehind {
                val half = size.width / 2
                drawRoundRect(thumb, Offset(half * at, 0f), Size(half, size.height), CornerRadius(9.dp.toPx()))
            }
            .selectableGroup(),
    ) {
        Route(R.string.setup_route_computer, R.string.setup_route_computer_note, !onPhone) { onPick(false) }
        Route(R.string.setup_route_phone, null, onPhone) { onPick(true) }
    }
}

@Composable
private fun RowScope.Route(@StringRes label: Int, @StringRes note: Int?, selected: Boolean, onSelect: () -> Unit) = Column(
    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(9.dp))
        .selectable(selected, interactionSource = null, indication = null, role = Role.RadioButton, onClick = onSelect)
        .padding(horizontal = 6.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(stringResource(label), style = Ios.type.subheadline.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium), color = Ios.colors.label)
    if (note != null) Text(stringResource(note), style = Ios.type.caption, color = Ios.colors.secondaryLabel)
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier, style: TextStyle = Ios.type.largeTitle) =
    Text(text, style = style, color = Ios.colors.label, textAlign = TextAlign.Center, modifier = modifier)

@Composable
private fun Warning(@StringRes text: Int, modifier: Modifier, align: TextAlign) =
    Text(stringResource(text), style = Ios.type.body, color = Ios.colors.destructive, textAlign = align, modifier = modifier)

/** The launcher icon: the middle two thirds of the drawing, in a circle. */
@Composable
private fun AppIcon() {
    Box(
        // Cut to the circle as one picture: cut layer by layer, the blue shows as a thin line under the shoulders.
        Modifier.size(104.dp).graphicsLayer { shape = CircleShape; clip = true; compositingStrategy = CompositingStrategy.Offscreen }.background(Brush.verticalGradient(listOf(Color(0xFF4A86F0), Color(0xFF1E3FA6)))),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.requiredSize(156.dp))
    }
}

/** A dot per page, this one's in the tint colour. */
@Composable
private fun Dots(current: Int, count: Int) {
    val where = stringResource(R.string.setup_progress, current + 1, count)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 24.dp).clearAndSetSemantics { contentDescription = where },
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { i ->
            val color by animateColorAsState(if (i == current) Ios.colors.tint else Ios.colors.tertiaryLabel, tween(300), label = "dot")
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        }
    }
}
