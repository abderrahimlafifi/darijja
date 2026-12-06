package com.mytube.app.data.local

import androidx.room.Entity
import androidx.room.Index

/*
 * Every table is scoped by ownerId (the Firebase uid, or "local" without an account) and
 * carries sync bookkeeping:
 *   updatedAt  last local or remote change (ms), used for last-write-wins
 *   deleted    tombstone, so deletions reach other devices
 *   dirty      changed locally and not yet pushed to Firestore
 */

/** History, liked videos and watch later share one table, told apart by [list]. */
@Entity(
    tableName = "library_videos",
    primaryKeys = ["ownerId", "list", "videoId"],
    indices = [Index(value = ["ownerId", "list", "addedAt"])],
)
data class LibraryVideoEntity(
    val ownerId: String,
    val list: String,
    val videoId: String,
    val url: String,
    val title: String,
    val uploaderName: String,
    val uploaderUrl: String?,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val positionMs: Long = 0,
    val addedAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
)

@Entity(tableName = "subscriptions", primaryKeys = ["ownerId", "channelKey"])
data class SubscriptionEntity(
    val ownerId: String,
    val channelKey: String,
    val url: String,
    val name: String,
    val avatarUrl: String?,
    val subscribedAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
)

@Entity(tableName = "playlists", primaryKeys = ["ownerId", "playlistId"])
data class PlaylistEntity(
    val ownerId: String,
    val playlistId: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
)

/** Videos of a user playlist. Synced as part of their playlist document. */
@Entity(
    tableName = "playlist_videos",
    primaryKeys = ["ownerId", "playlistId", "videoId"],
    indices = [Index(value = ["ownerId", "playlistId", "position"])],
)
data class PlaylistVideoEntity(
    val ownerId: String,
    val playlistId: String,
    val videoId: String,
    val url: String,
    val title: String,
    val uploaderName: String,
    val uploaderUrl: String?,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val position: Int,
    val addedAt: Long,
)

/** Last fetched subscriptions feed, so the tab has content offline. Not synced. */
@Entity(tableName = "feed_cache", primaryKeys = ["ownerId", "url"])
data class FeedVideoEntity(
    val ownerId: String,
    val url: String,
    val title: String,
    val uploaderName: String,
    val uploaderUrl: String?,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val viewCount: Long,
    val uploadedText: String?,
    val uploadedAt: Long?,
    val isLive: Boolean,
    val isShort: Boolean,
    val fetchedAt: Long,
)

data class PlaylistSummary(
    val playlistId: String,
    val name: String,
    val updatedAt: Long,
    val videoCount: Int,
    val thumbnailUrl: String?,
)

data class ProgressRow(val videoId: String, val positionMs: Long, val durationSec: Long)
