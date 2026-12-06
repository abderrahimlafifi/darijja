package com.mytube.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.C
import androidx.media3.common.Player
import com.mytube.app.player.PlaybackManager
import kotlinx.coroutines.delay

/** A point-in-time copy of the player's transport state, refreshed on events and while playing. */
@Immutable
data class PlayerSnapshot(
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val playbackState: Int = Player.STATE_IDLE,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val isLive: Boolean = false,
    /** Width / height of the video, or 16:9 until known. */
    val aspectRatio: Float = 16f / 9f,
) {
    val isBuffering: Boolean get() = playbackState == Player.STATE_BUFFERING
    val isEnded: Boolean get() = playbackState == Player.STATE_ENDED
}

private fun Player.snapshot(): PlayerSnapshot {
    val size = videoSize
    val aspect = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f
    return PlayerSnapshot(
        isPlaying = isPlaying,
        playWhenReady = playWhenReady,
        playbackState = playbackState,
        positionMs = currentPosition.coerceAtLeast(0),
        durationMs = duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0,
        bufferedMs = bufferedPosition.coerceAtLeast(0),
        isLive = isCurrentMediaItemLive,
        aspectRatio = aspect,
    )
}

@Composable
fun rememberPlayerSnapshot(player: Player?): State<PlayerSnapshot> =
    produceState(PlayerSnapshot(), player) {
        if (player == null) {
            value = PlayerSnapshot()
            return@produceState
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                value = player.snapshot()
            }
        }
        player.addListener(listener)
        value = player.snapshot()
        try {
            while (true) {
                delay(if (value.isPlaying) 250 else 1_000)
                value = player.snapshot()
            }
        } finally {
            player.removeListener(listener)
        }
    }

/** Picture in Picture state shared between the activity and the video page. */
@Stable
class PipController {
    var supported by mutableStateOf(false)
    var inPip by mutableStateOf(false)
    /** Set by the video page while a video (not audio only) is playing on screen. */
    var eligible by mutableStateOf(false)
    var aspectRatio by mutableFloatStateOf(16f / 9f)
    var enter: () -> Unit = {}
}

val LocalPip = staticCompositionLocalOf { PipController() }

val LocalPlayback = staticCompositionLocalOf<PlaybackManager> { error("PlaybackManager not provided") }

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
