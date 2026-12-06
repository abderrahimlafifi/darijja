package com.mytube.app.domain

import org.schabi.newpipe.extractor.Page

/** Anything that can appear in a feed or a search result. */
sealed interface ContentItem {
    val url: String
    val name: String
    val thumbnailUrl: String?
}

data class VideoItem(
    override val url: String,
    val title: String,
    val uploaderName: String,
    val uploaderUrl: String?,
    override val thumbnailUrl: String?,
    val durationSec: Long,
    val viewCount: Long = -1,
    val uploadedText: String? = null,
    val uploadedAtMillis: Long? = null,
    val isLive: Boolean = false,
    val isShort: Boolean = false,
) : ContentItem {
    override val name: String get() = title
}

data class ChannelItem(
    override val url: String,
    override val name: String,
    override val thumbnailUrl: String?,
    val subscriberCount: Long = -1,
    val streamCount: Long = -1,
    val description: String? = null,
    val verified: Boolean = false,
) : ContentItem

data class PlaylistItem(
    override val url: String,
    override val name: String,
    override val thumbnailUrl: String?,
    val uploaderName: String? = null,
    val streamCount: Long = -1,
) : ContentItem

/** One page of a list plus the cursor for the next page (null when there is none). */
data class Paged<T>(val items: List<T>, val nextPage: Page?)

data class KioskTab(val id: String, val label: String)

data class SearchResult(
    val items: List<ContentItem>,
    val nextPage: Page?,
    val suggestion: String?,
    val isCorrected: Boolean,
)

data class ChannelTab(val name: String, val handler: org.schabi.newpipe.extractor.linkhandler.ListLinkHandler)

data class ChannelDetails(
    val url: String,
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val bannerUrl: String?,
    val subscriberCount: Long,
    val description: String?,
    val verified: Boolean,
    val tabs: List<ChannelTab>,
)

data class PlaylistDetails(
    val url: String,
    val name: String,
    val uploaderName: String?,
    val uploaderUrl: String?,
    val thumbnailUrl: String?,
    val streamCount: Long,
    val items: List<VideoItem>,
    val nextPage: Page?,
)

data class VideoDetails(
    val url: String,
    val id: String,
    val title: String,
    val descriptionHtml: String,
    val descriptionIsHtml: Boolean,
    val viewCount: Long,
    val likeCount: Long,
    val uploadDateText: String?,
    val uploaderName: String,
    val uploaderUrl: String?,
    val uploaderAvatarUrl: String?,
    val uploaderSubscriberCount: Long,
    val uploaderVerified: Boolean,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val isLive: Boolean,
    val ageLimit: Int,
    val related: List<ContentItem>,
) {
    fun toVideoItem() = VideoItem(
        url = url,
        title = title,
        uploaderName = uploaderName,
        uploaderUrl = uploaderUrl,
        thumbnailUrl = thumbnailUrl,
        durationSec = durationSec,
        viewCount = viewCount,
        uploadedText = uploadDateText,
        isLive = isLive,
    )
}

data class Comment(
    val id: String,
    val author: String,
    val authorAvatarUrl: String?,
    val authorUrl: String?,
    val textHtml: String,
    val likeCount: Int,
    val dateText: String?,
    val replyCount: Int,
    val pinned: Boolean,
    val heartedByUploader: Boolean,
)

data class CommentsPage(
    val comments: List<Comment>,
    val nextPage: Page?,
    val disabled: Boolean,
    val totalCount: Int,
)
