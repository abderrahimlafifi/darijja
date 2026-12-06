package com.mytube.app.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.EmptyView
import com.mytube.app.ui.components.FullScreenError
import com.mytube.app.ui.components.LoadMoreFooter
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.MainTopBar
import com.mytube.app.ui.components.OnNearEnd
import com.mytube.app.ui.components.VideoCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenVideo: (VideoItem) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val kiosks by viewModel.kiosks.collectAsStateWithLifecycle()
    val kiosksError by viewModel.kiosksError.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val state by viewModel.content.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()
    listState.OnNearEnd { if (state.canLoadMore) viewModel.loadMore() }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { MainTopBar(onSearch, onSettings, scroll) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (kiosks.isNotEmpty()) {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    items(kiosks, key = { it.id }) { tab ->
                        FilterChip(
                            selected = tab.id == selected,
                            onClick = { viewModel.select(tab.id) },
                            label = { Text(tab.label) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
            }
            when {
                kiosksError != null && kiosks.isEmpty() -> FullScreenError(kiosksError!!, viewModel::loadKiosks)
                state.loading -> LoadingView()
                state.error != null -> FullScreenError(state.error!!, viewModel::retry)
                else -> PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = viewModel::refresh) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        if (selected == FOR_YOU && state.items.isEmpty()) {
                            item {
                                EmptyView(
                                    "Nothing to suggest yet",
                                    "Watch a few videos or subscribe to some channels, then pull down to refresh.",
                                    Icons.Outlined.AutoAwesome,
                                )
                            }
                        }
                        items(state.items, key = { it.url }) { video ->
                            VideoCard(video, onClick = { onOpenVideo(video) }, onMore = { onVideoMore(video) })
                        }
                        item { LoadMoreFooter(state.loadingMore, state.loadMoreError, viewModel::retryMore) }
                    }
                }
            }
        }
    }
}
