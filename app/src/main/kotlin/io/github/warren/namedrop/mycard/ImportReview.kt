package io.github.warren.namedrop.mycard

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.R
import io.github.warren.namedrop.mycard.ContactCard.Label
import io.github.warren.namedrop.ui.Avatar
import io.github.warren.namedrop.ui.CheckCircle
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.SheetBar
import io.github.warren.namedrop.ui.theme.Ios

/** What a review row shows: a line of text, or a photo. */
sealed interface Shown {
    data class Text(val text: String) : Shown
    class Photo(val jpeg: ByteArray) : Shown
}

/** The review's sections, in the form's order. */
enum class Field(@StringRes val title: Int) {
    PHOTO(R.string.review_photo),
    NAME(R.string.review_name),
    NICKNAME(R.string.field_nickname),
    MAIDEN(R.string.field_maiden),
    PHONETIC_FIRST(R.string.field_phonetic_first),
    PHONETIC_MIDDLE(R.string.field_phonetic_middle),
    PHONETIC_LAST(R.string.field_phonetic_last),
    PHONE(R.string.mycard_phone),
    EMAIL(R.string.mycard_email),
    COMPANY(R.string.mycard_company),
    PHONETIC_COMPANY(R.string.field_phonetic_company),
    JOB_TITLE(R.string.mycard_job_title),
    DEPARTMENT(R.string.field_department),
    URL(R.string.review_url),
    ADDRESS(R.string.review_address),
    BIRTHDAY(R.string.review_birthday),
    SOCIAL(R.string.review_social),
    NOTE(R.string.mycard_notes),
}

/** How one imported value compares with the form. */
enum class Status {
    /** The form has nothing there: a tick box, ticked at first. */
    NEW,
    /** The form has something else: keep it (at first) or take the import's. */
    REPLACE,
    /** Already on the card: shown greyed out, nothing to do. */
    SAME,
}

/**
 * One value from an import and what it would do to the form. Tapping Add straight away never loses
 * anything: only [Status.NEW] items start out taken.
 */
@Stable
class ImportItem(
    val field: Field,
    val current: Shown?,
    val incoming: Shown,
    /** Phones and emails: the entry's label. */
    val label: Label? = null,
    /** Social profiles: the service's name, shown where other entries show their label. */
    val service: String? = null,
    val status: Status = if (current == null) Status.NEW else Status.REPLACE,
    private val change: CardEditorState.() -> Unit = {},
) {
    var take by mutableStateOf(status == Status.NEW)

    fun applyTo(state: CardEditorState) {
        if (take) state.change()
    }
}

