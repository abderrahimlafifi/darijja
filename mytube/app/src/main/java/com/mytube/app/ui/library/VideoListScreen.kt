package com.mytube.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.data.library.LibraryList
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.BackTopBar
import com.mytube.app.ui.components.EmptyView
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.VideoRow

/** History, Watch later or Liked videos. */
@Composable
fun VideoListScreen(
    onBack: () -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onPlay: (List<VideoItem>, Int, Boolean) -> Unit,
    viewModel: VideoListViewModel = hiltViewModel(),
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    val list = viewModel.list

    Scaffold(
        topBar = {
            BackTopBar(
                list.label,
                onBack,
                actions = {
                    if (!videos.isNullOrEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = if (list == LibraryList.HISTORY) "Clear history" else "Remove all")
                        }
                    }
                },
            )
        },
    ) { padding ->
        val items = videos
        when {
            items == null -> LoadingView(Modifier.padding(padding))
            items.isEmpty() -> EmptyView(
                when (list) {
                    LibraryList.HISTORY -> "No history"
                    LibraryList.LIKED -> "No liked videos"
                    LibraryList.WATCH_LATER -> "Nothing to watch later"
                },
                when (list) {
                    LibraryList.HISTORY -> "Videos you watch will appear here."
                    LibraryList.LIKED -> "Tap the like button under a video to save it here."
                    LibraryList.WATCH_LATER -> "Save videos for later from the ⋮ menu or under a video."
                },
                when (list) {
                    LibraryList.HISTORY -> Icons.Outlined.History
                    LibraryList.LIKED -> Icons.Outlined.ThumbUp
                    LibraryList.WATCH_LATER -> Icons.Outlined.WatchLater
                },
                Modifier.padding(padding),
            )
            else -> LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                item(key = "play") { PlayButtons(onPlayAll = { onPlay(items, 0, false) }, onShuffle = { onPlay(items, 0, true) }) }
                itemsIndexed(items, key = { _, v -> v.url }) { index, video ->
                    VideoRow(
                        video,
                        onClick = { onPlay(items, index, false) },
                        onMore = { onVideoMore(video) },
                        trailing = {
                            IconButton(onClick = { viewModel.remove(video) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove")
                            }
                        },
                    )
                }
            }
        }
    }
    if (confirmClear) {
        ConfirmDialog(
            title = if (list == LibraryList.HISTORY) "Clear watch history?" else "Remove all videos?",
            message = if (list == LibraryList.HISTORY) {
                "This also clears resume positions, on every device signed in to your account."
            } else {
                "Everything in ${list.label} will be removed."
            },
            confirmLabel = if (list == LibraryList.HISTORY) "Clear" else "Remove",
            onConfirm = {
                viewModel.clearAll()
                confirmClear = false
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
fun PlayButtons(onPlayAll: () -> Unit, onShuffle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onPlayAll, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Play all")
        }
        FilledTonalButton(onClick = onShuffle, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Shuffle, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Shuffle")
        }
    }
}
