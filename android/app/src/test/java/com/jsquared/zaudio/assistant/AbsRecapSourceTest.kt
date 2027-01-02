package com.jsquared.zaudio.assistant

import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.LocalServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

class AbsRecapSourceTest {
    private lateinit var server: LocalServer
    private lateinit var source: AbsRecapSource

    private val playlist = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXTINF:6,
        output-0.ts
        #EXTINF:6,
        output-1.ts
        #EXT-X-ENDLIST
    """.trimIndent()

    @Before
    fun start() {
        server = LocalServer()
        source = AbsRecapSource(
            api = { AbsApiClient(baseUrl = server.baseUrl, authHeaders = mapOf("Authorization" to "Bearer t")) },
            http = OkHttpClient(),
            baseUrl = { server.baseUrl },
        )
    }

    @After
    fun stop() {
        server.close()
    }

    @Test
    fun openAsksForTheRecapSessionAndReadsItsTrack() = runBlocking {
        server.on(
            "POST", "/api/items/book-1/play",
            body = """{"id":"session-1","audioTracks":[{"contentUrl":"/hls/session-1/output.m3u8"}]}""",
        )

        val session = source.open("book-1", null)

        assertEquals("session-1", session.id)
        assertEquals(listOf("/hls/session-1/output.m3u8"), session.audioTracks.map { it.contentUrl })
        assertEquals("Bearer t", server.seen.single().authorization)
    }

    @Test
    fun aPieceNotWrittenYetIsNotReadyAndOtherErrorsStay() = runBlocking {
        server.on("GET", "/hls/session-1/output-0.ts", status = 404, body = "Not Found")
        server.on("GET", "/hls/session-1/output-9.ts", status = 500, body = "boom")

        assertThrows(PieceNotReady::class.java) {
            runBlocking { source.piece("/hls/session-1/output-0.ts") }
        }
        val other = assertThrows(ApiException::class.java) {
            runBlocking { source.piece("/hls/session-1/output-9.ts") }
        }
        assertEquals(500, other.code)
    }

    @Test
    fun recapAudioWaitsForAPieceAndClosesTheSessionWithoutABody() = runBlocking {
        server.on(
            "POST", "/api/items/book-1/play",
            body = """{"id":"session-1","audioTracks":[{"contentUrl":"/hls/session-1/output.m3u8"}]}""",
        )
        server.on("GET", "/hls/session-1/output.m3u8", body = playlist)
        val firstTries = AtomicInteger(0)
        server.onRoute("GET", "/hls/session-1/output-0.ts") { exchange ->
            // Written on the second ask, as Audiobookshelf does.
            if (firstTries.incrementAndGet() == 1) {
                server.reply(exchange, 404, "Not Found".toByteArray())
            } else {
                server.reply(exchange, 200, "AAA".toByteArray())
            }
        }
        server.on("GET", "/hls/session-1/output-1.ts", body = "BBB")
        server.on("POST", "/api/session/session-1/close")

        val audio = RecapAudio(source).fetch("book-1", position = 10.seconds)

        assertEquals("AAABBB", String(audio, Charsets.UTF_8))
        assertEquals(2, firstTries.get())
        val close = server.seen.last()
        assertEquals("/api/session/session-1/close", close.path)
        assertEquals("", close.body)
    }
}
