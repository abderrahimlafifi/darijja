package com.mytube.app.ui.subscriptions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.data.local.SubscriptionEntity
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.Avatar
import com.mytube.app.ui.components.EmptyView
import com.mytube.app.ui.components.ErrorView
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.MainTopBar
import com.mytube.app.ui.components.VideoCard
import com.mytube.app.ui.importer.rememberTakeoutImport

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    onOpenVideo: (VideoItem) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onOpenChannel: (String) -> Unit,
    onManage: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    viewModel: SubscriptionsViewModel = hiltViewModel(),
) {
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val startImport = rememberTakeoutImport()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { MainTopBar(onSearch, onSettings, scroll) },
    ) { padding ->
        val subs = subscriptions
        when {
            subs == null -> LoadingView(Modifier.padding(padding).fillMaxSize())
            subs.isEmpty() -> Column(
                Modifier.padding(padding).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyView(
                    "No subscriptions yet",
                    "Open a channel and tap Subscribe, or bring your subscriptions over from YouTube. " +
                        "New videos from your channels will show up here.",
                    Icons.Outlined.Subscriptions,
                )
                FilledTonalButton(onClick = startImport) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Import from YouTube", Modifier.padding(start = 8.dp))
                }
            }
            else -> PullToRefreshBox(
                isRefreshing = status.refreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "channels") { ChannelStrip(subs, onOpenChannel, onManage) }
                    status.error?.takeIf { feed.isEmpty() }?.let { error ->
                        item(key = "error") { ErrorView(error, onRetry = viewModel::refresh) }
                    }
                    if (status.failedChannels > 0 && status.error == null) {
                        item(key = "partial") {
                            Text(
                                "${status.failedChannels} channel(s) couldn't be refreshed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                            )
                        }
                    }
                    if (feed.isEmpty() && status.refreshing) {
                        item(key = "loading") { LoadingView(Modifier.fillMaxWidth().padding(48.dp)) }
                    }
                    items(feed, key = { it.url }) { video ->
                        VideoCard(video, onClick = { onOpenVideo(video) }, onMore = { onVideoMore(video) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelStrip(subs: List<SubscriptionEntity>, onOpenChannel: (String) -> Unit, onManage: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(subs, key = { it.channelKey }) { sub ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(72.dp).clickable { onOpenChannel(sub.url) }.padding(4.dp),
                ) {
                    Avatar(sub.avatarUrl, 52)
                    Text(
                        sub.name,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        TextButton(onClick = onManage) { Text("All") }
    }
}
