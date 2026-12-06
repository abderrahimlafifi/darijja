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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ImportedChannel(val url: String, val name: String)

data class ImportedWatch(val video: VideoItem, val watchedAt: Long?)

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

    /** True once there is any history or subscription to personalise the home feed with. */
    fun observeHasPersonalData(): Flow<Boolean> = session.ownerId.flatMapLatest { o ->
        combine(videos.observeAny(o, LibraryList.HISTORY.name), subscriptions.observe(o)) { h, s -> h || s.isNotEmpty() }
    }

    suspend fun recentHistory(limit: Int): List<VideoItem> =
        videos.recent(owner, LibraryList.HISTORY.name, limit).map { it.toVideoItem() }

    suspend fun historyIds(): Set<String> = videos.activeIds(owner, LibraryList.HISTORY.name).toSet()

    // ---------- Import ----------

    /** Subscribes to every channel not subscribed yet. Returns how many were added. */
    suspend fun importSubscriptions(channels: List<ImportedChannel>): Int {
        val t = now()
        val existing = subscriptions.all(owner).mapTo(HashSet()) { it.channelKey }
        val rows = channels
            .map { channelKeyOf(it.url) to it }
            .filter { (key, _) -> key !in existing }
            .distinctBy { it.first }
            .map { (key, c) -> SubscriptionEntity(owner, key, c.url, c.name, avatarUrl = null, subscribedAt = t, updatedAt = t) }
        if (rows.isNotEmpty()) {
            subscriptions.upsertAll(rows)
            changed()
        }
        return rows.size
    }

    /**
     * Adds watched videos that are not in the history yet, newest first. Entries without a
     * date go below everything already there, in the order given.
     */
    suspend fun importHistory(entries: List<ImportedWatch>): Int {
        val list = LibraryList.HISTORY.name
        val t = now()
        val existing = videos.activeIds(owner, list).toHashSet()
        var undated = minOf(videos.oldestAddedAt(owner, list) ?: t, t)
        val rows = entries.mapNotNull { e ->
            val id = videoIdOf(e.video.url) ?: return@mapNotNull null
            if (!existing.add(id)) return@mapNotNull null
            val at = e.watchedAt ?: run { undated -= 1_000; undated }
            e.video.toEntity(owner, list, id, at, positionMs = 0).copy(updatedAt = t)
        }
        if (rows.isNotEmpty()) {
            videos.upsertAll(rows)
            changed()
        }
        return rows.size
    }

    /** Fills in a channel picture. Call [flushChanges] once after a batch. */
    suspend fun setSubscriptionAvatar(channelKey: String, avatarUrl: String) {
        subscriptions.setAvatar(owner, channelKey, avatarUrl, now())
    }

    fun flushChanges() = changed()

    // ---------- Subscriptions feed cache ----------

    suspend fun feedNow(): List<VideoItem> = feed.all(owner).map {
        VideoItem(
            url = it.url, title = it.title, uploaderName = it.uploaderName, uploaderUrl = it.uploaderUrl,
            thumbnailUrl = it.thumbnailUrl, durationSec = it.durationSec, viewCount = it.viewCount,
            uploadedText = it.uploadedText, uploadedAtMillis = it.uploadedAt, isLive = it.isLive, isShort = it.isShort,
        )
    }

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
