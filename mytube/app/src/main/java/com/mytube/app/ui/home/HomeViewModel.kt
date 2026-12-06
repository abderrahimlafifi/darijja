package com.mytube.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.domain.AppError
import com.mytube.app.domain.KioskTab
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repo: YouTubeRepository,
    private val errors: ErrorMapper,
) : ViewModel() {

    val kiosks = MutableStateFlow<List<KioskTab>>(emptyList())
    val kiosksError = MutableStateFlow<AppError?>(null)
    val selected = MutableStateFlow<String?>(null)

    private val pagers = mutableMapOf<String, Pager<VideoItem>>()

    val content: StateFlow<ListState<VideoItem>> = selected
        .flatMapLatest { id -> if (id == null) flowOf(ListState()) else pagerFor(id).state }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListState())

    init { loadKiosks() }

    fun loadKiosks() {
        kiosksError.value = null
        viewModelScope.launch {
            attempt { repo.kiosks() }
                .onSuccess {
                    kiosks.value = it
                    if (selected.value == null) select(it.firstOrNull()?.id ?: return@onSuccess)
                }
                .onFailure { kiosksError.value = errors.map(it) }
        }
    }

    private fun pagerFor(id: String): Pager<VideoItem> = pagers.getOrPut(id) {
        Pager(viewModelScope, errors, key = { it.url }, first = { repo.kiosk(id) }, more = { repo.kioskMore(id, it) })
            .also { it.load() }
    }

    fun select(id: String) { selected.value = id }

    fun refresh() { selected.value?.let { pagerFor(it).load(refresh = true) } }
    fun retry() { selected.value?.let { pagerFor(it).load() } ?: loadKiosks() }
    fun loadMore() { selected.value?.let { pagerFor(it).loadMore() } }
    fun retryMore() { selected.value?.let { pagerFor(it).retryMore() } }
}
