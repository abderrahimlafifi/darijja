package com.mytube.app.data.sync

import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.mytube.app.data.library.LibraryList
import com.mytube.app.data.local.LibraryVideoDao
import com.mytube.app.data.local.LibraryVideoEntity
import com.mytube.app.data.local.PlaylistDao
import com.mytube.app.data.local.PlaylistEntity
import com.mytube.app.data.local.PlaylistVideoEntity
import com.mytube.app.data.local.SubscriptionDao
import com.mytube.app.data.local.SubscriptionEntity
import com.mytube.app.data.settings.SettingsRepository
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Two-way sync between Room and Firestore for one user.
 *
 * Firestore layout (one document per item, all under the user's uid):
 *   users/{uid}/history/{videoId}        watch history with resume position
 *   users/{uid}/liked/{videoId}
 *   users/{uid}/watchLater/{videoId}
 *   users/{uid}/subscriptions/{channelKey}
 *   users/{uid}/playlists/{playlistId}   name plus a "videos" array
 *
 * Every document has `updatedAt` (client time, decides conflicts: newest write wins),
 * `deleted` (tombstone, so deletions reach other devices) and `serverUpdatedAt` (server
 * time, used to pull only what changed since the last sync).
 */
@Singleton
class FirestoreSync @Inject constructor(
    private val videos: LibraryVideoDao,
    private val subscriptions: SubscriptionDao,
    private val playlists: PlaylistDao,
    private val settings: SettingsRepository,
) {
    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance().apply {
            // Room is the offline cache; Firestore only needs to talk to the server.
            firestoreSettings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                .build()
        }
    }

    private fun userDoc(uid: String) = firestore.collection("users").document(uid)

    suspend fun sync(uid: String) {
        val user = userDoc(uid)
        for (list in LibraryList.entries) {
            pull(uid, user.collection(list.collection)) { doc -> applyVideo(uid, list, doc) }
        }
        pull(uid, user.collection(SUBSCRIPTIONS)) { doc -> applySubscription(uid, doc) }
        pull(uid, user.collection(PLAYLISTS)) { doc -> applyPlaylist(uid, doc) }

        pushVideos(uid)
        pushSubscriptions(uid)
        pushPlaylists(uid)

        val before = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
        videos.purgeTombstones(before)
        subscriptions.purgeTombstones(before)
        playlists.purgeTombstones(before)
    }

    // ---------- Pull ----------

    private suspend fun pull(uid: String, collection: CollectionReference, apply: suspend (DocumentSnapshot) -> Unit) {
        val key = collection.id
        val since = settings.lastPulled(uid, key)
        var newest = since
        var last: DocumentSnapshot? = null
        while (true) {
            var query = collection
                .whereGreaterThan(SERVER_UPDATED_AT, Timestamp(Date(since)))
                .orderBy(SERVER_UPDATED_AT, Query.Direction.ASCENDING)
                .limit(PAGE)
            last?.let { query = query.startAfter(it) }
            val page = query.get(Source.SERVER).await()
            for (doc in page.documents) {
                apply(doc)
                doc.getTimestamp(SERVER_UPDATED_AT)?.toDate()?.time?.let { if (it > newest) newest = it }
            }
            if (page.size() < PAGE) break
            last = page.documents.last()
        }
        if (newest > since) settings.setLastPulled(uid, key, newest)
    }

    /** Remote wins unless the local row has a newer unsynced change. */
    private fun remoteWins(localDirty: Boolean, localUpdatedAt: Long, remoteUpdatedAt: Long) =
        !localDirty || remoteUpdatedAt > localUpdatedAt

    private suspend fun applyVideo(uid: String, list: LibraryList, doc: DocumentSnapshot) {
        val remote = LibraryVideoEntity(
            ownerId = uid,
            list = list.name,
            videoId = doc.id,
            url = doc.getString("url") ?: return,
            title = doc.getString("title").orEmpty(),
            uploaderName = doc.getString("uploaderName").orEmpty(),
            uploaderUrl = doc.getString("uploaderUrl"),
            thumbnailUrl = doc.getString("thumbnailUrl"),
            durationSec = doc.getLong("durationSec") ?: 0,
            positionMs = doc.getLong("positionMs") ?: 0,
            addedAt = doc.getLong("addedAt") ?: 0,
            updatedAt = doc.getLong(UPDATED_AT) ?: 0,
            deleted = doc.getBoolean(DELETED) ?: false,
            dirty = false,
        )
        val local = videos.get(uid, list.name, doc.id)
        if (local == null || remoteWins(local.dirty, local.updatedAt, remote.updatedAt)) videos.upsert(remote)
    }

    private suspend fun applySubscription(uid: String, doc: DocumentSnapshot) {
        val remote = SubscriptionEntity(
            ownerId = uid,
            channelKey = doc.id,
            url = doc.getString("url") ?: return,
            name = doc.getString("name").orEmpty(),
            avatarUrl = doc.getString("avatarUrl"),
            subscribedAt = doc.getLong("subscribedAt") ?: 0,
            updatedAt = doc.getLong(UPDATED_AT) ?: 0,
            deleted = doc.getBoolean(DELETED) ?: false,
            dirty = false,
        )
        val local = subscriptions.get(uid, doc.id)
        if (local == null || remoteWins(local.dirty, local.updatedAt, remote.updatedAt)) subscriptions.upsert(remote)
    }

    private suspend fun applyPlaylist(uid: String, doc: DocumentSnapshot) {
        val remote = PlaylistEntity(
            ownerId = uid,
            playlistId = doc.id,
            name = doc.getString("name").orEmpty(),
            createdAt = doc.getLong("createdAt") ?: 0,
            updatedAt = doc.getLong(UPDATED_AT) ?: 0,
            deleted = doc.getBoolean(DELETED) ?: false,
            dirty = false,
        )
        val local = playlists.get(uid, doc.id)
        if (local != null && !remoteWins(local.dirty, local.updatedAt, remote.updatedAt)) return
        @Suppress("UNCHECKED_CAST")
        val items = (doc.get("videos") as? List<Map<String, Any?>>).orEmpty()
        val rows = if (remote.deleted) emptyList() else items.mapIndexedNotNull { index, v ->
            PlaylistVideoEntity(
                ownerId = uid,
                playlistId = doc.id,
                videoId = v["videoId"] as? String ?: return@mapIndexedNotNull null,
                url = v["url"] as? String ?: return@mapIndexedNotNull null,
                title = v["title"] as? String ?: "",
                uploaderName = v["uploaderName"] as? String ?: "",
                uploaderUrl = v["uploaderUrl"] as? String,
                thumbnailUrl = v["thumbnailUrl"] as? String,
                durationSec = (v["durationSec"] as? Number)?.toLong() ?: 0,
                position = index,
                addedAt = (v["addedAt"] as? Number)?.toLong() ?: 0,
            )
        }
        playlists.upsert(remote)
        playlists.replaceVideos(uid, doc.id, rows)
    }

    // ---------- Push ----------

    private suspend fun <T> pushInBatches(
        rows: List<T>,
        target: (T) -> Pair<CollectionReference, String>,
        data: suspend (T) -> Map<String, Any?>,
        markClean: suspend (T) -> Unit,
    ) {
        for (chunk in rows.chunked(BATCH)) {
            val batch = firestore.batch()
            for (row in chunk) {
                val (collection, id) = target(row)
                batch.set(collection.document(id), data(row) + (SERVER_UPDATED_AT to FieldValue.serverTimestamp()))
            }
            batch.commit().await()
            chunk.forEach { markClean(it) }
        }
    }

    private suspend fun pushVideos(uid: String) {
        val user = userDoc(uid)
        pushInBatches(
            videos.dirty(uid),
            target = { row -> user.collection(LibraryList.valueOf(row.list).collection) to row.videoId },
            data = { row ->
                mapOf(
                    "url" to row.url,
                    "title" to row.title,
                    "uploaderName" to row.uploaderName,
                    "uploaderUrl" to row.uploaderUrl,
                    "thumbnailUrl" to row.thumbnailUrl,
                    "durationSec" to row.durationSec,
                    "positionMs" to row.positionMs,
                    "addedAt" to row.addedAt,
                    UPDATED_AT to row.updatedAt,
                    DELETED to row.deleted,
                )
            },
            markClean = { row -> videos.markClean(uid, row.list, row.videoId, row.updatedAt) },
        )
    }

    private suspend fun pushSubscriptions(uid: String) {
        val collection = userDoc(uid).collection(SUBSCRIPTIONS)
        pushInBatches(
            subscriptions.dirty(uid),
            target = { row -> collection to row.channelKey },
            data = { row ->
                mapOf(
                    "url" to row.url,
                    "name" to row.name,
                    "avatarUrl" to row.avatarUrl,
                    "subscribedAt" to row.subscribedAt,
                    UPDATED_AT to row.updatedAt,
                    DELETED to row.deleted,
                )
            },
            markClean = { row -> subscriptions.markClean(uid, row.channelKey, row.updatedAt) },
        )
    }

    private suspend fun pushPlaylists(uid: String) {
        val collection = userDoc(uid).collection(PLAYLISTS)
        pushInBatches(
            playlists.dirty(uid),
            target = { row -> collection to row.playlistId },
            data = { row ->
                val items = if (row.deleted) emptyList() else playlists.videos(uid, row.playlistId).map { v ->
                    mapOf(
                        "videoId" to v.videoId,
                        "url" to v.url,
                        "title" to v.title,
                        "uploaderName" to v.uploaderName,
                        "uploaderUrl" to v.uploaderUrl,
                        "thumbnailUrl" to v.thumbnailUrl,
                        "durationSec" to v.durationSec,
                        "addedAt" to v.addedAt,
                    )
                }
                mapOf(
                    "name" to row.name,
                    "createdAt" to row.createdAt,
                    "videos" to items,
                    UPDATED_AT to row.updatedAt,
                    DELETED to row.deleted,
                )
            },
            markClean = { row -> playlists.markClean(uid, row.playlistId, row.updatedAt) },
        )
    }

    private companion object {
        const val SUBSCRIPTIONS = "subscriptions"
        const val PLAYLISTS = "playlists"
        const val UPDATED_AT = "updatedAt"
        const val DELETED = "deleted"
        const val SERVER_UPDATED_AT = "serverUpdatedAt"
        const val PAGE = 500L
        const val BATCH = 400
    }
}

/** Firestore collection name for each video list. */
val LibraryList.collection: String
    get() = when (this) {
        LibraryList.HISTORY -> "history"
        LibraryList.LIKED -> "liked"
        LibraryList.WATCH_LATER -> "watchLater"
    }
