package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsAuthor
import com.jsquared.zaudio.data.api.AbsBookMetadata
import com.jsquared.zaudio.data.api.AbsJson
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMedia
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPersonalizedShelf
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.api.AbsSearchResponse
import com.jsquared.zaudio.data.api.AbsSearchResultItem
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.LibraryItemsResponse
import java.io.File
import java.io.IOException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers copied from the real test server (root, Audiobooks library, 69 books). */
private const val FILTERDATA = """
{"authors":[{"id":"e6106f34-18c7-4f63-babf-9e67d504f74e","name":"Ines Okafor"}],
 "genres":["Fantasy","History"],"tags":["seeded"],
 "series":[{"id":"f169bfa6-d04f-4f1b-9595-e54e38a20187","name":"Inspector Quill"}],
 "narrators":["Ada Brook","Sol Vance"],"languages":["English"],"publishers":["Testing Press"],
 "bookCount":69}
"""

private const val SEARCH_EPISODE = """
{"episodes":[{"libraryItem":{"id":"26e17008-2e4e-482f-8de2-bf338db5ed05","mediaType":"podcast",
  "media":{"metadata":{"title":"The Tidal Hour","author":"Radio Made Up"}},
  "recentEpisode":{"id":"702346b7-d6bb-498d-a422-139b49aef1ae","libraryItemId":"26e17008-2e4e-482f-8de2-bf338db5ed05",
    "title":"Episode 5: tides","duration":40}}}],
 "genres":[{"name":"Fantasy","numItems":13}],"tags":[{"name":"seeded","numItems":69}],
 "narrators":[{"name":"Ada Brook","numBooks":34}]}
"""

class BrowseLogicTest {
    private fun fixture(name: String): String {
        val candidates = listOf(File("src/test/resources/abs/$name"), File("app/src/test/resources/abs/$name"))
        return candidates.first { it.exists() }.readText()
    }

    private fun filterData(): JsonObject = AbsJson.parseToJsonElement(FILTERDATA).jsonObject

    // ---- filters

    @Test
    fun filterDataGroupsMatchTheRealServerShapes() {
        val groups = parseFilterData(filterData())
        assertEquals(listOf("Genre", "Author", "Series", "Narrator", "Tag", "Language", "Publisher"), groups.map { it.label })
        val genres = groups.single { it.group == "genres" }
        assertEquals(listOf("Fantasy", "History"), genres.options.map { it.value })
        assertEquals("genres.RmFudGFzeQ==", genres.options.first().apiFilter())
    }

    @Test
    fun authorAndSeriesFiltersUseTheirIdsNotTheirNames() {
        val authors = parseFilterData(filterData()).single { it.group == "authors" }.options.single()
        assertEquals("Ines Okafor", authors.label)
        assertEquals(
            "authors.ZTYxMDZmMzQtMThjNy00ZjYzLWJhYmYtOWU2N2Q1MDRmNzRl",
            authors.apiFilter(),
        )
    }

    @Test
    fun progressFiltersAreBase64AndAllHasNoFilter() {
        val progress = progressFilterGroup().options
        assertEquals(listOf("All", "Not started", "In progress", "Finished"), progress.map { it.label })
        assertNull(progress.first().apiFilter())
        assertEquals("progress.ZmluaXNoZWQ=", progress.last().apiFilter())
        assertEquals("progress.bm90LXN0YXJ0ZWQ=", progress[1].apiFilter())
    }

    @Test
    fun rememberedFilterNameFallsBackToAll() {
        assertEquals(FilterChoice("all", ""), filterChoiceFrom(null, null))
        assertEquals(FilterChoice("all", ""), filterChoiceFrom("genres", null))
        assertEquals(FilterChoice("genres", "Fantasy"), filterChoiceFrom("genres", "Fantasy"))
    }

    // ---- sort

    @Test
    fun sortNamesFallBackToTitleAndUseServerKeys() {
        assertEquals(LibrarySort.ADDED, librarySortFromName("ADDED"))
        assertEquals(LibrarySort.TITLE, librarySortFromName("NOPE"))
        assertEquals("media.metadata.title", LibrarySort.TITLE.apiKey)
        assertEquals("addedAt", LibrarySort.ADDED.apiKey)
    }

    @Test
    fun savedDirectionOverridesTheSortDefault() {
        assertTrue(LibrarySort.ADDED.effectiveDesc(null))
        assertFalse(LibrarySort.ADDED.effectiveDesc(false))
        assertFalse(LibrarySort.TITLE.effectiveDesc(null))
        assertTrue(LibrarySort.TITLE.effectiveDesc(true))
    }

    // ---- paging

