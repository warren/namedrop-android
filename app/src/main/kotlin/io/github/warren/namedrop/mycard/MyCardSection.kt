package io.github.warren.namedrop.mycard

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.SheetState
import androidx.compose.runtime.key
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.R
import io.github.warren.namedrop.mycard.ContactCard.Label
import io.github.warren.namedrop.poster.rememberPosterImage
import io.github.warren.namedrop.ui.Callout
import io.github.warren.namedrop.ui.IosSheet
import io.github.warren.namedrop.ui.Avatar
import io.github.warren.namedrop.ui.PencilIcon
import io.github.warren.namedrop.ui.EditCircle
import io.github.warren.namedrop.ui.RowTextField
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.PillButton
import io.github.warren.namedrop.ui.ScreenMargin
import io.github.warren.namedrop.ui.rememberIosSheetState
import io.github.warren.namedrop.ui.theme.Ios
import io.github.warren.namedrop.ui.theme.SheetColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Your card": shows the card we send; tapping it opens the editor in a sheet over the screen.
 */
@Composable
fun MyCardSection(onSave: (ContactCard) -> Unit) {
    val card by MyCard.card.collectAsState()
    var editing by rememberSaveable { mutableStateOf(false) }
    val current = card

    if (current == null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Callout(stringResource(R.string.mycard_not_set), Modifier.padding(horizontal = ScreenMargin))
            Section {
                SectionRow(onClick = { editing = true }) {
                    Text(stringResource(R.string.mycard_set), style = Ios.type.body, color = Ios.colors.tint)
                }
            }
        }
    } else {
        Section(header = stringResource(R.string.mycard_title)) {
            SectionRow(onClick = { editing = true }) {
                Avatar(current.fullName, current.photo, 44.dp)
                Column(Modifier.weight(1f)) {
                    val title = current.fullName.ifEmpty { current.company.trim() }
                    if (title.isNotEmpty()) {
                        Text(title, style = Ios.type.headline, color = Ios.colors.label)
                    } else {
                        Text(stringResource(R.string.mycard_no_name), style = Ios.type.headline, color = Ios.colors.label.copy(alpha = 0.7f))
                    }
                    val line = current.usablePhones.firstOrNull()?.value?.let(PhoneFormat::display) ?: current.usableEmails.firstOrNull()?.value
                    if (line != null) Text(line, style = Ios.type.subheadline, color = Ios.colors.secondaryLabel)
                }
                PencilIcon()
            }
        }
    }
    if (editing) {
        CardSheet(
            current,
            onSave = onSave,
            onClose = { editing = false },
        )
    }
}

