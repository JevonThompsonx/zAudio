package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowsePagingTest {
    @Test
    fun nearEndMeansWithinTwelveItemsOfTheLoadedEnd() {
        assertTrue(isNearEnd(lastVisibleIndex = 40, totalCount = 50))
        assertFalse(isNearEnd(lastVisibleIndex = 10, totalCount = 50))
        assertFalse(isNearEnd(lastVisibleIndex = 0, totalCount = 0))
    }

    @Test
    fun nextPageWaitsForNearEndAndIdleState() {
        val more = LibraryPages(items = listOf(AbsLibraryItem(id = "a")), nextPage = 1, hasMore = true)
        assertTrue(shouldLoadNextPage(nearEnd = true, loaded = true, pages = more, loadingMore = false, failed = false))
        assertFalse(shouldLoadNextPage(nearEnd = false, loaded = true, pages = more, loadingMore = false, failed = false))
        assertFalse(shouldLoadNextPage(nearEnd = true, loaded = true, pages = more, loadingMore = true, failed = false))
        assertFalse(shouldLoadNextPage(nearEnd = true, loaded = true, pages = more, loadingMore = false, failed = true))
        assertFalse(shouldLoadNextPage(nearEnd = true, loaded = false, pages = more, loadingMore = false, failed = false))
        val done = more.copy(hasMore = false)
        assertFalse(shouldLoadNextPage(nearEnd = true, loaded = true, pages = done, loadingMore = false, failed = false))
    }

    @Test
    fun episodePagesMergeWithoutRepeats() {
        val first = listOf(episode("e1", "show"), episode("e2", "show"))
        val second = listOf(episode("e2", "show"), episode("e3", "show"))
        val merged = mergeEpisodePage(first, second)
        assertEquals(listOf("e1", "e2", "e3"), merged.map { it.id })
    }

    @Test
    fun sameEpisodeIdOnTwoShowsIsKeptTwice() {
        val merged = mergeEpisodePage(listOf(episode("e1", "showA")), listOf(episode("e1", "showB")))
        assertEquals(2, merged.size)
    }

    @Test
    fun episodePageIsFullOnlyWhenItHoldsAWholePage() {
        assertTrue(episodePageHasMore(received = EPISODE_PAGE_SIZE))
        assertFalse(episodePageHasMore(received = EPISODE_PAGE_SIZE - 1))
        assertFalse(episodePageHasMore(received = 0))
    }

    private fun episode(id: String, libraryItemId: String) =
        AbsPodcastEpisode(id = id, libraryItemId = libraryItemId, title = "Episode $id")
}
