package com.mytube.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.recommend.ForYouFeed
import com.mytube.app.domain.AppError
import com.mytube.app.domain.KioskTab
import com.mytube.app.domain.Paged
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.ErrorMapper
import com.mytube.app.ui.components.ListState
import com.mytube.app.ui.components.Pager
import com.mytube.app.ui.components.attempt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

const val FOR_YOU = "for_you"

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repo: YouTubeRepository,
    private val errors: ErrorMapper,
    private val forYou: ForYouFeed,
    library: LibraryRepository,
) : ViewModel() {

    private val remoteKiosks = MutableStateFlow<List<KioskTab>>(emptyList())

    /** "For you" first once there is history or subscriptions, then YouTube's own lists. */
    val kiosks: StateFlow<List<KioskTab>> = combine(remoteKiosks, library.observeHasPersonalData()) { remote, personal ->
        if (personal) listOf(KioskTab(FOR_YOU, "For you")) + remote else remote
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val kiosksError = MutableStateFlow<AppError?>(null)
    val selected = MutableStateFlow<String?>(null)

    /** The user chose a tab: stop moving the selection to "For you" when it appears. */
    private var userPicked = false

    private val pagers = mutableMapOf<String, Pager<VideoItem>>()

    val content: StateFlow<ListState<VideoItem>> = selected
        .flatMapLatest { id -> if (id == null) flowOf(ListState()) else pagerFor(id).state }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListState())

    init {
        loadKiosks()
        viewModelScope.launch {
            kiosks.collect { tabs ->
                val first = tabs.firstOrNull() ?: return@collect
                val current = selected.value
                if (current == null || tabs.none { it.id == current } || (!userPicked && first.id == FOR_YOU)) {
                    selected.value = first.id
                }
            }
        }
    }

    fun loadKiosks() {
        kiosksError.value = null
        viewModelScope.launch {
            attempt { repo.kiosks() }
                .onSuccess { remoteKiosks.value = it }
                .onFailure { kiosksError.value = errors.map(it) }
        }
    }

    private fun pagerFor(id: String): Pager<VideoItem> = pagers.getOrPut(id) {
        if (id == FOR_YOU) {
            Pager(viewModelScope, errors, key = { it.url }, first = { Paged(forYou.build(), null) }, more = { Paged(emptyList(), null) })
        } else {
            Pager(viewModelScope, errors, key = { it.url }, first = { repo.kiosk(id) }, more = { repo.kioskMore(id, it) })
        }.also { it.load() }
    }

    fun select(id: String) {
        userPicked = true
        selected.value = id
    }

    fun refresh() { selected.value?.let { pagerFor(it).load(refresh = true) } }
    fun retry() { selected.value?.let { pagerFor(it).load() } ?: loadKiosks() }
    fun loadMore() { selected.value?.let { pagerFor(it).loadMore() } }
    fun retryMore() { selected.value?.let { pagerFor(it).retryMore() } }
}
