package io.github.warren.namedrop.mycard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.R
import io.github.warren.namedrop.ui.Chevron
import io.github.warren.namedrop.ui.Monogram
import io.github.warren.namedrop.ui.PillButton
import io.github.warren.namedrop.ui.RowTextField
import io.github.warren.namedrop.ui.ScreenMargin
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.theme.Ios

/**
 * "Your card": shows the card we send, or a way to type it. (Sharing a contact into the app from
 * elsewhere also sets it; see [ImportCardActivity].)
 */
@Composable
fun MyCardSection(onSave: (MyCard.Card) -> Unit, startTyping: Boolean = false, showTitle: Boolean = true) {
    val card by MyCard.card.collectAsState()
    var typing by rememberSaveable { mutableStateOf(startTyping) }
    val name = rememberTextFieldState()
    val phone = rememberTextFieldState()
    val email = rememberTextFieldState()
    val header = if (showTitle) stringResource(R.string.mycard_title) else null
    val current = card

    when {
        typing -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Section(header = header) {
                SectionRow(divider = true) {
                    RowTextField(
                        name, stringResource(R.string.mycard_name),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    )
                }
                SectionRow(divider = true) {
                    RowTextField(
                        phone, stringResource(R.string.mycard_phone),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                    )
                }
                SectionRow {
                    RowTextField(
                        email, stringResource(R.string.mycard_email),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                    )
                }
            }
            val typed = MyCard.typed(name.text.toString(), phone.text.toString(), email.text.toString())
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ScreenMargin),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!startTyping) PillButton(stringResource(R.string.mycard_cancel), onClick = { typing = false }, filled = false, modifier = Modifier.weight(1f))
                PillButton(
                    stringResource(R.string.mycard_save),
                    enabled = typed != null,
                    onClick = {
                        typed?.let(onSave)
                        typing = false
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        current == null -> Section(header = header) {
            SectionRow(onClick = { typing = true }) {
                Text(stringResource(R.string.mycard_type), style = Ios.type.body, color = Ios.colors.tint)
            }
        }
        else -> Section(header = header) {
            SectionRow(onClick = {
                name.setTextAndPlaceCursorAtEnd(current.fullName)
                phone.setTextAndPlaceCursorAtEnd(current.phone.orEmpty())
                email.setTextAndPlaceCursorAtEnd(current.email.orEmpty())
                typing = true
            }) {
                Monogram(current.fullName, 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(current.fullName, style = Ios.type.headline, color = Ios.colors.label)
                    Text(current.phone ?: current.email.orEmpty(), style = Ios.type.subheadline, color = Ios.colors.secondaryLabel)
                }
                Chevron()
            }
        }
    }
}
