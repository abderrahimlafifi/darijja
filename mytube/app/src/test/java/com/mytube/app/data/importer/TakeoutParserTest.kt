package com.mytube.app.data.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TakeoutParserTest {

    private val ch1 = "UC" + "a".repeat(22)
    private val ch2 = "UC" + "b".repeat(22)
    private val ch3 = "UC" + "c_-".repeat(7) + "d"

    private val subscriptionsCsv = "﻿Channel Id,Channel Url,Channel Title\n" +
        "$ch1,http://www.youtube.com/channel/$ch1,Simple Channel\n" +
        "$ch2,http://www.youtube.com/channel/$ch2,\"Comma, \"\"Quoted\"\" Channel\"\n" +
        "$ch3,http://www.youtube.com/channel/$ch3,شنو دارو\n" +
        "\n"

    private fun watchJson(prefix: String, suffix: String = "") = """
        [{
          "header": "YouTube",
          "title": "${prefix}First video$suffix",
          "titleUrl": "https://www.youtube.com/watch?v=AAAAAAAAAAA",
          "subtitles": [{"name": "Channel A", "url": "http://www.youtube.com/channel/$ch1"}],
          "time": "2026-12-05T20:12:03.123Z",
          "products": ["YouTube"]
        },{
          "header": "YouTube",
          "title": "${prefix}An advert$suffix",
          "titleUrl": "https://www.youtube.com/watch?v=ADADADADADA",
          "time": "2026-12-05T19:00:00.000Z",
          "details": [{"name": "From Google Ads"}]
        },{
          "header": "YouTube",
          "title": "${prefix}https://www.youtube.com/watch?v=REMOVEDVIDE",
          "titleUrl": "https://www.youtube.com/watch?v=REMOVEDVIDE",
          "time": "2026-12-04T10:00:00Z"
        },{
          "header": "YouTube Music",
          "title": "${prefix}A song$suffix",
          "titleUrl": "https://music.youtube.com/watch?v=BBBBBBBBBBB",
          "subtitles": [{"name": "Singer - Topic", "url": "https://www.youtube.com/channel/$ch2"}],
          "time": "2026-12-06T08:00:00.5Z"
        },{
          "header": "YouTube",
          "title": "${prefix}First video$suffix",
          "titleUrl": "https://www.youtube.com/watch?v=AAAAAAAAAAA",
          "subtitles": [{"name": "Channel A", "url": "https://www.youtube.com/channel/$ch1"}],
          "time": "2026-11-01T20:12:03.123Z"
        },{
          "header": "YouTube",
          "title": "${prefix}Third video$suffix",
          "titleUrl": "https://www.youtube.com/watch?v=CCCCCCCCCCC&t=42s",
          "subtitles": [{"name": "Channel C", "url": "https://www.youtube.com/channel/$ch3"}],
          "time": "2026-10-01T00:00:00Z"
        }]
    """.trimIndent()

    private val searchJson = """
        [{"header":"YouTube","title":"Searched for cats","titleUrl":"https://www.youtube.com/results?search_query=cats","time":"2026-12-05T20:12:03.123Z"}]
    """.trimIndent()

    private val playlistCsv = "Video ID,Playlist Video Creation Timestamp\nAAAAAAAAAAA,2026-01-01T00:00:00+00:00\n"

    private fun cell(body: String) =
        """<div class="outer-cell mdl-cell mdl-cell--12-col mdl-shadow--2dp"><div class="mdl-grid">""" +
            """<div class="header-cell mdl-cell mdl-cell--12-col"><p class="mdl-typography--title">YouTube<br></p></div>""" +
            """<div class="content-cell mdl-cell mdl-cell--6-col mdl-typography--body-1">$body</div></div></div>"""

    private val watchHtml = "<html><head><style>.outer-cell{}</style></head><body><div class=\"mdl-grid\">" +
        cell("""Watched&nbsp;<a href="https://www.youtube.com/watch?v=AAAAAAAAAAA">Tom &amp; Jerry&#39;s &quot;best&quot;</a><br><a href="https://www.youtube.com/channel/$ch1">Cartoons &lt;3</a><br>5 déc. 2026, 21:12:03 UTC<br>""") +
        cell("""Watched&nbsp;<a href="https://www.youtube.com/watch?v=ADADADADADA">Buy now</a><br><a href="https://www.youtube.com/channel/$ch2">Shop</a><br>5 Dec 2026<br><b>Details:</b><br>&emsp;From Google Ads<br>""") +
        cell("""Watched&nbsp;<a href="https://www.youtube.com/watch?v=REMOVEDVIDE">https://www.youtube.com/watch?v=REMOVEDVIDE</a><br>4 Dec 2026<br>""") +
        cell("""Searched for&nbsp;<a href="https://www.youtube.com/results?search_query=cats">cats</a><br>4 Dec 2026<br>""") +
        cell("""Watched&nbsp;<a href="https://www.youtube.com/watch?v=BBBBBBBBBBB&amp;t=10s">شنو دارو المتابعين</a><br><a href="https://www.youtube.com/@evenmorebilal">Even More Bilal</a><br>3 Dec 2026<br>""") +
        "</div></body></html>"

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("Takeout/"))
            z.closeEntry()
            files.forEach { (name, text) ->
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun englishZipWithSubscriptionsAndJsonHistory() {
        val bytes = zip(
            "Takeout/archive_browser.html" to "<html>nothing here</html>",
            "Takeout/YouTube and YouTube Music/playlists/Favorites-videos.csv" to playlistCsv,
            "Takeout/YouTube and YouTube Music/subscriptions/subscriptions.csv" to subscriptionsCsv,
            "Takeout/YouTube and YouTube Music/history/search-history.json" to searchJson,
            "Takeout/YouTube and YouTube Music/history/watch-history.json" to watchJson("Watched "),
        )
        val data = TakeoutParser.parse(bytes.inputStream(), "takeout-20261206T120000Z-001.zip")

        assertEquals(listOf(ch1, ch2, ch3), data.channels.map { it.id })
        assertEquals(listOf("Simple Channel", "Comma, \"Quoted\" Channel", "شنو دارو"), data.channels.map { it.name })
        assertEquals("https://www.youtube.com/channel/$ch1", data.channels[0].url)

        // No advert, no removed video, no duplicate; newest first by date.
        assertEquals(listOf("BBBBBBBBBBB", "AAAAAAAAAAA", "CCCCCCCCCCC"), data.history.map { it.videoId })
        assertEquals(listOf("A song", "First video", "Third video"), data.history.map { it.title })
        val first = data.history[1]
        assertEquals("Channel A", first.channelName)
        assertEquals("https://www.youtube.com/channel/$ch1", first.channelUrl) // http upgraded
        assertEquals(1796501523000L, first.watchedAt) // 2026-12-05T20:12:03Z
        assertEquals("https://www.youtube.com/watch?v=AAAAAAAAAAA", first.url)
    }

    @Test
    fun translatedFileNamesAndTitlesAreRecognised() {
        val bytes = zip(
            "Takeout/YouTube وYouTube Music/الاشتراكات/الاشتراكات.csv" to
                subscriptionsCsv.replace("Channel Id,Channel Url,Channel Title", "رقم تعريف القناة,عنوان URL للقناة,عنوان القناة"),
            "Takeout/YouTube وYouTube Music/السجلّ/سجلّ المشاهدة.json" to watchJson("تمت مشاهدة "),
        )
        val data = TakeoutParser.parse(bytes.inputStream(), "takeout.zip")
        assertEquals(3, data.channels.size)
        assertEquals(listOf("A song", "First video", "Third video"), data.history.map { it.title })
    }

    @Test
    fun wordsAfterTheTitleAreRemovedToo() {
        assertEquals(
            listOf("First video", "https://www.youtube.com/watch?v=REMOVEDVIDE", "A song"),
            TakeoutParser.stripActivityWords(
                listOf("First video を視聴しました", "https://www.youtube.com/watch?v=REMOVEDVIDE を視聴しました", "A song を視聴しました"),
            ),
        )
    }

    @Test
    fun withoutARemovedVideoManyTitlesShowTheWords() {
        val titles = (1..25).map { "Vous avez regardé Vidéo numéro $it" } + "Vous avez regardé Autre chose"
        val stripped = TakeoutParser.stripActivityWords(titles)
        assertEquals("Vidéo numéro 1", stripped.first())
        assertEquals("Autre chose", stripped.last())
    }

    @Test
    fun fewTitlesKeepSharedWords() {
        // A short binge of one series: only the known English words go.
        assertEquals(
            listOf("Episode 1", "Episode 2", "Episode 3"),
            TakeoutParser.stripActivityWords(listOf("Watched Episode 1", "Watched Episode 2", "Watched Episode 3")),
        )
        assertEquals(
            listOf("Episode 1", "Epic fails", "Eps"),
            TakeoutParser.stripActivityWords(listOf("Watched Episode 1", "Watched Epic fails", "Watched Eps")),
        )
    }

    @Test
    fun htmlHistory() {
        val data = TakeoutParser.parse(watchHtml.byteInputStream(), "watch-history.html")
        assertTrue(data.channels.isEmpty())
        assertEquals(listOf("AAAAAAAAAAA", "BBBBBBBBBBB"), data.history.map { it.videoId })
        assertEquals("Tom & Jerry's \"best\"", data.history[0].title)
        assertEquals("Cartoons <3", data.history[0].channelName)
        assertEquals("https://www.youtube.com/@evenmorebilal", data.history[1].channelUrl)
        assertEquals("شنو دارو المتابعين", data.history[1].title)
        assertNull(data.history[0].watchedAt)
    }

    @Test
    fun singleFilesWithoutAKnownName() {
        assertEquals(3, TakeoutParser.parse(subscriptionsCsv.byteInputStream(), null).channels.size)
        assertEquals(3, TakeoutParser.parse(watchJson("Watched ").byteInputStream(), "document").history.size)
        assertEquals(2, TakeoutParser.parse(watchHtml.byteInputStream(), null).history.size)
    }

    @Test
    fun historyIsCapped() {
        val entries = (0 until 50).joinToString(",", "[", "]") { i ->
            val id = i.toString().padStart(11, 'x')
            """{"title":"Watched Video $i","titleUrl":"https://www.youtube.com/watch?v=$id","subtitles":[{"name":"C","url":"https://www.youtube.com/channel/$ch1"}],"time":"2026-01-01T00:00:${(59 - i).toString().padStart(2, '0')}Z"}"""
        }
        val data = TakeoutParser.parse(entries.byteInputStream(), "watch-history.json", maxHistory = 10)
        assertEquals(10, data.history.size)
        assertEquals("Video 0", data.history.first().title)
    }

    @Test
    fun otherFilesGiveNothing() {
        assertTrue(TakeoutParser.parse(playlistCsv.byteInputStream(), "Favorites-videos.csv").isEmpty)
        assertTrue(TakeoutParser.parse(searchJson.byteInputStream(), "search-history.json").isEmpty)
        assertTrue(TakeoutParser.parse("{\"not\": \"an array\"}".byteInputStream(), "x.json").isEmpty)
        assertTrue(TakeoutParser.parse(zip("a/b.txt" to "hello").inputStream(), "x.zip").isEmpty)
        assertTrue(TakeoutParser.parse(ByteArray(0).inputStream(), null).isEmpty)
    }

    @Test
    fun decodesHtml() {
        assertEquals("a & b <c> \"d\" 'e' 😀 &unknown;", TakeoutParser.decodeHtml("a &amp; b &lt;c&gt; &quot;d&quot; &#39;e&#x27; &#128512; &unknown;"))
        assertEquals("bold", TakeoutParser.decodeHtml("<b>bold</b>"))
    }
}