    @Test
    fun pagesStopAtTheServerTotal() {
        val first = LibraryPages().withPage(page(50, total = 69), page = 0)
        assertEquals(50, first.items.size)
        assertTrue(first.hasMore)
        assertEquals(1, first.nextPage)

        val last = first.withPage(page(19, total = 69, offset = 50), page = 1)
        assertEquals(69, last.items.size)
        assertFalse(last.hasMore)
    }

    @Test
    fun emptyPageEndsPaging() {
        val pages = LibraryPages().withPage(page(0, total = 0), page = 0)
        assertFalse(pages.hasMore)
        assertEquals(0, pages.items.size)
    }

    @Test
    fun pagesWithoutTotalContinueWhileAPageIsFull() {
        val full = LibraryPages().withPage(page(LIBRARY_PAGE_SIZE, total = null), page = 0)
        assertTrue(full.hasMore)
        val short = full.withPage(page(3, total = null, offset = LIBRARY_PAGE_SIZE), page = 1)
        assertFalse(short.hasMore)
    }

    @Test
    fun laterPagesDropItemsAlreadyShown() {
        val first = LibraryPages().withPage(page(2, total = 3, offset = 0), page = 0)
        val second = first.withPage(page(2, total = 3, offset = 1), page = 1)
        assertEquals(listOf("item-0", "item-1", "item-2"), second.items.map { it.id })
    }

    @Test
    fun countLabelShowsTotalWhenKnown() {
        assertEquals("50 of 69 items", libraryCountLabel(50, 69))
        assertEquals("12 items", libraryCountLabel(12, 12))
        assertEquals("12 items", libraryCountLabel(12, null))
    }

    // ---- progress

    @Test
    fun progressJoinsBooksByItemAndEpisodesByBoth() {
        val book = AbsLibraryItem(id = "b1")
        val episodeItem = AbsLibraryItem(id = "p1", recentEpisode = AbsPodcastEpisode(id = "e1", title = "Ep"))
        val progress = listOf(
            AbsMediaProgress(libraryItemId = "b1", progress = 0.4, isFinished = false),
            AbsMediaProgress(libraryItemId = "p1", episodeId = "e1", progress = 0.9, isFinished = true),
            AbsMediaProgress(libraryItemId = "p1", episodeId = "other", progress = 0.1),
        )
        val joined = withProgress(listOf(book, episodeItem), progress)
        assertEquals(0.4, joined[0].userMediaProgress?.progress ?: -1.0, 0.0001)
        assertEquals(0.9, joined[1].userMediaProgress?.progress ?: -1.0, 0.0001)
        assertTrue(joined[1].userMediaProgress?.isFinished == true)
    }

    // ---- search

    @Test
    fun searchEpisodesComeFromTheItemsRecentEpisode() {
        val response = AbsJson.decodeFromString(AbsSearchResponse.serializer(), SEARCH_EPISODE)
        val mapped = mapSearchResponse(response)
        val row = mapped.episodes.single()
        assertEquals("Episode 5: tides", row.title)
        assertEquals("The Tidal Hour", row.subtitle)
        assertEquals("26e17008-2e4e-482f-8de2-bf338db5ed05", row.libraryItemId)
        assertEquals("702346b7-d6bb-498d-a422-139b49aef1ae", row.episodeId)
    }

    @Test
    fun searchGenreAndTagRowsCountItemsAndNarratorsCountBooks() {
        val response = AbsJson.decodeFromString(AbsSearchResponse.serializer(), SEARCH_EPISODE)
        val mapped = mapSearchResponse(response)
        assertEquals("13 items", mapped.genres.single().subtitle)
        assertEquals("69 items", mapped.tags.single().subtitle)
        assertEquals("34 books", mapped.narrators.single().subtitle)
        assertEquals("genres", mapped.genres.single().filterGroup)
        assertEquals("Fantasy", mapped.genres.single().filterValue)
    }

    @Test
    fun searchBooksAuthorsAndSeriesKeepTheirIds() {
        val response = AbsSearchResponse(
            authors = listOf(AbsAuthor(id = "a1", name = "Mara Ellison", numBooks = 16)),
            book = listOf(
                com.jsquared.zaudio.data.api.AbsSearchBookWrapper(
                    libraryItem = AbsLibraryItem(
                        id = "b1",
                        media = AbsMedia(metadata = AbsBookMetadata(title = "The Lantern Coast", authorName = "Mara Ellison")),
                    ),
                ),
            ),
            narrators = listOf(AbsSearchResultItem(name = "Sol Vance", numBooks = 10)),
        )
        val mapped = mapSearchResponse(response)
        assertEquals("a1", mapped.authors.single().filterValue)
        assertEquals("b1", mapped.books.single().libraryItemId)
        assertEquals("Mara Ellison", mapped.books.single().subtitle)
        assertFalse(mapped.isEmpty())
        assertEquals("narrators", mapped.narrators.single().filterGroup)
    }

