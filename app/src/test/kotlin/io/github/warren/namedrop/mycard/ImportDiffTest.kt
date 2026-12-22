package io.github.warren.namedrop.mycard

import io.github.warren.namedrop.mycard.ContactCard.Label
import io.github.warren.namedrop.mycard.ContactCard.Labeled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ImportDiffTest {
    private val mine = ContactCard(
        firstName = "Ada", lastName = "Lovelace",
        phones = listOf(Labeled(Label.MOBILE, "+1 (555) 010-2030")),
        emails = listOf(Labeled(Label.HOME, "ada@example.com")),
    )

    private fun changes(form: ContactCard, incoming: ContactCard) = ImportDiff.items(form, incoming).filter { it.status != Status.SAME }

    @Test fun sameCardChangesNothingButIsStillListed() {
        val items = ImportDiff.items(mine, mine)
        assertEquals(listOf(Field.NAME, Field.PHONE, Field.EMAIL), items.map { it.field })
        assertTrue(items.all { it.status == Status.SAME && !it.take })
    }

    @Test fun knownNumbersAndEmailsAreNotListedAgain() {
        val incoming = mine.copy(
            phones = listOf(Labeled(Label.WORK, "555-010-2030")), // the same number, no country code
            emails = listOf(Labeled(Label.WORK, "ADA@example.com ")),
        )
        assertTrue(changes(mine, incoming).isEmpty())
    }

    @Test fun newThingsAreTickedAndReplacementsAreNot() {
        val incoming = ContactCard(
            firstName = "Augusta Ada", lastName = "King",
            phones = listOf(Labeled(Label.WORK, "555 0199")),
            company = "Analytical Engines",
            birthday = LocalDate.of(1815, 12, 10),
        )
        val items = changes(mine, incoming).associateBy { it.field }
        assertEquals(setOf(Field.NAME, Field.PHONE, Field.COMPANY, Field.BIRTHDAY), items.keys)
        assertFalse("a different name replaces mine only if asked", items.getValue(Field.NAME).take)
        assertTrue(items.getValue(Field.PHONE).take)
        assertTrue(items.getValue(Field.COMPANY).take)
        assertTrue(items.getValue(Field.BIRTHDAY).take)
    }

    @Test fun addKeepsWhatWasNotChosen() {
        val state = CardEditorState(mine)
        val incoming = ContactCard(
            firstName = "Augusta Ada", lastName = "King",
            phones = listOf(Labeled(Label.WORK, "555 0199")),
            company = "Analytical Engines",
        )
        val items = ImportDiff.items(state.build(), incoming)
        items.first { it.field == Field.COMPANY }.take = false // untick the company
        items.forEach { it.applyTo(state) }
        val after = state.build()
        assertEquals("Ada Lovelace", after.fullName) // name kept: replacing was not chosen
        // The form holds numbers as bare digits where it formats them as you type (US and Canada).
        assertEquals(listOf("+1 (555) 010-2030", "555 0199").map { PhoneFormat.editable(it) }, after.phones.map { it.value })
        assertEquals("", after.company)
        assertEquals(mine.emails, after.emails)
    }

    @Test fun importIntoAnEmptyFormFillsItAndDropsTheBlankStarterRows() {
        val state = CardEditorState(null) // a new card: one empty phone row and one empty email row
        ImportDiff.items(state.build(), mine).forEach { it.applyTo(state) }
        assertEquals(1, state.phones.size)
        assertEquals(1, state.emails.size)
        assertEquals(mine.copy(phones = mine.phones.map { it.copy(value = PhoneFormat.editable(it.value)) }), state.build())
    }

    @Test fun phonesMatchAcrossFormats() {
        assertTrue(ImportDiff.samePhone("15550102030", "5550102030"))
        assertFalse(ImportDiff.samePhone("5550199", "15550102030"))
        assertFalse(ImportDiff.samePhone("123", "0123")) // too short to tell
    }
}
