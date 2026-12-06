package com.mytube.app.ui.video

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.domain.Comment
import com.mytube.app.domain.VideoDetails
import com.mytube.app.ui.components.Avatar
import com.mytube.app.ui.components.ErrorView
import com.mytube.app.ui.components.LoadMoreFooter
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.OnNearEnd
import com.mytube.app.util.formatCount
import com.mytube.app.util.formatSubscribers
import com.mytube.app.util.formatViews
import com.mytube.app.util.joinDot

@Composable
fun rememberRichText(html: String, isHtml: Boolean, onLink: (String) -> Unit): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    return remember(html, isHtml, linkColor) {
        if (!isHtml) {
            AnnotatedString(html)
        } else {
            AnnotatedString.fromHtml(
                html,
                linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor)),
                linkInteractionListener = LinkInteractionListener { link ->
                    (link as? LinkAnnotation.Url)?.url?.let(onLink)
                },
            )
        }
    }
}

@Composable
fun VideoTitleSection(details: VideoDetails) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(details.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            joinDot(
                if (details.isLive) "${formatCount(details.viewCount)} watching" else formatViews(details.viewCount),
                details.uploadDateText,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun VideoChannelSection(details: VideoDetails, onOpenChannel: () -> Unit, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpenChannel).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(details.uploaderAvatarUrl, 40)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(details.uploaderName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (details.uploaderVerified) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.Verified, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val subs = formatSubscribers(details.uploaderSubscriberCount)
            if (subs.isNotEmpty()) Text(subs, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
fun VideoActionsRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
fun DescriptionCard(details: VideoDetails, onLink: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val text = rememberRichText(details.descriptionHtml, details.descriptionIsHtml, onLink)
    if (text.isBlank()) return
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).animateContentSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        onClick = { expanded = !expanded },
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (expanded) "Show less" else "…more",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
fun CommentsTeaser(count: Int, disabled: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        onClick = onClick,
        enabled = !disabled,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Comments", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    disabled -> "Turned off"
                    count >= 0 -> formatCount(count.toLong())
                    else -> "Tap to load"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(viewModel: VideoViewModel, onDismiss: () -> Unit, onLink: (String) -> Unit, onOpenChannel: (String) -> Unit) {
    val state by viewModel.comments.state.collectAsStateWithLifecycle()
    val disabled by viewModel.commentsDisabled.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    listState.OnNearEnd { if (state.canLoadMore) viewModel.comments.loadMore() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Comments", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        when {
            state.loading -> LoadingView(Modifier.fillMaxWidth().height(240.dp))
            state.error != null -> ErrorView(state.error!!, onRetry = { viewModel.comments.load() })
            disabled -> Text("Comments are turned off.", Modifier.padding(24.dp))
            state.items.isEmpty() -> Text("No comments yet.", Modifier.padding(24.dp))
            else -> LazyColumn(state = listState) {
                items(state.items, key = { it.id }) { comment ->
                    CommentRow(comment, onLink, onOpenChannel)
                }
                item { LoadMoreFooter(state.loadingMore, state.loadMoreError) { viewModel.comments.retryMore() } }
            }
        }
    }
}

@Composable
private fun CommentRow(comment: Comment, onLink: (String) -> Unit, onOpenChannel: (String) -> Unit) {
    val text = rememberRichText(comment.textHtml, true, onLink)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Avatar(comment.authorAvatarUrl, 32, Modifier.clickable { comment.authorUrl?.let(onOpenChannel) })
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (comment.pinned) {
                    Icon(Icons.Default.PushPin, "Pinned", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    joinDot(comment.author, comment.dateText),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ThumbUp, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (comment.likeCount > 0) {
                    Spacer(Modifier.width(4.dp))
                    Text(formatCount(comment.likeCount.toLong()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (comment.heartedByUploader) {
                    Spacer(Modifier.width(12.dp))
                    Icon(Icons.Default.Favorite, "Hearted by creator", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                }
                if (comment.replyCount > 0) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "${formatCount(comment.replyCount.toLong())} replies",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
}

val ChipShape = RoundedCornerShape(50)