/**
 * The editor in an iOS-style sheet. It has no buttons: the card is saved as it's typed, and pulling
 * the sheet down (or Back) closes it. Closing it with nothing on the card takes the card away. An
 * import's review comes up as a second sheet over it, as iOS does for a task within a task.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardSheet(current: ContactCard?, onSave: (ContactCard) -> Unit, onClose: () -> Unit) {
    val sheet = rememberIosSheetState()
    val scope = rememberCoroutineScope()
    val state = remember { CardEditorState(current) }
    var saved by remember { mutableStateOf(state.build()) }
    fun saveNow() {
        val built = state.build()
        // Nothing on it: not a card yet, or its only field is being retyped, so the last one stays.
        if (!built.isBlank && built != saved) {
            saved = built
            onSave(built)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.build() }.collectLatest {
            delay(SAVE_AFTER_MS)
            saveNow()
        }
    }
    // Also at once when something comes over the app, such as a swap.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { saveNow() }
    // A chosen poster is saved on its own, perhaps after this sheet was closed and opened again.
    val savedPoster by MyPoster.current.collectAsState()
    LaunchedEffect(savedPoster) { state.poster = savedPoster }
    // An import waiting for review: what it has, each value to tick or not.
    var review by remember { mutableStateOf<Review?>(null) }
    val context = LocalContext.current
    val nothingNew = stringResource(R.string.review_nothing_new)
    val imports = rememberImports { incoming, source ->
        val items = ImportDiff.items(state.build(), incoming)
        if (items.all { it.status == Status.SAME }) {
            Toast.makeText(context, nothingNew, Toast.LENGTH_SHORT).show()
        } else {
            review = Review(incoming, source, items)
        }
    }
    fun close() {
        if (state.build().isBlank && state.poster == null) {
            if (current != null) MyCard.remove(context)
        } else {
            saveNow()
        }
        onClose()
    }
    SheetColors {
        IosSheet(sheet, onDismissRequest = ::close) {
            Text(
                stringResource(R.string.mycard_edit_title),
                style = Ios.type.headline,
                color = Ios.colors.label,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            )
            Column(
                Modifier.verticalScroll(rememberScrollState()).imePadding().padding(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CardEditor(state, imports)
            }
        }
        review?.let { pending ->
            // A fresh sheet state each review, so each one slides up from the bottom.
            key(pending) {
                val reviewSheet = rememberIosSheetState()
                // Cancel, Back and a swipe down leave the form as it was; Add fills it in.
                IosSheet(reviewSheet, onDismissRequest = { review = null }, topGap = 24.dp) {
                    ImportReview(
                        pending.incoming, pending.source, pending.items,
                        onCancel = { reviewSheet.closeThen(scope) { review = null } },
                        onAdd = {
                            reviewSheet.closeThen(scope) {
                                pending.items.forEach { it.applyTo(state) }
                                AppLog.i("import: added ${pending.items.count { it.take }} of ${pending.items.size}")
                                review = null
                            }
                        },
                    )
                }
            }
        }
    }
}

/** The card is saved once typing pauses this long. */
private const val SAVE_AFTER_MS = 400L

/** Slides the sheet away first, then acts, so it doesn't vanish in one frame. */
@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.closeThen(scope: CoroutineScope, then: () -> Unit) {
    scope.launch { hide() }.invokeOnCompletion { then() }
}

/** The two ways to fill the form from what's already on the phone. */
private class Imports(val myInfo: () -> Unit, val contact: () -> Unit)

/** An import on its way into the form: the card read, where from, and the review's rows. */
private class Review(val incoming: ContactCard, val source: ImportSource, val items: List<ImportItem>)

/**
 * "Import from My Info" reads the phone's owner profile (Contacts' "Your info" card); "Import from Contacts"
 * opens the system contact picker. READ_CONTACTS is asked for only when needed: always for My Info,
 * and for a picked contact only if this phone won't hand it over without it.
 */
@Composable
private fun rememberImports(onCard: (ContactCard, ImportSource) -> Unit): Imports {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.mycard_contact_failed)
    val noInfo = stringResource(R.string.mycard_no_info)
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) } // what to do once the permission is granted
    lateinit var ask: ManagedActivityResultLauncher<String, Boolean>
    fun allowed() = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun readContact(contact: Uri): Unit = scope.launch {
        withContext(Dispatchers.IO) { runCatching { ContactImport.read(context, contact) } }
            .onSuccess { onCard(it, ImportSource.CONTACTS); AppLog.i("read a contact for review") }
            .onFailure {
                if (it is SecurityException && !allowed()) {
                    waiting = { readContact(contact) }
                    ask.launch(Manifest.permission.READ_CONTACTS)
                } else {
                    AppLog.e("couldn't import the contact", it)
                    Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
                }
            }
    }.let { }

    fun readMyInfo(): Unit = scope.launch {
        withContext(Dispatchers.IO) { runCatching { ContactImport.readProfile(context) } }
            .onSuccess { card ->
                if (card != null) {
                    onCard(card, ImportSource.MY_INFO); AppLog.i("read My Info for review")
                } else {
                    Toast.makeText(context, noInfo, Toast.LENGTH_LONG).show()
                }
            }
            .onFailure { AppLog.e("couldn't read My Info", it); Toast.makeText(context, failed, Toast.LENGTH_LONG).show() }
    }.let { }

    ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val then = waiting
        waiting = null
        if (granted) then?.invoke()
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { contact -> contact?.let(::readContact) }
    return Imports(
        myInfo = {
            if (allowed()) {
                readMyInfo()
            } else {
                waiting = ::readMyInfo
                ask.launch(Manifest.permission.READ_CONTACTS)
            }
        },
        contact = { pick.launch(null) },
    )
}

