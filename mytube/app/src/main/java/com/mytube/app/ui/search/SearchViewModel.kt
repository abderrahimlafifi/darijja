package com.mytube.app.ui.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.mytube.app.data.extractor.SearchFilter
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.Paged
import com.mytube.app.ui.components.ErrorMapper
import com.mytube.app.ui.components.ListState
import com.mytube.app.ui.components.Pager
import com.mytube.app.ui.navigation.SearchRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repo: YouTubeRepository,
    private val errors: ErrorMapper,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val initial = savedStateHandle.toRoute<SearchRoute>().query

    /** Text currently in the search field. */
    val query = MutableStateFlow(initial)
    /** Query that results are shown for (null while the user is still typing). */
    val submitted = MutableStateFlow<String?>(initial.takeIf { it.isNotBlank() })
    val filter = MutableStateFlow(SearchFilter.ALL)
    val correction = MutableStateFlow<String?>(null)

    private var pager: Pager<ContentItem>? = null
    private val pagerState = MutableStateFlow<StateFlow<ListState<ContentItem>>?>(null)

    val results: StateFlow<ListState<ContentItem>> = pagerState
        .flatMapLatest { it ?: flowOf(ListState(loading = false)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ListState(loading = false))

    val suggestions: StateFlow<List<String>> = query
        .debounce(250)
        .distinctUntilChanged()
        .flatMapLatest { q ->
            if (q.isBlank()) flowOf(emptyList())
            else flow { emit(runCatching { repo.suggestions(q) }.getOrDefault(emptyList())) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init { submitted.value?.let { runSearch(it) } }

    fun onQueryChange(text: String) {
        query.value = text
        submitted.value = null
    }

    fun submit(text: String = query.value) {
        val q = text.trim()
        if (q.isEmpty()) return
        query.value = q
        submitted.value = q
        runSearch(q)
    }

    fun setFilter(value: SearchFilter) {
        if (filter.value == value) return
        filter.value = value
        submitted.value?.let { runSearch(it) }
    }

    private fun runSearch(q: String) {
        val f = filter.value
        correction.value = null
        val p = Pager(
            viewModelScope, errors, key = { it.url },
            first = {
                val result = repo.search(q, f)
                correction.value = result.suggestion
                Paged(result.items, result.nextPage)
            },
            more = { repo.searchMore(q, f, it) },
        )
        pager = p
        pagerState.value = p.state
        p.load()
    }

    fun retry() { submitted.value?.let { runSearch(it) } }
    fun loadMore() { pager?.loadMore() }
    fun retryMore() { pager?.retryMore() }
}
