package com.mytube.app.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryVideoDao {
    @Query("SELECT * FROM library_videos WHERE ownerId = :owner AND list = :list AND deleted = 0 ORDER BY addedAt DESC")
    fun observe(owner: String, list: String): Flow<List<LibraryVideoEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM library_videos WHERE ownerId = :owner AND list = :list AND videoId = :videoId AND deleted = 0)")
    fun observeContains(owner: String, list: String, videoId: String): Flow<Boolean>

    @Query("SELECT * FROM library_videos WHERE ownerId = :owner AND list = :list AND videoId = :videoId")
    suspend fun get(owner: String, list: String, videoId: String): LibraryVideoEntity?

    @Query("SELECT videoId, positionMs, durationSec FROM library_videos WHERE ownerId = :owner AND list = 'HISTORY' AND deleted = 0 AND positionMs > 0")
    fun observeProgress(owner: String): Flow<List<ProgressRow>>

    @Upsert
    suspend fun upsert(entity: LibraryVideoEntity)

    @Upsert
    suspend fun upsertAll(entities: List<LibraryVideoEntity>)

    @Query("SELECT videoId FROM library_videos WHERE ownerId = :owner AND list = :list AND deleted = 0")
    suspend fun activeIds(owner: String, list: String): List<String>

    @Query("SELECT MIN(addedAt) FROM library_videos WHERE ownerId = :owner AND list = :list AND deleted = 0")
    suspend fun oldestAddedAt(owner: String, list: String): Long?

    @Query("SELECT * FROM library_videos WHERE ownerId = :owner AND list = :list AND deleted = 0 ORDER BY addedAt DESC LIMIT :limit")
    suspend fun recent(owner: String, list: String, limit: Int): List<LibraryVideoEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM library_videos WHERE ownerId = :owner AND list = :list AND deleted = 0)")
    fun observeAny(owner: String, list: String): Flow<Boolean>

    @Query("UPDATE library_videos SET positionMs = :positionMs, updatedAt = :now, dirty = 1 WHERE ownerId = :owner AND list = 'HISTORY' AND videoId = :videoId")
    suspend fun updatePosition(owner: String, videoId: String, positionMs: Long, now: Long)

    @Query("UPDATE library_videos SET deleted = 1, dirty = 1, updatedAt = :now WHERE ownerId = :owner AND list = :list AND deleted = 0")
    suspend fun softDeleteAll(owner: String, list: String, now: Long)

    @Query("SELECT * FROM library_videos WHERE ownerId = :owner AND dirty = 1")
    suspend fun dirty(owner: String): List<LibraryVideoEntity>

    @Query("UPDATE library_videos SET dirty = 0 WHERE ownerId = :owner AND list = :list AND videoId = :videoId AND updatedAt = :updatedAt")
    suspend fun markClean(owner: String, list: String, videoId: String, updatedAt: Long)

    @Query("DELETE FROM library_videos WHERE deleted = 1 AND dirty = 0 AND updatedAt < :before")
    suspend fun purgeTombstones(before: Long)
}

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions WHERE ownerId = :owner AND deleted = 0 ORDER BY name COLLATE NOCASE")
    fun observe(owner: String): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions WHERE ownerId = :owner AND deleted = 0")
    suspend fun all(owner: String): List<SubscriptionEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE ownerId = :owner AND channelKey = :key AND deleted = 0)")
    fun observeIsSubscribed(owner: String, key: String): Flow<Boolean>

    @Query("SELECT * FROM subscriptions WHERE ownerId = :owner AND channelKey = :key")
    suspend fun get(owner: String, key: String): SubscriptionEntity?

    @Upsert
    suspend fun upsert(entity: SubscriptionEntity)

    @Upsert
    suspend fun upsertAll(entities: List<SubscriptionEntity>)

    @Query("UPDATE subscriptions SET avatarUrl = :avatarUrl, updatedAt = :now, dirty = 1 WHERE ownerId = :owner AND channelKey = :key")
    suspend fun setAvatar(owner: String, key: String, avatarUrl: String, now: Long)

    @Query("SELECT * FROM subscriptions WHERE ownerId = :owner AND dirty = 1")
    suspend fun dirty(owner: String): List<SubscriptionEntity>

    @Query("UPDATE subscriptions SET dirty = 0 WHERE ownerId = :owner AND channelKey = :key AND updatedAt = :updatedAt")
    suspend fun markClean(owner: String, key: String, updatedAt: Long)

    @Query("DELETE FROM subscriptions WHERE deleted = 1 AND dirty = 0 AND updatedAt < :before")
    suspend fun purgeTombstones(before: Long)
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.playlistId, p.name, p.updatedAt,
            (SELECT COUNT(*) FROM playlist_videos v WHERE v.ownerId = p.ownerId AND v.playlistId = p.playlistId) AS videoCount,
            (SELECT v.thumbnailUrl FROM playlist_videos v WHERE v.ownerId = p.ownerId AND v.playlistId = p.playlistId ORDER BY v.position LIMIT 1) AS thumbnailUrl
        FROM playlists p WHERE p.ownerId = :owner AND p.deleted = 0 ORDER BY p.updatedAt DESC
        """,
    )
    fun observeSummaries(owner: String): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists WHERE ownerId = :owner AND playlistId = :id")
    fun observePlaylist(owner: String, id: String): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE ownerId = :owner AND playlistId = :id")
    suspend fun get(owner: String, id: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_videos WHERE ownerId = :owner AND playlistId = :id ORDER BY position")
    fun observeVideos(owner: String, id: String): Flow<List<PlaylistVideoEntity>>

    @Query("SELECT * FROM playlist_videos WHERE ownerId = :owner AND playlistId = :id ORDER BY position")
    suspend fun videos(owner: String, id: String): List<PlaylistVideoEntity>

    @Upsert
    suspend fun upsert(entity: PlaylistEntity)

    @Upsert
    suspend fun upsertVideo(entity: PlaylistVideoEntity)

    @Query("DELETE FROM playlist_videos WHERE ownerId = :owner AND playlistId = :id AND videoId = :videoId")
    suspend fun deleteVideo(owner: String, id: String, videoId: String)

    @Query("DELETE FROM playlist_videos WHERE ownerId = :owner AND playlistId = :id")
    suspend fun deleteAllVideos(owner: String, id: String)

    @Upsert
    suspend fun upsertVideos(entities: List<PlaylistVideoEntity>)

    @Transaction
    suspend fun replaceVideos(owner: String, id: String, videos: List<PlaylistVideoEntity>) {
        deleteAllVideos(owner, id)
        upsertVideos(videos)
    }

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_videos WHERE ownerId = :owner AND playlistId = :id")
    suspend fun maxPosition(owner: String, id: String): Int

    @Query("SELECT * FROM playlists WHERE ownerId = :owner AND dirty = 1")
    suspend fun dirty(owner: String): List<PlaylistEntity>

    @Query("UPDATE playlists SET dirty = 0 WHERE ownerId = :owner AND playlistId = :id AND updatedAt = :updatedAt")
    suspend fun markClean(owner: String, id: String, updatedAt: Long)

    @Query("DELETE FROM playlists WHERE deleted = 1 AND dirty = 0 AND updatedAt < :before")
    suspend fun purgeTombstones(before: Long)
}

@Dao
interface FeedDao {
    @Query("SELECT * FROM feed_cache WHERE ownerId = :owner ORDER BY COALESCE(uploadedAt, 0) DESC LIMIT 300")
    fun observe(owner: String): Flow<List<FeedVideoEntity>>

    @Query("SELECT * FROM feed_cache WHERE ownerId = :owner ORDER BY COALESCE(uploadedAt, 0) DESC LIMIT 300")
    suspend fun all(owner: String): List<FeedVideoEntity>

    @Query("SELECT MAX(fetchedAt) FROM feed_cache WHERE ownerId = :owner")
    suspend fun lastFetched(owner: String): Long?

    @Query("DELETE FROM feed_cache WHERE ownerId = :owner")
    suspend fun clear(owner: String)

    @Upsert
    suspend fun upsertAll(items: List<FeedVideoEntity>)

    @Transaction
    suspend fun replace(owner: String, items: List<FeedVideoEntity>) {
        clear(owner)
        upsertAll(items)
    }
}

/** Moves the library kept without an account into the account that just signed in. */
@Dao
interface AccountDao {
    @Query("UPDATE OR IGNORE library_videos SET ownerId = :uid, dirty = 1 WHERE ownerId = :from")
    suspend fun moveVideos(from: String, uid: String)

    @Query("UPDATE OR IGNORE subscriptions SET ownerId = :uid, dirty = 1 WHERE ownerId = :from")
    suspend fun moveSubscriptions(from: String, uid: String)

    @Query("UPDATE OR IGNORE playlists SET ownerId = :uid, dirty = 1 WHERE ownerId = :from")
    suspend fun movePlaylists(from: String, uid: String)

    @Query("UPDATE OR IGNORE playlist_videos SET ownerId = :uid WHERE ownerId = :from")
    suspend fun movePlaylistVideos(from: String, uid: String)

    @Query("DELETE FROM library_videos WHERE ownerId = :owner")
    suspend fun deleteVideos(owner: String)

    @Query("DELETE FROM subscriptions WHERE ownerId = :owner")
    suspend fun deleteSubscriptions(owner: String)

    @Query("DELETE FROM playlists WHERE ownerId = :owner")
    suspend fun deletePlaylists(owner: String)

    @Query("DELETE FROM playlist_videos WHERE ownerId = :owner")
    suspend fun deletePlaylistVideos(owner: String)

    @Query("DELETE FROM feed_cache WHERE ownerId = :owner")
    suspend fun deleteFeed(owner: String)

    @Query("SELECT (SELECT COUNT(*) FROM library_videos WHERE ownerId = :owner) + (SELECT COUNT(*) FROM subscriptions WHERE ownerId = :owner) + (SELECT COUNT(*) FROM playlists WHERE ownerId = :owner)")
    suspend fun rowCount(owner: String): Int

    /** Rows that already exist in the account win; the leftovers are dropped. */
    @Transaction
    suspend fun adopt(from: String, uid: String) {
        moveVideos(from, uid)
        moveSubscriptions(from, uid)
        movePlaylists(from, uid)
        movePlaylistVideos(from, uid)
        deleteVideos(from)
        deleteSubscriptions(from)
        deletePlaylists(from)
        deletePlaylistVideos(from)
        deleteFeed(from)
    }
}

