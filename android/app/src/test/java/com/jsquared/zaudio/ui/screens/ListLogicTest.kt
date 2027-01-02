package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsAuthor
import com.jsquared.zaudio.data.api.AbsBookMetadata
import com.jsquared.zaudio.data.api.AbsCollection
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMedia
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPlaylist
import com.jsquared.zaudio.data.api.AbsPlaylistItem
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.api.AbsSeriesRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListLogicTest {

    @Test
    fun sortSeriesBooks_ordersBySequenceThenTitle() {
        val books = listOf(
            book(id = "c", title = "C", sequence = "10"),
            book(id = "a", title = "A", sequence = "2"),
            book(id = "b", title = "B", sequence = "2.5"),
            book(id = "d", title = "D", sequence = null),
        )

        val sorted = sortSeriesBooks(books, seriesId = "s1")

        assertEquals(listOf("a", "b", "c", "d"), sorted.map { it.id })
    }

    @Test
    fun firstUnfinishedSeriesBook_skipsFinishedAndPicksNext() {
        val books = listOf(
            book(id = "1", title = "One", sequence = "1", finished = true),
            book(id = "2", title = "Two", sequence = "2", finished = false),
            book(id = "3", title = "Three", sequence = "3", finished = false),
        )

        val next = firstUnfinishedSeriesBook(books, seriesId = "s1")

        assertEquals("2", next?.id)
    }

    @Test
    fun firstUnfinishedSeriesBook_returnsFirstWhenAllFinished() {
        val books = listOf(
            book(id = "1", title = "One", sequence = "1", finished = true),
            book(id = "2", title = "Two", sequence = "2", finished = true),
        )

        val next = firstUnfinishedSeriesBook(books, seriesId = "s1")

        assertEquals("1", next?.id)
    }

    @Test
    fun sortAuthorsByCount_thenName() {
        val authors = listOf(
            AbsAuthor(id = "1", name = "Zed", numBooks = 2),
            AbsAuthor(id = "2", name = "Ada", numBooks = 5),
            AbsAuthor(id = "3", name = "Bea", numBooks = 5),
        )

        val sorted = sortAuthorsByCount(authors)

        assertEquals(listOf("2", "3", "1"), sorted.map { it.id })
    }

    @Test
    fun sortAuthorsByName_caseInsensitive() {
        val authors = listOf(
            AbsAuthor(id = "1", name = "zoe"),
            AbsAuthor(id = "2", name = "Ada"),
        )

        val sorted = sortAuthorsByName(authors)

        assertEquals(listOf("2", "1"), sorted.map { it.id })
    }

    @Test
    fun moveItem_movesUpAndDown() {
        val items = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), moveItem(items, 0, 1))
        assertEquals(listOf("a", "c", "b"), moveItem(items, 2, 1))
        assertEquals(listOf("a", "b", "c"), moveItem(items, 0, 0))
    }

    @Test
    fun moveIndex_bounds() {
        assertEquals(1, moveIndex(3, 0, 1))
        assertNull(moveIndex(3, 0, -1))
        assertNull(moveIndex(3, 2, 1))
    }

    @Test
    fun collectionAndPlaylistPayloads_extractIds() {
        val collection = AbsCollection(books = listOf(book("1", "A", "1"), book("2", "B", "2")))
        val playlist = AbsPlaylist(items = listOf(AbsPlaylistItem(libraryItemId = "1"), AbsPlaylistItem(libraryItemId = "p1", episodeId = "e1")))

        assertEquals(listOf("1", "2"), collectionBookIds(collection))
        assertEquals(listOf("1" to null, "p1" to "e1"), playlistItemsPayload(playlist).map { it.libraryItemId to it.episodeId })
    }

    @Test
    fun playlistEntryTitle_prefersEpisodeTitle() {
        val item = AbsPlaylistItem(
            libraryItemId = "p1",
            episodeId = "e1",
            libraryItem = book("p1", "Show", null),
            episode = AbsPodcastEpisode(id = "e1", title = "Ep 1"),
        )

        assertEquals("Ep 1 — Show", playlistEntryTitle(item))
        assertTrue(isEpisodePlaylistItem(item))
    }

    @Test
    fun playlistEntrySubtitle_forBook() {
        val item = AbsPlaylistItem(libraryItemId = "b1", libraryItem = book("b1", "Book", "1"))

        assertEquals("Author", playlistEntrySubtitle(item))
        assertFalse(isEpisodePlaylistItem(item))
    }

    @Test
    fun withUserProgress_joinsBookProgressByItemId() {
        val books = listOf(book("1", "One", "1"), book("2", "Two", "2"))
        val progress = listOf(
            AbsMediaProgress(libraryItemId = "1", isFinished = true, progress = 1.0),
            AbsMediaProgress(libraryItemId = "2", episodeId = "e9", progress = 0.5),
        )

        val joined = withUserProgress(books, progress)

        assertEquals(true, joined[0].userMediaProgress?.isFinished)
        assertNull(joined[1].userMediaProgress)
    }

    @Test
    fun withSeriesSequence_copiesRawText() {
        // Items from the series endpoint only carry the sequence inside the metadata.
        val fromMetadata = book("1", "One", "1.5").copy(seriesSequence = null)
        val books = listOf(fromMetadata, book("2", "Two", null))

        val withSequence = withSeriesSequence(books, seriesId = "s1")

        assertEquals("1.5", withSequence[0].seriesSequence)
        assertNull(withSequence[1].seriesSequence)
    }

    @Test
    fun playlistQueueEntries_keepsOrderAndEpisodeIds() {
        val items = listOf(
            AbsPlaylistItem(libraryItemId = "b1", libraryItem = book("b1", "Book", "1")),
            AbsPlaylistItem(
                libraryItemId = "p1",
                episodeId = "e1",
                libraryItem = book("p1", "Show", null),
                episode = AbsPodcastEpisode(id = "e1", title = "Ep 1"),
            ),
            AbsPlaylistItem(libraryItemId = null),
        )

        val entries = playlistQueueEntries(items, baseUrl = "https://abs.example")

        assertEquals(listOf("b1" to null, "p1" to "e1"), entries.map { it.itemId to it.episodeId })
        assertEquals("Book", entries[0].title)
        assertEquals("Ep 1 \u2014 Show", entries[1].title)
        assertEquals("Author", entries[1].author)
    }

    @Test
    fun playlistEntryProgress_matchesBookOrEpisode() {
        val progress = listOf(
            AbsMediaProgress(libraryItemId = "p1", episodeId = "e1", progress = 0.4),
            AbsMediaProgress(libraryItemId = "p1", episodeId = null, progress = 0.9),
        )

        val episode = playlistEntryProgress(AbsPlaylistItem(libraryItemId = "p1", episodeId = "e1"), progress)
        val other = playlistEntryProgress(AbsPlaylistItem(libraryItemId = "b2"), progress)

        assertEquals(0.4, episode?.progress ?: -1.0, 0.0001)
        assertNull(other)
    }

    private fun book(
        id: String,
        title: String,
        sequence: String?,
        finished: Boolean = false,
    ): AbsLibraryItem = AbsLibraryItem(
        id = id,
        media = AbsMedia(
            metadata = AbsBookMetadata(
                title = title,
                authorName = "Author",
                series = sequence?.let { listOf(AbsSeriesRef(id = "s1", name = "Series", sequence = it)) } ?: emptyList(),
            ),
        ),
        seriesSequence = sequence,
        userMediaProgress = if (finished) AbsMediaProgress(isFinished = true, progress = 1.0) else null,
    )
}
