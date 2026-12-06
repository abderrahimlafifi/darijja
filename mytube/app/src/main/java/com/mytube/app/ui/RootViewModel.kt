package com.mytube.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.auth.AuthRepository
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.network.ConnectivityObserver
import com.mytube.app.data.settings.AppSettings
import com.mytube.app.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class RootViewModel @Inject constructor(
    settingsRepository: SettingsRepository,
    connectivity: ConnectivityObserver,
    auth: AuthRepository,
    library: LibraryRepository,
) : ViewModel() {
    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val isOnline: StateFlow<Boolean> = connectivity.isOnline
    val authState: StateFlow<AuthState> = auth.state
    /** Watch progress per video id, for the bars under thumbnails everywhere. */
    val watchProgress: StateFlow<Map<String, Float>> = library.observeProgress()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
}
