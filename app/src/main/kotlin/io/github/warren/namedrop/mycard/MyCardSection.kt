package io.github.warren.namedrop.mycard

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.annotation.StringRes
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.SheetState
import androidx.compose.runtime.key
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.ui.text.style.TextAlign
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
import io.github.warren.namedrop.ui.Avatar
import io.github.warren.namedrop.ui.PencilIcon
import io.github.warren.namedrop.ui.EditCircle
import io.github.warren.namedrop.ui.RowTextField
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.SheetBar
import io.github.warren.namedrop.ui.PillButton
import io.github.warren.namedrop.ui.theme.Ios
import io.github.warren.namedrop.ui.theme.SheetColors
import androidx.compose.foundation.layout.statusBarsPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Your card": shows the card we send; tapping it opens the editor in a sheet over the screen, the
 * way iOS Contacts does. (Sharing a contact into the app from elsewhere also sets it; see
 * [ImportCardActivity].)
 */
@Composable
fun MyCardSection(onSave: (ContactCard) -> Unit, startTyping: Boolean = false, showTitle: Boolean = true) {
    val card by MyCard.card.collectAsState()
    var editing by rememberSaveable { mutableStateOf(startTyping) }
    val current = card

    Section(header = if (showTitle) stringResource(R.string.mycard_title) else null) {
        SectionRow(onClick = { editing = true }) {
            if (current == null) {
                Text(stringResource(R.string.mycard_type), style = Ios.type.body, color = Ios.colors.tint)
            } else {
                Avatar(current.fullName, current.photo, 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(current.fullName, style = Ios.type.headline, color = Ios.colors.label)
                    Text(
                        current.usablePhones.firstOrNull()?.value?.let(PhoneFormat::display) ?: current.usableEmails.firstOrNull()?.value.orEmpty(),
                        style = Ios.type.subheadline,
                        color = Ios.colors.secondaryLabel,
                    )
                }
                PencilIcon()
            }
        }
    }
    if (editing) {
        CardSheet(
            current,
            onSave = { onSave(it); editing = false },
            onClose = { editing = false },
        )
    }
}

/**
 * The editor in an iOS-style sheet: Cancel, the title and Save along the top, the form below. An
 * import's review comes up as a second sheet over it, as iOS does for a task within a task.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardSheet(current: ContactCard?, onSave: (ContactCard) -> Unit, onClose: () -> Unit) {
    val sheet = rememberIosSheetState()
    val scope = rememberCoroutineScope()
    val state = remember { CardEditorState(current) }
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
    SheetColors {
        IosSheet(sheet, onDismissRequest = onClose) {
            val built = state.build()
            SheetBar(
                title = stringResource(R.string.mycard_edit_title),
                cancel = stringResource(R.string.mycard_cancel),
                onCancel = { sheet.closeThen(scope, onClose) },
                confirm = stringResource(R.string.mycard_save),
                confirmEnabled = built.isComplete,
                onConfirm = { sheet.closeThen(scope) { onSave(built) } },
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

/** Hidden or full height: no half-open stop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberIosSheetState() = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

/** Slides the sheet away first, then acts, so it doesn't vanish in one frame. */
@OptIn(ExperimentalMaterial3Api::class)
private fun SheetState.closeThen(scope: CoroutineScope, then: () -> Unit) {
    scope.launch { hide() }.invokeOnCompletion { then() }
}

/**
 * A sheet like iOS's: rounded top, a small grabber, and a strip of the dimmed screen above it.
 * A sheet over another sits [topGap] lower, so the one behind peeks out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IosSheet(state: SheetState, onDismissRequest: () -> Unit, topGap: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = state,
        modifier = Modifier.statusBarsPadding().padding(top = topGap),
        containerColor = Ios.colors.groupedBackground,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        dragHandle = {
            Box(
                Modifier.padding(top = 6.dp).size(width = 36.dp, height = 5.dp)
                    .background(Ios.colors.tertiaryLabel, RoundedCornerShape(50)),
            )
        },
        content = content,
    )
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

/**
 * The fields iOS keeps behind "add field", in the order its menu lists them. Each shows in the name
 * section once it has a value or is added.
 */
