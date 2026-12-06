package com.mytube.app.ui.importer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.importer.ImportSummary
import com.mytube.app.data.importer.TakeoutException
import com.mytube.app.data.importer.TakeoutImporter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Google Takeout with only YouTube data selected. */
private const val TAKEOUT_URL = "https://takeout.google.com/takeout/custom/youtube"

sealed interface ImportState {
    data object Idle : ImportState
    data object Instructions : ImportState
    data object Working : ImportState
    data class Done(val summary: ImportSummary) : ImportState
    data class Failed(val message: String) : ImportState
}

@HiltViewModel
class TakeoutImportViewModel @Inject constructor(
    private val importer: TakeoutImporter,
) : ViewModel() {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state.asStateFlow()

    fun start() { _state.value = ImportState.Instructions }

    fun dismiss() { if (_state.value != ImportState.Working) _state.value = ImportState.Idle }

    fun import(uri: Uri) {
        _state.value = ImportState.Working
        viewModelScope.launch {
            _state.value = try {
                ImportState.Done(importer.import(uri))
            } catch (e: CancellationException) {
                throw e
            } catch (e: TakeoutException) {
                ImportState.Failed(e.message.orEmpty())
            } catch (_: Exception) {
                ImportState.Failed("This file couldn't be imported. Choose the .zip file you downloaded from Google Takeout.")
            }
        }
    }
}

/**
 * Import from YouTube via Google Takeout. Shows its own dialogs; returns the action that
 * opens them, for a button or a settings entry.
 */
@Composable
fun rememberTakeoutImport(viewModel: TakeoutImportViewModel = hiltViewModel()): () -> Unit {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.import(uri)
    }
    val chooseFile = { picker.launch(arrayOf("*/*")) }

    when (val s = state) {
        ImportState.Idle -> Unit
        ImportState.Instructions -> InstructionsDialog(onChooseFile = chooseFile, onDismiss = viewModel::dismiss)
        ImportState.Working -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            icon = { CircularProgressIndicator(Modifier.size(32.dp)) },
            title = { Text("Importing…") },
            text = { Text("Reading your subscriptions and watch history.") },
            confirmButton = {},
        )
        is ImportState.Done -> AlertDialog(
            onDismissRequest = viewModel::dismiss,
            icon = { Icon(Icons.Outlined.TaskAlt, contentDescription = null) },
            title = { Text("Imported from YouTube") },
            text = { Text(s.summary.describe()) },
            confirmButton = { TextButton(onClick = viewModel::dismiss) { Text("OK") } },
        )
        is ImportState.Failed -> AlertDialog(
            onDismissRequest = viewModel::dismiss,
            icon = { Icon(Icons.Outlined.ErrorOutline, contentDescription = null) },
            title = { Text("Couldn't import") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = chooseFile) { Text("Choose another file") } },
            dismissButton = { TextButton(onClick = viewModel::dismiss) { Text("Close") } },
        )
    }
    return viewModel::start
}

private fun ImportSummary.describe(): String {
    if (channelsAdded == 0 && historyAdded == 0) {
        return "Everything in this file is already in MyTube."
    }
    val parts = buildList {
        if (channelsAdded > 0) add(plural(channelsAdded, "channel", "channels") + " added to your subscriptions")
        if (historyAdded > 0) add(plural(historyAdded, "video", "videos") + " added to your history")
    }
    val tail = if (channelsAdded > 0) " Their new videos appear in the Subscriptions tab, and on Home under For you." else ""
    return parts.joinToString(" and ") + "." + tail
}

private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

@Composable
private fun InstructionsDialog(onChooseFile: () -> Unit, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.CloudDownload, contentDescription = null) },
        title = { Text("Import from YouTube") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Bring your YouTube subscriptions and watch history into MyTube. " +
                        "You download them from Google once; MyTube never asks for your Google password.",
                )
                Step(1, "Open Google Takeout below and sign in. YouTube is already selected.")
                Step(2, "Tap \"All YouTube data included\", then \"Deselect all\". Select \"history\" and \"subscriptions\", then tap OK.")
                Step(3, "Tap \"Next step\", then \"Create export\". Keep the file type .zip.")
                Step(4, "When the export is ready (usually a few minutes, Google also emails you), tap Download.")
                Step(5, "Come back here, tap \"Choose file\" and pick the downloaded .zip file.")
                OutlinedButton(
                    onClick = { uriHandler.openUri(TAKEOUT_URL) },
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Open Google Takeout", Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onChooseFile) { Text("Choose file") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Step(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$n.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
