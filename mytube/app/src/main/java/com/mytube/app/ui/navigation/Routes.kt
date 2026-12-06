package com.mytube.app.ui.navigation

import androidx.navigation.NavController
import com.mytube.app.domain.ChannelItem
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.PlaylistItem
import com.mytube.app.domain.VideoItem
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object SubscriptionsRoute
@Serializable data object LibraryRoute
@Serializable data class SearchRoute(val query: String = "")
@Serializable data class VideoRoute(val url: String)
@Serializable data class ChannelRoute(val url: String)
@Serializable data class PlaylistRoute(val url: String)
@Serializable data class LocalPlaylistRoute(val id: String)
@Serializable data class VideoListRoute(val list: String)
@Serializable data object ManageSubscriptionsRoute
@Serializable data object SettingsRoute

fun NavController.openContent(item: ContentItem) = when (item) {
    is VideoItem -> openVideo(item.url)
    is ChannelItem -> navigate(ChannelRoute(item.url))
    is PlaylistItem -> navigate(PlaylistRoute(item.url))
}

/** Opening a video replaces the current video page instead of stacking many of them. */
fun NavController.openVideo(url: String) {
    navigate(VideoRoute(url)) {
        launchSingleTop = true
        val current = currentBackStackEntry?.destination
        if (current?.route?.startsWith(VideoRoute::class.qualifiedName.orEmpty()) == true) {
            current.id.let { popUpTo(it) { inclusive = true } }
        }
    }
}
