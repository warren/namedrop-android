package io.github.warren.namedrop.mycard

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import io.github.warren.namedrop.ui.Chevron
import io.github.warren.namedrop.ui.EditCircle
import io.github.warren.namedrop.ui.PillButton
import io.github.warren.namedrop.ui.RowTextField
import io.github.warren.namedrop.ui.ScreenMargin
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.theme.Ios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Your card": shows the card we send, or edits it the way iOS Contacts does. (Sharing a contact
 * into the app from elsewhere also sets it; see [ImportCardActivity].)
 */
@Composable
fun MyCardSection(onSave: (ContactCard) -> Unit, startTyping: Boolean = false, showTitle: Boolean = true) {
    val card by MyCard.card.collectAsState()
    var editing by rememberSaveable { mutableStateOf(startTyping) }
    val header = if (showTitle) stringResource(R.string.mycard_title) else null
    val current = card

    when {
        editing -> {
            val state = remember { CardEditorState(current) }
            // Back cancels the edit (when there's a saved card to go back to) instead of leaving the app.
            BackHandler(enabled = current != null) { editing = false }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (header != null) SectionHeader(header)
                CardEditor(state)
                val built = state.build()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = ScreenMargin),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!startTyping || current != null) {
                        PillButton(stringResource(R.string.mycard_cancel), onClick = { editing = false }, filled = false, modifier = Modifier.weight(1f))
                    }
                    PillButton(
                        stringResource(R.string.mycard_save),
                        enabled = built.isComplete,
                        onClick = {
                            onSave(built)
                            editing = false
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        current == null -> Section(header = header) {
            SectionRow(onClick = { editing = true }) {
                Text(stringResource(R.string.mycard_type), style = Ios.type.body, color = Ios.colors.tint)
            }
        }
        else -> Section(header = header) {
            SectionRow(onClick = { editing = true }) {
                Avatar(current.fullName, current.photo, 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(current.fullName, style = Ios.type.headline, color = Ios.colors.label)
                    Text(
                        current.usablePhones.firstOrNull()?.value ?: current.usableEmails.firstOrNull()?.value.orEmpty(),
                        style = Ios.type.subheadline,
                        color = Ios.colors.secondaryLabel,
                    )
                }
                Chevron()
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) = Text(
    text,
    style = Ios.type.footnote.copy(fontWeight = FontWeight.SemiBold),
    color = Ios.colors.secondaryLabel,
    modifier = Modifier.padding(start = ScreenMargin + 16.dp),
)

/** The editor's working copy; [build] turns it back into a card (empty rows dropped). */
@Stable
class CardEditorState(initial: ContactCard?) {
    class Entry(label: Label, value: String) {
        var label by mutableStateOf(label)
        val text = TextFieldState(value)
    }

    val first = TextFieldState(initial?.firstName.orEmpty())
    val last = TextFieldState(initial?.lastName.orEmpty())
    val company = TextFieldState(initial?.company.orEmpty())
    val jobTitle = TextFieldState(initial?.jobTitle.orEmpty())
    // A new card opens with one phone and one email row, so typing starts at once.
    val phones = mutableStateListOf<Entry>().apply {
        addAll(initial?.phones?.map { Entry(it.label, it.value) } ?: listOf(Entry(Label.MOBILE, "")))
    }
    val emails = mutableStateListOf<Entry>().apply {
        addAll(initial?.emails?.map { Entry(it.label, it.value) } ?: listOf(Entry(Label.HOME, "")))
    }
    var hasUrl by mutableStateOf(initial?.url?.isNotBlank() == true)
    val url = TextFieldState(initial?.url.orEmpty())
    var hasAddress by mutableStateOf(initial?.address != null)
    val street = TextFieldState(initial?.address?.street.orEmpty())
    val city = TextFieldState(initial?.address?.city.orEmpty())
    val region = TextFieldState(initial?.address?.region.orEmpty())
    val postcode = TextFieldState(initial?.address?.postcode.orEmpty())
    val country = TextFieldState(initial?.address?.country.orEmpty())
    var birthday by mutableStateOf(initial?.birthday)
    val note = TextFieldState(initial?.note.orEmpty())
    var photo by mutableStateOf(initial?.photo)

    fun build() = ContactCard(
        firstName = first.text.toString().trim(),
        lastName = last.text.toString().trim(),
        company = company.text.toString().trim(),
        jobTitle = jobTitle.text.toString().trim(),
        phones = phones.map { ContactCard.Labeled(it.label, it.text.text.toString().trim()) }.filter { it.value.isNotEmpty() },
        emails = emails.map { ContactCard.Labeled(it.label, it.text.text.toString().trim()) }.filter { it.value.isNotEmpty() },
        url = if (hasUrl) url.text.toString().trim() else "",
        address = if (hasAddress) {
            ContactCard.Address(
                street.text.toString().trim(), city.text.toString().trim(), region.text.toString().trim(),
                postcode.text.toString().trim(), country.text.toString().trim(),
            ).takeUnless { it.isEmpty }
        } else null,
        birthday = birthday,
        note = note.text.toString().trim(),
        photo = photo,
    )
}

private val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)

@Composable
private fun CardEditor(state: CardEditorState) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        PhotoPicker(state)
        Section {
            SectionRow(divider = true) { RowTextField(state.first, stringResource(R.string.mycard_first), keyboardOptions = words) }
            SectionRow(divider = true) { RowTextField(state.last, stringResource(R.string.mycard_last), keyboardOptions = words) }
            SectionRow(divider = true) { RowTextField(state.company, stringResource(R.string.mycard_company), keyboardOptions = words) }
            SectionRow { RowTextField(state.jobTitle, stringResource(R.string.mycard_job_title), keyboardOptions = words) }
        }
        LabeledList(
            state.phones, Label.MOBILE, stringResource(R.string.mycard_add_phone), stringResource(R.string.mycard_phone),
            KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
        )
        LabeledList(
            state.emails, Label.HOME, stringResource(R.string.mycard_add_email), stringResource(R.string.mycard_email),
            KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        Section {
            if (state.hasUrl) {
                SectionRow {
                    RemoveButton { state.hasUrl = false }
                    FieldLabel(stringResource(R.string.mycard_url), Modifier.width(LabelWidth))
                    RowTextField(
                        state.url, "https://", Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    )
                }
            } else {
                AddRow(stringResource(R.string.mycard_add_url)) { state.hasUrl = true }
            }
        }
        Section {
            if (state.hasAddress) {
                SectionRow(divider = true, dividerInset = 50.dp) {
                    RemoveButton { state.hasAddress = false }
                    FieldLabel(stringResource(R.string.mycard_address))
                }
                AddressField(state.street, R.string.mycard_street, divider = true)
                AddressField(state.city, R.string.mycard_city, divider = true)
                AddressField(state.region, R.string.mycard_region, divider = true)
                AddressField(state.postcode, R.string.mycard_postcode, divider = true, KeyboardOptions(imeAction = ImeAction.Next))
                AddressField(state.country, R.string.mycard_country, divider = false)
            } else {
                AddRow(stringResource(R.string.mycard_add_address)) { state.hasAddress = true }
            }
        }
        BirthdayRow(state)
        Section {
            SectionRow {
                RowTextField(
                    state.note, stringResource(R.string.mycard_notes), singleLine = false,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        }
    }
}

@Composable
private fun PhotoPicker(state: CardEditorState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.mycard_photo_failed)
    // The system photo picker: no storage permission, and the app sees only the photo picked.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val jpeg = withContext(Dispatchers.Default) { runCatching { Photos.squareJpeg(context, uri) } }
            jpeg.onSuccess { state.photo = it; AppLog.i("photo set (${it.size} B)") }
                .onFailure { AppLog.e("couldn't read the photo", it); Toast.makeText(context, failed, Toast.LENGTH_LONG).show() }
        }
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

/** Phone numbers or emails: one row each with a label menu, then "add …". */
@Composable
private fun LabeledList(
    entries: MutableList<CardEditorState.Entry>,
    newLabel: Label,
    addText: String,
    placeholder: String,
    keyboard: KeyboardOptions,
) = Section {
    for (entry in entries.toList()) {
        SectionRow(divider = true, dividerInset = 50.dp) {
            RemoveButton { entries.remove(entry) }
            LabelMenu(entry.label) { entry.label = it }
            RowTextField(entry.text, placeholder, Modifier.weight(1f), keyboardOptions = keyboard)
        }
    }
    AddRow(addText) { entries.add(CardEditorState.Entry(if (entries.isEmpty()) newLabel else Label.WORK, "")) }
}

@Composable
private fun LabelMenu(label: Label, onPick: (Label) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.width(LabelWidth).clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
            FieldLabel(labelText(label), Modifier.weight(1f, fill = false))
            Text(" ›", style = Ios.type.body, color = Ios.colors.tertiaryLabel)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (l in Label.entries) {
                DropdownMenuItem(text = { Text(labelText(l)) }, onClick = { onPick(l); open = false })
            }
        }
    }
}

@Composable
private fun labelText(l: Label) = stringResource(
    when (l) {
        Label.MOBILE -> R.string.label_mobile
        Label.HOME -> R.string.label_home
        Label.WORK -> R.string.label_work
        Label.OTHER -> R.string.label_other
    },
)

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
        val picker = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { state.birthday = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    picking = false
                }) { Text(stringResource(R.string.mycard_ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.mycard_cancel)) } },
        ) { DatePicker(picker) }
    }
}

private fun formatBirthday(d: LocalDate): String =
    if (d.year == VCard.NO_YEAR) d.format(DateTimeFormatter.ofPattern("MMMM d"))
    else d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