/** The editor's working copy; [build] turns it back into a card (empty rows dropped). */
@Stable
class CardEditorState(initial: ContactCard?) {
    class Entry(label: Label, value: String) {
        var label by mutableStateOf(label)
        val text = TextFieldState(value)
    }

    class AddressEntry(label: Label, a: ContactCard.Address? = null) {
        var label by mutableStateOf(label)
        val street = TextFieldState(a?.street.orEmpty())
        val city = TextFieldState(a?.city.orEmpty())
        val region = TextFieldState(a?.region.orEmpty())
        val postcode = TextFieldState(a?.postcode.orEmpty())
        val country = TextFieldState(a?.country.orEmpty())

        fun build() = ContactCard.Address(
            street.text.toString().trim(), city.text.toString().trim(), region.text.toString().trim(),
            postcode.text.toString().trim(), country.text.toString().trim(), label,
        )
    }

    /** A social profile. */
    class SocialEntry(service: String, user: String) {
        var service by mutableStateOf(service)
        val user = TextFieldState(user)
    }

    val first = TextFieldState(initial?.firstName.orEmpty())
    val last = TextFieldState(initial?.lastName.orEmpty())
    val company = TextFieldState(initial?.company.orEmpty())
    // A new card opens with one phone and one email row, so typing starts at once.
    val phones = mutableStateListOf<Entry>().apply {
        addAll(initial?.phones?.map { Entry(it.label, PhoneFormat.editable(it.value)) } ?: listOf(Entry(Label.MOBILE, "")))
    }
    val emails = mutableStateListOf<Entry>().apply {
        addAll(initial?.emails?.map { Entry(it.label, it.value) } ?: listOf(Entry(Label.HOME, "")))
    }
    val urls = mutableStateListOf<Entry>().apply { addAll(initial?.urls?.map { Entry(it.label, it.value) }.orEmpty()) }
    val addresses = mutableStateListOf<AddressEntry>().apply { addAll(initial?.addresses?.map { AddressEntry(it.label, it) }.orEmpty()) }
    var birthday by mutableStateOf(initial?.birthday)
    val socials = mutableStateListOf<SocialEntry>().apply { addAll(initial?.socials?.map { SocialEntry(it.service, it.user) }.orEmpty()) }
    val note = TextFieldState(initial?.note.orEmpty())
    var photo by mutableStateOf(initial?.photo)
    var poster by mutableStateOf(MyPoster.current.value)
    /** A poster is being made; it saves itself when it's done. */
    var makingPoster by mutableStateOf(false)

    fun build(): ContactCard {
        fun text(t: TextFieldState) = t.text.toString().trim()
        fun List<Entry>.built() = map { ContactCard.Labeled(it.label, text(it.text)) }.filter { it.value.isNotEmpty() }
        fun List<SocialEntry>.built() = map { ContactCard.Social(it.service, text(it.user).removePrefix("@")) }.filter { it.user.isNotEmpty() }
        return ContactCard(
            firstName = text(first),
            lastName = text(last),
            company = text(company),
            phones = phones.built(),
            emails = emails.built(),
            urls = urls.built(),
            addresses = addresses.map { it.build() }.filterNot { it.isEmpty },
            socials = socials.built(),
            birthday = birthday,
            note = text(note),
            photo = photo,
        )
    }
}

private val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)

/**
 * One button below the form, under a line that sets it apart from the card, for filling the form
 * from the phone; its menu holds the two sources.
 */
@Composable
private fun ImportButton(imports: Imports, onExportToContacts: (() -> Unit)?, onExportToOther: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(0.5.dp).background(Ios.colors.separator))
        MenuPill(
            stringResource(R.string.mycard_import_card),
            stringResource(R.string.mycard_my_info) to imports.myInfo,
            stringResource(R.string.mycard_import) to imports.contact,
        )
        MenuPill(
            stringResource(R.string.mycard_export_card),
            *listOfNotNull(
                onExportToContacts?.let { stringResource(R.string.mycard_export_contacts) to it },
                stringResource(R.string.mycard_export_other) to onExportToOther,
            ).toTypedArray(),
        )
    }
}

