package com.mytube.app.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Quality labels offered in settings. "best" picks the highest available stream. */
val QUALITY_OPTIONS = listOf("best", "2160p", "1440p", "1080p", "720p", "480p", "360p", "240p", "144p")

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val defaultQuality: String = "720p",
    /** Content country code such as "US". Empty means: follow the device. */
    val region: String = "",
    /** Language code such as "en" or "fr". Empty means: follow the device. */
    val language: String = "",
    val autoplayNext: Boolean = true,
    val resumePlayback: Boolean = true,
    val notificationPermissionAsked: Boolean = false,
    /** The user chose to use the app without an account (library stays on this device). */
    val useWithoutAccount: Boolean = false,
    /** Enter Picture in Picture when leaving the app while a video plays. */
    val autoPip: Boolean = true,
)

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val QUALITY = stringPreferencesKey("default_quality")
        val REGION = stringPreferencesKey("region")
        val LANGUAGE = stringPreferencesKey("language")
        val AUTOPLAY = booleanPreferencesKey("autoplay_next")
        val RESUME = booleanPreferencesKey("resume_playback")
        val NOTIF_ASKED = booleanPreferencesKey("notification_permission_asked")
        val NO_ACCOUNT = booleanPreferencesKey("use_without_account")
        val AUTO_PIP = booleanPreferencesKey("auto_pip")
    }

    val settings: Flow<AppSettings> = dataStore.data
        .catch { if (it is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw it }
        .map { p ->
            AppSettings(
                themeMode = p[Keys.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
                dynamicColor = p[Keys.DYNAMIC_COLOR] ?: false,
                defaultQuality = p[Keys.QUALITY] ?: "720p",
                region = p[Keys.REGION] ?: "",
                language = p[Keys.LANGUAGE] ?: "",
                autoplayNext = p[Keys.AUTOPLAY] ?: true,
                resumePlayback = p[Keys.RESUME] ?: true,
                notificationPermissionAsked = p[Keys.NOTIF_ASKED] ?: false,
                useWithoutAccount = p[Keys.NO_ACCOUNT] ?: false,
                autoPip = p[Keys.AUTO_PIP] ?: true,
            )
        }
        .distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    suspend fun setThemeMode(mode: ThemeMode) = dataStore.edit { it[Keys.THEME] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun setDefaultQuality(quality: String) = dataStore.edit { it[Keys.QUALITY] = quality }
    suspend fun setRegion(region: String) = dataStore.edit { it[Keys.REGION] = region }
    suspend fun setLanguage(language: String) = dataStore.edit { it[Keys.LANGUAGE] = language }
    suspend fun setAutoplayNext(enabled: Boolean) = dataStore.edit { it[Keys.AUTOPLAY] = enabled }
    suspend fun setResumePlayback(enabled: Boolean) = dataStore.edit { it[Keys.RESUME] = enabled }
    suspend fun setNotificationPermissionAsked() = dataStore.edit { it[Keys.NOTIF_ASKED] = true }
    suspend fun setUseWithoutAccount(enabled: Boolean) = dataStore.edit { it[Keys.NO_ACCOUNT] = enabled }
    suspend fun setAutoPip(enabled: Boolean) = dataStore.edit { it[Keys.AUTO_PIP] = enabled }

    /** Per-account sync bookmark: newest remote updatedAt already pulled, per collection. */
    suspend fun lastPulled(uid: String, collection: String): Long =
        dataStore.data.first()[longPreferencesKey("sync_${uid}_$collection")] ?: 0L

    suspend fun setLastPulled(uid: String, collection: String, value: Long) =
        dataStore.edit { it[longPreferencesKey("sync_${uid}_$collection")] = value }
}
