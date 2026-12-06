package com.mytube.app.ui.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mytube.app.domain.ChannelDetails
import com.mytube.app.ui.library.SubscribeButton
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.Avatar
import com.mytube.app.ui.components.BackTopBar
import com.mytube.app.ui.components.ContentItemView
import com.mytube.app.ui.components.ErrorView
import com.mytube.app.ui.components.FullScreenError
import com.mytube.app.ui.components.LoadMoreFooter
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.OnNearEnd
import com.mytube.app.ui.components.clickableNoRipple
import com.mytube.app.util.formatSubscribers
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs

private fun tabLabel(name: String) = when (name) {
    ChannelTabs.VIDEOS -> "Videos"
    ChannelTabs.SHORTS -> "Shorts"
    ChannelTabs.LIVESTREAMS -> "Live"
    ChannelTabs.PLAYLISTS -> "Playlists"
    else -> name.replaceFirstChar { it.uppercase() }
}

@Composable
fun ChannelScreen(
    onBack: () -> Unit,
    onOpen: (ContentItem) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    viewModel: ChannelViewModel = hiltViewModel(),
) {
    val subscribed by viewModel.subscribed.collectAsStateWithLifecycle()
    val subscribeButton: @Composable (ChannelDetails) -> Unit = {
        SubscribeButton(subscribed, onClick = viewModel::toggleSubscribe)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val content by viewModel.tabContent.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    listState.OnNearEnd { if (content.canLoadMore) viewModel.loadMore() }

    Scaffold(topBar = { BackTopBar(state.channel?.name.orEmpty(), onBack) }) { padding ->
        val channel = state.channel
        when {
            state.loading -> LoadingView(Modifier.padding(padding).fillMaxSize())
            state.error != null -> Column(Modifier.padding(padding)) { FullScreenError(state.error!!, viewModel::load) }
            channel != null -> LazyColumn(state = listState, modifier = Modifier.padding(padding).fillMaxSize()) {
                item { ChannelHeader(channel, subscribeButton) }
                if (channel.tabs.size > 1) {
                    item {
                        PrimaryScrollableTabRow(selectedTabIndex = tab.coerceAtLeast(0), edgePadding = 12.dp) {
                            channel.tabs.forEachIndexed { index, t ->
                                Tab(selected = index == tab, onClick = { viewModel.selectTab(index) }, text = { Text(tabLabel(t.name)) })
                            }
                        }
                    }
                }
                when {
                    content.loading -> item { LoadingView(Modifier.fillMaxWidth().height(200.dp)) }
                    content.error != null -> item { ErrorView(content.error!!, viewModel::retryTab) }
                    content.items.isEmpty() -> item {
                        Text("Nothing here yet", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        items(content.items, key = { it.url }) { item ->
                            ContentItemView(item, onOpen = onOpen, onVideoMore = onVideoMore, largeVideos = false)
                        }
                        item { LoadMoreFooter(content.loadingMore, content.loadMoreError, viewModel::retryMore) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelHeader(channel: ChannelDetails, subscribeButton: @Composable (ChannelDetails) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        if (channel.bannerUrl != null) {
            AsyncImage(
                model = channel.bannerUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .aspectRatio(6.2f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(channel.avatarUrl, 72)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(channel.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (channel.verified) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Verified, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(formatSubscribers(channel.subscriberCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!channel.description.isNullOrBlank()) {
            Text(
                channel.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
            )
            Text(
                if (expanded) "Show less" else "More",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickableNoRipple { expanded = !expanded },
            )
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            subscribeButton(channel)
        }
    }
}
