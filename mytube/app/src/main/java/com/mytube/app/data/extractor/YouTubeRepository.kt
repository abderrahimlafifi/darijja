package com.mytube.app.data.extractor

import android.util.LruCache
import com.mytube.app.di.IoDispatcher
import com.mytube.app.domain.ChannelDetails
import com.mytube.app.domain.ChannelTab
import com.mytube.app.domain.CommentsPage
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.KioskTab
import com.mytube.app.domain.Paged
import com.mytube.app.domain.PlaylistDetails
import com.mytube.app.domain.SearchResult
import com.mytube.app.domain.VideoDetails
import com.mytube.app.domain.VideoItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.feed.FeedInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import javax.inject.Inject
import javax.inject.Singleton

enum class SearchFilter(val label: String, val contentFilter: String) {
    ALL("All", YoutubeSearchQueryHandlerFactory.ALL),
    VIDEOS("Videos", YoutubeSearchQueryHandlerFactory.VIDEOS),
    CHANNELS("Channels", YoutubeSearchQueryHandlerFactory.CHANNELS),
    PLAYLISTS("Playlists", YoutubeSearchQueryHandlerFactory.PLAYLISTS),
}

/**
 * The only class that talks to NewPipeExtractor. Every call hops to [io] because the
 * extractor does blocking network I/O and parsing.
 */
