package com.mytube.app.ui.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.data.importer.TakeoutImporter
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.local.SubscriptionEntity
import com.mytube.app.domain.AppError
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.ErrorMapper
import com.mytube.app.ui.components.attempt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

data class FeedStatus(
    val refreshing: Boolean = false,
    /** Every channel failed: nothing could be loaded. */
    val error: AppError? = null,
    /** Channels that couldn't be loaded on the last refresh. */
    val failedChannels: Int = 0,
)

/**
 * The subscriptions feed: latest uploads of every subscribed channel, newest first.
 * The last result is kept in Room so the tab works offline.
 */
@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val repo: YouTubeRepository,
    private val library: LibraryRepository,
    private val errors: ErrorMapper,
    private val importer: TakeoutImporter,
) : ViewModel() {

    val subscriptions: StateFlow<List<SubscriptionEntity>?> = library.observeSubscriptions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val feed: StateFlow<List<VideoItem>> = library.observeFeed()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _status = MutableStateFlow(FeedStatus())
    val status: StateFlow<FeedStatus> = _status.asStateFlow()

    init {
        // Imported or synced channels may have no picture yet.
        viewModelScope.launch { importer.fillMissingAvatars() }
        viewModelScope.launch {
            val last = library.feedLastFetched()
            if (last == null || System.currentTimeMillis() - last > STALE_MS) refresh()
        }
        // Subscribing or unsubscribing elsewhere changes the feed.
        viewModelScope.launch {
            library.observeSubscriptions()
                .map { list -> list.map { it.channelKey }.toSet() }
                .distinctUntilChanged()
                .drop(1)
                .collect { refresh() }
        }
    }

    fun refresh() {
        if (_status.value.refreshing) return
        viewModelScope.launch {
            _status.value = _status.value.copy(refreshing = true)
            val subs = library.subscriptionsNow()
            val gate = Semaphore(CONCURRENCY)
            val results = coroutineScope {
                subs.map { sub ->
                    async { gate.withPermit { attempt { repo.channelLatest(sub.url) } } }
                }.awaitAll()
            }
            val failures = results.mapNotNull { it.exceptionOrNull() }
            val items = results.flatMap { it.getOrNull().orEmpty() }
                .distinctBy { it.url }
                .sortedByDescending { it.uploadedAtMillis ?: 0 }
                .take(MAX_ITEMS)
            if (items.isNotEmpty() || subs.isEmpty()) library.replaceFeed(items)
            _status.value = FeedStatus(
                refreshing = false,
                error = if (subs.isNotEmpty() && failures.size == subs.size) errors.map(failures.first()) else null,
                failedChannels = failures.size,
            )
        }
    }

    private companion object {
        const val STALE_MS = 30 * 60 * 1000L
        const val CONCURRENCY = 6
        const val MAX_ITEMS = 300
    }
}