enum class Extra(@StringRes val title: Int) {
    PREFIX(R.string.field_prefix),
    PHONETIC_FIRST(R.string.field_phonetic_first),
    MIDDLE(R.string.field_middle),
    PHONETIC_MIDDLE(R.string.field_phonetic_middle),
    PHONETIC_LAST(R.string.field_phonetic_last),
    MAIDEN(R.string.field_maiden),
    SUFFIX(R.string.field_suffix),
    NICKNAME(R.string.field_nickname),
    JOB_TITLE(R.string.mycard_job_title),
    DEPARTMENT(R.string.field_department),
    PHONETIC_COMPANY(R.string.field_phonetic_company),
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
    private val extraFields = mapOf(
        Extra.PREFIX to initial?.prefix, Extra.PHONETIC_FIRST to initial?.phoneticFirst, Extra.MIDDLE to initial?.middleName,
        Extra.PHONETIC_MIDDLE to initial?.phoneticMiddle, Extra.PHONETIC_LAST to initial?.phoneticLast,
        Extra.MAIDEN to initial?.maidenName, Extra.SUFFIX to initial?.suffix, Extra.NICKNAME to initial?.nickname,
        Extra.JOB_TITLE to initial?.jobTitle, Extra.DEPARTMENT to initial?.department, Extra.PHONETIC_COMPANY to initial?.phoneticCompany,
    ).mapValues { (_, v) -> TextFieldState(v.orEmpty()) }

    fun field(e: Extra): TextFieldState = extraFields.getValue(e)

    /** The "add field" fields on show: the ones with a value, then any added. */
    val extras = mutableStateListOf<Extra>().apply { addAll(Extra.entries.filter { field(it).text.isNotBlank() }) }

    fun show(e: Extra) {
        if (e !in extras) extras += e
    }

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

    fun build(): ContactCard {
        fun text(t: TextFieldState) = t.text.toString().trim()
        fun extra(e: Extra) = text(field(e))
        fun List<Entry>.built() = map { ContactCard.Labeled(it.label, text(it.text)) }.filter { it.value.isNotEmpty() }
        fun List<SocialEntry>.built() = map { ContactCard.Social(it.service, text(it.user).removePrefix("@")) }.filter { it.user.isNotEmpty() }
        return ContactCard(
            firstName = text(first),
            lastName = text(last),
            company = text(company),
            jobTitle = extra(Extra.JOB_TITLE),
            phones = phones.built(),
            emails = emails.built(),
            urls = urls.built(),
            addresses = addresses.map { it.build() }.filterNot { it.isEmpty },
            socials = socials.built(),
            birthday = birthday,
            note = text(note),
            photo = photo,
            prefix = extra(Extra.PREFIX),
            middleName = extra(Extra.MIDDLE),
            suffix = extra(Extra.SUFFIX),
            nickname = extra(Extra.NICKNAME),
            maidenName = extra(Extra.MAIDEN),
            phoneticFirst = extra(Extra.PHONETIC_FIRST),
            phoneticMiddle = extra(Extra.PHONETIC_MIDDLE),
            phoneticLast = extra(Extra.PHONETIC_LAST),
            phoneticCompany = extra(Extra.PHONETIC_COMPANY),
            department = extra(Extra.DEPARTMENT),
        )
    }
}

private val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)

/**
 * One button below the form, under a line that sets it apart from the card, for filling the form
 * from the phone; its menu holds the two sources.
 */
@Composable
private fun ImportButton(imports: Imports, onExport: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var buttonWidth by remember { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(0.5.dp).background(Ios.colors.separator))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box {
            PillButton(
                stringResource(R.string.mycard_import_card), onClick = { open = true }, filled = false,
                modifier = Modifier.onSizeChanged { buttonWidth = it.width },
            )
            // As wide as the button, so the menu sits centred over it rather than off to one side.
            DropdownMenu(
                expanded = open, onDismissRequest = { open = false },
                modifier = Modifier.width(with(LocalDensity.current) { buttonWidth.toDp() }),
            ) {
                DropdownMenuItem(text = { Text(stringResource(R.string.mycard_my_info)) }, onClick = { open = false; imports.myInfo() })
                DropdownMenuItem(text = { Text(stringResource(R.string.mycard_import)) }, onClick = { open = false; imports.contact() })
            }
        }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PillButton(stringResource(R.string.mycard_export_card), onClick = onExport, filled = false)
        }
    }
}

@Composable
private fun CardEditor(state: CardEditorState, imports: Imports) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        PhotoPicker(state)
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
        AddFieldRow(state)
        // Act on the whole card, so they sit below the fields rather than among them.
        val context = LocalContext.current
        ImportButton(imports) { ExportCard.share(context, state.build()) }
    }
}

