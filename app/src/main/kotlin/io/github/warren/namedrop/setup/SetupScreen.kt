package io.github.warren.namedrop.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.warren.namedrop.R

/** What's left to set up, in the order we ask for it. */
enum class SetupStep { OVERLAY, LINK }

/** One step at a time, as little text as possible. */
@Composable
fun SetupScreen(
    step: SetupStep,
    stepNumber: Int,
    stepCount: Int,
    linkCommand: String,
    /** This phone seems to lack the AirDrop link: say so before anyone does the setup. */
    @StringRes warning: Int?,
    onGrantOverlay: () -> Unit,
    onShareCommand: () -> Unit,
    onCopyCommand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (warning != null) {
            Text(stringResource(warning), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        }
        Text(stringResource(R.string.setup_progress, stepNumber, stepCount), style = MaterialTheme.typography.labelLarge)
        when (step) {
            SetupStep.OVERLAY -> {
                Title(stringResource(R.string.setup_overlay))
                Button(onClick = onGrantOverlay) { Text(stringResource(R.string.overlay_grant)) }
            }
            SetupStep.LINK -> LinkStep(linkCommand, onShareCommand, onCopyCommand)
        }
    }
}

@Composable
private fun LinkStep(command: String, onShare: () -> Unit, onCopy: () -> Unit) {
    var onPhone by rememberSaveable { mutableStateOf(false) }
    Title(stringResource(R.string.setup_link))
    Column {
        Route(stringResource(R.string.setup_route_computer), selected = !onPhone) { onPhone = false }
        Route(stringResource(R.string.setup_route_phone), selected = onPhone) { onPhone = true }
    }
    val steps = if (!onPhone) {
        listOf(R.string.setup_dev_options, R.string.setup_usb_debugging, R.string.setup_usb_connect, R.string.setup_run)
    } else {
        listOf(
            R.string.setup_termux_install, R.string.setup_dev_options, R.string.setup_wireless_debugging,
            R.string.setup_termux_pair, R.string.setup_termux_connect, R.string.setup_run_termux,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        steps.forEachIndexed { i, res ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${i + 1}.", style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(res), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        SelectionContainer {
            Text(command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
        }
    }
    // A computer needs the command sent to it; Termux is on this phone, so copy and paste.
    if (!onPhone) Button(onClick = onShare) { Text(stringResource(R.string.setup_share)) }
    else Button(onClick = onCopy) { Text(stringResource(R.string.setup_copy)) }
}

@Composable
private fun Route(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 4.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall)
