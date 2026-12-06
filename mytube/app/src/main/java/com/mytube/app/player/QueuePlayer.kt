package com.mytube.app.player

import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The player exposed to the media session (notification, lock screen, headset buttons).
 * ExoPlayer only ever holds the current video, so "next" and "previous" are advertised here
 * and routed to [PlaybackManager]'s queue.
 */
@OptIn(UnstableApi::class)
class QueuePlayer(
    player: Player,
    private val hasNext: () -> Boolean,
    private val hasPrevious: () -> Boolean,
    private val isResolving: () -> Boolean,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
) : ForwardingSimpleBasePlayer(player) {

    override fun getState(): State {
        val state = super.getState()
        val commands = state.availableCommands.buildUpon()
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        if (hasNext()) {
            commands.add(Player.COMMAND_SEEK_TO_NEXT).add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        } else {
            commands.remove(Player.COMMAND_SEEK_TO_NEXT).remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }
        return state.buildUpon().setAvailableCommands(commands.build()).build()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> {
                onNext()
                return Futures.immediateVoidFuture()
            }
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                val restart = seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS && player.currentPosition > 3_000
                if (restart || !hasPrevious()) {
                    player.seekTo(0)
                } else {
                    onPrevious()
                }
                return Futures.immediateVoidFuture()
            }
        }
        return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
    }

    /**
     * While the next video's streams are being fetched the player holds a placeholder item;
     * a "play" from the notification must not try to prepare it.
     */
    override fun handlePrepare(): ListenableFuture<*> =
        if (isResolving()) Futures.immediateVoidFuture() else super.handlePrepare()

    /** Re-reads [getState] so the session sees updated next / previous availability. */
    fun refreshCommands() = invalidateState()
}