/** A pill button that opens a menu of [items] centred over it. */
@Composable
private fun MenuPill(text: String, vararg items: Pair<String, () -> Unit>) {
    var open by remember { mutableStateOf(false) }
    var buttonWidth by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box {
            PillButton(text, onClick = { open = true }, filled = false, modifier = Modifier.onSizeChanged { buttonWidth = it.width })
            // As wide as the button, so the menu sits centred over it rather than off to one side.
            DropdownMenu(
                expanded = open, onDismissRequest = { open = false },
                modifier = Modifier.width(with(LocalDensity.current) { buttonWidth.toDp() }),
            ) {
                for ((title, action) in items) DropdownMenuItem(text = { Text(title) }, onClick = { open = false; action() })
            }
        }
    }
}

@Composable
private fun CardEditor(state: CardEditorState, imports: Imports) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            PhotoPicker(state, Modifier.weight(1f))
            PosterPicker(state, Modifier.weight(1f))
        }
        NameSection(state)
        LabeledList(
            state.phones, Label.PHONE, stringResource(R.string.mycard_add_phone), stringResource(R.string.mycard_phone),
            KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
            phone = true,
        )
        LabeledList(
            state.emails, Label.EMAIL, stringResource(R.string.mycard_add_email), stringResource(R.string.mycard_email),
            KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        LabeledList(
            state.urls, Label.URL, stringResource(R.string.mycard_add_url), stringResource(R.string.mycard_url),
            KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        AddressList(state.addresses)
        BirthdayRow(state)
        ServiceList(
            state.socials, SocialService.entries.map { it.type to it.title }, SocialService::title,
            stringResource(R.string.mycard_add_social),
        )
        Section {
            SectionRow {
                RowTextField(
                    state.note, stringResource(R.string.mycard_notes), singleLine = false,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        }
        // Act on the whole card, so they sit below the fields rather than among them.
        val context = LocalContext.current
        val toContacts = remember { ExportCard.canSaveToContacts(context) }
        ImportButton(
            imports,
            onExportToContacts = if (toContacts) ({ ExportCard.toContacts(context, state.build()) }) else null,
            onExportToOther = { ExportCard.toOtherApp(context, state.build()) },
        )
    }
}

/** First, last and company. */
@Composable
private fun NameSection(state: CardEditorState) {
    val rows = listOf(state.first to R.string.mycard_first, state.last to R.string.mycard_last, state.company to R.string.mycard_company)
    Section {
        rows.forEachIndexed { i, (field, placeholder) ->
            SectionRow(divider = i < rows.lastIndex) { RowTextField(field, stringResource(placeholder), keyboardOptions = words) }
        }
    }
}

/**
 * Social profiles: the service (a menu, with a custom one as on iOS) and the
 * username, for each; then "add …". [options] are (value, title) pairs.
 */
@Composable
private fun ServiceList(
    entries: MutableList<CardEditorState.SocialEntry>,
    options: List<Pair<String, String>>,
    titleOf: (String) -> String,
    addText: String,
) = Section {
    for (s in entries.toList()) {
        SectionRow(divider = true, dividerInset = 50.dp) {
            RemoveButton { entries.remove(s) }
            ChoiceMenu(
                current = titleOf(s.service),
                options = options.map { it.second },
            ) { title -> s.service = options.firstOrNull { it.second == title }?.first ?: title }
            RowTextField(
                s.user, stringResource(R.string.mycard_username), Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
        }
    }
    AddRow(addText) {
        // The first service not used yet.
        val used = entries.map { it.service.lowercase() }.toSet()
        entries.add(CardEditorState.SocialEntry((options.firstOrNull { it.first.lowercase() !in used } ?: options[0]).first, ""))
    }
}

@Composable
private fun PhotoPicker(state: CardEditorState, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.mycard_photo_failed)
    // The system photo picker: no storage permission, and the app sees only the photo picked.
    // The picked photo, waiting in "Move and Scale".
    var cropping by remember { mutableStateOf<Bitmap?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.Default) { runCatching { Photos.decode(context, uri) } }
                .onSuccess { cropping = it }
                .onFailure { AppLog.e("couldn't read the photo", it); Toast.makeText(context, failed, Toast.LENGTH_LONG).show() }
        }
    }
    cropping?.let { bitmap ->
        PhotoCropper(
            bitmap,
            onChoose = { crop ->
                cropping = null
                // Not cancelled when the sheet closes: a chosen photo is always saved.
                scope.launch(NonCancellable) {
                    val jpeg = withContext(Dispatchers.Default) { Photos.jpeg(bitmap, crop) }
                    state.photo = jpeg
                    MyCard.savePhoto(context, jpeg)
                    AppLog.i("photo set (${jpeg.size} B)")
                }
            },
            onCancel = { cropping = null },
        )
    }
    val open = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Picture(
        modifier,
        add = stringResource(if (state.photo == null) R.string.mycard_add_photo else R.string.mycard_edit_photo),
        onAdd = open,
        remove = stringResource(R.string.mycard_remove_photo),
        onRemove = if (state.photo != null) ({ state.photo = null; MyCard.savePhoto(context, null) }) else null,
    ) {
        val photo = remember(state.photo) {
            state.photo?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
        }
        val spot = remember { PictureSpot() }
        val view = stringResource(R.string.mycard_view_photo)
        Avatar(
            state.build().fullName, photo, PICTURE_HEIGHT,
            Modifier.pictureSpot(spot).clip(CircleShape)
                .clickable(onClickLabel = if (photo != null) view else null) { if (photo != null) spot.open = true else open() },
        )
        if (photo != null && spot.open) PictureViewer(spot, photo, aspect = 1f, corner = null, stringResource(R.string.mycard_your_photo))
    }
}

