package com.mytube.app.ui.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.domain.Paged
import com.mytube.app.domain.PlaylistDetails
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.ErrorMapper
import com.mytube.app.ui.components.Pager
import com.mytube.app.ui.navigation.PlaylistRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    private val repo: YouTubeRepository,
    errors: ErrorMapper,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val url = savedStateHandle.toRoute<PlaylistRoute>().url
    val details = MutableStateFlow<PlaylistDetails?>(null)

    private val pager = Pager(
        viewModelScope, errors, key = { it.url },
        first = {
            val playlist = repo.playlist(url)
            details.value = playlist
            Paged(playlist.items, playlist.nextPage)
        },
        more = { repo.playlistMore(url, it) },
    )
    val items = pager.state

    init { pager.load() }

    fun retry() = pager.load()
    fun loadMore() = pager.loadMore()
    fun retryMore() = pager.retryMore()
}