    // ---- home shelves

    @Test
    fun recordedShelvesDecodeToTheirTypes() {
        val raw = AbsJson.decodeFromString<List<AbsPersonalizedShelf>>(fixture("personalized.json"))
        val shelves = raw.mapNotNull { homeShelfFrom(it) }
        val byId = shelves.associateBy { it.id }
        assertEquals(2, byId.getValue("continue-listening").items.size)
        assertEquals(3, byId.getValue("newest-authors").authors.size)
        assertEquals(2, byId.getValue("recent-series").series.size)
        assertTrue(byId.getValue("continue-listening").items.all { it.id != null })
    }

    @Test
    fun recordedEpisodeShelfDecodesEpisodes() {
        val raw = AbsJson.decodeFromString<List<AbsPersonalizedShelf>>(fixture("personalized-podcast.json"))
        val newest = raw.mapNotNull { homeShelfFrom(it) }.single { it.id == "newest-episodes" }
        assertEquals("episode", newest.type)
        assertTrue(newest.items.all { it.recentEpisode?.id != null })
    }

    @Test
    fun shelvesSurviveTheOfflineCacheRoundTrip() {
        val raw = AbsJson.decodeFromString<List<AbsPersonalizedShelf>>(fixture("personalized.json"))
        val text = encodeShelvesForCache(raw)
        val back = decodeShelvesFromCache(text)
        assertEquals(raw.map { it.id }, back.map { it.id })
        assertEquals(raw.map { it.entities.size }, back.map { it.entities.size })
    }

    @Test
    fun removingAContinueItemDropsOnlyThatEntryAndEmptyShelves() {
        val shelves = listOf(
            HomeShelf(id = "continue-listening", label = "Continue", type = "book", items = listOf(
                AbsLibraryItem(id = "a"),
                AbsLibraryItem(id = "b"),
            )),
            HomeShelf(id = "continue-series", label = "Series", type = "book", items = listOf(AbsLibraryItem(id = "c"))),
        )
        val after = removeFromShelf(shelves, "continue-listening", itemId = "a", episodeId = null)
        assertEquals(listOf("b"), after.single { it.id == "continue-listening" }.items.map { it.id })
        val afterSeries = removeFromShelf(after, "continue-series", itemId = "c", episodeId = null)
        assertNull(afterSeries.find { it.id == "continue-series" })
    }

    @Test
    fun removingAnEpisodeKeepsOtherEpisodesOfTheSameShow() {
        val episodeA = AbsLibraryItem(id = "show", recentEpisode = AbsPodcastEpisode(id = "e1"))
        val episodeB = AbsLibraryItem(id = "show", recentEpisode = AbsPodcastEpisode(id = "e2"))
        val shelves = listOf(HomeShelf(id = "continue-listening", label = "C", type = "episode", items = listOf(episodeA, episodeB)))
        val after = removeFromShelf(shelves, "continue-listening", itemId = "show", episodeId = "e1")
        assertEquals(listOf("e2"), after.single().items.map { it.recentEpisode?.id })
    }

    @Test
    fun cardsPlayOnlyFromContinueAndEpisodeShelves() {
        assertTrue(showsPlayButton("continue-listening", "book"))
        assertTrue(showsPlayButton("listen-again", "book"))
        assertTrue(showsPlayButton("newest-episodes", "episode"))
        assertFalse(showsPlayButton("discover", "book"))
        assertFalse(showsPlayButton("recently-added", "podcast"))
    }

    // ---- errors

    @Test
    fun onlyNetworkFailuresCountAsOffline() {
        assertTrue(isOfflineFailure(IOException("no route")))
        assertFalse(isOfflineFailure(ApiException(500, "server broke")))
        assertFalse(isOfflineFailure(IllegalStateException("bug")))
    }

    @Test
    fun friendlyErrorsNameTheProblemInPlainWords() {
        assertEquals("Could not reach the server. Check the connection.", friendlyError(IOException("x"), "fallback"))
        assertEquals("server broke", friendlyError(ApiException(500, "server broke"), "fallback"))
        assertEquals("fallback", friendlyError(IllegalStateException(""), "fallback"))
    }

    private fun page(count: Int, total: Int?, offset: Int = 0): LibraryItemsResponse =
        LibraryItemsResponse(
            results = (0 until count).map { AbsLibraryItem(id = "item-${offset + it}") },
            total = total,
            limit = LIBRARY_PAGE_SIZE,
        )
}
