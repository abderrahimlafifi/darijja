package com.mytube.app.ui.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.BackTopBar
import com.mytube.app.ui.components.EmptyView
import com.mytube.app.ui.components.VideoRow

/** A playlist the user made in the app (synced through their account). */
@Composable
fun LocalPlaylistScreen(
    onBack: () -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onPlay: (List<VideoItem>, Int, Boolean) -> Unit,
    viewModel: LocalPlaylistViewModel = hiltViewModel(),
) {
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    // Deleted here or on another device.
    LaunchedEffect(playlist?.deleted) { if (playlist?.deleted == true) onBack() }

    Scaffold(
        topBar = {
            BackTopBar(
                playlist?.name.orEmpty(),
                onBack,
                actions = {
                    IconButton(onClick = { renaming = true }) { Icon(Icons.Outlined.Edit, contentDescription = "Rename") }
                    IconButton(onClick = { deleting = true }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete playlist") }
                },
            )
        },
    ) { padding ->
        if (videos.isEmpty()) {
            EmptyView(
                "This playlist is empty",
                "Add videos with the ⋮ menu or the Save button on a video.",
                Icons.AutoMirrored.Outlined.PlaylistPlay,
                Modifier.padding(padding),
            )
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                item(key = "count") {
                    Text(
                        if (videos.size == 1) "1 video" else "${videos.size} videos",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                item(key = "play") { PlayButtons(onPlayAll = { onPlay(videos, 0, false) }, onShuffle = { onPlay(videos, 0, true) }) }
                itemsIndexed(videos, key = { _, v -> v.url }) { index, video ->
                    VideoRow(
                        video,
                        onClick = { onPlay(videos, index, false) },
                        onMore = { onVideoMore(video) },
                        trailing = {
                            IconButton(onClick = { viewModel.remove(video) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove from playlist")
                            }
                        },
                    )
                }
            }
        }
    }
    if (renaming) {
        NameDialog(
            "Rename playlist",
            initial = playlist?.name.orEmpty(),
            confirmLabel = "Save",
            onConfirm = {
                viewModel.rename(it)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = "Delete ${playlist?.name ?: "playlist"}?",
            message = "The playlist is removed from every device signed in to your account.",
            confirmLabel = "Delete",
            onConfirm = {
                deleting = false
                viewModel.delete()
            },
            onDismiss = { deleting = false },
        )
    }
}
