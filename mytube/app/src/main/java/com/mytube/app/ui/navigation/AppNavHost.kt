package com.mytube.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.channel.ChannelScreen
import com.mytube.app.ui.home.HomeScreen
import com.mytube.app.ui.library.LibraryScreen
import com.mytube.app.ui.library.LocalPlaylistScreen
import com.mytube.app.ui.library.VideoActionsSheet
import com.mytube.app.ui.library.VideoListScreen
import com.mytube.app.ui.player.LocalPlayback
import com.mytube.app.ui.playlist.PlaylistScreen
import com.mytube.app.ui.search.SearchScreen
import com.mytube.app.ui.subscriptions.ManageSubscriptionsScreen
import com.mytube.app.ui.subscriptions.SubscriptionsScreen
import com.mytube.app.ui.video.VideoScreen
import com.mytube.app.util.LinkTarget
import com.mytube.app.util.classifyLink

@Composable
fun AppNavHost(
    navController: NavHostController,
    settingsScreen: @Composable (onBack: () -> Unit) -> Unit = { Placeholder("Settings") },
) {
    val uriHandler = LocalUriHandler.current
    val playback = LocalPlayback.current
    var moreFor by remember { mutableStateOf<VideoItem?>(null) }
    val onVideoMore: (VideoItem) -> Unit = { moreFor = it }
    val openChannel: (String) -> Unit = { navController.navigate(ChannelRoute(it)) }
    val openSettings: () -> Unit = { navController.navigate(SettingsRoute) { launchSingleTop = true } }
    val openSearch: () -> Unit = { navController.navigate(SearchRoute()) }
    val onLink: (String) -> Unit = { url ->
        when (val target = classifyLink(url)) {
            is LinkTarget.Video -> navController.openVideo(target.url)
            is LinkTarget.Channel -> navController.navigate(ChannelRoute(target.url))
            is LinkTarget.Playlist -> navController.navigate(PlaylistRoute(target.url))
            is LinkTarget.External -> runCatching { uriHandler.openUri(target.url) }
        }
    }
    /** Plays a list as the queue (optionally shuffled) and opens the first video's page. */
    val playQueue: (List<VideoItem>, Int, Boolean) -> Unit = { items, index, shuffle ->
        val queue = if (shuffle) items.shuffled() else items
        val start = if (shuffle) 0 else index
        queue.getOrNull(start)?.let { first ->
            playback.play(queue, start)
            navController.openVideo(first.url)
        }
    }

    NavHost(navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                onOpenVideo = { navController.openVideo(it.url) },
                onVideoMore = onVideoMore,
                onSearch = openSearch,
                onSettings = openSettings,
            )
        }
        composable<SubscriptionsRoute> {
            SubscriptionsScreen(
                onOpenVideo = { navController.openVideo(it.url) },
                onVideoMore = onVideoMore,
                onOpenChannel = openChannel,
                onManage = { navController.navigate(ManageSubscriptionsRoute) },
                onSearch = openSearch,
                onSettings = openSettings,
            )
        }
        composable<LibraryRoute> {
            LibraryScreen(
                onOpenVideo = { navController.openVideo(it.url) },
                onVideoMore = onVideoMore,
                onOpenList = { navController.navigate(VideoListRoute(it.name)) },
                onOpenPlaylist = { navController.navigate(LocalPlaylistRoute(it)) },
                onSearch = openSearch,
                onSettings = openSettings,
            )
        }
        composable<SettingsRoute> { settingsScreen { navController.popBackStack() } }
        composable<SearchRoute> {
            SearchScreen(
                onBack = { navController.popBackStack() },
                onOpen = { navController.openContent(it) },
                onVideoMore = onVideoMore,
            )
        }
        composable<VideoRoute> { entry ->
            VideoScreen(
                onOpen = { navController.openContent(it) },
                onOpenChannel = openChannel,
                onVideoMore = onVideoMore,
                onLink = onLink,
                onBack = { navController.popBackStack() },
                onFollowQueue = { url ->
                    // Only the page on top follows the queue, not one leaving during a transition.
                    if (navController.currentBackStackEntry?.id == entry.id) navController.openVideo(url)
                },
            )
        }
        composable<ChannelRoute> {
            ChannelScreen(
                onBack = { navController.popBackStack() },
                onOpen = { navController.openContent(it) },
                onVideoMore = onVideoMore,
            )
        }
        composable<PlaylistRoute> {
            PlaylistScreen(
                onBack = { navController.popBackStack() },
                onOpenVideo = { navController.openVideo(it.url) },
                onVideoMore = onVideoMore,
                onOpenChannel = openChannel,
                onPlayAll = playQueue,
            )
        }
        composable<VideoListRoute> {
            VideoListScreen(
                onBack = { navController.popBackStack() },
                onVideoMore = onVideoMore,
                onPlay = playQueue,
            )
        }
        composable<LocalPlaylistRoute> {
            LocalPlaylistScreen(
                onBack = { navController.popBackStack() },
                onVideoMore = onVideoMore,
                onPlay = playQueue,
            )
        }
        composable<ManageSubscriptionsRoute> {
            ManageSubscriptionsScreen(
                onBack = { navController.popBackStack() },
                onOpenChannel = openChannel,
            )
        }
    }

    moreFor?.let { video ->
        VideoActionsSheet(video, onDismiss = { moreFor = null }, onOpenChannel = openChannel)
    }
}

@Composable
private fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(name) }
}
