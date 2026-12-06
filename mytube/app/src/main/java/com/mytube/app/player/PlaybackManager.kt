package com.mytube.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.mytube.app.data.extractor.YouTubeRepository
import com.mytube.app.data.extractor.bestUrl
import com.mytube.app.data.extractor.toVideoDetails
import com.mytube.app.data.extractor.videoIdOf
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.settings.SettingsRepository
import com.mytube.app.domain.AppError
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.ErrorMapper
import com.mytube.app.ui.components.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.stream.StreamInfo
import javax.inject.Inject
import javax.inject.Singleton

data class PlaybackUiState(
    val queue: List<VideoItem> = emptyList(),
    val index: Int = -1,
    /** Fetching stream URLs for the current item. */
    val resolving: Boolean = false,
    val error: AppError? = null,
    val audioOnly: Boolean = false,
    val qualities: List<QualityOption> = emptyList(),
    val selectedQuality: String? = null,
    val subtitles: List<SubtitleOption> = emptyList(),
    val selectedSubtitle: String? = null,
    val speed: Float = 1f,
    val isLive: Boolean = false,
) {
    val current: VideoItem? get() = queue.getOrNull(index)
    val hasNext: Boolean get() = index >= 0 && index < queue.size - 1
    val hasPrevious: Boolean get() = index > 0
}

/**
 * Owns the play queue and everything between "play this video" and ExoPlayer:
 * fetching stream info, choosing streams, building media sources, resume positions,
 * history, and recovering from expired stream URLs.
 *
 * The ExoPlayer instance itself lives in [PlaybackService]; it attaches here when created.
 * All methods must be called on the main thread.
 */
