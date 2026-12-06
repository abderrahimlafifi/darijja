package com.mytube.app.ui.video

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.VideoItem
import com.mytube.app.player.sameVideo
import com.mytube.app.ui.components.ContentItemView
import com.mytube.app.ui.components.ErrorView
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.Thumbnail
import com.mytube.app.ui.components.VideoRow
import com.mytube.app.ui.library.ActionChip
import com.mytube.app.ui.library.SubscribeButton
import com.mytube.app.ui.library.shareVideo
import com.mytube.app.util.formatCount
import com.mytube.app.ui.player.LocalPip
import com.mytube.app.ui.player.LocalPlayback
import com.mytube.app.ui.player.VideoPlayer
import com.mytube.app.ui.player.findActivity
import com.mytube.app.ui.player.rememberPlayerSnapshot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun VideoScreen(
    onOpen: (ContentItem) -> Unit,
    onOpenChannel: (String) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    onLink: (String) -> Unit,
    onBack: () -> Unit,
    /** Called when the queue moves on to another video while this page shows the current one. */
    onFollowQueue: (String) -> Unit,
    viewModel: VideoViewModel = hiltViewModel(),
) {
    val manager = LocalPlayback.current
    val pip = LocalPip.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val commentsCount by viewModel.commentsCount.collectAsStateWithLifecycle()
    val commentsDisabled by viewModel.commentsDisabled.collectAsStateWithLifecycle()
    val ui by manager.state.collectAsStateWithLifecycle()
    val player by manager.player.collectAsStateWithLifecycle()
    val snapshot by rememberPlayerSnapshot(player)
    var showComments by remember { mutableStateOf(false) }
    val liked by viewModel.liked.collectAsStateWithLifecycle()
    val inWatchLater by viewModel.inWatchLater.collectAsStateWithLifecycle()
    val subscribed by viewModel.subscribed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val details = state.details
    val isCurrent = ui.current?.url?.let { sameVideo(it, viewModel.url) } == true

    // Follow the queue: when the video playing here ends and the next one starts, show it.
    val follow by rememberUpdatedState(onFollowQueue)
    LaunchedEffect(viewModel.url) {
        var previous = manager.state.value.current?.url
        manager.state.map { it.current?.url }.distinctUntilChanged().collect { url ->
            val before = previous
            previous = url
            if (before != null && url != null && sameVideo(before, viewModel.url) && !sameVideo(url, viewModel.url)) {
                follow(url)
            }
        }
    }

    // Fullscreen: a button locks landscape; rotating the phone to landscape also fills the screen.
    val activity = context.findActivity()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val fillScreen = fullscreen || landscape || pip.inPip
    val immersive = (fullscreen || landscape) && !pip.inPip
    fun setFullscreen(enabled: Boolean) {
        fullscreen = enabled
        activity?.requestedOrientation =
            if (enabled) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
    }
    BackHandler(enabled = immersive) { setFullscreen(false) }
    DisposableEffect(Unit) {
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    SystemBarsEffect(hidden = immersive)

    // Picture in Picture is offered while a video (not audio only) plays on this page.
    val pipEligible = isCurrent && !ui.audioOnly && snapshot.isPlaying
    LaunchedEffect(pipEligible, snapshot.aspectRatio) {
        pip.eligible = pipEligible
        pip.aspectRatio = snapshot.aspectRatio
    }
    DisposableEffect(Unit) { onDispose { pip.eligible = false } }

    Surface(Modifier.fillMaxSize(), color = if (fillScreen) Color.Black else MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            val playerModifier = if (fillScreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .background(Color.Black)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            }
            Box(playerModifier) {
                if (isCurrent) {
                    VideoPlayer(
                        player = player,
                        ui = ui,
                        snapshot = snapshot,
                        fullscreen = fillScreen,
                        inPip = pip.inPip,
                        canPip = pip.supported,
                        onToggleFullscreen = { setFullscreen(!fillScreen) },
                        onEnterPip = pip.enter,
                        onCollapse = { if (fillScreen) setFullscreen(false) else onBack() },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Thumbnail(details?.thumbnailUrl, Modifier.fillMaxSize(), cornerRadius = 0)
                    when {
                        state.loading -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
                        details != null -> FilledIconButton(
                            onClick = viewModel::play,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f)),
                            modifier = Modifier.align(Alignment.Center).size(64.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(40.dp))
                        }
                    }
                }
            }
            if (!fillScreen) {
                when {
                    state.loading -> LoadingView()
                    state.error != null -> ErrorView(state.error!!, onRetry = { viewModel.load(forceRefresh = true) })
                    details != null -> LazyColumn(Modifier.fillMaxSize()) {
                        item { VideoTitleSection(details) }
                        item {
                            VideoChannelSection(details, onOpenChannel = { details.uploaderUrl?.let(onOpenChannel) }) {
                                if (details.uploaderUrl != null) SubscribeButton(subscribed, onClick = viewModel::toggleSubscribe)
                            }
                        }
                        item {
                            VideoActionsRow {
                                ActionChip(
                                    if (liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                    if (details.likeCount > 0) formatCount(details.likeCount) else "Like",
                                    selected = liked,
                                    onClick = viewModel::toggleLike,
                                )
                                ActionChip(
                                    if (inWatchLater) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
                                    "Watch later",
                                    selected = inWatchLater,
                                    onClick = viewModel::toggleWatchLater,
                                )
                                ActionChip(Icons.AutoMirrored.Filled.PlaylistAdd, "Save") { onVideoMore(details.toVideoItem()) }
                                ActionChip(Icons.Outlined.Share, "Share") { shareVideo(context, details.url, details.title) }
                            }
                        }
                        item { DescriptionCard(details, onLink) }
                        item {
                            CommentsTeaser(commentsCount, commentsDisabled) {
                                viewModel.ensureComments()
                                showComments = true
                            }
                        }
                        val next = if (isCurrent && ui.hasNext) ui.queue[ui.index + 1] else null
                        if (next != null) {
                            item { SectionTitle("Next in queue (${ui.index + 2} of ${ui.queue.size})") }
                            item(key = "queue_next") {
                                VideoRow(next, onClick = manager::next, onMore = { onVideoMore(next) })
                            }
                        }
                        if (details.related.isNotEmpty()) item { SectionTitle("Related") }
                        items(details.related, key = { "rel_" + it.url }) { item ->
                            ContentItemView(item, onOpen = onOpen, onVideoMore = onVideoMore, largeVideos = false)
                        }
                    }
                }
            }
        }
    }
    if (showComments) {
        CommentsSheet(viewModel, onDismiss = { showComments = false }, onLink = onLink, onOpenChannel = onOpenChannel)
    }
}

/** Hides the system bars in fullscreen and keeps status bar icons light over the black player. */
@Composable
private fun SystemBarsEffect(hidden: Boolean) {
    val view = LocalView.current
    val lightBars = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    DisposableEffect(hidden, lightBars) {
        val window = view.context.findActivity()?.window ?: return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = false
        if (hidden) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = lightBars
        }
    }
}
