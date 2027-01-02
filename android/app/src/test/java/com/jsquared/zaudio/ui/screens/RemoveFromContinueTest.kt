package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.LocalServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Remove from Continue listening uses the progress row id, as the real server needs. */
class RemoveFromContinueTest {
    private val progress = listOf(
        AbsMediaProgress(id = "p-book", libraryItemId = "item-1", progress = 0.4),
        AbsMediaProgress(id = "p-episode", libraryItemId = "show-1", episodeId = "ep-1", progress = 0.0),
    )

    @Test
    fun progressIdIsFoundByItemAndEpisode() {
        assertEquals("p-book", progressIdFor(progress, "item-1", null))
        assertEquals("p-episode", progressIdFor(progress, "show-1", "ep-1"))
        assertNull(progressIdFor(progress, "show-1", null))
        assertNull(progressIdFor(progress, "missing", null))
    }

    @Test
    fun removeCallGoesToTheProgressRowPath() {
        LocalServer().use { server ->
            server.on("GET", "/api/me/progress/p-episode/remove-from-continue-listening", body = """{"id":"u1","username":"root"}""")
            val api = AbsApiClient(baseUrl = server.baseUrl, authHeadersProvider = { mapOf("Authorization" to "Bearer t") })
            runBlocking { api.removeFromContinueListening("p-episode") }
            assertEquals("GET", server.seen.single().method)
            assertEquals("/api/me/progress/p-episode/remove-from-continue-listening", server.seen.single().path)
        }
    }
}
