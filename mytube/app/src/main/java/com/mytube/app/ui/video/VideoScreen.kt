package com.mytube.app.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.ContentItemView
import com.mytube.app.ui.components.ErrorView
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.Thumbnail

@Composable
fun VideoScreen(
    onOpen: (ContentItem) -> Unit,
    onOpenChannel: (String) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onLink: (String) -> Unit,
    viewModel: VideoViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val commentsCount by viewModel.commentsCount.collectAsStateWithLifecycle()
    val commentsDisabled by viewModel.commentsDisabled.collectAsStateWithLifecycle()
    var showComments by remember { mutableStateOf(false) }
    val details = state.details

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .background(Color.Black)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            ) {
                Thumbnail(details?.thumbnailUrl, Modifier.fillMaxSize(), cornerRadius = 0)
            }
            when {
                state.loading -> LoadingView()
                state.error != null -> ErrorView(state.error!!, onRetry = { viewModel.load(forceRefresh = true) })
                details != null -> LazyColumn(Modifier.fillMaxSize()) {
                    item { VideoTitleSection(details) }
                    item { VideoChannelSection(details, onOpenChannel = { details.uploaderUrl?.let(onOpenChannel) }) {} }
                    item { DescriptionCard(details, onLink) }
                    item {
                        CommentsTeaser(commentsCount, commentsDisabled) {
                            viewModel.ensureComments()
                            showComments = true
                        }
                    }
                    if (details.related.isNotEmpty()) item { SectionTitle("Up next") }
                    items(details.related, key = { "rel_" + it.url }) { item ->
                        ContentItemView(item, onOpen = onOpen, onVideoMore = onVideoMore, largeVideos = false)
                    }
                }
            }
        }
    }
    if (showComments) {
        CommentsSheet(viewModel, onDismiss = { showComments = false }, onLink = onLink, onOpenChannel = onOpenChannel)
    }
}
