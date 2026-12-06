package com.mytube.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.mytube.app.domain.AppError
import com.mytube.app.player.PlaybackUiState
import com.mytube.app.ui.components.describe
import com.mytube.app.util.formatPosition
import kotlinx.coroutines.delay

private val Scrim = Color.Black.copy(alpha = 0.45f)
private val Accent = Color(0xFFFF1E1E)
private const val SEEK_STEP_MS = 10_000L

private data class SeekFeedback(val forward: Boolean, val seconds: Int, val id: Long)

/**
 * The player: video surface, artwork while loading or in audio-only mode, and the
 * overlay controls (tap to show or hide, double-tap left or right to seek 10 seconds).
 */
@Composable
fun VideoPlayer(
    player: Player?,
    ui: PlaybackUiState,
    snapshot: PlayerSnapshot,
    fullscreen: Boolean,
    inPip: Boolean,
    canPip: Boolean,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val manager = LocalPlayback.current
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<SeekFeedback?>(null) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    val playingNow by rememberUpdatedState(snapshot.isPlaying)
    LaunchedEffect(controlsVisible, snapshot.isPlaying, interactions, scrubMs, showSettings) {
        if (controlsVisible && playingNow && scrubMs == null && !showSettings) {
            delay(3_500)
            controlsVisible = false
        }
    }
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(800)
            feedback = null
        }
    }

    Box(modifier.background(Color.Black)) {
        PlayerSurface(player, Modifier.fillMaxSize(), keepScreenOn = snapshot.isPlaying && !ui.audioOnly)

        val waiting = ui.resolving || snapshot.playbackState == Player.STATE_IDLE
        if (ui.audioOnly || waiting) {
            AsyncImage(
                model = ui.current?.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (inPip) {
            if (waiting || snapshot.isBuffering) Spinner(Modifier.align(Alignment.Center))
        } else {
            // Gesture layer: single tap toggles the controls, double tap seeks.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(manager) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                                interactions++
                            },
                            onDoubleTap = { offset ->
                                val forward = offset.x > size.width / 2f
                                manager.seekBy(if (forward) SEEK_STEP_MS else -SEEK_STEP_MS)
                                val previous = feedback
                                val seconds = if (previous?.forward == forward) previous.seconds + 10 else 10
                                feedback = SeekFeedback(forward, seconds, System.nanoTime())
                                interactions++
                            },
                        )
                    },
            ) {
                feedback?.let { SeekIndicator(it) }

                if (ui.audioOnly && !controlsVisible) {
                    AudioOnlyBadge(Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                }

                AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut()) {
                    Controls(
                        ui = ui,
                        snapshot = snapshot,
                        fullscreen = fullscreen,
                        canPip = canPip,
                        scrubMs = scrubMs,
                        onScrub = {
                            scrubMs = it
                            interactions++
                        },
                        onScrubFinished = {
                            scrubMs?.let(manager::seekTo)
                            scrubMs = null
                        },
                        onCollapse = onCollapse,
                        onToggleFullscreen = onToggleFullscreen,
                        onEnterPip = onEnterPip,
                        onSettings = { showSettings = true },
                        onInteraction = { interactions++ },
                        modifier = if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier,
                    )
                }

                val busy = (ui.resolving || snapshot.isBuffering) && ui.error == null
                if (busy && !controlsVisible) Spinner(Modifier.align(Alignment.Center))
            }
        }

        ui.error?.let { error ->
            PlayerError(error, onRetry = manager::retry, onCollapse = onCollapse, modifier = Modifier.fillMaxSize())
        }
    }

    if (showSettings) {
        PlayerSettingsSheet(
            ui = ui,
            onDismiss = { showSettings = false },
            onQuality = manager::setQuality,
            onSpeed = manager::setSpeed,
            onSubtitle = manager::setSubtitle,
            onAudioOnly = manager::setAudioOnly,
        )
    }
}

