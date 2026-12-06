package com.mytube.app.ui.settings

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.BuildConfig
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.settings.QUALITY_OPTIONS
import com.mytube.app.data.settings.ThemeMode
import com.mytube.app.ui.components.BackTopBar
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.importer.rememberTakeoutImport
import com.mytube.app.ui.library.ConfirmDialog

private enum class Dialog { THEME, QUALITY, REGION, LANGUAGE, CLEAR_HISTORY, SIGN_OUT }

private fun ThemeMode.label() = when (this) {
    ThemeMode.SYSTEM -> "Same as system"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

private fun qualityLabel(q: String) = if (q == "best") "Best available" else q

@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val auth by viewModel.authState.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    val startImport = rememberTakeoutImport()
    val context = LocalContext.current
    val pipSupported = remember {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    Scaffold(topBar = { BackTopBar("Settings", onBack) }) { padding ->
        val s = settings
        if (s == null) {
            LoadingView(Modifier.padding(padding))
            return@Scaffold
        }
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Section("Account")
            when (val a = auth) {
                is AuthState.SignedIn -> {
                    Entry(Icons.Outlined.AccountCircle, a.email, "Subscriptions, playlists, history, likes and Watch later sync to this account")
                    Entry(Icons.AutoMirrored.Outlined.Logout, "Sign out", "Your library stays in your account") { dialog = Dialog.SIGN_OUT }
                }
                AuthState.Unavailable -> Entry(
                    Icons.Outlined.AccountCircle, "No accounts in this build",
                    "Add google-services.json and rebuild to enable sign-in and sync (see the README)",
                )
                else -> Entry(Icons.AutoMirrored.Outlined.Login, "Sign in", "Sync your library across devices") { viewModel.signIn() }
            }

            Section("YouTube")
            Entry(Icons.Outlined.CloudDownload, "Import from YouTube", "Subscriptions and watch history, from Google Takeout") { startImport() }

            Section("Appearance")
            Entry(Icons.Outlined.DarkMode, "Theme", s.themeMode.label()) { dialog = Dialog.THEME }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Toggle(Icons.Outlined.ColorLens, "Colors from wallpaper", "Use Material You dynamic colors", s.dynamicColor, viewModel::setDynamicColor)
            }

            Section("Playback")
            Entry(Icons.Outlined.HighQuality, "Default quality", qualityLabel(s.defaultQuality)) { dialog = Dialog.QUALITY }
            Toggle(Icons.Outlined.Autorenew, "Autoplay", "Play the next video when one ends", s.autoplayNext, viewModel::setAutoplay)
            Toggle(Icons.Outlined.History, "Resume playback", "Continue videos where you stopped", s.resumePlayback, viewModel::setResume)
            if (pipSupported) {
                Toggle(
                    Icons.Outlined.PictureInPictureAlt, "Picture in picture",
                    "Keep the video in a small window when you leave the app", s.autoPip, viewModel::setAutoPip,
                )
            }

            Section("Content")
            Entry(
                Icons.Outlined.Public, "Trending region",
                viewModel.regions.firstOrNull { it.code == s.region }?.label ?: s.region,
            ) { dialog = Dialog.REGION }
            Entry(
                Icons.Outlined.Language, "Content language",
                viewModel.languages.firstOrNull { it.code == s.language }?.label ?: s.language,
            ) { dialog = Dialog.LANGUAGE }

            Section("History")
            Entry(Icons.Outlined.DeleteSweep, "Clear watch history", "Also clears resume positions") { dialog = Dialog.CLEAR_HISTORY }

            Section("About")
            Entry(Icons.Outlined.Info, "MyTube", "Version ${BuildConfig.VERSION_NAME}")
            Entry(Icons.Outlined.Extension, "NewPipeExtractor", BuildConfig.NEWPIPE_EXTRACTOR_VERSION)
        }
    }

    when (dialog) {
        Dialog.THEME -> OptionDialog(
            "Theme", ThemeMode.entries.map { it to it.label() }, s = settings?.themeMode,
            onSelect = viewModel::setTheme, onDismiss = { dialog = null },
        )
        Dialog.QUALITY -> OptionDialog(
            "Default quality", QUALITY_OPTIONS.map { it to qualityLabel(it) }, s = settings?.defaultQuality,
            onSelect = viewModel::setQuality, onDismiss = { dialog = null },
        )
        Dialog.REGION -> OptionDialog(
            "Trending region", viewModel.regions.map { it.code to it.label }, s = settings?.region,
            onSelect = viewModel::setRegion, onDismiss = { dialog = null },
        )
        Dialog.LANGUAGE -> OptionDialog(
            "Content language", viewModel.languages.map { it.code to it.label }, s = settings?.language,
            onSelect = viewModel::setLanguage, onDismiss = { dialog = null },
        )
        Dialog.CLEAR_HISTORY -> ConfirmDialog(
            "Clear watch history?",
            "Removes every video from your history and forgets resume positions, on all your signed-in devices.",
            "Clear",
            onConfirm = {
                viewModel.clearHistory()
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        Dialog.SIGN_OUT -> ConfirmDialog(
            "Sign out?",
            "Your library stays saved in your account and comes back when you sign in again.",
            "Sign out",
            onConfirm = {
                dialog = null
                viewModel.signOut()
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Entry(icon: ImageVector, title: String, subtitle: String? = null, onClick: (() -> Unit)? = null) {
    val supporting: (@Composable () -> Unit)? = subtitle?.let { { Text(it) } }
    if (onClick != null) {
        ListItem(onClick = onClick, leadingContent = { Icon(icon, contentDescription = null) }, supportingContent = supporting) { Text(title) }
    } else {
        ListItem(leadingContent = { Icon(icon, contentDescription = null) }, supportingContent = supporting) { Text(title) }
    }
}

@Composable
private fun Toggle(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        checked = checked,
        onCheckedChange = onChange,
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        supportingContent = { Text(subtitle) },
    ) { Text(title) }
}

@Composable
private fun <T> OptionDialog(
    title: String,
    options: List<Pair<T, String>>,
    s: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = options.indexOfFirst { it.first == s }.coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(state = listState, modifier = Modifier.heightIn(max = 420.dp)) {
                items(options, key = { it.first.toString() }) { (value, label) ->
                    ListItem(selected = value == s, onClick = {
                        onSelect(value)
                        onDismiss()
                    }, leadingContent = { RadioButton(selected = value == s, onClick = null) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) { Text(label) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
