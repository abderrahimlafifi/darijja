package com.mytube.app.ui.library

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.library.LibraryList
import com.mytube.app.data.local.PlaylistSummary
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.MainTopBar
import com.mytube.app.ui.components.Thumbnail
import com.mytube.app.ui.components.watchProgressOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenVideo: (VideoItem) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onOpenList: (LibraryList) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    val watchLater by viewModel.watchLater.collectAsStateWithLifecycle()
    val liked by viewModel.liked.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val auth by viewModel.authState.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }

    Scaffold(topBar = { MainTopBar(onSearch, onSettings) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "account") { AccountCard(auth, syncing, onSignIn = viewModel::signIn, onSync = viewModel::syncNow) }

            item(key = "history_title") {
                SectionHeader("History", if (history.isNotEmpty()) "See all" else null) { onOpenList(LibraryList.HISTORY) }
            }
            item(key = "history") {
                if (history.isEmpty()) {
                    Text(
                        "Videos you watch will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                } else {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                        items(history.take(20), key = { it.url }) { video ->
                            SmallVideoCard(video, onClick = { onOpenVideo(video) }, onLongClick = { onVideoMore(video) })
                        }
                    }
                }
            }

            item(key = "lists") {
                Column(Modifier.padding(top = 8.dp)) {
                    ListEntry(Icons.Outlined.History, "History", "${history.size} videos") { onOpenList(LibraryList.HISTORY) }
                    ListEntry(Icons.Outlined.WatchLater, "Watch later", "${watchLater.size} videos") { onOpenList(LibraryList.WATCH_LATER) }
                    ListEntry(Icons.Outlined.ThumbUp, "Liked videos", "${liked.size} videos") { onOpenList(LibraryList.LIKED) }
                }
            }

            item(key = "playlists_title") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Playlists", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { creating = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New playlist")
                    }
                }
            }
            if (playlists.isEmpty()) {
                item(key = "playlists_empty") {
                    Text(
                        "Save videos to a playlist from the ⋮ menu or the Save button on a video.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            items(playlists, key = { "pl_" + it.playlistId }) { playlist ->
                PlaylistEntry(playlist) { onOpenPlaylist(playlist.playlistId) }
            }
        }
    }
    if (creating) {
        NameDialog(
            "New playlist",
            confirmLabel = "Create",
            onConfirm = {
                viewModel.createPlaylist(it)
                creating = false
            },
            onDismiss = { creating = false },
        )
    }
}

@Composable
private fun AccountCard(auth: AuthState, syncing: Boolean, onSignIn: () -> Unit, onSync: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val (icon, title, subtitle) = when (auth) {
                is AuthState.SignedIn -> Triple(Icons.Outlined.CloudDone, auth.email, "Your library syncs across your devices")
                AuthState.Unavailable -> Triple(
                    Icons.Outlined.PhoneAndroid, "Saved on this phone",
                    "This build has no Firebase project, so there are no accounts or sync.",
                )
                else -> Triple(Icons.Outlined.CloudOff, "Not signed in", "Sign in to sync your library across devices")
            }
            Icon(icon, contentDescription = null)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                auth is AuthState.SignedIn && syncing -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                auth is AuthState.SignedIn -> TextButton(onClick = onSync) { Text("Sync") }
                auth == AuthState.SignedOut -> FilledTonalButton(onClick = onSignIn) { Text("Sign in") }
                else -> Unit
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun ListEntry(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = { Icon(icon, contentDescription = null) },
        supportingContent = { Text(subtitle) },
    ) { Text(title) }
}

@Composable
private fun PlaylistEntry(playlist: PlaylistSummary, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = {
            if (playlist.thumbnailUrl != null) {
                Thumbnail(playlist.thumbnailUrl, Modifier.width(96.dp), cornerRadius = 6)
            } else {
                Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, contentDescription = null, modifier = Modifier.size(40.dp))
            }
        },
        supportingContent = { Text(if (playlist.videoCount == 1) "1 video" else "${playlist.videoCount} videos") },
    ) { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun SmallVideoCard(video: VideoItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier
            .width(160.dp)
            .padding(4.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Thumbnail(
            video.thumbnailUrl, Modifier.fillMaxWidth(), video.durationSec, video.isLive,
            progress = watchProgressOf(video, null), cornerRadius = 8,
        )
        Text(
            video.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            video.uploaderName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
