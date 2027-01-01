package io.github.h10ne.smotrelka

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import io.github.h10ne.smotrelka.data.Api
import io.github.h10ne.smotrelka.data.ApiException
import io.github.h10ne.smotrelka.data.Channel
import io.github.h10ne.smotrelka.data.Chapter
import io.github.h10ne.smotrelka.data.Date
import io.github.h10ne.smotrelka.data.Page
import io.github.h10ne.smotrelka.data.Pager
import io.github.h10ne.smotrelka.data.SearchFilters
import io.github.h10ne.smotrelka.data.SeekPreviews
import io.github.h10ne.smotrelka.data.Video
import io.github.h10ne.smotrelka.data.chaptersOf
import io.github.h10ne.smotrelka.data.fullQualityUrl
import io.github.h10ne.smotrelka.data.userMessage
import io.github.h10ne.smotrelka.player.WatchSession
import io.github.h10ne.smotrelka.player.chooseQuality
import io.github.h10ne.smotrelka.ui.formatTime
import io.github.h10ne.smotrelka.ui.linkify
import io.github.h10ne.smotrelka.ui.parseTime
import io.github.h10ne.smotrelka.ui.plural
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DataTest {
    private val server = MockWebServer()
    private val api by lazy { Api(server.url("/api/v1/")) }

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun respond(body: String, code: Int = 200) = server.enqueue(MockResponse(code = code, body = body))

    @Test
    fun `reads video and asks for full quality`() = runBlocking {
        respond(
            """{"ok":true,"error":null,"video":{"id":"a","title":"T","description":null,"likes_count":4,"new_field":1,
            "required_support_level":null,"support_accessible":false,
            "hls_url":"https://smotrelka.su/api/v1/playback/x--y/master.m3u8"},"seek_previews":null}""",
        )
        val video = api.video("a").video
        assertEquals("https://smotrelka.su/api/v1/playback/x--y/desktop.m3u8", video.streamUrl)
        assertEquals(4, video.likesCount)
        assertFalse(video.locked)
        assertEquals("/api/v1/catalog_video.info?id=a", server.takeRequest().target)
    }

    @Test
    fun `sponsor video has no stream`() = runBlocking {
        respond("""{"ok":true,"video":{"id":"a","hls_url":"https://x/master.m3u8","required_support_level":2,"support_accessible":false}}""")
        val locked = api.video("a").video
        assertTrue(locked.locked)
        assertNull(locked.streamUrl)
        respond("""{"ok":true,"video":{"id":"a","hls_url":"https://x/master.m3u8","required_support_level":2,"support_accessible":true}}""")
        assertFalse(api.video("a").video.locked)
    }

    @Test
    fun `errors become IOException`() {
        // Сайт отдаёт ошибку и с кодом 200
        respond("""{"ok":false,"error":"not_authed"}""")
        assertEquals("not_authed", assertThrows(ApiException::class.java) { runBlocking { api.categories() } }.code)
        // Про лимит запросов нельзя писать «проверьте интернет»
        assertTrue("подождать" in ApiException("rate_limit_exceeded").userMessage)
        respond("""{"ok":false,"error":"not_found"}""", code = 404)
        assertEquals("not_found", assertThrows(ApiException::class.java) { runBlocking { api.categories() } }.code)
        respond("<html>Bad gateway</html>", code = 502)
        assertThrows(IOException::class.java) { runBlocking { api.categories() } }
        respond("""{"ok":true,"categories":"oops"}""")
        assertThrows(IOException::class.java) { runBlocking { api.categories() } }
    }

    @Test
    fun `search sends only chosen filters and reads pages`() = runBlocking {
        respond("""{"ok":true,"videos":[],"pagination":{"is_last_page":false,"next_page":3}}""")
        val page = api.searchVideos("пк & тв", SearchFilters(duration = "long"), "2")
        assertEquals("3", page.pagination.next)
        val url = server.takeRequest().url
        assertEquals("пк & тв", url.queryParameter("query"))
        assertEquals(setOf("query", "duration", "page"), url.queryParameterNames)
        // На пустом результате API присылает next_page = 0
        respond("""{"ok":true,"videos":[],"pagination":{"is_last_page":true,"next_page":0}}""")
        assertNull(api.searchVideos("x", SearchFilters(), null).pagination.next)
    }

    @Test
    fun `pager drops repeats and recovers after error`() {
        var fail = false
        val pager = Pager<Int>(CoroutineScope(Dispatchers.Unconfined), { it }) { cursor ->
            if (fail) throw IOException()
            if (cursor == null) Page(listOf(1, 2), "next") else Page(listOf(2, 3), null)
        }
        pager.loadMore()
        fail = true
        pager.loadMore()
        assertTrue(pager.failed)
        fail = false
        pager.loadMore()
        assertEquals(listOf(1, 2, 3), pager.items.toList())
        assertTrue(pager.ended && !pager.failed && !pager.loading)
        pager.refresh()
        assertEquals(listOf(1, 2), pager.items.toList())
    }

    @Test
    fun `seek preview picks sheet and cell`() {
        val previews = SeekPreviews(interval = 20, grid = 5, count = 49, urls = listOf("a", "b"))
        assertEquals(SeekPreviews.Frame("a", 0, 0), previews.frameAt(19_999))
        assertEquals(SeekPreviews.Frame("a", 1, 1), previews.frameAt(120_000))
        assertEquals(SeekPreviews.Frame("b", 0, 0), previews.frameAt(500_000))
        assertEquals(SeekPreviews.Frame("b", 3, 4), previews.frameAt(99_000_000))
        assertNull(SeekPreviews().frameAt(0))
    }

    @Test
    fun `chapters follow the rules of the site`() {
        val description = "Про игру\r\n00:00 – Вступление\r\n1:16 Проблемы\r\n1:02:03 — Итог\r\n"
        assertEquals(
            listOf(Chapter(0, "Вступление"), Chapter(76_000, "Проблемы"), Chapter(3_723_000, "Итог")),
            chaptersOf(description, 4_000_000),
        )
        // Глава за концом ролика отбрасывается, а одна оставшаяся уже не глава
        assertEquals(2, chaptersOf(description, 3_000_000).size)
        assertEquals(0, chaptersOf(description, 60_000).size)
        assertEquals(0, chaptersOf("0:10 Первая\n0:20 Вторая", 99_000).size)
        assertEquals(0, chaptersOf("0:00 Первая\n0:30 Вторая\n0:20 Третья", 99_000).size)
        assertEquals(0, chaptersOf(null, 99_000).size)
    }

    @Test
    fun `watch report merges replayed parts and does not count seeks`() {
        val session = WatchSession("v1", "key")
        session.advance(0.0, 1.0, elapsed = 1.0, speed = 1f)
        session.advance(1.0, 3.0, elapsed = 1.0, speed = 2f)
        session.advance(3.0, 60.0, elapsed = 1.0, speed = 1f)
        session.advance(60.0, 61.0, elapsed = 1.0, speed = 1f)
        session.advance(61.0, 2.0, elapsed = 1.0, speed = 1f)
        session.advance(2.0, 3.5, elapsed = 1.0, speed = 1f)
        assertEquals(listOf(0.0..3.5, 60.0..61.0), session.intervals)
        assertEquals(4.0, session.played, 0.001)
        val report = session.report(ended = false)
        assertEquals("[[0.0,3.5],[60.0,61.0]]", report["intervals"].toString())
        assertEquals("2", report["seek_count"].toString())
        assertEquals("0", report["sequence"].toString())
        assertEquals("1", session.report(ended = true)["sequence"].toString())
        assertEquals(false, session.hasNews)
    }

    @Test
    fun `only new videos of channels with a bell are fresh`() {
        fun video(id: String, channel: String, time: Long) = Video(id, channel = Channel(channel), publishedAt = Date(timestamp = time))
        val feed = listOf(
            video("new", "bell", 20_000), video("seen", "bell", 20_000), video("old", "bell", 1_000), video("silent", "quiet", 20_000),
        )
        assertEquals(listOf("new"), freshVideos(feed, bells = setOf("bell"), seen = setOf("seen"), since = 15_000).map { it.id })
    }

    @Test
    fun `versions are compared by numbers`() {
        assertTrue(isNewer("0.10.0", "0.9.0"))
        assertTrue(isNewer("1.0", "0.9.9"))
        assertFalse(isNewer("0.1.0", "0.1.0"))
        assertFalse(isNewer("0.1", "0.1.0"))
        assertFalse(isNewer("0.0.9", "0.1.0"))
    }

    @Test
    fun `almost finished video starts over`() {
        assertEquals(42_000, Video("v1", progressSeconds = 42.0, progressPercent = 50.0).resumeMs)
        assertEquals(0, Video("v1", progressSeconds = 590.0, progressPercent = 98.0).resumeMs)
    }

    @Test
    fun `quality falls back to the nearest available`() {
        val available = listOf(1080, 720, 360)
        assertNull(chooseQuality(available, 0))
        assertEquals(720, chooseQuality(available, 720))
        assertEquals(360, chooseQuality(available, 480))
        assertEquals(360, chooseQuality(available, 144))
    }

    @Test
    fun `other urls are left alone`() = assertEquals("https://x/master.m3u8", fullQualityUrl("https://x/master.m3u8"))

    @Test
    fun `links and timestamps are clickable`() {
        val text = linkify("Старт 0:15, 1:02:03 и https://t.me/a/1. Счёт 10:5 https://x.ru/a?t=1:20", Color.Red) {}
        val links = text.getLinkAnnotations(0, text.length).map { text.text.substring(it.start, it.end) to it.item }
        assertEquals(listOf("0:15", "1:02:03", "https://t.me/a/1", "https://x.ru/a?t=1:20"), links.map { it.first })
        assertEquals("https://t.me/a/1", (links[2].second as LinkAnnotation.Url).url)
        assertEquals("Старт 0:15, 1:02:03 и https://t.me/a/1. Счёт 10:5 https://x.ru/a?t=1:20", text.text)
        assertEquals(3_723_000, parseTime("1:02:03"))
    }

    @Test
    fun `russian numbers and time`() {
        fun subscribers(count: Long) = plural(count, "подписчик", "подписчика", "подписчиков")
        assertEquals("1 подписчик", subscribers(1))
        assertEquals("22 подписчика", subscribers(22))
        assertEquals("112 подписчиков", subscribers(112))
        assertEquals("1,2 тыс. подписчиков", subscribers(1_251))
        assertEquals("2 млн подписчиков", subscribers(2_000_000))
        assertEquals("999,9 тыс. подписчиков", subscribers(999_999))
        assertEquals("1:36:13", formatTime(5_773_000))
        assertEquals("0:05", formatTime(5_900))
    }
}
