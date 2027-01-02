package com.jsquared.zaudio.data.api

import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Live smoke test against a real Audiobookshelf server.
 * Runs only when ABS_URL is set. Optional: ABS_USER (default root), ABS_PASSWORD (default throwaway).
 *
 * Uses only throwaway/test data and cleans up any created collection/playlist/bookmark.
 */
class AbsApiLiveServerTest {

    @Test
    fun `live server smoke walk`() = runBlocking {
        val baseUrl = System.getenv("ABS_URL")?.trim().orEmpty()
        assumeFalse("ABS_URL not set; skipping live server test", baseUrl.isBlank())
        val username = System.getenv("ABS_USER")?.trim().orEmpty().ifBlank { "root" }
        val password = System.getenv("ABS_PASSWORD")?.trim().orEmpty().ifBlank { "throwaway" }

        val loginClient = AbsApiClient(baseUrl = baseUrl)
        val login = loginClient.login(username, password)
        val token = login.user?.effectiveAccessToken()
        val user = login.user
        assertNotNull("login returned no token", token)
        assertNotNull("login returned no user", user)

        val accessToken: String = token!!
        val api = AbsApiClient(
            baseUrl = baseUrl,
            authHeadersProvider = { mapOf("Authorization" to "Bearer $accessToken") },
            onUnauthorized = { false },
        )

        val libraries = api.getLibraries().libraries
        assertTrue("no libraries", libraries.isNotEmpty())
        val bookLibrary = libraries.firstOrNull { it.mediaType == "book" } ?: libraries.first()
        val libraryId = bookLibrary.id ?: error("library id missing")

        // Paging: page 0 and 1 (0-based page numbers) without duplicates.
        val page0 = api.getLibraryItems(libraryId = libraryId, page = 0, limit = 2, sort = "media.metadata.title")
        val page1 = api.getLibraryItems(libraryId = libraryId, page = 1, limit = 2, sort = "media.metadata.title")
        assertTrue("page 0 empty", page0.results.isNotEmpty())
        assertEquals(0, page0.page)
        assertEquals(2, page0.limit)
        val ids0 = page0.results.mapNotNull { it.id }.toSet()
        val ids1 = page1.results.mapNotNull { it.id }.toSet()
        assertTrue("page 0/1 overlapped: $ids0 / $ids1", ids0.intersect(ids1).isEmpty())

        // Item detail.
        val firstId = page0.results.first().id ?: error("item id missing")
        val item = api.getItem(firstId, expanded = 1, include = "progress,authors")
        assertEquals(firstId, item.id)
        assertNotNull("item title missing", item.displayTitle)

        // Search.
        val query = item.displayTitle?.take(6)?.takeIf { it.isNotBlank() } ?: "a"
        val search = api.search(libraryId, query)
        assertTrue(
            "search returned nothing for $query",
            search.book.isNotEmpty() || search.series.isNotEmpty() || search.authors.isNotEmpty() || search.podcast.isNotEmpty(),
        )

        // Series with its books in order.
        val seriesList = api.getSeries(libraryId, limit = 20, page = 0)
        assertTrue("no series", seriesList.results.isNotEmpty())
        val series = seriesList.results.first()
        val seriesId = series.id ?: error("series id missing")
        val seriesFilter = "series." + Base64.getEncoder().encodeToString(seriesId.toByteArray(Charsets.UTF_8))
        val seriesBooks = api.getLibraryItems(
            libraryId = libraryId,
            page = 0,
            limit = 50,
            sort = "sequence",
            filter = seriesFilter,
        )
        assertTrue("series has no books", seriesBooks.results.isNotEmpty())
        val seqs = seriesBooks.results.mapNotNull { book ->
            book.media?.metadata?.series?.firstOrNull { s -> s.id == seriesId || s.name == series.name }?.sequence
        }
        if (seqs.size >= 2) {
            val parsed = seqs.map { it.toDoubleOrNull() ?: Double.MAX_VALUE }
            assertEquals("series books not in order: $seqs", parsed.sorted(), parsed)
        }

        // Author.
        val authorId = seriesBooks.results.first().media?.metadata?.authors?.firstOrNull()?.id
            ?: api.getAuthors(libraryId).authors.firstOrNull()?.id
            ?: error("no author id")
        val author = api.getAuthor(authorId)
        assertTrue("author id missing", !author.id.isNullOrBlank())

        // Collection create/add/remove/delete.
        val collection = api.createCollection(libraryId, "zz-live-test-collection", description = "temp", bookIds = listOf(firstId))
        try {
            val fetched = api.getCollection(collection.id ?: error("collection id missing"))
            assertEquals(collection.id, fetched.id)
            assertTrue(fetched.books.any { it.id == firstId })
            val afterRemove = api.removeBookFromCollection(collection.id!!, firstId)
            assertTrue(afterRemove.books.none { it.id == firstId })
            val withBook = api.addBookToCollection(collection.id!!, firstId)
            assertTrue(withBook.books.any { it.id == firstId })
        } finally {
            runCatching { collection.id?.let { api.deleteCollection(it) } }
        }

        // Playlist same.
        val playlist = api.createPlaylist(libraryId, "zz-live-test-playlist", description = "temp")
        try {
            val fetched = api.getPlaylist(playlist.id ?: error("playlist id missing"))
            assertEquals(playlist.id, fetched.id)
            val withItem = api.addItemToPlaylist(playlist.id!!, libraryItemId = firstId)
            assertTrue(withItem.items.any { it.libraryItemId == firstId })
            val afterRemove = api.removeItemFromPlaylist(playlist.id!!, libraryItemId = firstId)
            assertTrue(afterRemove.items.none { it.libraryItemId == firstId })
        } finally {
            runCatching { playlist.id?.let { api.deletePlaylist(it) } }
        }

        // Bookmark create/update/delete.
        val bookmarkTime = 12.3
        val createdBookmark = api.createBookmark(firstId, bookmarkTime, "zz-live-test")
        try {
            assertNotNull(createdBookmark)
            val updated = api.updateBookmark(firstId, bookmarkTime, "zz-live-test-updated")
            assertEquals("zz-live-test-updated", updated.title)
        } finally {
            runCatching { api.deleteBookmark(firstId, bookmarkTime) }
        }

        // Play/sync/close and progress.
        val play = api.startPlaybackSession(firstId, episodeId = null, forceDirectPlay = false)
        val sessionId = play.id ?: error("play session id missing")
        assertTrue("play session id missing", sessionId.isNotBlank())
        try {
            runCatching {
                api.syncLocalSession(
                    LocalSessionSyncRequest(
                        id = sessionId,
                        sessionId = sessionId,
                        libraryItemId = firstId,
                        episodeId = null,
                        duration = play.duration ?: item.durationSecondsDouble,
                        currentTime = 1.0,
                        timeListening = 1.0,
                        startTime = 0.0,
                    ),
                )
            }
        } finally {
            runCatching { api.closePlaybackSession(sessionId) }
        }
        val progress = api.getItemProgress(firstId)
        if (progress != null) {
            assertEquals(firstId, progress.libraryItemId)
        }
    }
}
