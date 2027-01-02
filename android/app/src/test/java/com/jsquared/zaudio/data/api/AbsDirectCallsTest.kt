package com.jsquared.zaudio.data.api

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class AbsDirectCallsTest {
    private lateinit var server: LocalServer
    private lateinit var calls: AbsDirectCalls

    private val item = "item-1"

    @Before
    fun start() {
        server = LocalServer()
        calls = AbsDirectCalls(
            baseUrl = { server.baseUrl },
            headers = { mapOf("Authorization" to "Bearer token-1") },
            http = OkHttpClient(),
        )
    }

    @After
    fun stop() {
        server.close()
    }

    @Test
    fun bookmarksOfOneItemKeepFractionalSecondsAndSkipEntriesWithoutTime() = runBlocking {
        server.on(
            "GET", "/api/me",
            body = """{"id":"u","bookmarks":[
                {"libraryItemId":"item-1","time":42.5,"title":"A good line","createdAt":5},
                {"libraryItemId":"item-2","time":7,"title":"Other book"},
                {"libraryItemId":"item-1","title":"No time"}
            ]}""",
        )

        val marks = calls.bookmarks(item)

        assertEquals(listOf(ServerBookmark(item, "A good line", 42.5, 5L)), marks)
        assertEquals("Bearer token-1", server.seen.single().authorization)
    }

    @Test
    fun addSendsTheSecondsAndTitleAsJson() = runBlocking {
        server.on("POST", "/api/me/item/item-1/bookmark", body = """{"time":12.25,"title":"Here"}""")

        calls.addBookmark(item, 12.25, "Here")

        val sent = server.seen.single()
        assertEquals("POST", sent.method)
        assertEquals("""{"time":12.25,"title":"Here"}""", sent.body)
    }

    @Test
    fun renameUsesPatchWithTheSameTime() = runBlocking {
        server.on("PATCH", "/api/me/item/item-1/bookmark", body = """{"time":42.5,"title":"Renamed"}""")

        calls.renameBookmark(item, 42.5, "Renamed")

        val sent = server.seen.single()
        assertEquals("PATCH", sent.method)
        assertEquals("""{"time":42.5,"title":"Renamed"}""", sent.body)
    }

    @Test
    fun deleteAddressesTheBookmarkByItsExactSeconds() = runBlocking {
        server.on("DELETE", "/api/me/item/item-1/bookmark/42.5")
        server.on("DELETE", "/api/me/item/item-1/bookmark/42")

        calls.deleteBookmark(item, 42.5)
        calls.deleteBookmark(item, 42.0)

        assertEquals("/api/me/item/item-1/bookmark/42.5", server.seen[0].path)
        assertEquals("/api/me/item/item-1/bookmark/42", server.seen[1].path)
    }

    @Test
    fun aRefusedCallFailsWithItsStatusCode() = runBlocking {
        server.on("DELETE", "/api/me/item/item-1/bookmark/9", status = 404, body = "Not found")

        try {
            calls.deleteBookmark(item, 9.0)
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals(404, e.code)
            assertEquals("That item could not be found on the server.", e.message)
        }
    }

    @Test
    fun recapSessionPlaysOnItsOwnDeviceWithTranscodeOn() = runBlocking {
        server.on(
            "POST", "/api/items/item-1/play",
            body = """{"id":"session-9","audioTracks":[{"index":1,"contentUrl":"/hls/session-9/output.m3u8"}]}""",
        )

        val answer = calls.startRecapSession(item, null)

        assertEquals("session-9", answer.id)
        assertEquals("/hls/session-9/output.m3u8", answer.audioTracks.single().contentUrl)
        val body = server.seen.single().body
        assertTrue(body.contains(""""forceTranscode":true"""))
        assertTrue(body.contains(""""mediaPlayer":"recap""""))
        assertTrue(body.contains(""""supportedMimeTypes":[]"""))
        assertTrue(body.contains(""""deviceId":"zaudio-recap""""))
    }

    @Test
    fun recapSessionOfAnEpisodeUsesTheEpisodePath() = runBlocking {
        server.on("POST", "/api/items/item-1/play/ep-2", body = """{"id":"s","audioTracks":[]}""")

        calls.startRecapSession(item, "ep-2")

        assertEquals("/api/items/item-1/play/ep-2", server.seen.single().path)
    }

    @Test
    fun closeSendsNoBody() = runBlocking {
        server.on("POST", "/api/session/session-9/close")

        calls.closeSession("session-9")

        val sent = server.seen.single()
        assertEquals("/api/session/session-9/close", sent.path)
        assertEquals("", sent.body)
        assertEquals("0", sent.contentLength)
    }

    @Test
    fun anAbsoluteAddressIsRefusedSoTheSignInStaysHome() = runBlocking {
        try {
            calls.getText("https://elsewhere.example/playlist.m3u8")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals(0, e.code)
        }
        assertTrue(server.seen.isEmpty())
    }

    @Test
    fun aMissingServerAddressFailsInWords() = runBlocking {
        val nowhere = AbsDirectCalls(baseUrl = { null }, headers = { emptyMap() }, http = OkHttpClient())
        try {
            nowhere.bookmarks(item)
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals("No server is set up.", e.message)
        }
    }

    @Test
    fun secondsWithoutAFractionHaveNoPointZero() {
        assertEquals("42", AbsDirectCalls.secondsText(42.0))
        assertEquals("42.5", AbsDirectCalls.secondsText(42.5))
    }
}