/** The photo and the poster stand side by side, equally tall. */
private val PICTURE_HEIGHT = 120.dp
private val POSTER_CORNER = 10.dp

/** A picture on the card with its links under it: add or replace, then remove if there's one. */
@Composable
private fun Picture(
    modifier: Modifier,
    add: String,
    onAdd: () -> Unit,
    remove: String,
    onRemove: (() -> Unit)?,
    picture: @Composable () -> Unit,
) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
    picture()
    Text(
        add,
        style = Ios.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
        color = Ios.colors.tint,
        modifier = Modifier.clickable(onClick = onAdd),
    )
    if (onRemove != null) {
        Text(remove, style = Ios.type.subheadline, color = Ios.colors.destructive, modifier = Modifier.clickable(onClick = onRemove))
    }
}

/** Your Contact Poster: pick a photo and place it, or remove it. Either is saved at once. */
@Composable
private fun PosterPicker(state: CardEditorState, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.mycard_photo_failed)
    fun failed(e: Throwable) {
        AppLog.e("couldn't make a poster of that photo", e)
        Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
    }
    var cropping by remember { mutableStateOf<Bitmap?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.Default) { runCatching { Photos.decodeToFill(context, uri, MyPoster.WIDTH, MyPoster.HEIGHT) } }
                .onSuccess { cropping = it }
                .onFailure(::failed)
        }
    }
    cropping?.let { bitmap ->
        PhotoCropper(
            bitmap,
            posterName = state.build().fullName,
            onChoose = { crop ->
                cropping = null
                state.makingPoster = true
                scope.launch(NonCancellable) {
                    runCatching { MyPoster.make(context, bitmap, crop) }
                        .onSuccess {
                            state.poster = it
                            MyPoster.save(context, it)
                            if (MyCard.card.value == null) MyCard.save(context, state.build()) // it goes with a card, if only an empty one
                            AppLog.i("poster set (${it.lines.length} B)")
                        }
                        .onFailure(::failed)
                    state.makingPoster = false
                }
            },
            onCancel = { cropping = null },
        )
    }
    val poster = state.poster
    val open = { if (!state.makingPoster) pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Picture(
        modifier,
        add = stringResource(if (poster == null) R.string.mycard_add_poster else R.string.mycard_edit_poster),
        onAdd = open,
        remove = stringResource(R.string.mycard_remove_poster),
        onRemove = if (poster != null && !state.makingPoster) ({ state.poster = null; MyPoster.save(context, null) }) else null,
    ) {
        val width = PICTURE_HEIGHT * MyPoster.WIDTH / MyPoster.HEIGHT
        val image = poster?.let { rememberPosterImage(it.poster, with(LocalDensity.current) { width.roundToPx() }) }
        val spot = remember { PictureSpot() }
        val canView = image != null && !state.makingPoster
        val view = stringResource(R.string.mycard_view_poster)
        Box(
            Modifier.size(width, PICTURE_HEIGHT).pictureSpot(spot).clip(RoundedCornerShape(POSTER_CORNER)).background(Ios.colors.fill)
                .clickable(onClickLabel = if (canView) view else null) { if (canView) spot.open = true else if (poster == null) open() },
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            when {
                state.makingPoster -> CircularProgressIndicator(Modifier.size(22.dp), color = Ios.colors.label, strokeWidth = 2.dp)
                poster == null -> EditCircle(add = true)
            }
        }
        if (poster != null && image != null && spot.open) {
            // The small one shows until the sharp one is ready.
            val sharp = rememberPosterImage(poster.poster, LocalWindowInfo.current.containerSize.width)
            PictureViewer(spot, sharp ?: image, MyPoster.HEIGHT.toFloat() / MyPoster.WIDTH, POSTER_CORNER, stringResource(R.string.mycard_your_poster))
        }
    }
}