/** Works out what importing [incoming] could change in a form that holds [form]. */
object ImportDiff {
    /** Everything the import has, in the form's order, each marked new, replacing or already there. */
    fun items(form: ContactCard, incoming: ContactCard): List<ImportItem> = buildList {
        incoming.photo?.let { new ->
            if (form.photo?.contentEquals(new) == true) {
                add(ImportItem(Field.PHOTO, null, Shown.Photo(new), status = Status.SAME))
            } else {
                add(ImportItem(Field.PHOTO, form.photo?.let { Shown.Photo(it) }, Shown.Photo(new)) { photo = new })
            }
        }
        single(Field.NAME, form.fullName, incoming.fullName) {
            first.setTextAndPlaceCursorAtEnd(incoming.firstName.trim())
            last.setTextAndPlaceCursorAtEnd(incoming.lastName.trim())
            for ((e, v) in listOf(Extra.PREFIX to incoming.prefix, Extra.MIDDLE to incoming.middleName, Extra.SUFFIX to incoming.suffix)) {
                field(e).setTextAndPlaceCursorAtEnd(v.trim())
                if (v.isNotBlank()) show(e)
            }
        }
        extra(Field.NICKNAME, Extra.NICKNAME, form.nickname, incoming.nickname)
        extra(Field.MAIDEN, Extra.MAIDEN, form.maidenName, incoming.maidenName)
        extra(Field.PHONETIC_FIRST, Extra.PHONETIC_FIRST, form.phoneticFirst, incoming.phoneticFirst)
        extra(Field.PHONETIC_MIDDLE, Extra.PHONETIC_MIDDLE, form.phoneticMiddle, incoming.phoneticMiddle)
        extra(Field.PHONETIC_LAST, Extra.PHONETIC_LAST, form.phoneticLast, incoming.phoneticLast)
        val phones = form.phones.map { VCard.phoneDigits(it.value) }.toMutableList()
        for (p in incoming.usablePhones) {
            val digits = VCard.phoneDigits(p.value)
            if (phones.any { samePhone(it, digits) }) {
                add(ImportItem(Field.PHONE, null, Shown.Text(PhoneFormat.display(p.value)), p.label, status = Status.SAME))
                continue
            }
            phones += digits
            add(ImportItem(Field.PHONE, null, Shown.Text(PhoneFormat.display(p.value)), p.label) { addEntry(this.phones, p.label, PhoneFormat.editable(p.value.trim())) })
        }
        val emails = form.emails.map { it.value.trim().lowercase() }.toMutableSet()
        for (e in incoming.usableEmails) {
            if (!emails.add(e.value.trim().lowercase())) {
                add(ImportItem(Field.EMAIL, null, Shown.Text(e.value.trim()), e.label, status = Status.SAME))
                continue
            }
            add(ImportItem(Field.EMAIL, null, Shown.Text(e.value.trim()), e.label) { addEntry(this.emails, e.label, e.value.trim()) })
        }
        single(Field.COMPANY, form.company, incoming.company) { company.setTextAndPlaceCursorAtEnd(incoming.company.trim()) }
        extra(Field.PHONETIC_COMPANY, Extra.PHONETIC_COMPANY, form.phoneticCompany, incoming.phoneticCompany)
        extra(Field.JOB_TITLE, Extra.JOB_TITLE, form.jobTitle, incoming.jobTitle)
        extra(Field.DEPARTMENT, Extra.DEPARTMENT, form.department, incoming.department)
        val urls = form.urls.map { sameUrl(it.value) }.toMutableSet()
        for (u in incoming.urls.filter { it.value.isNotBlank() }) {
            val shown = Shown.Text(u.value.trim())
            if (!urls.add(sameUrl(u.value))) {
                add(ImportItem(Field.URL, null, shown, u.label, status = Status.SAME))
                continue
            }
            add(ImportItem(Field.URL, null, shown, u.label) { addEntry(this.urls, u.label, u.value.trim()) })
        }
        val addresses = form.addresses.map { it.oneLine().lowercase() }.toMutableSet()
        for (a in incoming.addresses.filterNot { it.isEmpty }) {
            val shown = Shown.Text(a.oneLine())
            if (!addresses.add(a.oneLine().lowercase())) {
                add(ImportItem(Field.ADDRESS, null, shown, a.label, status = Status.SAME))
                continue
            }
            add(ImportItem(Field.ADDRESS, null, shown, a.label) { this.addresses.add(CardEditorState.AddressEntry(a.label, a)) })
        }
        incoming.birthday?.let { b ->
            if (b == form.birthday) {
                add(ImportItem(Field.BIRTHDAY, null, Shown.Text(formatBirthday(b)), status = Status.SAME))
            } else {
                add(ImportItem(Field.BIRTHDAY, form.birthday?.let { Shown.Text(formatBirthday(it)) }, Shown.Text(formatBirthday(b))) { birthday = b })
            }
        }
        accounts(Field.SOCIAL, form.socials, incoming.socials, SocialService::title) { socials }
        single(Field.NOTE, form.note, incoming.note) { note.setTextAndPlaceCursorAtEnd(incoming.note.trim()) }
    }

    /** A field iOS keeps behind "add field": listed like [single], and shown in the form once taken. */
    private fun MutableList<ImportItem>.extra(field: Field, extra: Extra, now: String, new: String) =
        single(field, now, new) {
            field(extra).setTextAndPlaceCursorAtEnd(new.trim())
            show(extra)
        }

    /** Social profiles: new ones to tick, ones already on the card greyed out. */
    private fun MutableList<ImportItem>.accounts(
        field: Field,
        now: List<ContactCard.Social>,
        new: List<ContactCard.Social>,
        title: (String) -> String,
        list: CardEditorState.() -> MutableList<CardEditorState.SocialEntry>,
    ) {
        val known = now.map { it.service.lowercase() to it.user.lowercase() }.toMutableSet()
        for (s in new) {
            val shown = Shown.Text(s.user)
            if (!known.add(s.service.lowercase() to s.user.lowercase())) {
                add(ImportItem(field, null, shown, service = title(s.service), status = Status.SAME))
                continue
            }
            add(ImportItem(field, null, shown, service = title(s.service)) { list().add(CardEditorState.SocialEntry(s.service, s.user)) })
        }
    }

