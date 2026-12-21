package io.github.warren.namedrop.mycard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.R

/**
 * "Your card": shows the card we send, or a way to type it. (Sharing a contact into the app from
 * elsewhere also sets it; see [ImportCardActivity].)
 */
@Composable
fun MyCardSection(onSave: (MyCard.Card) -> Unit, startTyping: Boolean = false, showTitle: Boolean = true) {
    val card by MyCard.card.collectAsState()
    var typing by rememberSaveable { mutableStateOf(startTyping) }
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showTitle) Text(stringResource(R.string.mycard_title), style = MaterialTheme.typography.titleMedium)
        val current = card
        when {
            typing -> {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.mycard_name)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it }, singleLine = true,
                    label = { Text(stringResource(R.string.mycard_phone)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = email, onValueChange = { email = it }, singleLine = true,
                    label = { Text(stringResource(R.string.mycard_email)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                val typed = MyCard.typed(name, phone, email)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(enabled = typed != null, onClick = {
                        typed?.let(onSave)
                        typing = false
                    }) { Text(stringResource(R.string.mycard_save)) }
                    if (!startTyping) TextButton(onClick = { typing = false }) { Text(stringResource(R.string.mycard_cancel)) }
                }
            }
            current == null -> Button(onClick = { typing = true }) { Text(stringResource(R.string.mycard_type)) }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(current.fullName, style = MaterialTheme.typography.bodyLarge)
                    Text(current.phone ?: current.email.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = {
                    name = current.fullName
                    phone = current.phone.orEmpty()
                    email = current.email.orEmpty()
                    typing = true
                }) { Text(stringResource(R.string.mycard_change)) }
            }
        }
    }
}
