package com.mytube.app.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.mytube.app.data.auth.AuthRepository
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.library.LibraryList
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.local.PlaylistEntity
import com.mytube.app.data.local.PlaylistSummary
import com.mytube.app.data.settings.SettingsRepository
import com.mytube.app.data.sync.SyncScheduler
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.navigation.LocalPlaylistRoute
import com.mytube.app.ui.navigation.VideoListRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private fun <T> ViewModel.state(flow: kotlinx.coroutines.flow.Flow<T>, initial: T): StateFlow<T> =
    flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initial)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
    private val sync: SyncScheduler,
) : ViewModel() {
    val history = state(library.observeList(LibraryList.HISTORY), emptyList())
    val watchLater = state(library.observeList(LibraryList.WATCH_LATER), emptyList())
    val liked = state(library.observeList(LibraryList.LIKED), emptyList())
    val playlists = state(library.observePlaylists(), emptyList<PlaylistSummary>())
    val authState: StateFlow<AuthState> = auth.state
    val syncing = state(sync.isSyncing, false)

    fun createPlaylist(name: String) {
        viewModelScope.launch { library.createPlaylist(name) }
    }

    /** Shows the sign-in screen (it replaces the app until the user signs in or skips again). */
    fun signIn() {
        viewModelScope.launch { settings.setUseWithoutAccount(false) }
    }

    fun syncNow() = sync.requestSync()
}

@HiltViewModel
class VideoListViewModel @Inject constructor(
    private val library: LibraryRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    val list: LibraryList = LibraryList.valueOf(savedStateHandle.toRoute<VideoListRoute>().list)
    val videos: StateFlow<List<VideoItem>?> = state(library.observeList(list), null)

    fun remove(video: VideoItem) {
        viewModelScope.launch { library.remove(list, video.url) }
    }

    fun clearAll() {
        viewModelScope.launch {
            if (list == LibraryList.HISTORY) library.clearHistory()
            else videos.value.orEmpty().forEach { library.remove(list, it.url) }
        }
    }
}

@HiltViewModel
class LocalPlaylistViewModel @Inject constructor(
    private val library: LibraryRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    val id: String = savedStateHandle.toRoute<LocalPlaylistRoute>().id
    val playlist: StateFlow<PlaylistEntity?> = state(library.observePlaylist(id), null)
    val videos: StateFlow<List<VideoItem>> = state(library.observePlaylistVideos(id), emptyList())

    fun rename(name: String) {
        viewModelScope.launch { library.renamePlaylist(id, name) }
    }

    fun delete() {
        viewModelScope.launch { library.deletePlaylist(id) }
    }

    fun remove(video: VideoItem) {
        viewModelScope.launch { library.removeFromPlaylist(id, video.url) }
    }
}
