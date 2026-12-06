package com.mytube.app.ui.library

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.library.LibraryList
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.local.PlaylistSummary
import com.mytube.app.domain.VideoItem
import com.mytube.app.player.PlaybackManager
import com.mytube.app.ui.components.Thumbnail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Library actions available on any video: watch later, playlists, queue. */
@HiltViewModel
class VideoActionsViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val playback: PlaybackManager,
) : ViewModel() {

    val playlists: StateFlow<List<PlaylistSummary>> = library.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun isInWatchLater(video: VideoItem): Flow<Boolean> = library.isInList(LibraryList.WATCH_LATER, video.url)

    fun toggleWatchLater(video: VideoItem, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch { onDone(library.toggle(LibraryList.WATCH_LATER, video)) }
    }

    fun addToPlaylist(playlistId: String, video: VideoItem) {
        viewModelScope.launch { library.addToPlaylist(playlistId, video) }
    }

    fun createPlaylistWith(name: String, video: VideoItem) {
        viewModelScope.launch {
            val id = library.createPlaylist(name)
            library.addToPlaylist(id, video)
        }
    }

    fun playNext(video: VideoItem) = playback.playNext(video)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoActionsSheet(
    video: VideoItem,
    onDismiss: () -> Unit,
    onOpenChannel: (String) -> Unit,
    viewModel: VideoActionsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val inWatchLater by remember(video.url) { viewModel.isInWatchLater(video) }.collectAsStateWithLifecycle(false)
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    if (picking) {
        PlaylistPickerDialog(
            playlists = playlists,
            onPick = { id ->
                viewModel.addToPlaylist(id, video)
                toast("Saved to ${playlists.firstOrNull { it.playlistId == id }?.name ?: "playlist"}")
                onDismiss()
            },
            onCreate = { name ->
                viewModel.createPlaylistWith(name, video)
                toast("Saved to $name")
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        return
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumbnail(video.thumbnailUrl, Modifier.width(96.dp), cornerRadius = 6)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(video.uploaderName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SheetAction(Icons.AutoMirrored.Outlined.QueueMusic, "Play next") {
                viewModel.playNext(video)
                toast("Playing next")
                onDismiss()
            }
            SheetAction(
                if (inWatchLater) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
                if (inWatchLater) "Remove from Watch later" else "Save to Watch later",
            ) {
                viewModel.toggleWatchLater(video) { added -> toast(if (added) "Saved to Watch later" else "Removed from Watch later") }
                onDismiss()
            }
            SheetAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Save to playlist") { picking = true }
            SheetAction(Icons.Outlined.Share, "Share") {
                shareVideo(context, video.url, video.title)
                onDismiss()
            }
            video.uploaderUrl?.let { channel ->
                SheetAction(Icons.Outlined.AccountCircle, "Go to channel") {
                    onDismiss()
                    onOpenChannel(channel)
                }
            }
        }
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(label) }
}