/** Phone numbers, emails or websites: one row each with a label menu, then "add …". */
@Composable
private fun LabeledList(
    entries: MutableList<CardEditorState.Entry>,
    /** The labels on offer; a first entry gets the first, later ones the second. */
    labels: List<Label>,
    addText: String,
    placeholder: String,
    keyboard: KeyboardOptions,
    /** Phone numbers format as you type, like iPhone Contacts. */
    phone: Boolean = false,
) = Section {
    // A row added with "add …" gets the cursor, as on the iPhone.
    var added by remember { mutableStateOf<CardEditorState.Entry?>(null) }
    for (entry in entries.toList()) {
        SectionRow(divider = true, dividerInset = 50.dp) {
            RemoveButton { entries.remove(entry) }
            LabelMenu(entry.label, labels) { entry.label = it }
            val focus = remember { FocusRequester() }
            RowTextField(
                entry.text, placeholder, Modifier.weight(1f).focusRequester(focus), keyboardOptions = keyboard,
                inputTransformation = if (phone) PhoneFormat.input else null,
                outputTransformation = if (phone) PhoneFormat.output else null,
            )
            if (entry === added) LaunchedEffect(entry) { focus.requestFocus(); added = null }
        }
    }
    AddRow(addText) {
        CardEditorState.Entry(if (entries.isEmpty()) labels[0] else labels.getOrElse(1) { labels[0] }, "").also { entries.add(it); added = it }
    }
}

/** Addresses: a label row, then the address lines under it, for each; then "add address". */
@Composable
private fun AddressList(entries: MutableList<CardEditorState.AddressEntry>) = Section {
    for (a in entries.toList()) {
        SectionRow(divider = true, dividerInset = 50.dp) {
            RemoveButton { entries.remove(a) }
            LabelMenu(a.label, Label.ADDRESS) { a.label = it }
        }
        AddressField(a.street, R.string.mycard_street, divider = true)
        AddressField(a.city, R.string.mycard_city, divider = true)
        AddressField(a.region, R.string.mycard_region, divider = true)
        AddressField(a.postcode, R.string.mycard_postcode, divider = true, KeyboardOptions(imeAction = ImeAction.Next))
        AddressField(a.country, R.string.mycard_country, divider = true)
    }
    AddRow(stringResource(R.string.mycard_add_address)) {
        entries.add(CardEditorState.AddressEntry(if (entries.isEmpty()) Label.HOME else Label.WORK))
    }
}

