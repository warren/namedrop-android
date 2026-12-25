package io.github.warren.namedrop.settings

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.R
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.poster.Poster
import io.github.warren.namedrop.poster.PosterBackdrop
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import io.github.warren.namedrop.ui.Avatar
import io.github.warren.namedrop.ui.LargeTitle
import io.github.warren.namedrop.ui.Section
import io.github.warren.namedrop.ui.SectionRow
import io.github.warren.namedrop.ui.Spinner
import io.github.warren.namedrop.ui.theme.Ios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Cards received from iPhones, newest first; Save opens one in Contacts, ready to save. A card
 * with a Contact Poster shows the poster on a tap.
 */
@Composable
fun ReceivedScreen(onOpen: (File) -> Unit, onBack: () -> Unit) {
    var showing by remember { mutableStateOf<ReceivedList.Row?>(null) }
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }
    val rows by ReceivedList.rows.collectAsState()
    // Settings has loaded them already; this picks up a card that came since.
    LaunchedEffect(Unit) { ReceivedList.load(context) }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().background(Ios.colors.groupedBackground).systemBarsPadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            LargeTitle(
                stringResource(R.string.received_title),
                leading = { BackButton(stringResource(R.string.settings), onBack) },
                trailing = {
                    if (!rows.isNullOrEmpty()) {
                        Text(
                            stringResource(R.string.received_clear_all),
                            style = Ios.type.body,
                            color = Ios.colors.destructive,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { confirming = true }.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                },
            )
            if (confirming) {
                AlertDialog(
                    onDismissRequest = { confirming = false },
                    title = { Text(stringResource(R.string.received_clear_title)) },
                    confirmButton = {
                        TextButton(onClick = {
                            ReceivedList.clear(context)
                            confirming = false
                        }) { Text(stringResource(R.string.received_clear_all), color = Ios.colors.destructive) }
                    },
                    dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.mycard_cancel)) } },
                )
            }
            val list = rows
            if (list == null) {
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { Spinner(Ios.colors.secondaryLabel, 28.dp) }
                return@Column
            }
            if (list.isEmpty()) {
                Text(
                    stringResource(R.string.received_none),
                    style = Ios.type.callout,
                    color = Ios.colors.secondaryLabel,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp).fillMaxSize(),
                )
                return@Column
            }
            // Under the list, seen once scrolled to the end: older cards are dropped past this many.
            Section(Modifier.padding(bottom = 16.dp), footer = stringResource(R.string.received_max, ReceivedCards.KEEP)) {
                list.forEachIndexed { i, r ->
                    SectionRow(divider = i < list.lastIndex, onClick = { if (r.hasPoster) showing = r else onOpen(r.file) }) {
                        Avatar(r.name, r.photo, ReceivedList.AVATAR_DP.dp)
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = Ios.type.headline, color = Ios.colors.label)
                            Text(
                                DateUtils.getRelativeTimeSpanString(r.file.lastModified()).toString(),
                                style = Ios.type.subheadline,
                                color = Ios.colors.secondaryLabel,
                            )
                        }
                        // Save opens Contacts' "add contact" screen, not a page here: an action, not a chevron.
                        Text(
                            stringResource(R.string.received_save),
                            style = Ios.type.body,
                            color = Ios.colors.tint,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(r.file) }.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        showing?.let { r -> PosterViewer(r.file, r.name) { showing = null } }
    }
}

/** [file]'s Contact Poster, full screen; a tap or Back closes it. */
@Composable
private fun PosterViewer(file: File, name: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val poster by produceState<Poster?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { Poster.fromVCard(file.readBytes()) }.getOrNull() }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
    ) {
        poster?.let { PosterBackdrop(it, name) }
    }
}
