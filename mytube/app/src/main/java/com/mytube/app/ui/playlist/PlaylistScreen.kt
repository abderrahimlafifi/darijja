package com.mytube.app.ui.playlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.BackTopBar
import com.mytube.app.ui.components.FullScreenError
import com.mytube.app.ui.components.LoadMoreFooter
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.OnNearEnd
import com.mytube.app.ui.components.Thumbnail
import com.mytube.app.ui.components.VideoRow
import com.mytube.app.ui.components.clickableNoRipple
import com.mytube.app.util.joinDot

@Composable
fun PlaylistScreen(
    onBack: () -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onOpenChannel: (String) -> Unit,
    onPlayAll: (List<VideoItem>, Int, Boolean) -> Unit,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val details by viewModel.details.collectAsStateWithLifecycle()
    val state by viewModel.items.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    listState.OnNearEnd { if (state.canLoadMore) viewModel.loadMore() }

    Scaffold(topBar = { BackTopBar(details?.name ?: "Playlist", onBack) }) { padding ->
        when {
            state.loading -> LoadingView(Modifier.padding(padding).fillMaxSize())
            state.error != null -> Column(Modifier.padding(padding)) { FullScreenError(state.error!!, viewModel::retry) }
            else -> LazyColumn(state = listState, modifier = Modifier.padding(padding).fillMaxSize()) {
                details?.let { d ->
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Thumbnail(d.thumbnailUrl, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(12.dp))
                            Text(d.name, style = MaterialTheme.typography.titleLarge)
                            Text(
                                joinDot(d.uploaderName, if (d.streamCount >= 0) "${d.streamCount} videos" else null),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp).let { m ->
                                    val uploader = d.uploaderUrl
                                    if (uploader != null) m.clickableNoRipple { onOpenChannel(uploader) } else m
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = { onPlayAll(state.items, 0, false) }, enabled = state.items.isNotEmpty(), modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.PlayArrow, null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play all")
                                }
                                FilledTonalButton(onClick = { onPlayAll(state.items, 0, true) }, enabled = state.items.isNotEmpty(), modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Shuffle, null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Shuffle")
                                }
                            }
                        }
                    }
                }
                itemsIndexed(state.items, key = { _, v -> v.url }) { _, video ->
                    VideoRow(video, onClick = { onOpenVideo(video) }, onMore = { onVideoMore(video) })
                }
                item { LoadMoreFooter(state.loadingMore, state.loadMoreError, viewModel::retryMore) }
            }
        }
    }
}
