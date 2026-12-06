package com.mytube.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mytube.app.data.extractor.videoIdOf
import com.mytube.app.domain.ChannelItem
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.PlaylistItem
import com.mytube.app.domain.VideoItem
import com.mytube.app.util.formatCount
import com.mytube.app.util.formatDuration
import com.mytube.app.util.formatSubscribers
import com.mytube.app.util.formatViews
import com.mytube.app.util.joinDot

@Composable
fun Thumbnail(
    url: String?,
    modifier: Modifier = Modifier,
    durationSec: Long = 0,
    isLive: Boolean = false,
    progress: Float? = null,
    cornerRadius: Int = 12,
) {
    Box(
        modifier
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        val badge = when {
            isLive -> "LIVE"
            durationSec > 0 -> formatDuration(durationSec)
            else -> null
        }
        if (badge != null) {
            Text(
                badge,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(if (isLive) Color(0xFFCC0000) else Color.Black.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (progress != null && progress > 0f) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                color = Color(0xFFFF0000),
                trackColor = Color.White.copy(alpha = 0.4f),
                drawStopIndicator = {},
                gapSize = 0.dp,
            )
        }
    }
}

@Composable
fun Avatar(url: String?, size: Int, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

fun VideoItem.metaLine(includeUploader: Boolean = true): String = joinDot(
    if (includeUploader) uploaderName else null,
    if (isLive && viewCount >= 0) "${formatCount(viewCount)} watching" else formatViews(viewCount),
    uploadedText,
)

/** Large card used in feeds: full width thumbnail, title and metadata. */
@OptIn(ExperimentalFoundationApi::class)
/** Watch progress (0..1) by video id, provided at the root from the history table. */
val LocalWatchProgress = compositionLocalOf<Map<String, Float>> { emptyMap() }

@Composable
fun watchProgressOf(video: VideoItem, explicit: Float?): Float? {
    if (explicit != null) return explicit
    val id = remember(video.url) { videoIdOf(video.url) } ?: return null
    return LocalWatchProgress.current[id]?.takeIf { it > 0.01f }
}

@Composable
fun VideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    progress: Float? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onMore)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Thumbnail(video.thumbnailUrl, Modifier.fillMaxWidth(), video.durationSec, video.isLive, watchProgressOf(video, progress))
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    video.metaLine(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onMore != null) {
                IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More")
                }
            }
        }
    }
}

/** Compact row: small thumbnail on the left. Used for related videos, playlists, library. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoRow(
    video: VideoItem,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    progress: Float? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onMore)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Thumbnail(video.thumbnailUrl, Modifier.width(160.dp), video.durationSec, video.isLive, watchProgressOf(video, progress), cornerRadius = 8)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(video.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(video.uploaderName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(video.metaLine(includeUploader = false), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            trailing != null -> trailing()
            onMore != null -> IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "More")
            }
        }
    }
}

@Composable
fun ChannelRow(channel: ChannelItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(channel.thumbnailUrl, 64)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(channel.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (channel.verified) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Verified, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val meta = joinDot(formatSubscribers(channel.subscriberCount), if (channel.streamCount >= 0) "${formatCount(channel.streamCount)} videos" else null)
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun PlaylistRow(playlist: PlaylistItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.width(160.dp)) {
                Thumbnail(playlist.thumbnailUrl, Modifier.fillMaxWidth(), cornerRadius = 8)
                Row(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(64.dp)
                        .aspectRatio(0.6f)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (playlist.streamCount >= 0) {
                            Text(formatCount(playlist.streamCount), color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, null, tint = Color.White)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(playlist.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                playlist.uploaderName?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Text("Playlist", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Renders any search/feed item with the right layout. */
@Composable
fun ContentItemView(
    item: ContentItem,
    onOpen: (ContentItem) -> Unit,
    onVideoMore: ((VideoItem) -> Unit)?,
    largeVideos: Boolean = true,
) {
    when (item) {
        is VideoItem -> if (largeVideos) {
            VideoCard(item, onClick = { onOpen(item) }, onMore = onVideoMore?.let { { it(item) } })
        } else {
            VideoRow(item, onClick = { onOpen(item) }, onMore = onVideoMore?.let { { it(item) } })
        }
        is ChannelItem -> ChannelRow(item, onClick = { onOpen(item) })
        is PlaylistItem -> PlaylistRow(item, onClick = { onOpen(item) })
    }
}

/** Calls [onLoadMore] when the user scrolls near the end of the list. */
@Composable
fun LazyListState.OnNearEnd(threshold: Int = 4, onLoadMore: () -> Unit) {
    val callback by rememberUpdatedState(onLoadMore)
    val nearEnd by remember {
        derivedStateOf {
            val info = layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 1 - threshold
        }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) callback() }
}