@OptIn(UnstableApi::class)
@Singleton
class PlaybackManager @Inject constructor(
    private val repo: YouTubeRepository,
    private val sourceBuilder: MediaSourceBuilder,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val errors: ErrorMapper,
    private val connection: PlayerConnection,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _player = MutableStateFlow<ExoPlayer?>(null)
    /** The player for video surfaces and transport controls; null while the service is down. */
    val player: StateFlow<Player?> = _player.asStateFlow()

    private var exo: ExoPlayer? = null
    private var queuePlayer: QueuePlayer? = null
    private var pendingAction: (() -> Unit)? = null
    private var loadJob: Job? = null
    private var saverJob: Job? = null
    private var streamInfo: StreamInfo? = null
    /** URL of the media actually loaded in ExoPlayer (positions are saved against it). */
    private var loadedUrl: String? = null
    private var qualityOverride: String? = null
    private var subtitlePreference: String? = null
    private var retriedAfterForbidden = false
    private var backgroundMode = false

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> {
                    retriedAfterForbidden = false
                    if (_state.value.error != null) _state.update { it.copy(error = null) }
                }
                Player.STATE_ENDED -> onEnded()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) persistPosition()
        }

        override fun onPlayerError(error: PlaybackException) = handleError(error)
    }

    // ---------- Service lifecycle ----------

    fun attach(player: ExoPlayer, wrapper: QueuePlayer) {
        exo = player
        queuePlayer = wrapper
        player.addListener(listener)
        player.setPlaybackSpeed(_state.value.speed)
        _player.value = player
        pendingAction?.invoke()
        pendingAction = null
        saverJob?.cancel()
        saverJob = scope.launch {
            while (isActive) {
                delay(10_000)
                if (exo?.isPlaying == true) persistPosition()
            }
        }
    }

    fun detach() {
        persistPosition()
        saverJob?.cancel()
        loadJob?.cancel()
        exo?.removeListener(listener)
        exo = null
        queuePlayer = null
        loadedUrl = null
        streamInfo = null
        _player.value = null
        _state.value = PlaybackUiState(audioOnly = _state.value.audioOnly, speed = _state.value.speed)
        connection.reset()
    }

    private fun whenAttached(action: () -> Unit) {
        if (exo != null) {
            action()
        } else {
            pendingAction = action
            connection.connect()
        }
    }

    // ---------- Queue ----------

    /**
     * Replaces the queue and starts playing [startIndex]. [startPositionMs] overrides the saved
     * resume position (used for links with a t= parameter).
     */
    fun play(queue: List<VideoItem>, startIndex: Int = 0, startPositionMs: Long? = null, audioOnly: Boolean? = null) {
        if (queue.isEmpty()) return
        persistPosition()
        val index = startIndex.coerceIn(queue.indices)
        _state.update {
            it.copy(queue = queue, index = index, audioOnly = audioOnly ?: it.audioOnly, error = null, resolving = true)
        }
        queuePlayer?.refreshCommands()
        whenAttached { loadIndex(index, startPositionMs) }
    }

    /** Inserts [video] right after the current item, or plays it when nothing is queued. */
    fun playNext(video: VideoItem) {
        val s = _state.value
        if (s.current == null) {
            play(listOf(video))
            return
        }
        val queue = s.queue.toMutableList()
        val existing = queue.indexOfFirst { sameVideo(it.url, video.url) }
        if (existing == s.index) return
        var index = s.index
        if (existing >= 0) {
            queue.removeAt(existing)
            if (existing < index) index--
        }
        queue.add(index + 1, video)
        _state.update { it.copy(queue = queue, index = index) }
        queuePlayer?.refreshCommands()
    }

    fun isCurrent(url: String): Boolean {
        val current = _state.value.current ?: return false
        return sameVideo(current.url, url)
    }

    fun pause() {
        exo?.pause()
    }

    fun togglePlayPause() {
        val player = exo ?: return
        when {
            _state.value.error != null && player.playbackState == Player.STATE_IDLE -> retry()
            player.playbackState == Player.STATE_ENDED -> {
                player.seekTo(0)
                player.play()
            }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    fun next() {
        val s = _state.value
        if (!s.hasNext) return
        persistPosition()
        loadIndex(s.index + 1)
    }

    fun previous() {
        val player = exo ?: return
        val s = _state.value
        if (player.currentPosition > 3_000 || !s.hasPrevious) {
            player.seekTo(0)
        } else {
            persistPosition()
            loadIndex(s.index - 1)
        }
    }

    fun skipTo(index: Int) {
        if (index !in _state.value.queue.indices) return
        persistPosition()
        loadIndex(index)
    }

    fun retry() {
        val s = _state.value
        if (s.index < 0) return
        whenAttached { loadIndex(s.index, startPositionMs = exo?.currentPosition?.takeIf { it > 0 }, forceRefresh = true) }
    }

    fun stop() {
        persistPosition()
        loadJob?.cancel()
        exo?.run {
            stop()
            clearMediaItems()
        }
        loadedUrl = null
        streamInfo = null
        _state.value = PlaybackUiState(audioOnly = _state.value.audioOnly, speed = _state.value.speed)
        queuePlayer?.refreshCommands()
    }

    // ---------- Player options ----------

    fun setAudioOnly(enabled: Boolean) {
        if (_state.value.audioOnly == enabled) return
        _state.update { it.copy(audioOnly = enabled) }
        if (_state.value.isLive) applyVideoEnabled() else rebuild()
    }

    fun setQuality(label: String) {
        qualityOverride = label
        rebuild()
    }

    /** [key] from [SubtitleOption.key], or null to turn captions off. */
    fun setSubtitle(key: String?) {
        subtitlePreference = key
        rebuild()
    }

    fun setSpeed(speed: Float) {
        exo?.setPlaybackSpeed(speed)
        _state.update { it.copy(speed = speed) }
    }

    fun seekBy(deltaMs: Long) {
        val player = exo ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, duration))
    }

    fun seekTo(positionMs: Long) {
        exo?.seekTo(positionMs.coerceAtLeast(0))
    }

    /** Jumps to the live edge of a live stream. */
    fun goLive() {
        exo?.seekToDefaultPosition()
    }

    /** Stops decoding video while no screen shows it (app in background, not in PiP). */
    fun setBackgroundMode(background: Boolean) {
        backgroundMode = background
        applyVideoEnabled()
    }

    // ---------- Internals ----------

    private fun applyVideoEnabled() {
        val player = exo ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, _state.value.audioOnly || backgroundMode)
            .build()
    }

    private fun applyTrackParameters(selection: StreamSelection) {
        val player = exo ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, _state.value.audioOnly || backgroundMode)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, selection.subtitle == null)
            .setPreferredTextLanguage(selection.subtitle?.languageTag)
            .build()
    }

    private fun placeholderItem(item: VideoItem): MediaItem =
        MediaItem.Builder()
            .setUri(Uri.EMPTY)
            .setMediaId(item.url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .setDisplayTitle(item.title)
                    .setArtist(item.uploaderName)
                    .setArtworkUri(item.thumbnailUrl?.let(Uri::parse))
                    .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build(),
            )
            .build()

    private fun metadataFor(info: StreamInfo): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(info.name)
            .setDisplayTitle(info.name)
            .setArtist(info.uploaderName)
            .setArtworkUri(info.thumbnails.bestUrl(720)?.let(Uri::parse))
            .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
            .build()

    private fun loadIndex(index: Int, startPositionMs: Long? = null, forceRefresh: Boolean = false) {
        val player = exo ?: return
        val item = _state.value.queue.getOrNull(index) ?: return
        loadJob?.cancel()
        if (!forceRefresh) retriedAfterForbidden = false
        _state.update {
            it.copy(index = index, resolving = true, error = null, qualities = emptyList(), subtitles = emptyList(), isLive = false)
        }
        queuePlayer?.refreshCommands()
        // Keep an unprepared item with the new title while the stream URLs are fetched: an
        // empty playlist would remove the notification and drop the service out of the
        // foreground, which Android 12+ doesn't let it re-enter while in the background.
        player.stop()
        player.setMediaItem(placeholderItem(item))
        loadedUrl = null

        loadJob = scope.launch {
            val prefs = settings.current()
            val audioOnly = _state.value.audioOnly
            attempt {
                val info = repo.streamInfo(item.url, forceRefresh)
                val selection = StreamSelector.select(info, qualityOverride ?: prefs.defaultQuality, audioOnly, subtitlePreference)
                val source = withContext(Dispatchers.IO) { sourceBuilder.build(info, selection, audioOnly, metadataFor(info)) }
                Triple(info, selection, source)
            }.onSuccess { (info, selection, source) ->
                streamInfo = info
                val full = info.toVideoDetails().toVideoItem()
                val start = startPositionMs
                    ?: if (prefs.resumePlayback && !selection.isLive) library.resumePositionMs(info.url, info.duration) else 0L
                applyTrackParameters(selection)
                player.setMediaSource(source, start)
                player.prepare()
                player.playWhenReady = true
                loadedUrl = info.url
                _state.update { s ->
                    s.copy(
                        queue = s.queue.toMutableList().also { q -> if (index in q.indices) q[index] = full },
                        resolving = false,
                        qualities = selection.qualities,
                        selectedQuality = selection.selectedQuality,
                        subtitles = selection.subtitles,
                        selectedSubtitle = selection.subtitle?.key,
                        isLive = selection.isLive,
                    )
                }
                library.recordWatch(full)
            }.onFailure { e ->
                _state.update { it.copy(resolving = false, error = errors.map(e)) }
            }
        }
    }

    /** Re-creates the media source of the current item (quality, audio-only or captions changed). */
    private fun rebuild() {
        val player = exo ?: return
        val info = streamInfo ?: return
        val position = player.currentPosition
        val playWhenReady = player.playWhenReady
        loadJob?.cancel()
        loadJob = scope.launch {
            val prefs = settings.current()
            val audioOnly = _state.value.audioOnly
            attempt {
                val selection = StreamSelector.select(info, qualityOverride ?: prefs.defaultQuality, audioOnly, subtitlePreference)
                val source = withContext(Dispatchers.IO) { sourceBuilder.build(info, selection, audioOnly, metadataFor(info)) }
                selection to source
            }.onSuccess { (selection, source) ->
                applyTrackParameters(selection)
                player.setMediaSource(source, position)
                player.prepare()
                player.playWhenReady = playWhenReady
                _state.update {
                    it.copy(
                        error = null,
                        qualities = selection.qualities,
                        selectedQuality = selection.selectedQuality,
                        subtitles = selection.subtitles,
                        selectedSubtitle = selection.subtitle?.key,
                    )
                }
            }.onFailure { e -> _state.update { it.copy(error = errors.map(e)) } }
        }
    }

    private fun persistPosition() {
        val player = exo ?: return
        val url = loadedUrl ?: return
        if (_state.value.isLive || player.playbackState == Player.STATE_IDLE) return
        val position = player.currentPosition
        scope.launch { library.savePosition(url, position) }
    }

    private fun onEnded() {
        loadedUrl?.let { url -> scope.launch { library.savePosition(url, 0) } }
        scope.launch {
            if (settings.current().autoplayNext && _state.value.hasNext) next()
        }
    }

    private fun handleError(error: PlaybackException) {
        val player = exo ?: return
        val http = generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
        // Stream URLs expire after a few hours: fetch fresh ones once and continue.
        if (http != null && http.responseCode in setOf(403, 404, 410) && !retriedAfterForbidden) {
            retriedAfterForbidden = true
            loadIndex(_state.value.index, startPositionMs = player.currentPosition, forceRefresh = true)
            return
        }
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        val appError = when {
            http?.responseCode == 403 ->
                AppError.ExtractorBroken("YouTube refused to send the video (HTTP 403).")
            error.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ->
                AppError.Unknown("This phone can't decode this stream. Pick a lower quality or Audio only.")
            else -> errors.map(error)
        }
        _state.update { it.copy(error = appError) }
    }
}

/** True when both URLs point to the same YouTube video, whatever their form. */
fun sameVideo(a: String, b: String): Boolean = (videoIdOf(a) ?: a) == (videoIdOf(b) ?: b)
