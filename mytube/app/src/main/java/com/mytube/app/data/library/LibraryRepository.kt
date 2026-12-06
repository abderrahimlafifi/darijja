package com.mytube.app.data.library

import com.mytube.app.data.extractor.channelKeyOf
import com.mytube.app.data.extractor.videoIdOf
import com.mytube.app.data.local.FeedDao
import com.mytube.app.data.local.LibraryVideoDao
import com.mytube.app.data.local.LibraryVideoEntity
import com.mytube.app.data.local.PlaylistDao
import com.mytube.app.data.local.PlaylistEntity
import com.mytube.app.data.local.PlaylistSummary
import com.mytube.app.data.local.PlaylistVideoEntity
import com.mytube.app.data.local.SubscriptionDao
import com.mytube.app.data.local.SubscriptionEntity
import com.mytube.app.domain.VideoItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class LibraryList(val label: String) {
    HISTORY("History"),
    LIKED("Liked videos"),
    WATCH_LATER("Watch later"),
}

/** Callback the sync layer installs to hear about local changes. */
fun interface ChangeListener { fun onLocalChange() }

/**
 * Local-first store for everything the user owns: history (with resume positions),
 * liked videos, watch later, subscriptions and playlists. Room is the source of truth;
 * every write marks rows dirty so the sync worker can push them to Firestore.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class LibraryRepository @Inject constructor(
    private val session: UserSession,
    private val videos: LibraryVideoDao,
    private val subscriptions: SubscriptionDao,
    private val playlists: PlaylistDao,
    private val feed: FeedDao,
) {
    @Volatile var changeListener: ChangeListener? = null

    private val owner get() = session.current
    private fun now() = System.currentTimeMillis()
    private fun changed() { changeListener?.onLocalChange() }

    // ---------- Video lists (history, liked, watch later) ----------

    fun observeList(list: LibraryList): Flow<List<VideoItem>> =
        session.ownerId.flatMapLatest { o -> videos.observe(o, list.name) }
            .map { rows -> rows.map { it.toVideoItem() } }

    fun observeHistoryEntries(): Flow<List<LibraryVideoEntity>> =
        session.ownerId.flatMapLatest { o -> videos.observe(o, LibraryList.HISTORY.name) }

    fun isInList(list: LibraryList, videoUrl: String): Flow<Boolean> {
        val id = videoIdOf(videoUrl) ?: videoUrl
        return session.ownerId.flatMapLatest { o -> videos.observeContains(o, list.name, id) }
    }

    /** Watch progress (0..1) per video id, for the red bar under thumbnails. */
    fun observeProgress(): Flow<Map<String, Float>> =
        session.ownerId.flatMapLatest { o -> videos.observeProgress(o) }
            .map { rows ->
                rows.filter { it.durationSec > 0 }
                    .associate { it.videoId to (it.positionMs / 1000f / it.durationSec).coerceIn(0f, 1f) }
            }

    suspend fun add(list: LibraryList, video: VideoItem) {
        val id = videoIdOf(video.url) ?: return
        val t = now()
        val existing = videos.get(owner, list.name, id)
        videos.upsert(video.toEntity(owner, list.name, id, t, positionMs = existing?.positionMs ?: 0))
        changed()
    }

    suspend fun remove(list: LibraryList, videoUrl: String) {
        val id = videoIdOf(videoUrl) ?: videoUrl
        val existing = videos.get(owner, list.name, id) ?: return
        videos.upsert(existing.copy(deleted = true, dirty = true, updatedAt = now()))
        changed()
    }

    /** Returns true when the video is now in the list. */
    suspend fun toggle(list: LibraryList, video: VideoItem): Boolean {
        val id = videoIdOf(video.url) ?: return false
        val existing = videos.get(owner, list.name, id)
        return if (existing != null && !existing.deleted) {
            remove(list, video.url); false
        } else {
            add(list, video); true
        }
    }

    suspend fun clearHistory() {
        videos.softDeleteAll(owner, LibraryList.HISTORY.name, now())
        changed()
    }

    /** Called when a video starts playing: moves it to the top of history. */
    suspend fun recordWatch(video: VideoItem) {
        add(LibraryList.HISTORY, video)
    }

    /** Saves the resume position. Deliberately does not trigger a sync on its own. */
    suspend fun savePosition(videoUrl: String, positionMs: Long) {
        val id = videoIdOf(videoUrl) ?: return
        videos.updatePosition(owner, id, positionMs.coerceAtLeast(0), now())
    }

    /** Where to resume [videoUrl]: 0 when never watched, nearly finished or barely started. */
    suspend fun resumePositionMs(videoUrl: String, durationSec: Long): Long {
        val id = videoIdOf(videoUrl) ?: return 0
        val entry = videos.get(owner, LibraryList.HISTORY.name, id) ?: return 0
        if (entry.deleted) return 0
        val pos = entry.positionMs
        val durationMs = durationSec * 1000
        return when {
            pos < 5_000 -> 0
            durationMs > 0 && pos > durationMs - 15_000 -> 0
            else -> pos
        }
    }

    // ---------- Subscriptions ----------

    fun observeSubscriptions(): Flow<List<SubscriptionEntity>> =
        session.ownerId.flatMapLatest { o -> subscriptions.observe(o) }

    suspend fun subscriptionsNow(): List<SubscriptionEntity> = subscriptions.all(owner)

    fun isSubscribed(channelUrl: String): Flow<Boolean> =
        session.ownerId.flatMapLatest { o -> subscriptions.observeIsSubscribed(o, channelKeyOf(channelUrl)) }

    suspend fun subscribe(channelUrl: String, name: String, avatarUrl: String?) {
        val t = now()
        subscriptions.upsert(
            SubscriptionEntity(owner, channelKeyOf(channelUrl), channelUrl, name, avatarUrl, subscribedAt = t, updatedAt = t),
        )
        changed()
    }

    suspend fun unsubscribe(channelUrl: String) {
        val key = channelKeyOf(channelUrl)
        val existing = subscriptions.get(owner, key) ?: return
        subscriptions.upsert(existing.copy(deleted = true, dirty = true, updatedAt = now()))
        changed()
    }

    // ---------- Playlists ----------

    fun observePlaylists(): Flow<List<PlaylistSummary>> =
        session.ownerId.flatMapLatest { o -> playlists.observeSummaries(o) }

    fun observePlaylist(id: String): Flow<PlaylistEntity?> =
        session.ownerId.flatMapLatest { o -> playlists.observePlaylist(o, id) }

    fun observePlaylistVideos(id: String): Flow<List<VideoItem>> =
        session.ownerId.flatMapLatest { o -> playlists.observeVideos(o, id) }
            .map { rows -> rows.map { it.toVideoItem() } }

    suspend fun createPlaylist(name: String): String {
        val id = UUID.randomUUID().toString()
        val t = now()
        playlists.upsert(PlaylistEntity(owner, id, name.trim().ifEmpty { "Playlist" }, createdAt = t, updatedAt = t))
        changed()
        return id
    }

    suspend fun renamePlaylist(id: String, name: String) {
        val p = playlists.get(owner, id) ?: return
        playlists.upsert(p.copy(name = name.trim().ifEmpty { p.name }, updatedAt = now(), dirty = true))
        changed()
    }

    suspend fun deletePlaylist(id: String) {
        val p = playlists.get(owner, id) ?: return
        playlists.deleteAllVideos(owner, id)
        playlists.upsert(p.copy(deleted = true, updatedAt = now(), dirty = true))
        changed()
    }

    suspend fun addToPlaylist(id: String, video: VideoItem) {
        val p = playlists.get(owner, id) ?: return
        val videoId = videoIdOf(video.url) ?: return
        val t = now()
        playlists.upsertVideo(
            PlaylistVideoEntity(
                owner, id, videoId, video.url, video.title, video.uploaderName, video.uploaderUrl,
                video.thumbnailUrl, video.durationSec, position = playlists.maxPosition(owner, id) + 1, addedAt = t,
            ),
        )
        playlists.upsert(p.copy(updatedAt = t, dirty = true))
        changed()
    }

    suspend fun removeFromPlaylist(id: String, videoUrl: String) {
        val p = playlists.get(owner, id) ?: return
        playlists.deleteVideo(owner, id, videoIdOf(videoUrl) ?: videoUrl)
        playlists.upsert(p.copy(updatedAt = now(), dirty = true))
        changed()
    }

    // ---------- Subscriptions feed cache ----------

    fun observeFeed() = session.ownerId.flatMapLatest { o -> feed.observe(o) }
        .map { rows ->
            rows.map {
                VideoItem(
                    url = it.url, title = it.title, uploaderName = it.uploaderName, uploaderUrl = it.uploaderUrl,
                    thumbnailUrl = it.thumbnailUrl, durationSec = it.durationSec, viewCount = it.viewCount,
                    uploadedText = it.uploadedText, uploadedAtMillis = it.uploadedAt, isLive = it.isLive, isShort = it.isShort,
                )
            }
        }

    suspend fun feedLastFetched(): Long? = feed.lastFetched(owner)

    suspend fun replaceFeed(items: List<VideoItem>) {
        val t = now()
        feed.replace(
            owner,
            items.map {
                com.mytube.app.data.local.FeedVideoEntity(
                    owner, it.url, it.title, it.uploaderName, it.uploaderUrl, it.thumbnailUrl, it.durationSec,
                    it.viewCount, it.uploadedText, it.uploadedAtMillis, it.isLive, it.isShort, t,
                )
            },
        )
    }
}

private fun VideoItem.toEntity(owner: String, list: String, videoId: String, t: Long, positionMs: Long) = LibraryVideoEntity(
    ownerId = owner,
    list = list,
    videoId = videoId,
    url = url,
    title = title,
    uploaderName = uploaderName,
    uploaderUrl = uploaderUrl,
    thumbnailUrl = thumbnailUrl,
    durationSec = durationSec,
    positionMs = positionMs,
    addedAt = t,
    updatedAt = t,
    deleted = false,
    dirty = true,
)

fun LibraryVideoEntity.toVideoItem() = VideoItem(
    url = url,
    title = title,
    uploaderName = uploaderName,
    uploaderUrl = uploaderUrl,
    thumbnailUrl = thumbnailUrl,
    durationSec = durationSec,
)

fun PlaylistVideoEntity.toVideoItem() = VideoItem(
    url = url,
    title = title,
    uploaderName = uploaderName,
    uploaderUrl = uploaderUrl,
    thumbnailUrl = thumbnailUrl,
    durationSec = durationSec,
)