@Composable
private fun LabelMenu(label: Label, labels: List<Label>, onPick: (Label) -> Unit) = ChoiceMenu(
    current = label.text,
    options = labels.map { it.text },
) { onPick(Label(it)) }

/**
 * The tinted label at the start of a row ("mobile ›"): a menu of [options], a custom entry, and
 * [current] at the top when it's a custom one, as in iOS Contacts.
 */
@Composable
private fun ChoiceMenu(current: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.width(LabelWidth).clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
            FieldLabel(current, Modifier.weight(1f, fill = false))
            Text(" ›", style = Ios.type.body, color = Ios.colors.tertiaryLabel)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val all = if (current in options) options else listOf(current) + options
            for (o in all) {
                DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.mycard_custom_label), color = Ios.colors.tint) }, onClick = { open = false; custom = true })
        }
    }
    if (custom) {
        CustomTextDialog(stringResource(R.string.mycard_custom_label_title), onDone = { onPick(it); custom = false }, onDismiss = { custom = false })
    }
}

/** Asks for one line of text: a custom label or service name. */
@Composable
private fun CustomTextDialog(title: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val text = remember { TextFieldState() }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            RowTextField(
                text, title, Modifier.focusRequester(focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
        },
        confirmButton = {
            TextButton(enabled = text.text.isNotBlank(), onClick = { onDone(text.text.toString().trim()) }) {
                Text(stringResource(R.string.mycard_done))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.mycard_cancel)) } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** A date picker dialog: [onPick] gets the chosen day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePick(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val picker = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss()
            }) { Text(stringResource(R.string.mycard_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.mycard_cancel)) } },
    ) { DatePicker(picker) }
}

/** What a label menu shows: iOS's label text, or the user's own. */
internal fun labelText(l: Label) = l.text

@Composable
private fun FieldLabel(text: String, modifier: Modifier = Modifier) = Text(text, style = Ios.type.body, color = Ios.colors.tint, modifier = modifier)

/** One column for labels, so the values line up as in iOS Contacts. */
private val LabelWidth = 96.dp

@Composable
private fun RemoveButton(onClick: () -> Unit) = EditCircle(add = false, description = stringResource(R.string.mycard_remove), onClick = onClick)

@Composable
private fun AddRow(text: String, onClick: () -> Unit) = SectionRow(onClick = onClick) {
    EditCircle(add = true)
    Text(text, style = Ios.type.body, color = Ios.colors.label)
}

@Composable
private fun AddressField(state: TextFieldState, placeholder: Int, divider: Boolean, keyboard: KeyboardOptions = words) =
    SectionRow(divider = divider, dividerInset = 50.dp) {
        // Lines up under the label, past the minus circle.
        Box(Modifier.padding(start = 22.dp))
        RowTextField(state, stringResource(placeholder), Modifier.weight(1f), keyboardOptions = keyboard)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthdayRow(state: CardEditorState) {
    var picking by remember { mutableStateOf(false) }
    Section {
        val day = state.birthday
        if (day == null) {
            AddRow(stringResource(R.string.mycard_add_birthday)) { picking = true }
        } else {
            SectionRow {
                RemoveButton { state.birthday = null }
                FieldLabel(stringResource(R.string.mycard_birthday), Modifier.width(LabelWidth))
                Text(
                    formatBirthday(day),
                    style = Ios.type.body,
                    color = Ios.colors.label,
                    modifier = Modifier.weight(1f).clickable { picking = true },
                )
            }
        }
    }
    if (picking) {
        val initial = state.birthday?.takeIf { it.year != VCard.NO_YEAR } ?: LocalDate.of(1990, 1, 1)
        DatePick(initial, onPick = { state.birthday = it; picking = false }, onDismiss = { picking = false })
    }
}

internal fun formatBirthday(d: LocalDate): String =
    if (d.year == VCard.NO_YEAR) d.format(DateTimeFormatter.ofPattern("MMMM d"))
    else d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
