package com.mytube.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.auth.AuthRepository
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.extractor.ExtractorManager
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.settings.AppSettings
import com.mytube.app.data.settings.SettingsRepository
import com.mytube.app.data.settings.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class Choice(val code: String, val label: String)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val auth: AuthRepository,
    private val library: LibraryRepository,
) : ViewModel() {

    val state: StateFlow<AppSettings?> = settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val authState: StateFlow<AuthState> = auth.state

    /** Countries YouTube's trending supports, by name. "" follows the phone. */
    val regions: List<Choice> by lazy {
        listOf(Choice("", "Same as this phone")) + ExtractorManager.supportedCountries
            .map { Choice(it.countryCode, countryName(it.countryCode)) }
            .sortedBy { it.label }
    }

    /** Languages for titles, dates and trending. "" follows the phone. */
    val languages: List<Choice> by lazy {
        listOf(Choice("", "Same as this phone")) + ExtractorManager.supportedLocalizations
            .map {
                val locale = Locale.forLanguageTag(it.localizationCode)
                val native = locale.getDisplayName(locale).replaceFirstChar { c -> c.titlecase(locale) }
                val local = locale.displayName
                Choice(it.localizationCode, if (native == local) native else "$native ($local)")
            }
            .sortedBy { it.label }
    }

    private fun edit(block: suspend SettingsRepository.() -> Unit) {
        viewModelScope.launch { settings.block() }
    }

    fun setTheme(mode: ThemeMode) = edit { setThemeMode(mode) }
    fun setDynamicColor(enabled: Boolean) = edit { setDynamicColor(enabled) }
    fun setQuality(quality: String) = edit { setDefaultQuality(quality) }
    fun setRegion(code: String) = edit { setRegion(code) }
    fun setLanguage(code: String) = edit { setLanguage(code) }
    fun setAutoplay(enabled: Boolean) = edit { setAutoplayNext(enabled) }
    fun setResume(enabled: Boolean) = edit { setResumePlayback(enabled) }
    fun setAutoPip(enabled: Boolean) = edit { setAutoPip(enabled) }

    fun clearHistory() {
        viewModelScope.launch { library.clearHistory() }
    }

    /** Shows the sign-in screen, which replaces the app until the user signs in or skips. */
    fun signIn() = edit { setUseWithoutAccount(false) }

    fun signOut() {
        auth.signOut()
        edit { setUseWithoutAccount(false) }
    }
}

private fun countryName(code: String): String =
    runCatching { Locale.Builder().setRegion(code).build().displayCountry }.getOrNull()?.ifBlank { null } ?: code