    /** "https://Example.com/ada/" and "example.com/ada" are the same website. */
    private fun sameUrl(u: String) = u.trim().lowercase().substringAfter("://").removePrefix("www.").trimEnd('/')

    /** A one-value field, listed when the import has a value. */
    private fun MutableList<ImportItem>.single(field: Field, now: String, new: String, change: CardEditorState.() -> Unit) {
        if (new.isBlank()) return
        if (now.trim() == new.trim()) {
            add(ImportItem(field, null, Shown.Text(new.trim()), status = Status.SAME))
        } else {
            add(ImportItem(field, now.trim().takeIf { it.isNotEmpty() }?.let { Shown.Text(it) }, Shown.Text(new.trim()), change = change))
        }
    }

    /** The same number written two ways: "+1 555 010 0100" and "555-010-0100", say. */
    internal fun samePhone(a: String, b: String): Boolean =
        a == b || (minOf(a.length, b.length) >= 7 && (a.endsWith(b) || b.endsWith(a)))

    /** Adds a phone, email or website row, dropping the form's empty starter rows first. */
    private fun addEntry(list: MutableList<CardEditorState.Entry>, label: Label, value: String) {
        list.removeAll { it.text.text.isBlank() }
        list.add(CardEditorState.Entry(label, value))
    }
}

/** Where an import came from; the review's title says so. */
enum class ImportSource(@StringRes val title: Int) {
    MY_INFO(R.string.review_from_my_info),
    CONTACTS(R.string.review_from_contacts),
}

/**
 * The review: everything the import has, grouped like the form. New values can be ticked,
 * different ones chosen between, and ones already on the card are greyed out.
 */
@Composable
fun ImportReview(incoming: ContactCard, source: ImportSource, items: List<ImportItem>, onCancel: () -> Unit, onAdd: () -> Unit) {
    SheetBar(
        title = stringResource(source.title),
        cancel = stringResource(R.string.mycard_cancel),
        onCancel = onCancel,
        confirm = stringResource(R.string.review_add),
        confirmEnabled = items.any { it.take },
        onConfirm = onAdd,
    )
    Column(
        // Full height, like the form it stands in for, however few rows there are.
        Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val name = incoming.fullName
        items.groupBy { it.field }.forEach { (field, group) ->
            Section(header = stringResource(field.title)) {
                group.forEachIndexed { i, item ->
                    val more = i < group.lastIndex
                    val entry = item.label?.let { labelText(it) } ?: item.service
                    when (item.status) {
                        Status.SAME -> ChoiceRow(
                            checked = true, enabled = false,
                            label = listOfNotNull(entry, stringResource(R.string.review_same)).joinToString(" · "),
                            shown = item.incoming, name = name, divider = more,
                        ) {}
                        Status.NEW -> ChoiceRow(
                            item.take, true,
                            label = listOfNotNull(entry, stringResource(R.string.review_new)).joinToString(" · "),
                            shown = item.incoming, name = name, divider = more,
                        ) { item.take = !item.take }
                        Status.REPLACE -> {
                            ChoiceRow(!item.take, true, stringResource(R.string.review_current), item.current!!, name, divider = true) { item.take = false }
                            ChoiceRow(item.take, true, stringResource(R.string.review_new), item.incoming, name, divider = more) { item.take = true }
                        }
                    }
                }
            }
        }
    }
}

/** A row like iOS's "Information to Share": a circle, then a small label over the value. Greyed out when not [enabled]. */
@Composable
private fun ChoiceRow(checked: Boolean, enabled: Boolean, label: String?, shown: Shown, name: String, divider: Boolean, onClick: () -> Unit) {
    SectionRow(onClick = if (enabled) onClick else null, divider = divider, dividerInset = 54.dp) {
        CheckCircle(checked, dimmed = !enabled)
        Column(Modifier.weight(1f)) {
            if (label != null) Text(label, style = Ios.type.footnote, color = Ios.colors.secondaryLabel)
            when (shown) {
                is Shown.Text -> Text(shown.text, style = Ios.type.body, color = if (enabled) Ios.colors.label else Ios.colors.tertiaryLabel)
                is Shown.Photo -> Avatar(name, shown.jpeg, 44.dp, Modifier.padding(vertical = 2.dp).alpha(if (enabled) 1f else 0.4f))
            }
        }
    }
}
