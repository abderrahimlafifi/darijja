package com.mytube.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.channel.ChannelScreen
import com.mytube.app.ui.home.HomeScreen
import com.mytube.app.ui.player.LocalPlayback
import com.mytube.app.ui.playlist.PlaylistScreen
import com.mytube.app.ui.search.SearchScreen
import com.mytube.app.ui.video.VideoScreen
import com.mytube.app.util.LinkTarget
import com.mytube.app.util.classifyLink

@Composable
fun AppNavHost(navController: NavHostController) {
    val uriHandler = LocalUriHandler.current
    val playback = LocalPlayback.current
    val onVideoMore: (VideoItem) -> Unit = { }
    val onLink: (String) -> Unit = { url ->
        when (val target = classifyLink(url)) {
            is LinkTarget.Video -> navController.openVideo(target.url)
            is LinkTarget.Channel -> navController.navigate(ChannelRoute(target.url))
            is LinkTarget.Playlist -> navController.navigate(PlaylistRoute(target.url))
            is LinkTarget.External -> runCatching { uriHandler.openUri(target.url) }
        }
    }

    NavHost(navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                onOpenVideo = { navController.openVideo(it.url) },
                onVideoMore = onVideoMore,
                onSearch = { navController.navigate(SearchRoute()) },
                onSettings = { navController.navigate(SettingsRoute) },
            )
        }
        composable<SubscriptionsRoute> { Placeholder("Subscriptions") }
        composable<LibraryRoute> { Placeholder("Library") }
        composable<SettingsRoute> { Placeholder("Settings") }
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
                onOpenChannel = { navController.navigate(ChannelRoute(it)) },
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
                onOpenChannel = { navController.navigate(ChannelRoute(it)) },
                onPlayAll = { items, index, shuffle ->
                    val queue = if (shuffle) items.shuffled() else items
                    val start = if (shuffle) 0 else index
                    queue.getOrNull(start)?.let { first ->
                        playback.play(queue, start)
                        navController.openVideo(first.url)
                    }
                },
            )
        }
    }
}

@Composable
private fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(name) }
}
