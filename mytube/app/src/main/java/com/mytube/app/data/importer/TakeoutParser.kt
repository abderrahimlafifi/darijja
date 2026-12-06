package com.mytube.app.data.importer

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeToSequence
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.Reader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream

/** A channel from the Takeout subscriptions file. */
data class TakeoutChannel(val id: String, val name: String) {
    val url: String get() = "https://www.youtube.com/channel/$id"
}

/** One watched video from the Takeout watch history. */
data class TakeoutWatch(
    val videoId: String,
    val title: String,
    val channelName: String?,
    val channelUrl: String?,
    /** When it was watched. Only the JSON format has it in a form that can be read. */
    val watchedAt: Long?,
) {
    val url: String get() = "https://www.youtube.com/watch?v=$videoId"
    val thumbnailUrl: String get() = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
}

/** Everything found in a Takeout export. [history] is newest first. */
data class TakeoutData(val channels: List<TakeoutChannel>, val history: List<TakeoutWatch>) {
    val isEmpty: Boolean get() = channels.isEmpty() && history.isEmpty()
}

/**
 * Reads a Google Takeout export of YouTube data: the whole .zip, or one file taken out of
 * it (subscriptions.csv, watch-history.json or watch-history.html).
 *
 * Files are recognised by their content, not their names, because Takeout translates file
 * and folder names into the account's language. Plain JVM code, so it is unit tested.
 */
object TakeoutParser {
    /** The most recent history entries to import; older ones are skipped. */
    const val MAX_HISTORY = 1000

    /** Watch history in HTML can be hundreds of MB. The newest entries come first. */
    private const val MAX_HTML_CHARS = 16 * 1024 * 1024

    private val CHANNEL_ID = Regex("""^UC[\w-]{22}$""")
    private val VIDEO_ID_IN_URL = Regex("""[?&]v=([\w-]{11})""")
    private val WATCH_LINK = Regex("""<a href="(https?://(?:www\.|m\.|music\.)?youtube\.com/watch\?v=[^"]+)">(.*?)</a>""")
    private val CHANNEL_LINK = Regex("""<a href="(https?://(?:www\.)?youtube\.com/(?:channel/|@|c/|user/)[^"]+)">(.*?)</a>""")
    private val ADS = listOf("Google Ads", "إعلانات Google", "Annonces Google")

