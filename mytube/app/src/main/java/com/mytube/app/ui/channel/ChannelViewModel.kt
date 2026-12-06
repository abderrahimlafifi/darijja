package com.mytube.app.ui.channel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.domain.AppError
import com.mytube.app.domain.ChannelDetails
import com.mytube.app.domain.ContentItem
import com.mytube.app.ui.components.ErrorMapper
import com.mytube.app.ui.components.ListState
import com.mytube.app.ui.components.Pager
import com.mytube.app.ui.components.attempt
import com.mytube.app.ui.navigation.ChannelRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChannelUiState(
    val loading: Boolean = true,
    val error: AppError? = null,
    val channel: ChannelDetails? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChannelViewModel @Inject constructor(
    private val repo: YouTubeRepository,
    private val errors: ErrorMapper,
    private val library: LibraryRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val url = savedStateHandle.toRoute<ChannelRoute>().url
    val state = MutableStateFlow(ChannelUiState())
    val selectedTab = MutableStateFlow(0)
    private val pagers = mutableMapOf<Int, Pager<ContentItem>>()

    val tabContent: StateFlow<ListState<ContentItem>> = selectedTab
        .flatMapLatest { index -> pagerFor(index)?.state ?: flowOf(ListState(loading = false)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListState())

    /** Keyed on the channel's canonical URL so handle links (/@name) match too. */
    val subscribed: StateFlow<Boolean> = state
        .map { it.channel?.url }
        .distinctUntilChanged()
        .flatMapLatest { channel -> if (channel == null) flowOf(false) else library.isSubscribed(channel) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init { load() }

    fun toggleSubscribe() {
        val channel = state.value.channel ?: return
        viewModelScope.launch {
            if (subscribed.value) library.unsubscribe(channel.url)
            else library.subscribe(channel.url, channel.name, channel.avatarUrl)
        }
    }

    fun load() {
        state.value = ChannelUiState()
        viewModelScope.launch {
            attempt { repo.channel(url) }
                .onSuccess {
                    pagers.clear()
                    state.value = ChannelUiState(loading = false, channel = it)
                    selectedTab.value = -1
                    selectedTab.value = 0
                }
                .onFailure { state.value = ChannelUiState(loading = false, error = errors.map(it)) }
        }
    }

    private fun pagerFor(index: Int): Pager<ContentItem>? {
        val tab = state.value.channel?.tabs?.getOrNull(index) ?: return null
        return pagers.getOrPut(index) {
            Pager(viewModelScope, errors, key = { it.url }, first = { repo.channelTab(tab.handler) }, more = { repo.channelTabMore(tab.handler, it) })
                .also { it.load() }
        }
    }

    fun selectTab(index: Int) { selectedTab.value = index }
    fun loadMore() { pagerFor(selectedTab.value)?.loadMore() }
    fun retryMore() { pagerFor(selectedTab.value)?.retryMore() }
    fun retryTab() { pagerFor(selectedTab.value)?.load() }
}
