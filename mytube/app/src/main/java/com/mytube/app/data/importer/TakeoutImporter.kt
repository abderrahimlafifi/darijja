package com.mytube.app.data.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.data.library.ImportedChannel
import com.mytube.app.data.library.ImportedWatch
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.di.ApplicationScope
import com.mytube.app.di.IoDispatcher
import com.mytube.app.domain.VideoItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** A problem with the chosen file, worded for the user. */
class TakeoutException(message: String) : Exception(message)

data class ImportSummary(
    val channelsFound: Int,
    val channelsAdded: Int,
    val historyFound: Int,
    val historyAdded: Int,
)

/**
 * Brings a Google Takeout export of YouTube data into the library: subscriptions and the
 * most recent watch history. Everything happens on the phone; nothing is sent anywhere.
 */
@Singleton
class TakeoutImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val repo: YouTubeRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val avatarJob = Mutex()

    suspend fun import(uri: Uri): ImportSummary {
        val data = withContext(io) {
            try {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: throw TakeoutException("This file can't be opened.")
                val name = displayName(uri)
                if (name != null && (name.endsWith(".tgz", true) || name.endsWith(".tar.gz", true))) {
                    stream.close()
                    throw TakeoutException("MyTube reads .zip files. Export again from Google Takeout and choose the .zip file type.")
                }
                stream.use { TakeoutParser.parse(it, name) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TakeoutException) {
                throw e
            } catch (e: IOException) {
                throw TakeoutException("This file can't be read. If it is still downloading, wait until it finishes.")
            } catch (e: SecurityException) {
                throw TakeoutException("MyTube isn't allowed to open this file. Choose it again.")
            }
        }
        if (data.isEmpty) {
            throw TakeoutException(
                "No YouTube subscriptions or watch history were found in this file. " +
                    "Choose the .zip file from Google Takeout, with \"subscriptions\" or \"history\" selected.",
            )
        }
        val channelsAdded = library.importSubscriptions(data.channels.map { ImportedChannel(it.url, it.name) })
        val historyAdded = library.importHistory(
            data.history.map { w ->
                ImportedWatch(
                    VideoItem(
                        url = w.url,
                        title = w.title,
                        uploaderName = w.channelName.orEmpty(),
                        uploaderUrl = w.channelUrl,
                        thumbnailUrl = w.thumbnailUrl,
                        durationSec = 0,
                    ),
                    w.watchedAt,
                )
            },
        )
        if (channelsAdded > 0) scope.launch { fillMissingAvatars() }
        return ImportSummary(data.channels.size, channelsAdded, data.history.size, historyAdded)
    }

    /**
     * Takeout has no channel pictures: fetch them in the background. Safe to call often;
     * it does nothing when every subscription has a picture or a run is in progress.
     */
    suspend fun fillMissingAvatars() {
        if (!avatarJob.tryLock()) return
        try {
            val missing = library.subscriptionsNow().filter { it.avatarUrl.isNullOrBlank() }
            if (missing.isEmpty()) return
            val gate = Semaphore(4)
            coroutineScope {
                missing.forEach { sub ->
                    launch {
                        gate.withPermit {
                            val avatar = try {
                                repo.channel(sub.url).avatarUrl
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (!avatar.isNullOrBlank()) library.setSubscriptionAvatar(sub.channelKey, avatar)
                        }
                    }
                }
            }
            library.flushChanges()
        } finally {
            avatarJob.unlock()
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
