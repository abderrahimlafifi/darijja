package com.mytube.app.data.recommend

import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.data.extractor.videoIdOf
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.domain.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A personal home feed made on the phone, without a Google account: new uploads from the
 * user's subscriptions, mixed with videos YouTube lists as related to what they watched
 * recently. Videos already in the history are left out.
 */
@Singleton
class ForYouFeed @Inject constructor(
    private val repo: YouTubeRepository,
    private val library: LibraryRepository,
) {
    suspend fun build(): List<VideoItem> = coroutineScope {
        val recent = library.recentHistory(limit = 30)
        val watched = library.historyIds()
        // The latest few videos, plus a few older ones for variety on each refresh.
        val seeds = recent.take(3) + recent.drop(3).shuffled().take(3)

        val gate = Semaphore(3)
        val related = seeds.map { seed ->
            async {
                gate.withPermit {
                    attempt { repo.videoDetails(seed.url).related.filterIsInstance<VideoItem>() }
                }
            }
        }
        val uploads = async { attempt { subscriptionUploads() } }
        val relatedResults = related.awaitAll()
        val uploadsResult = uploads.await()

        fun fresh(v: VideoItem) = !v.isShort && (videoIdOf(v.url) ?: v.url) !in watched
        val sources = buildList {
            add(uploadsResult.getOrNull().orEmpty().filter(::fresh).take(40))
            relatedResults.forEach { r -> add(r.getOrNull().orEmpty().filter(::fresh).take(12)) }
        }.filter { it.isNotEmpty() }

        if (sources.isEmpty()) {
            // Nothing at all: report why (usually no internet), unless there was simply nothing to show.
            (relatedResults + uploadsResult).firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
            return@coroutineScope emptyList()
        }
        interleave(sources).distinctBy { videoIdOf(it.url) ?: it.url }.take(MAX_ITEMS)
    }

    /** Recent uploads of subscribed channels, at most a few per channel, newest first. */
    private suspend fun subscriptionUploads(): List<VideoItem> {
        val cached = library.feedNow()
        val uploads = if (cached.isNotEmpty()) {
            cached
        } else {
            // The Subscriptions tab hasn't been opened yet: sample some channels directly.
            val subs = library.subscriptionsNow().shuffled().take(8)
            val gate = Semaphore(4)
            coroutineScope {
                subs.map { sub ->
                    async { gate.withPermit { attempt { repo.channelLatest(sub.url).take(5) }.getOrDefault(emptyList()) } }
                }.awaitAll().flatten()
            }
        }
        val since = System.currentTimeMillis() - RECENT_MS
        return uploads
            .filter { (it.uploadedAtMillis ?: Long.MAX_VALUE) >= since }
            .sortedByDescending { it.uploadedAtMillis ?: 0 }
            .groupBy { it.uploaderUrl ?: it.uploaderName }
            .values.flatMap { it.take(3) }
            .sortedByDescending { it.uploadedAtMillis ?: 0 }
    }

    /** One from each source in turn, so new uploads and suggestions alternate. */
    private fun interleave(sources: List<List<VideoItem>>): List<VideoItem> {
        val out = ArrayList<VideoItem>()
        var i = 0
        while (sources.any { i < it.size }) {
            sources.forEach { s -> s.getOrNull(i)?.let(out::add) }
            i++
        }
        return out
    }

    private inline fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        const val MAX_ITEMS = 120
        const val RECENT_MS = 21L * 24 * 60 * 60 * 1000
    }
}
