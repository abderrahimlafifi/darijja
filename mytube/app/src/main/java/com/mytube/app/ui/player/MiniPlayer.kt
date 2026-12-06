package com.mytube.app.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.ui.components.Thumbnail

/** Compact player shown above the navigation bar while browsing away from the video page. */
@Composable
fun MiniPlayer(onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val manager = LocalPlayback.current
    val ui by manager.state.collectAsStateWithLifecycle()
    val player by manager.player.collectAsStateWithLifecycle()
    val snapshot by rememberPlayerSnapshot(player)
    val current = ui.current ?: return

    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
        modifier = modifier.fillMaxWidth().clickable { onOpen(current.url) },
    ) {
        Column {
            val fraction = if (snapshot.durationMs > 0) snapshot.positionMs.toFloat() / snapshot.durationMs else 0f
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(Modifier.height(60.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumbnail(current.thumbnailUrl, Modifier.width(88.dp), cornerRadius = 6)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(current.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (ui.error != null) "Playback error. Tap to open." else current.uploaderName,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ui.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if ((ui.resolving || snapshot.isBuffering) && ui.error == null) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(12.dp).size(24.dp))
                } else {
                    IconButton(onClick = manager::togglePlayPause) {
                        Icon(
                            if (snapshot.playWhenReady && !snapshot.isEnded) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (snapshot.playWhenReady) "Pause" else "Play",
                        )
                    }
                }
                if (ui.hasNext) {
                    IconButton(onClick = manager::next) { Icon(Icons.Filled.SkipNext, contentDescription = "Next") }
                }
                IconButton(onClick = manager::stop) { Icon(Icons.Filled.Close, contentDescription = "Close player") }
            }
        }
    }
}