@Composable
private fun Controls(
    ui: PlaybackUiState,
    snapshot: PlayerSnapshot,
    fullscreen: Boolean,
    canPip: Boolean,
    scrubMs: Long?,
    onScrub: (Long) -> Unit,
    onScrubFinished: () -> Unit,
    onCollapse: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onSettings: () -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val manager = LocalPlayback.current
    val live = ui.isLive || snapshot.isLive
    Box(Modifier.fillMaxSize().background(Scrim).then(modifier)) {
        // Top: collapse / back, title in fullscreen, captions, PiP, settings.
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(
                if (fullscreen) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.KeyboardArrowDown,
                if (fullscreen) "Exit fullscreen" else "Minimize",
                onClick = onCollapse,
            )
            if (fullscreen) {
                Text(
                    ui.current?.title.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (ui.subtitles.isNotEmpty()) {
                val on = ui.selectedSubtitle != null
                ControlButton(
                    if (on) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionOff,
                    if (on) "Turn captions off" else "Turn captions on",
                ) {
                    onInteraction()
                    manager.setSubtitle(if (on) null else (ui.subtitles.firstOrNull { !it.autoGenerated } ?: ui.subtitles.first()).key)
                }
            }
            if (canPip && !ui.audioOnly) ControlButton(Icons.Filled.PictureInPictureAlt, "Picture in picture", onClick = onEnterPip)
            ControlButton(Icons.Filled.Settings, "Player settings", onClick = onSettings)
        }

        // Center: previous, play / pause, next.
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(Icons.Filled.SkipPrevious, "Previous", size = 40) {
                onInteraction()
                manager.previous()
            }
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                if ((ui.resolving || snapshot.isBuffering) && ui.error == null) {
                    Spinner()
                } else {
                    val icon = when {
                        snapshot.isEnded -> Icons.Filled.Replay
                        snapshot.playWhenReady -> Icons.Filled.Pause
                        else -> Icons.Filled.PlayArrow
                    }
                    ControlButton(icon, if (snapshot.playWhenReady) "Pause" else "Play", size = 56) {
                        onInteraction()
                        manager.togglePlayPause()
                    }
                }
            }
            ControlButton(Icons.Filled.SkipNext, "Next", size = 40, enabled = ui.hasNext) {
                onInteraction()
                manager.next()
            }
        }

        // Bottom: time or LIVE, fullscreen toggle, seek bar.
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (live) {
                    Surface(
                        color = Accent,
                        shape = RoundedCornerShape(4.dp),
                        onClick = {
                            onInteraction()
                            manager.goLive()
                        },
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(
                            "LIVE",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else {
                    Text(
                        "${formatPosition(scrubMs ?: snapshot.positionMs)} / ${formatPosition(snapshot.durationMs)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                ControlButton(
                    if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    if (fullscreen) "Exit fullscreen" else "Fullscreen",
                    onClick = onToggleFullscreen,
                )
            }
            if (!live && snapshot.durationMs > 0) {
                val duration = snapshot.durationMs
                val fraction = ((scrubMs ?: snapshot.positionMs).toFloat() / duration).coerceIn(0f, 1f)
                val sliderState = remember { SliderState() }
                SideEffect { if (scrubMs == null) sliderState.value = fraction }
                Slider(
                    state = sliderState,
                    onValueChange = {
                        sliderState.value = it
                        onScrub((it * duration).toLong())
                    },
                    onValueChangeFinished = onScrubFinished,
                    colors = SliderDefaults.colors(
                        thumbColor = Accent,
                        activeTrackColor = Accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                    ),
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                )
            } else {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ControlButton(
    icon: ImageVector,
    description: String,
    size: Int = 24,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = Color.White,
            disabledContentColor = Color.White.copy(alpha = 0.35f),
        ),
        modifier = Modifier.size((size + 24).dp),
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(size.dp))
    }
}

@Composable
private fun Spinner(modifier: Modifier = Modifier) {
    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = modifier.size(48.dp))
}

@Composable
private fun BoxScope.SeekIndicator(feedback: SeekFeedback) {
    val shape = if (feedback.forward) {
        RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
    } else {
        RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)
    }
    Box(
        Modifier
            .align(if (feedback.forward) Alignment.CenterEnd else Alignment.CenterStart)
            .fillMaxHeight()
            .fillMaxWidth(0.38f)
            .background(Color.White.copy(alpha = 0.18f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                if (feedback.forward) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(36.dp),
            )
            Text("${feedback.seconds} seconds", color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun AudioOnlyBadge(modifier: Modifier = Modifier) {
    Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50), modifier = modifier) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Headphones, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text("Audio only", color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun PlayerError(error: AppError, onRetry: () -> Unit, onCollapse: () -> Unit, modifier: Modifier = Modifier) {
    val text = error.describe()
    Box(modifier.background(Color.Black.copy(alpha = 0.85f))) {
        ControlButton(Icons.Filled.KeyboardArrowDown, "Minimize", onClick = onCollapse)
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(text.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
            Text(text.title, color = Color.White, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            Text(
                text.message,
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (error !is AppError.AgeRestricted && error !is AppError.Unavailable) {
                FilledTonalButton(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) { Text("Retry") }
            }
        }
    }
}
