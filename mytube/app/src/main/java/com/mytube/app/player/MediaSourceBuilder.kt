package com.mytube.app.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor
import com.mytube.app.domain.AppError
import com.mytube.app.domain.AppException
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubePostLiveStreamDvrDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.ByteArrayInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns a [StreamSelection] into an ExoPlayer [MediaSource]. Separate video and audio
 * streams are combined with [MergingMediaSource], so any video quality can be paired with
 * the best audio track. Some calls (OTF manifests) hit the network: call off the main thread.
 */
@OptIn(UnstableApi::class)
@Singleton
class MediaSourceBuilder @Inject constructor(private val ds: StreamDataSources) {

    fun build(info: StreamInfo, selection: StreamSelection, audioOnly: Boolean, metadata: MediaMetadata): MediaSource {
        fun item(uri: String) = MediaItem.Builder()
            .setMediaId(info.url)
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()

        selection.liveUrl?.let { url ->
            return if (selection.liveIsHls) {
                HlsMediaSource.Factory(ds.plain).createMediaSource(item(url))
            } else {
                DashMediaSource.Factory(ds.plain).createMediaSource(item(url))
            }
        }

        val sources = mutableListOf<MediaSource>()
        val video = selection.video
        val audio = selection.audio
        when {
            audioOnly && audio != null -> sources += streamSource(audio, info, item(audio.content))
            else -> {
                if (video != null) sources += streamSource(video, info, item(video.content))
                if (audio != null && !selection.videoIsMuxed) sources += streamSource(audio, info, item(audio.content))
            }
        }
        if (sources.isEmpty()) {
            throw AppException(AppError.Unavailable("No playable stream was found for this video."))
        }
        selection.subtitle?.let { sub -> subtitleSource(sub)?.let { sources += it } }

        return if (sources.size == 1) {
            sources.first()
        } else {
            MergingMediaSource(/* adjustPeriodTimeOffsets = */ true, /* clipDurations = */ false, *sources.toTypedArray())
        }
    }

    private fun streamSource(stream: Stream, info: StreamInfo, mediaItem: MediaItem): MediaSource {
        val itag = stream.itagItem
        val separate = (stream is VideoStream && stream.isVideoOnly()) || stream is AudioStream
        return when (stream.deliveryMethod) {
            DeliveryMethod.PROGRESSIVE_HTTP -> {
                if (separate && itag != null) {
                    // Like NewPipe: describe the progressive file as a single-segment DASH
                    // stream so ExoPlayer fetches it in small byte ranges (avoids throttling).
                    try {
                        val manifest = YoutubeProgressiveDashManifestCreator
                            .fromProgressiveStreamingUrl(stream.content, itag, info.duration)
                        dashFromManifest(manifest, stream.content, mediaItem)
                    } catch (e: Exception) {
                        Log.w(TAG, "Progressive DASH manifest failed, using progressive source", e)
                        ProgressiveMediaSource.Factory(ds.progressive).createMediaSource(mediaItem)
                    }
                } else {
                    ProgressiveMediaSource.Factory(ds.progressive).createMediaSource(mediaItem)
                }
            }
            DeliveryMethod.DASH -> {
                val itagItem = itag ?: throw AppException(AppError.ExtractorBroken("DASH stream without itag info"))
                val manifest = if (info.streamType == StreamType.POST_LIVE_STREAM) {
                    YoutubePostLiveStreamDvrDashManifestCreator.fromPostLiveStreamDvrStreamingUrl(
                        stream.content, itagItem, itagItem.targetDurationSec, info.duration,
                    )
                } else {
                    YoutubeOtfDashManifestCreator.fromOtfStreamingUrl(stream.content, itagItem, info.duration)
                }
                dashFromManifest(manifest, stream.content, mediaItem)
            }
            DeliveryMethod.HLS -> HlsMediaSource.Factory(ds.plain).createMediaSource(mediaItem)
            else -> throw AppException(AppError.Unavailable("Unsupported stream type: ${stream.deliveryMethod}"))
        }
    }

    private fun dashFromManifest(manifest: String, baseUrl: String, mediaItem: MediaItem): MediaSource {
        val parsed = DashManifestParser().parse(Uri.parse(baseUrl), ByteArrayInputStream(manifest.toByteArray(Charsets.UTF_8)))
        return DashMediaSource.Factory(ds.dash).createMediaSource(parsed, mediaItem)
    }

    private fun subtitleSource(sub: SubtitleOption): MediaSource? {
        val format = Format.Builder()
            .setId("subtitle:${sub.key}")
            .setSampleMimeType(sub.mimeType)
            .setLanguage(sub.languageTag)
            .setLabel(sub.label)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val parsers = DefaultSubtitleParserFactory()
        if (!parsers.supportsFormat(format)) return null
        val extractors = ExtractorsFactory { arrayOf(SubtitleExtractor(parsers.create(format), format)) }
        return ProgressiveMediaSource.Factory(ds.plain, extractors).createMediaSource(MediaItem.fromUri(sub.url))
    }

    private companion object {
        const val TAG = "MediaSourceBuilder"
    }
}
