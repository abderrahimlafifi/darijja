package com.mytube.app.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Binds to [PlaybackService] through a MediaController, which creates the service (and its
 * ExoPlayer) on demand. Media3 then promotes the service to the foreground while playing.
 */
@Singleton
class PlayerConnection @Inject constructor(@ApplicationContext private val context: Context) {
    private var future: ListenableFuture<MediaController>? = null

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    future = null
                }
            })
            .buildAsync()
    }

    /** Drops the binding; the service keeps running while it plays in the foreground. */
    fun reset() {
        future?.let { MediaController.releaseFuture(it) }
        future = null
    }
}
