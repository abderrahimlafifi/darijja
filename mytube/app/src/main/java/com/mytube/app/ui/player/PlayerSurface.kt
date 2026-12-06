package com.mytube.app.ui.player

import android.graphics.Color
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * The video surface and captions. Controls are drawn in Compose on top of it.
 * Only one surface shows the video at a time: attaching a new one takes over.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerSurface(
    player: Player?,
    modifier: Modifier = Modifier,
    keepScreenOn: Boolean = false,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                setShutterBackgroundColor(Color.BLACK)
                setKeepContentOnPlayerReset(true)
                setEnableComposeSurfaceSyncWorkaround(true)
                artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_OFF
                subtitleView?.apply {
                    setUserDefaultStyle()
                    setUserDefaultTextSize()
                }
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
            view.keepScreenOn = keepScreenOn
            if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
        },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}
