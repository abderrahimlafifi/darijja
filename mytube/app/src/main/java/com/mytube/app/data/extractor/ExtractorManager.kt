package com.mytube.app.data.extractor

import com.mytube.app.data.settings.SettingsRepository
import com.mytube.app.di.ApplicationScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns NewPipeExtractor's global state: the downloader and the localization
 * (interface language + content country used for trending and search).
 */
@Singleton
class ExtractorManager @Inject constructor(
    private val downloader: OkHttpDownloader,
    private val settings: SettingsRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val ready = CompletableDeferred<Unit>()
    @Volatile private var started = false

    fun start() {
        if (started) return
        started = true
        NewPipe.init(downloader, resolveLocalization(""), resolveCountry(""))
        scope.launch {
            settings.settings
                .map { it.language to it.region }
                .distinctUntilChanged()
                .collect { (language, region) ->
                    NewPipe.setupLocalization(resolveLocalization(language), resolveCountry(region))
                    ready.complete(Unit)
                }
        }
    }

    /** Waits (briefly) until saved region / language are applied. */
    suspend fun awaitReady() {
        start()
        withTimeoutOrNull(1500) { ready.await() }
    }

    companion object {
        val supportedLocalizations: List<Localization>
            get() = ServiceList.YouTube.supportedLocalizations

        val supportedCountries: List<ContentCountry>
            get() = ServiceList.YouTube.supportedCountries

        fun resolveLocalization(code: String): Localization {
            val supported = supportedLocalizations
            if (code.isNotBlank()) {
                supported.firstOrNull { it.localizationCode.equals(code, ignoreCase = true) }?.let { return it }
            }
            val device = Locale.getDefault()
            return supported.firstOrNull {
                it.languageCode == device.language && it.getCountryCode() == device.country
            } ?: supported.firstOrNull { it.languageCode == device.language }
                ?: Localization.DEFAULT
        }

        fun resolveCountry(code: String): ContentCountry {
            val supported = supportedCountries
            val wanted = code.ifBlank { Locale.getDefault().country }
            return supported.firstOrNull { it.countryCode.equals(wanted, ignoreCase = true) }
                ?: ContentCountry.DEFAULT
        }
    }
}