@Singleton
class YouTubeRepository @Inject constructor(
    private val extractor: ExtractorManager,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val service get() = ServiceList.YouTube

    /** Stream URLs stay valid for hours; a short-lived cache avoids double fetching
     *  when both the video page and the player need the same StreamInfo. */
    private val streamCache = LruCache<String, Pair<Long, StreamInfo>>(32)

    private suspend fun <T> onIo(block: () -> T): T = withContext(io) {
        extractor.awaitReady()
        block()
    }

    // ---------- Home / kiosks ----------

    suspend fun kiosks(): List<KioskTab> = onIo {
        val available = service.kioskList.availableKiosks
        KIOSK_ORDER.filter { it in available }.plus(available.filterNot { it in KIOSK_ORDER }.sorted())
            .map { KioskTab(it, kioskLabel(it)) }
    }

    private fun kioskUrl(id: String): String =
        service.kioskList.getListLinkHandlerFactoryByType(id).fromId(id).url

    suspend fun kiosk(id: String): Paged<VideoItem> = onIo {
        val info = KioskInfo.getInfo(service, kioskUrl(id))
        Paged(info.relatedItems.map { it.toVideoItem() }, info.nextPage.takeIf { Page.isValid(it) })
    }

    suspend fun kioskMore(id: String, page: Page): Paged<VideoItem> = onIo {
        val more = KioskInfo.getMoreItems(service, kioskUrl(id), page)
        Paged(more.items.map { it.toVideoItem() }, more.nextPage.takeIf { Page.isValid(it) })
    }

    // ---------- Search ----------

    suspend fun suggestions(query: String): List<String> = onIo {
        if (query.isBlank()) emptyList() else service.suggestionExtractor.suggestionList(query)
    }

    private fun searchHandler(query: String, filter: SearchFilter) =
        service.searchQHFactory.fromQuery(query, listOf(filter.contentFilter), "")

    suspend fun search(query: String, filter: SearchFilter): SearchResult = onIo {
        val info = SearchInfo.getInfo(service, searchHandler(query, filter))
        SearchResult(
            items = info.relatedItems.mapNotNull { it.toContentItem() },
            nextPage = info.nextPage.takeIf { Page.isValid(it) },
            suggestion = info.searchSuggestion?.takeIf { it.isNotBlank() },
            isCorrected = info.isCorrectedSearch,
        )
    }

    suspend fun searchMore(query: String, filter: SearchFilter, page: Page): Paged<ContentItem> = onIo {
        val more = SearchInfo.getMoreItems(service, searchHandler(query, filter), page)
        Paged(more.items.mapNotNull { it.toContentItem() }, more.nextPage.takeIf { Page.isValid(it) })
    }

    // ---------- Channels ----------

    suspend fun channel(url: String): ChannelDetails = onIo {
        val info = ChannelInfo.getInfo(service, url)
        val wanted = listOf(ChannelTabs.VIDEOS, ChannelTabs.SHORTS, ChannelTabs.LIVESTREAMS, ChannelTabs.PLAYLISTS)
        val tabs = info.tabs
            .mapNotNull { handler ->
                val name = handler.contentFilters.firstOrNull() ?: return@mapNotNull null
                if (name in wanted) ChannelTab(name, handler) else null
            }
            .sortedBy { wanted.indexOf(it.name) }
        ChannelDetails(
            url = info.url,
            id = info.id,
            name = info.name,
            avatarUrl = info.avatars.bestUrl(176),
            bannerUrl = info.banners.bestUrl(300),
            subscriberCount = info.subscriberCount,
            description = info.description,
            verified = info.isVerified,
            tabs = tabs,
        )
    }

    suspend fun channelTab(tab: ListLinkHandler): Paged<ContentItem> = onIo {
        val info = ChannelTabInfo.getInfo(service, tab)
        Paged(info.relatedItems.mapNotNull { it.toContentItem() }, info.nextPage.takeIf { Page.isValid(it) })
    }

    suspend fun channelTabMore(tab: ListLinkHandler, page: Page): Paged<ContentItem> = onIo {
        val more = ChannelTabInfo.getMoreItems(service, tab, page)
        Paged(more.items.mapNotNull { it.toContentItem() }, more.nextPage.takeIf { Page.isValid(it) })
    }

    /**
     * Latest uploads of a channel for the subscriptions feed. Uses the lightweight RSS feed
     * first (exact upload dates, one small request) and falls back to the Videos tab.
     */
    suspend fun channelLatest(channelUrl: String): List<VideoItem> = onIo {
        runCatching {
            FeedInfo.getInfo(service, channelUrl).relatedItems.map { it.toVideoItem() }
        }.getOrElse {
            val channel = ChannelInfo.getInfo(service, channelUrl)
            val videosTab = channel.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
                ?: throw it
            ChannelTabInfo.getInfo(service, videosTab).relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map { item -> item.toVideoItem() }
        }
    }

    // ---------- Playlists ----------

    suspend fun playlist(url: String): PlaylistDetails = onIo {
        val info = PlaylistInfo.getInfo(service, url)
        PlaylistDetails(
            url = info.url,
            name = info.name,
            uploaderName = info.uploaderName,
            uploaderUrl = info.uploaderUrl,
            thumbnailUrl = info.thumbnails.bestUrl(),
            streamCount = info.streamCount,
            items = info.relatedItems.map { it.toVideoItem() },
            nextPage = info.nextPage.takeIf { Page.isValid(it) },
        )
    }

    suspend fun playlistMore(url: String, page: Page): Paged<VideoItem> = onIo {
        val more = PlaylistInfo.getMoreItems(service, url, page)
        Paged(more.items.map { it.toVideoItem() }, more.nextPage.takeIf { Page.isValid(it) })
    }

    // ---------- Videos ----------

    suspend fun streamInfo(url: String, forceRefresh: Boolean = false): StreamInfo = onIo {
        val key = videoIdOf(url) ?: url
        val cached = streamCache.get(key)
        if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.first < STREAM_CACHE_MS) {
            cached.second
        } else {
            StreamInfo.getInfo(service, url).also { streamCache.put(key, System.currentTimeMillis() to it) }
        }
    }

    suspend fun videoDetails(url: String, forceRefresh: Boolean = false): VideoDetails =
        streamInfo(url, forceRefresh).toVideoDetails()

    suspend fun comments(videoUrl: String): CommentsPage = onIo {
        val info = CommentsInfo.getInfo(service, videoUrl)
        CommentsPage(
            comments = info.relatedItems.map { it.toComment() },
            nextPage = info.nextPage.takeIf { Page.isValid(it) },
            disabled = info.isCommentsDisabled,
            totalCount = info.commentsCount,
        )
    }

    suspend fun commentsMore(videoUrl: String, page: Page): CommentsPage = onIo {
        val more = CommentsInfo.getMoreItems(service, videoUrl, page)
        CommentsPage(more.items.map { it.toComment() }, more.nextPage.takeIf { Page.isValid(it) }, false, -1)
    }

    companion object {
        private const val STREAM_CACHE_MS = 20 * 60 * 1000L

        private val KIOSK_ORDER = listOf(
            "Trending", "trending_music", "trending_gaming", "live",
            "trending_podcasts_episodes", "trending_movies_and_shows",
        )

        fun kioskLabel(id: String): String = when (id) {
            "Trending" -> "Trending"
            "trending_music" -> "Music"
            "trending_gaming" -> "Gaming"
            "live" -> "Live"
            "trending_podcasts_episodes" -> "Podcasts"
            "trending_movies_and_shows" -> "Movies & trailers"
            else -> id.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
    }
}