    fun parse(input: InputStream, fileName: String? = null, maxHistory: Int = MAX_HISTORY): TakeoutData {
        val stream = BufferedInputStream(input)
        val result = Collector(maxHistory)
        if (isZip(stream)) {
            val zip = ZipInputStream(stream)
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) parseFile(entry.name, NonClosing(zip), result)
            }
        } else {
            parseFile(fileName, stream, result)
        }
        return result.build()
    }

    private fun parseFile(name: String?, input: InputStream, out: Collector) {
        val extension = name?.substringAfterLast('/')?.takeIf { '.' in it }?.substringAfterLast('.')?.lowercase()
        val kind = when (extension) {
            "csv" -> Kind.CSV
            "json" -> Kind.JSON
            "html", "htm" -> Kind.HTML
            null, "" -> sniff(input)
            else -> return
        } ?: return
        // A file that isn't what it looked like is skipped; the others still count.
        runCatching {
            when (kind) {
                Kind.CSV -> parseCsv(input.reader(Charsets.UTF_8), out)
                Kind.JSON -> parseJson(input, out)
                Kind.HTML -> parseHtml(input.reader(Charsets.UTF_8), out)
            }
        }
    }

    private enum class Kind { CSV, JSON, HTML }

    private fun sniff(input: InputStream): Kind? {
        if (!input.markSupported()) return null
        input.mark(4096)
        val head = ByteArray(4096).let { buf -> String(buf, 0, input.read(buf).coerceAtLeast(0), Charsets.UTF_8) }
        input.reset()
        val text = head.trimStart('﻿', ' ', '\n', '\r', '\t')
        return when {
            text.startsWith("[") -> Kind.JSON
            text.startsWith("<") -> Kind.HTML
            text.isNotEmpty() -> Kind.CSV
            else -> null
        }
    }

    // ---------- subscriptions.csv: Channel Id,Channel Url,Channel Title ----------

    private fun parseCsv(reader: Reader, out: Collector) {
        var lines = 0
        var found = 0
        reader.buffered().useLinesNoClose { line ->
            lines++
            // The header is translated; the column order is not. Give up early on other CSVs.
            if (lines > 10 && found == 0) return@useLinesNoClose false
            val cols = splitCsvLine(line.trimStart('﻿'))
            val id = cols.getOrNull(0)?.trim().orEmpty()
            val url = cols.getOrNull(1)?.trim().orEmpty()
            val title = cols.getOrNull(2)?.trim().orEmpty()
            if (CHANNEL_ID.matches(id) && "youtube.com/channel/" in url) {
                out.channel(TakeoutChannel(id, title.ifEmpty { id }))
                found++
            }
            true
        }
    }

    /** Splits one CSV line, honouring "quoted, fields" and "" escapes. */
    internal fun splitCsvLine(line: String): List<String> {
        val cols = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { cols.add(cur.toString()); cur.setLength(0) }
                else -> cur.append(c)
            }
            i++
        }
        cols.add(cur.toString())
        return cols
    }

    // ---------- watch-history.json (and the old subscriptions.json) ----------

    @OptIn(ExperimentalSerializationApi::class)
    private fun parseJson(input: InputStream, out: Collector) {
        val raw = ArrayList<TakeoutWatch>()
        val dates = utcDateFormat()
        val seen = HashSet<String>()
        for (element in Json.decodeToSequence(input, JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED)) {
            val obj = element as? JsonObject ?: continue
            val titleUrl = obj.string("titleUrl")
            if (titleUrl != null) {
                if (raw.size >= out.maxHistory) break
                if (obj["details"] != null) continue // an ad
                val id = VIDEO_ID_IN_URL.find(titleUrl)?.groupValues?.get(1) ?: continue
                if ("/watch" !in titleUrl || !seen.add(id)) continue
                val channel = (obj["subtitles"] as? JsonArray)?.firstOrNull() as? JsonObject
                raw += TakeoutWatch(
                    videoId = id,
                    title = obj.string("title").orEmpty(),
                    channelName = channel?.string("name"),
                    channelUrl = channel?.string("url")?.toHttps(),
                    watchedAt = obj.string("time")?.let { parseUtc(dates, it) },
                )
                continue
            }
            // Takeout before 2020 exported subscriptions as JSON.
            val snippet = obj["snippet"] as? JsonObject ?: continue
            val id = (snippet["resourceId"] as? JsonObject)?.string("channelId") ?: continue
            if (CHANNEL_ID.matches(id)) out.channel(TakeoutChannel(id, snippet.string("title") ?: id))
        }
        val titles = stripActivityWords(raw.map { it.title })
        raw.forEachIndexed { i, w ->
            val title = titles[i]
            // Removed videos have only their URL as the title, and no channel.
            if (title.isNotBlank() && "youtube.com/watch" !in title) out.watch(w.copy(title = title))
        }
    }

    /**
     * JSON titles read "Watched <title>" in the account's language ("تمت مشاهدة <title>", ...).
     * Removes those words, found by [activityWords].
     */
    internal fun stripActivityWords(titles: List<String>): List<String> {
        val (prefix, suffix) = activityWords(titles)
        return titles.map { t -> t.removePrefix(prefix).removeSuffix(suffix).trim().ifEmpty { t.trim() } }
    }

    private val WATCH_URL = Regex("""https?://\S*youtube\.com/watch\?v=[\w-]{11}\S*""")

    /**
     * The words around every title. A removed video's title is only its URL, so the words
     * around that URL are exactly the activity words. Without one, take what many titles
     * share, cut to whole words; with few titles, only the English wording is safe to assume.
     */
    private fun activityWords(titles: List<String>): Pair<String, String> {
        for (t in titles) {
            val url = WATCH_URL.find(t) ?: continue
            val prefix = t.substring(0, url.range.first)
            val suffix = t.substring(url.range.last + 1)
            if (prefix.length <= 40 && suffix.length <= 40) return prefix to suffix
        }
        val sample = titles.filter { it.isNotBlank() }.take(300)
        if (sample.size < 20) return (if (sample.all { it.startsWith("Watched ") }) "Watched " else "") to ""
        val prefix = sample.reduce { acc, s -> acc.commonPrefixWith(s) }
            .let { p -> p.substring(0, p.lastIndexOfAny(charArrayOf(' ', '\u00a0')) + 1) }
            .takeIf { it.length <= 40 }.orEmpty()
        val suffix = sample.reduce { acc, s -> acc.commonSuffixWith(s) }
            .let { s -> s.indexOfAny(charArrayOf(' ', '\u00a0')).let { i -> if (i < 0) "" else s.substring(i) } }
            .takeIf { it.length <= 40 }.orEmpty()
        return prefix to suffix
    }

    // ---------- watch-history.html ----------

    private fun parseHtml(reader: Reader, out: Collector) {
        val text = StringBuilder()
        val buf = CharArray(64 * 1024)
        while (text.length < MAX_HTML_CHARS) {
            val n = reader.read(buf)
            if (n < 0) break
            text.appendRange(buf, 0, n)
        }
        // Every activity is an "outer-cell" block; the first link is the video, the second the channel.
        for (cell in text.split("outer-cell").drop(1)) {
            if (out.historyFull) break
            if (ADS.any { it in cell }) continue
            val video = WATCH_LINK.find(cell) ?: continue
            val channel = CHANNEL_LINK.find(cell, video.range.last) ?: continue
            val id = VIDEO_ID_IN_URL.find(video.groupValues[1])?.groupValues?.get(1) ?: continue
            val title = decodeHtml(video.groupValues[2])
            if (title.isBlank() || "youtube.com/watch" in title) continue
            out.watch(
                TakeoutWatch(
                    videoId = id,
                    title = title,
                    channelName = decodeHtml(channel.groupValues[2]),
                    channelUrl = decodeHtml(channel.groupValues[1]).toHttps(),
                    watchedAt = null, // written in the account's language and time zone
                ),
            )
        }
    }

    private val ENTITY = Regex("&(#[xX][0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
    private val TAG = Regex("<[^>]*>")
    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "emsp" to " ",
    )

    internal fun decodeHtml(s: String): String {
        val noTags = s.replace(TAG, "")
        if ('&' !in noTags) return noTags.trim()
        return ENTITY.replace(noTags) { m ->
            val e = m.groupValues[1]
            val code = when {
                e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)
                e.startsWith("#") -> e.substring(1).toIntOrNull()
                else -> null
            }
            when {
                code != null -> runCatching { String(Character.toChars(code)) }.getOrDefault(m.value)
                else -> NAMED[e] ?: m.value
            }
        }.replace(' ', ' ').trim()
    }

    // ---------- helpers ----------

    private class Collector(val maxHistory: Int) {
        private val channels = LinkedHashMap<String, TakeoutChannel>()
        private val history = LinkedHashMap<String, TakeoutWatch>()
        val historyFull get() = history.size >= maxHistory

        fun channel(c: TakeoutChannel) { channels.putIfAbsent(c.id, c) }
        fun watch(w: TakeoutWatch) { if (!historyFull) history.putIfAbsent(w.videoId, w) }

        fun build() = TakeoutData(
            channels.values.toList(),
            // Newest first. Entries without a date keep the file's order, which is newest first too.
            history.values.toList().let { list ->
                if (list.all { it.watchedAt != null }) list.sortedByDescending { it.watchedAt } else list
            },
        )
    }

    private fun isZip(input: BufferedInputStream): Boolean {
        input.mark(4)
        val b = ByteArray(4)
        val n = input.read(b)
        input.reset()
        return n == 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() && b[2] == 3.toByte() && b[3] == 4.toByte()
    }

    private fun utcDateFormat() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    private fun parseUtc(format: SimpleDateFormat, s: String): Long? =
        if (s.length < 19) null else runCatching { format.parse(s.substring(0, 19))?.time }.getOrNull()

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun String.toHttps(): String = if (startsWith("http://")) "https://" + removePrefix("http://") else this

    /** Reads lines until [block] returns false, without closing the reader (it may wrap a zip entry). */
    private inline fun java.io.BufferedReader.useLinesNoClose(block: (String) -> Boolean) {
        while (true) {
            val line = readLine() ?: break
            if (!block(line)) break
        }
    }

    /** Stops parsers from closing the zip when they finish one entry. */
    private class NonClosing(input: InputStream) : FilterInputStream(input) {
        override fun close() {}
    }
}
