package com.mytube.app.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.mytube.app.data.extractor.OkHttpDownloader
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Makes requests to YouTube's media servers (".../videoplayback") look like the ones the
 * official clients send, mirroring NewPipe's YoutubeHttpDataSource:
 *  - POST with the body "x\0", "TE: trailers"
 *  - the user agent matching the client the stream URL was issued for
 *  - Origin / Referer for web-client URLs
 *  - an increasing "rn" request number, and (for DASH) the byte range as a "range" query
 *    parameter instead of a Range header.
 */
class YoutubeStreamInterceptor : Interceptor {
    private val requestNumber = AtomicLong(0)

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val mode = original.header(MODE_HEADER)
        val builder = original.newBuilder().removeHeader(MODE_HEADER)
        val url = original.url
        if (!url.encodedPath.startsWith("/videoplayback")) {
            return chain.proceed(builder.build())
        }

        val urlBuilder = url.newBuilder()
        if ((mode == MODE_DASH || mode == MODE_PROGRESSIVE) && url.queryParameter("rn") == null) {
            urlBuilder.addQueryParameter("rn", requestNumber.getAndIncrement().toString())
        }
        var rangeAsParameter = false
        if (mode == MODE_DASH) {
            original.header("Range")?.let { range ->
                urlBuilder.addQueryParameter("range", range.removePrefix("bytes="))
                builder.removeHeader("Range")
                rangeAsParameter = true
            }
        }
        val newUrl = urlBuilder.build()
        val urlString = newUrl.toString()
        builder.url(newUrl)

        if (YoutubeParsingHelper.isWebStreamingUrl(urlString)) {
            builder.header("Origin", YOUTUBE_ORIGIN)
            builder.header("Referer", "$YOUTUBE_ORIGIN/")
            builder.header("Sec-Fetch-Dest", "empty")
            builder.header("Sec-Fetch-Mode", "cors")
            builder.header("Sec-Fetch-Site", "cross-site")
        }
        builder.header("TE", "trailers")
        builder.header(
            "User-Agent",
            if (YoutubeParsingHelper.isVisionOsStreamingUrl(urlString)) {
                YoutubeParsingHelper.getVisionOsUserAgent(null)
            } else {
                OkHttpDownloader.USER_AGENT
            },
        )
        if (original.method == "GET") builder.post(POST_BODY.toRequestBody())

        val response = chain.proceed(builder.build())
        // The server answers a "range" parameter with 200 and only the requested bytes.
        // Report it as 206 so ExoPlayer does not try to skip ahead in the body.
        return if (rangeAsParameter && response.code == 200) response.newBuilder().code(206).build() else response
    }

    companion object {
        const val MODE_HEADER = "X-MyTube-Mode"
        const val MODE_DASH = "dash"
        const val MODE_PROGRESSIVE = "progressive"
        const val MODE_PLAIN = "plain"
        private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
        private val POST_BODY = byteArrayOf(0x78, 0)
    }
}

/** Data source factories for the player, all sharing the app's OkHttp connection pool. */
@OptIn(UnstableApi::class)
@Singleton
class StreamDataSources @Inject constructor(baseClient: OkHttpClient) {
    private val mediaClient = baseClient.newBuilder()
        .addInterceptor(YoutubeStreamInterceptor())
        .build()

    private fun factory(mode: String): DataSource.Factory =
        OkHttpDataSource.Factory(mediaClient)
            .setUserAgent(OkHttpDownloader.USER_AGENT)
            .setDefaultRequestProperties(mapOf(YoutubeStreamInterceptor.MODE_HEADER to mode))

    /** DASH manifests generated from YouTube progressive / OTF streams. */
    val dash: DataSource.Factory = factory(YoutubeStreamInterceptor.MODE_DASH)

    /** Plain progressive downloads of YouTube streams. */
    val progressive: DataSource.Factory = factory(YoutubeStreamInterceptor.MODE_PROGRESSIVE)

    /** Live manifests (HLS / DASH) and subtitles. */
    val plain: DataSource.Factory = factory(YoutubeStreamInterceptor.MODE_PLAIN)
}
