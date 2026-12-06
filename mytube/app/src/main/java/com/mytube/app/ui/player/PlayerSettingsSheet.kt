package com.mytube.app.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.mytube.app.player.PlaybackUiState

val PLAYBACK_SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

fun speedLabel(speed: Float): String =
    if (speed == 1f) "Normal" else "${speed.toString().trimEnd('0').trimEnd('.')}x"

private enum class Page { MAIN, QUALITY, SPEED, CAPTIONS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettingsSheet(
    ui: PlaybackUiState,
    onDismiss: () -> Unit,
    onQuality: (String) -> Unit,
    onSpeed: (Float) -> Unit,
    onSubtitle: (String?) -> Unit,
    onAudioOnly: (Boolean) -> Unit,
) {
    var page by remember { mutableStateOf(Page.MAIN) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            when (page) {
                Page.MAIN -> {
                    val qualityEnabled = !ui.audioOnly && !ui.isLive && ui.qualities.isNotEmpty()
                    SettingRow(
                        Icons.Outlined.HighQuality, "Quality",
                        value = when {
                            ui.audioOnly -> "Audio only"
                            ui.isLive -> "Auto"
                            else -> ui.selectedQuality ?: "Auto"
                        },
                        enabled = qualityEnabled,
                    ) { page = Page.QUALITY }
                    SettingRow(Icons.Outlined.Speed, "Playback speed", value = speedLabel(ui.speed)) { page = Page.SPEED }
                    SettingRow(
                        Icons.Outlined.ClosedCaption, "Captions",
                        value = ui.subtitles.firstOrNull { it.key == ui.selectedSubtitle }?.let(::captionLabel)
                            ?: if (ui.subtitles.isEmpty()) "None available" else "Off",
                        enabled = ui.subtitles.isNotEmpty(),
                    ) { page = Page.CAPTIONS }
                    ListItem(
                        onClick = { onAudioOnly(!ui.audioOnly) },
                        supportingContent = { Text("Load only the audio stream to save data") },
                        leadingContent = { Icon(Icons.Outlined.Headphones, contentDescription = null) },
                        trailingContent = { Switch(checked = ui.audioOnly, onCheckedChange = onAudioOnly) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    ) { Text("Audio only") }
                }
                Page.QUALITY -> OptionPage(
                    title = "Quality",
                    options = ui.qualities.reversed().map { it.label to it.label },
                    selected = ui.selectedQuality,
                    onBack = { page = Page.MAIN },
                ) {
                    onQuality(it)
                    onDismiss()
                }
                Page.SPEED -> OptionPage(
                    title = "Playback speed",
                    options = PLAYBACK_SPEEDS.map { it to speedLabel(it) },
                    selected = ui.speed,
                    onBack = { page = Page.MAIN },
                ) {
                    onSpeed(it)
                    onDismiss()
                }
                Page.CAPTIONS -> OptionPage(
                    title = "Captions",
                    options = listOf<Pair<String?, String>>(null to "Off") + ui.subtitles.map { it.key to captionLabel(it) },
                    selected = ui.selectedSubtitle,
                    onBack = { page = Page.MAIN },
                ) {
                    onSubtitle(it)
                    onDismiss()
                }
            }
        }
    }
}

private fun captionLabel(option: com.mytube.app.player.SubtitleOption): String =
    if (option.autoGenerated) "${option.label} (auto-generated)" else option.label

@Composable
private fun SettingRow(icon: ImageVector, title: String, value: String, enabled: Boolean = true, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        enabled = enabled,
        supportingContent = { Text(value) },
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(title) }
}

@Composable
private fun <T> OptionPage(
    title: String,
    options: List<Pair<T, String>>,
    selected: Any?,
    onBack: () -> Unit,
    onSelect: (T) -> Unit,
) {
    ListItem(
        leadingContent = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(title, style = MaterialTheme.typography.titleMedium) }
    options.forEach { (value, label) ->
        ListItem(
            onClick = { onSelect(value) },
            leadingContent = {
                if (value == selected) Icon(Icons.Filled.Check, contentDescription = "Selected")
                else Icon(Icons.Filled.Check, contentDescription = null, tint = Color.Transparent)
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        ) { Text(label) }
    }
}
