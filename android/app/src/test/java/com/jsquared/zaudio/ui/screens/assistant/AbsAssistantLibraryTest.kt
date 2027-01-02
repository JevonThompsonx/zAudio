package com.jsquared.zaudio.ui.screens.assistant

import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsJson
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.LibraryItemsResponse
import com.jsquared.zaudio.data.api.LocalServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsAssistantLibraryTest {
    private val items = recorded("items")

    private fun recorded(name: String) = AbsJson.decodeFromString<LibraryItemsResponse>(
        javaClass.getResource("/abs/$name.json")!!.readText(),
    ).results

    @Test
    fun `a real item gives every fact the rules need`() {
        val books = items.mapNotNull { bookInfo(it, null) }
        assertEquals(items.size, books.size)
        assertTrue(books.all { it.title.isNotBlank() && it.author.isNotBlank() && it.durationSeconds > 0 })
        val series = recorded("series-items").mapNotNull { bookInfo(it, null) }
        assertTrue(series.isNotEmpty())
        assertTrue(series.all { it.sequence != null && it.series != null && '#' !in it.series!! })
        assertEquals(0.5, bookInfo(items[0], AbsMediaProgress(progress = 0.5))!!.progress, 0.0)
    }

    @Test
    fun `a change sends only the title and reads the books again`() = runBlocking {
        LocalServer().use { server ->
            server.on("PATCH", "/api/items/b/media", body = "{}")
            server.on("GET", "/api/me", body = """{"id":"u"}""")
            server.on("GET", "/api/libraries/l/items", body = """{"results":[{"id":"b","media":{"metadata":{"title":"A"}}}]}""")
            val library = AbsAssistantLibrary({ AbsApiClient(server.baseUrl) }, { server.baseUrl }, { "l" })
            assertEquals("A", library.books().single().title)
            library.books()
            library.setTitle("b", "Better")
            library.books()
            assertEquals("""{"metadata":{"title":"Better"}}""", server.seen.single { it.method == "PATCH" }.body)
            assertEquals(2, server.seen.count { it.path.startsWith("/api/libraries") })
        }
    }
}