/** First, last and company, with any "add field" fields where iOS puts them. */
@Composable
private fun NameSection(state: CardEditorState) {
    val shown = state.extras
    val rows = buildList {
        fun extra(e: Extra) {
            if (e in shown) add(state.field(e) to e.title)
        }
        extra(Extra.PREFIX)
        add(state.first to R.string.mycard_first)
        extra(Extra.PHONETIC_FIRST)
        extra(Extra.MIDDLE)
        extra(Extra.PHONETIC_MIDDLE)
        add(state.last to R.string.mycard_last)
        extra(Extra.PHONETIC_LAST)
        extra(Extra.MAIDEN)
        extra(Extra.SUFFIX)
        extra(Extra.NICKNAME)
        add(state.company to R.string.mycard_company)
        extra(Extra.PHONETIC_COMPANY)
        extra(Extra.JOB_TITLE)
        extra(Extra.DEPARTMENT)
    }
    Section {
        rows.forEachIndexed { i, (field, placeholder) ->
            SectionRow(divider = i < rows.lastIndex) { RowTextField(field, stringResource(placeholder), keyboardOptions = words) }
        }
    }
}

/** "add field": a menu of the fields not on show yet. */
@Composable
private fun AddFieldRow(state: CardEditorState) {
    val hidden = Extra.entries.filter { it !in state.extras }
    if (hidden.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Section {
        Box {
            AddRow(stringResource(R.string.mycard_add_field)) { open = true }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (e in hidden) {
                    DropdownMenuItem(text = { Text(stringResource(e.title)) }, onClick = { state.show(e); open = false })
                }
            }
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
                customText = stringResource(R.string.mycard_custom_service),
                customTitle = stringResource(R.string.mycard_custom_service_title),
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
private fun PhotoPicker(state: CardEditorState) {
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
                scope.launch {
                    val jpeg = withContext(Dispatchers.Default) { Photos.jpeg(bitmap, crop) }
                    state.photo = jpeg
                    AppLog.i("photo set (${jpeg.size} B)")
                }
            },
            onCancel = { cropping = null },
        )
    }
    val open = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(state.build().fullName, state.photo, 120.dp, Modifier.clickable(onClick = open))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(
                stringResource(if (state.photo == null) R.string.mycard_add_photo else R.string.mycard_edit_photo),
                style = Ios.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = Ios.colors.tint,
                modifier = Modifier.clickable(onClick = open),
            )
            if (state.photo != null) {
                Text(
                    stringResource(R.string.mycard_remove_photo),
                    style = Ios.type.subheadline,
                    color = Ios.colors.destructive,
                    modifier = Modifier.clickable { state.photo = null },
                )
            }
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
    phone: Boolean = false,
) = Section {
    // Phone numbers format as you type, like iPhone Contacts, where the phone's region uses that style.
    val formats = phone && PhoneFormat.enabled()
    // A row added with "add …" gets the cursor, as on the iPhone.
    var added by remember { mutableStateOf<CardEditorState.Entry?>(null) }
    for (entry in entries.toList()) {
        SectionRow(divider = true, dividerInset = 50.dp) {
            RemoveButton { entries.remove(entry) }
            LabelMenu(entry.label, labels) { entry.label = it }
            val focus = remember { FocusRequester() }
            RowTextField(
                entry.text, placeholder, Modifier.weight(1f).focusRequester(focus), keyboardOptions = keyboard,
                inputTransformation = if (formats) PhoneFormat.input else null,
                outputTransformation = if (formats) PhoneFormat.output else null,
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
    customText = stringResource(R.string.mycard_custom_label),
    customTitle = stringResource(R.string.mycard_custom_label_title),
) { onPick(Label(it)) }

/**
 * The tinted label at the start of a row ("mobile ›"): a menu of [options], a custom entry, and
 * [current] at the top when it's a custom one, as in iOS Contacts.
 */
@Composable
private fun ChoiceMenu(current: String, options: List<String>, customText: String, customTitle: String, onPick: (String) -> Unit) {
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
            DropdownMenuItem(text = { Text(customText, color = Ios.colors.tint) }, onClick = { open = false; custom = true })
        }
    }
    if (custom) {
        CustomTextDialog(customTitle, onDone = { onPick(it); custom = false }, onDismiss = { custom = false })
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
