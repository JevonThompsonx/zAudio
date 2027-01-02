package com.jsquared.zaudio.data.api

import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsApiRecordedFixtureDecodeTest {

    private fun fixture(name: String): String {
        val stream = javaClass.classLoader?.getResourceAsStream("abs/$name")
            ?: error("fixture not found: abs/$name")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun fixtureNames(): List<String> {
        val dirs = listOf(
            java.io.File("src/test/resources/abs"),
            java.io.File("app/src/test/resources/abs"),
            java.io.File("android/app/src/test/resources/abs"),
            java.io.File("../app/src/test/resources/abs"),
        )
        val dir = dirs.firstOrNull { it.isDirectory }
            ?: error("fixture dir not found from ${java.io.File(".").absolutePath}")
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.map { it.name }
            ?.sorted()
            ?: error("no fixtures in ${dir.absolutePath}")
    }

    @Test
    fun `every recorded answer decodes`() {
        for (name in fixtureNames()) {
            val text = fixture(name)
            val decoded: Any? = when (name) {
                "author.json" -> AbsJson.decodeFromString<AbsAuthor>(text)
                "authors.json" -> AbsJson.decodeFromString<AuthorsListResponse>(text)
                "collection.json" -> AbsJson.decodeFromString<AbsCollection>(text)
                "collections.json" -> AbsJson.decodeFromString<CollectionsResponse>(text)
                "item-plain.json", "item-podcast.json", "item.json" -> AbsJson.decodeFromString<AbsLibraryItem>(text)
                "items-collapsed.json", "items-podcast.json", "items.json", "series-items.json" ->
                    AbsJson.decodeFromString<LibraryItemsResponse>(text)
                "libraries.json" -> AbsJson.decodeFromString<LibrariesResponse>(text)
                "library.json" -> AbsJson.decodeFromString<JsonElement>(text) // mixed shape; must still parse
                "login.json" -> AbsJson.decodeFromString<LoginResponse>(text)
                "me.json" -> AbsJson.decodeFromString<AbsUser>(text)
                "personalized-podcast.json", "personalized.json" -> AbsJson.decodeFromString<List<AbsPersonalizedShelf>>(text)
                "play-episode.json", "play.json" -> AbsJson.decodeFromString<AbsPlaybackSession>(text)
                "playlist.json" -> AbsJson.decodeFromString<AbsPlaylist>(text)
                "playlists.json" -> AbsJson.decodeFromString<PlaylistsResponse>(text)
                "recent-episodes.json" -> AbsJson.decodeFromString<JsonElement>(text)
                "search-author.json", "search-podcast.json", "search-series.json", "search.json" ->
                    AbsJson.decodeFromString<AbsSearchResponse>(text)
                "series-detail.json" -> AbsJson.decodeFromString<AbsSeries>(text)
                "series.json" -> AbsJson.decodeFromString<SeriesListResponse>(text)
                "sessions.json" -> AbsJson.decodeFromString<ListeningSessionsResponse>(text)
                "stats.json" -> AbsJson.decodeFromString<AbsListeningStats>(text)
                "status.json" -> AbsJson.decodeFromString<ServerStatus>(text)
                else -> error("unmapped fixture: $name")
            }
            assertNotNull("decoded null for $name", decoded)
        }
    }

    @Test
    fun `recorded answers expose real values`() {
        val login = AbsJson.decodeFromString<LoginResponse>(fixture("login.json"))
        val progress = login.user!!.mediaProgress.first()
        assertEquals("65f3345f-d307-4157-995c-3dbdae5e41b2", login.user!!.id)
        assertEquals(361.11, progress.duration ?: 0.0, 0.001)
        assertEquals(150.514, progress.currentTime ?: 0.0, 0.001)
        assertEquals(0.4168, progress.progress ?: 0.0, 0.0001)
        assertEquals("cc274316-fcd9-48ec-93e1-54bd16232073", login.userDefaultLibraryId)

        val libraries = AbsJson.decodeFromString<LibrariesResponse>(fixture("libraries.json"))
        assertEquals(2, libraries.libraries.size)
        assertEquals("Audiobooks", libraries.libraries[0].name)
        assertEquals("book", libraries.libraries[0].mediaType)

        val items = AbsJson.decodeFromString<LibraryItemsResponse>(fixture("items.json"))
        assertEquals(69, items.total)
        assertEquals(1, items.page)
        assertEquals(4, items.limit)
        val item0 = items.results[0]
        assertEquals("Filler Volume 04", item0.displayTitle)
        assertEquals("Jonas Ashby", item0.displayAuthor)
        assertEquals(4.37, item0.durationSecondsDouble, 0.001)
        val itemWithCover = items.results.first { !it.media?.coverPath.isNullOrBlank() }
        assertEquals("https://srv/api/items/${itemWithCover.id}/cover?ts=${itemWithCover.updatedAt}", itemWithCover.coverUrl("https://srv"))
        val noCover = items.results.first { it.media?.coverPath.isNullOrBlank() }
        assertNull(noCover.coverUrl("https://srv"))

        val detail = AbsJson.decodeFromString<AbsLibraryItem>(fixture("item.json"))
        assertEquals("The Lantern Coast", detail.displayTitle)
        assertEquals("Mara Ellison", detail.displayAuthor)
        assertEquals("Tidewalkers", detail.media?.metadata?.series?.firstOrNull()?.name)
        assertEquals("1", detail.media?.metadata?.series?.firstOrNull()?.sequence)
        assertEquals(3, detail.media?.tracks?.size)
        assertEquals(6, detail.media?.chapters?.size)
        assertEquals(361.11, detail.durationSecondsDouble, 0.001)
        assertEquals(722616L, detail.media?.tracks?.firstOrNull()?.metadata?.size)
        assertEquals(0.0, detail.media?.chapters?.firstOrNull()?.start ?: -1.0, 0.001)
        assertEquals(60.185, detail.media?.chapters?.firstOrNull()?.end ?: -1.0, 0.001)

        val podcastItem = AbsJson.decodeFromString<AbsLibraryItem>(fixture("item-podcast.json"))
        assertTrue(podcastItem.isPodcast)

        val search = AbsJson.decodeFromString<AbsSearchResponse>(fixture("search.json"))
        assertEquals("The Lantern Coast", search.book.first().title)
        assertEquals("Mara Ellison", search.book.first().author)

        val searchPodcast = AbsJson.decodeFromString<AbsSearchResponse>(fixture("search-podcast.json"))
        assertEquals("The Tidal Hour", searchPodcast.podcast.first().title)

        val searchSeries = AbsJson.decodeFromString<AbsSearchResponse>(fixture("search-series.json"))
        assertEquals("Tidewalkers", searchSeries.series.first().name)
        assertTrue(searchSeries.series.first().books.isNotEmpty())

        val seriesItems = AbsJson.decodeFromString<LibraryItemsResponse>(fixture("series-items.json"))
        assertEquals(listOf("1", "2", "2.5", "10"), seriesItems.results.mapNotNull { it.media?.metadata?.series?.firstOrNull()?.sequence })
        assertEquals("The Lantern Coast", seriesItems.results.first().displayTitle)

        val author = AbsJson.decodeFromString<AbsAuthor>(fixture("author.json"))
        assertEquals("Mara Ellison", author.name)
        assertTrue(author.libraryItems.isNotEmpty())
        // This recorded author has no imagePath, so image URL is null.
        assertNull(author.imageUrl("https://srv"))

        val collections = AbsJson.decodeFromString<CollectionsResponse>(fixture("collections.json"))
        assertEquals("Rainy days", collections.results.first().name)
        assertTrue(collections.results.first().books.isNotEmpty())

        val playlists = AbsJson.decodeFromString<PlaylistsResponse>(fixture("playlists.json"))
        assertEquals("Commute", playlists.results.first().name)
        assertTrue(playlists.results.first().items.isNotEmpty())

        val play = AbsJson.decodeFromString<AbsPlaybackSession>(fixture("play.json"))
        assertEquals("The Salt Crown", play.displayTitle)
        assertEquals(300.37, play.duration ?: 0.0, 0.001)
        assertTrue(play.chapters.isNotEmpty())
        assertTrue(play.audioTracks.isNotEmpty())
        assertEquals(0.0, play.currentTime ?: -1.0, 0.001)

        val sessions = AbsJson.decodeFromString<ListeningSessionsResponse>(fixture("sessions.json"))
        assertEquals(2, sessions.total)
        assertEquals(1, sessions.numPages)
        assertTrue(sessions.sessions.isNotEmpty())

        val stats = AbsJson.decodeFromString<AbsListeningStats>(fixture("stats.json"))
        assertEquals(26.0, stats.totalTime ?: 0.0, 0.001)
        assertTrue(stats.days.containsKey("2027-01-02"))
        assertTrue(stats.dayOfWeek.containsKey("Saturday"))
        assertTrue(stats.recentSessions.isNotEmpty())

        val status = AbsJson.decodeFromString<ServerStatus>(fixture("status.json"))
        assertEquals("audiobookshelf", status.app)
        assertTrue(status.authMethods?.contains("local") == true)
    }
}
