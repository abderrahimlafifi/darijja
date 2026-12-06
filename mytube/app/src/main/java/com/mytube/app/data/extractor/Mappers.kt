package com.mytube.app.data.extractor

import com.mytube.app.domain.ChannelItem
import com.mytube.app.domain.Comment
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.PlaylistItem
import com.mytube.app.domain.VideoDetails
import com.mytube.app.domain.VideoItem
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import kotlin.math.abs

/** Picks the image whose height is closest to [targetHeight] (unknown sizes rank last). */
fun List<Image>.bestUrl(targetHeight: Int = 360): String? {
    if (isEmpty()) return null
    val known = filter { it.height > 0 }
    if (known.isEmpty()) {
        return (firstOrNull { it.estimatedResolutionLevel == Image.ResolutionLevel.MEDIUM } ?: first()).url
    }
    return known.minBy { abs(it.height - targetHeight) }.url
}

val StreamType.isLive: Boolean
    get() = this == StreamType.LIVE_STREAM || this == StreamType.AUDIO_LIVE_STREAM

fun InfoItem.toContentItem(): ContentItem? = when (this) {
    is StreamInfoItem -> toVideoItem()
    is ChannelInfoItem -> ChannelItem(
        url = url,
        name = name,
        thumbnailUrl = thumbnails.bestUrl(176),
        subscriberCount = subscriberCount,
        streamCount = streamCount,
        description = description,
        verified = isVerified,
    )
    is PlaylistInfoItem -> PlaylistItem(
        url = url,
        name = name,
        thumbnailUrl = thumbnails.bestUrl(),
        uploaderName = uploaderName,
        streamCount = streamCount,
    )
    else -> null
}

fun StreamInfoItem.toVideoItem() = VideoItem(
    url = url,
    title = name,
    uploaderName = uploaderName.orEmpty(),
    uploaderUrl = uploaderUrl,
    thumbnailUrl = thumbnails.bestUrl(),
    durationSec = duration,
    viewCount = viewCount,
    uploadedText = textualUploadDate,
    uploadedAtMillis = runCatching { uploadDate?.instant?.toEpochMilli() }.getOrNull(),
    isLive = streamType.isLive,
    isShort = isShortFormContent,
)

fun StreamInfo.toVideoDetails() = VideoDetails(
    url = url,
    id = id,
    title = name,
    descriptionHtml = description?.content().orEmpty(),
    descriptionIsHtml = description?.type() == Description.Type.HTML,
    viewCount = viewCount,
    likeCount = likeCount,
    uploadDateText = textualUploadDate,
    uploaderName = uploaderName.orEmpty(),
    uploaderUrl = uploaderUrl,
    uploaderAvatarUrl = uploaderAvatars.bestUrl(88),
    uploaderSubscriberCount = uploaderSubscriberCount,
    uploaderVerified = isUploaderVerified,
    thumbnailUrl = thumbnails.bestUrl(720),
    durationSec = duration,
    isLive = streamType.isLive,
    ageLimit = ageLimit,
    related = relatedItems.orEmpty().mapNotNull { it.toContentItem() },
)

fun CommentsInfoItem.toComment() = Comment(
    id = commentId ?: url.orEmpty(),
    author = uploaderName.orEmpty(),
    authorAvatarUrl = uploaderAvatars.bestUrl(88),
    authorUrl = uploaderUrl,
    textHtml = commentText.content().orEmpty(),
    likeCount = likeCount,
    dateText = textualUploadDate,
    replyCount = replyCount,
    pinned = isPinned,
    heartedByUploader = isHeartedByUploader,
)

/** Stable YouTube video id for a watch URL, or null if the URL is not a video. */
fun videoIdOf(url: String): String? =
    runCatching { ServiceList.YouTube.streamLHFactory.getId(url) }.getOrNull()

/** Stable key for a channel URL that is safe as a Firestore document id. */
fun channelKeyOf(url: String): String {
    val id = runCatching { ServiceList.YouTube.channelLHFactory.getId(url) }.getOrNull() ?: url
    return id.replace('/', '_')
}
