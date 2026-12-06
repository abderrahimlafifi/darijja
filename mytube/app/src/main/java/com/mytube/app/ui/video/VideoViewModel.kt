package com.mytube.app.ui.video

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.domain.AppError
import com.mytube.app.domain.Comment
import com.mytube.app.domain.Paged
import com.mytube.app.domain.VideoDetails
import com.mytube.app.domain.VideoItem
import com.mytube.app.player.PlaybackManager
import com.mytube.app.ui.components.ErrorMapper
import com.mytube.app.ui.components.Pager
import com.mytube.app.ui.components.attempt
import com.mytube.app.ui.navigation.VideoRoute
import com.mytube.app.util.parseStartSeconds
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VideoUiState(
    val loading: Boolean = true,
    val error: AppError? = null,
    val details: VideoDetails? = null,
)

@HiltViewModel
class VideoViewModel @Inject constructor(
    private val repo: YouTubeRepository,
    private val errors: ErrorMapper,
    private val playback: PlaybackManager,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val url: String = savedStateHandle.toRoute<VideoRoute>().url

    private val _state = MutableStateFlow(VideoUiState())
    val state = _state.asStateFlow()

    val commentsDisabled = MutableStateFlow(false)
    val commentsCount = MutableStateFlow(-1)
    val comments = Pager<Comment>(
        viewModelScope, errors, key = { it.id },
        first = {
            val page = repo.comments(url)
            commentsDisabled.value = page.disabled
            commentsCount.value = page.totalCount
            Paged(page.comments, page.nextPage)
        },
        more = { page -> repo.commentsMore(url, page).let { Paged(it.comments, it.nextPage) } },
    )
    private var commentsRequested = false
    private var autoplayed = false

    init { load() }

    fun load(forceRefresh: Boolean = false) {
        _state.value = VideoUiState()
        viewModelScope.launch {
            attempt { repo.videoDetails(url, forceRefresh) }
                .onSuccess { details ->
                    _state.value = VideoUiState(loading = false, details = details)
                    // Start playback the first time the page loads, unless this video is
                    // already playing (opened from the mini player or a queue).
                    if (!autoplayed) {
                        autoplayed = true
                        if (!playback.isCurrent(url)) play(details)
                    }
                }
                .onFailure { _state.value = VideoUiState(loading = false, error = errors.map(it)) }
        }
    }

    /** Plays this video, followed by its related videos as the queue. */
    fun play() {
        _state.value.details?.let(::play)
    }

    private fun play(details: VideoDetails) {
        val queue = listOf(details.toVideoItem()) + details.related.filterIsInstance<VideoItem>()
        playback.play(queue, startIndex = 0, startPositionMs = parseStartSeconds(url)?.times(1000))
    }

    fun ensureComments() {
        if (commentsRequested) return
        commentsRequested = true
        comments.load()
    }
}
