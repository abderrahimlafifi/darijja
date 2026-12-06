package com.mytube.app.ui.components

import com.mytube.app.data.network.ConnectivityObserver
import com.mytube.app.domain.AppError
import com.mytube.app.domain.Paged
import com.mytube.app.domain.toAppError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import javax.inject.Inject
import javax.inject.Singleton

data class ListState<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: AppError? = null,
    val nextPage: Page? = null,
    val loadingMore: Boolean = false,
    val loadMoreError: AppError? = null,
) {
    val canLoadMore: Boolean get() = nextPage != null && !loadingMore && loadMoreError == null
}

/** Maps throwables to [AppError], knowing whether the device is online. */
@Singleton
class ErrorMapper @Inject constructor(private val connectivity: ConnectivityObserver) {
    fun map(t: Throwable): AppError = t.toAppError(connectivity.checkNow())
}

/** Runs [block], rethrowing coroutine cancellation instead of treating it as an error. */
suspend inline fun <T> attempt(crossinline block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

/**
 * Infinite list loader shared by feeds, search results, channel tabs and comments.
 * Duplicates (same key) are dropped because YouTube sometimes repeats items across pages.
 */
class Pager<T>(
    private val scope: CoroutineScope,
    private val errors: ErrorMapper,
    private val key: (T) -> Any = { it as Any },
    private val first: suspend () -> Paged<T>,
    private val more: suspend (Page) -> Paged<T>,
) {
    private val _state = MutableStateFlow(ListState<T>())
    val state: StateFlow<ListState<T>> = _state.asStateFlow()
    private var job: Job? = null

    fun load(refresh: Boolean = false) {
        job?.cancel()
        _state.update {
            if (refresh && it.items.isNotEmpty()) it.copy(refreshing = true, loadMoreError = null)
            else ListState(loading = true)
        }
        job = scope.launch {
            attempt { first() }
                .onSuccess { page ->
                    _state.value = ListState(items = page.items.distinctBy(key), loading = false, nextPage = page.nextPage)
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, refreshing = false, error = if (it.items.isEmpty()) errors.map(e) else null) }
                }
        }
    }

    fun loadMore() {
        val current = _state.value
        val page = current.nextPage ?: return
        if (current.loadingMore || current.loading) return
        _state.update { it.copy(loadingMore = true, loadMoreError = null) }
        job = scope.launch {
            attempt { more(page) }
                .onSuccess { next ->
                    _state.update { s ->
                        val seen = s.items.map(key).toHashSet()
                        s.copy(
                            items = s.items + next.items.filter { seen.add(key(it)) },
                            nextPage = next.nextPage,
                            loadingMore = false,
                        )
                    }
                }
                .onFailure { e -> _state.update { it.copy(loadingMore = false, loadMoreError = errors.map(e)) } }
        }
    }

    fun retryMore() {
        _state.update { it.copy(loadMoreError = null) }
        loadMore()
    }
}
