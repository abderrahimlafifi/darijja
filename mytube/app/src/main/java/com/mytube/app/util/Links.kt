package com.mytube.app.util

import android.net.Uri
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService

sealed interface LinkTarget {
    data class Video(val url: String, val startSeconds: Long?) : LinkTarget
    data class Channel(val url: String) : LinkTarget
    data class Playlist(val url: String) : LinkTarget
    data class External(val url: String) : LinkTarget
}

/** Decides whether a link opens inside the app (video, channel, playlist) or in a browser. */
fun classifyLink(url: String): LinkTarget {
    val type = runCatching { ServiceList.YouTube.getLinkTypeByUrl(url) }.getOrNull()
    return when (type) {
        StreamingService.LinkType.STREAM -> LinkTarget.Video(url, parseStartSeconds(url))
        StreamingService.LinkType.CHANNEL -> LinkTarget.Channel(url)
        StreamingService.LinkType.PLAYLIST -> LinkTarget.Playlist(url)
        else -> LinkTarget.External(url)
    }
}

/** Reads YouTube's t= parameter: "90", "90s", "1m30s" or "1h2m3s". */
fun parseStartSeconds(url: String): Long? {
    val raw = runCatching { Uri.parse(url) }.getOrNull()?.let { uri ->
        uri.getQueryParameter("t") ?: uri.getQueryParameter("start")
            ?: uri.fragment?.removePrefix("t=")?.takeIf { uri.fragment?.startsWith("t=") == true }
    } ?: return null
    raw.toLongOrNull()?.let { return it }
    val match = Regex("""(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?""").matchEntire(raw) ?: return null
    val (h, m, s) = match.destructured
    val total = (h.toLongOrNull() ?: 0) * 3600 + (m.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)
    return total.takeIf { it > 0 }
}
