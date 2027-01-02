package com.jsquared.zaudio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackQueueTest {
    private fun entry(id: String, episode: String? = null) = QueueEntry(
        itemId = id,
        episodeId = episode,
        title = id,
        author = "Author",
    )

    @Test
    fun `play replaces the item queue`() {
        val queue = PlaybackQueue()
        queue.add(entry("old"))
        val state = queue.replace(entry("new"))
        assertEquals(listOf("new"), state.entries.map { it.itemId })
        assertEquals(0, state.currentIndex)
    }

    @Test
    fun `play next inserts directly after current`() {
        val queue = PlaybackQueue()
        queue.restore(listOf(entry("a"), entry("b"), entry("c")), 1)
        val state = queue.playNext(entry("d"))
        assertEquals(listOf("a", "b", "d", "c"), state.entries.map { it.itemId })
        assertEquals(1, state.currentIndex)
    }

    @Test
    fun `remove before current moves current index down`() {
        val queue = PlaybackQueue()
        queue.restore(listOf(entry("a"), entry("b"), entry("c")), 2)
        val state = queue.removeAt(0)!!
        assertEquals(listOf("b", "c"), state.entries.map { it.itemId })
        assertEquals(1, state.currentIndex)
    }

    @Test
    fun `removing current keeps the next item at the current index`() {
        val queue = PlaybackQueue()
        queue.restore(listOf(entry("a"), entry("b"), entry("c")), 1)
        val state = queue.removeAt(1)!!
        assertEquals(listOf("a", "c"), state.entries.map { it.itemId })
        assertEquals(1, state.currentIndex)
    }

    @Test
    fun `move adjusts the current index`() {
        val queue = PlaybackQueue()
        queue.restore(listOf(entry("a"), entry("b"), entry("c")), 0)
        val state = queue.move(0, 2)!!
        assertEquals(listOf("b", "c", "a"), state.entries.map { it.itemId })
        assertEquals(2, state.currentIndex)
    }

    @Test
    fun `advance returns the next queued item or null at the end`() {
        val queue = PlaybackQueue()
        queue.restore(listOf(entry("a"), entry("b")), 0)
        assertEquals(1, queue.advance())
        assertEquals(1, queue.state.currentIndex)
        assertNull(queue.advance())
    }

    @Test
    fun `clear can keep only current`() {
        val queue = PlaybackQueue()
        queue.restore(listOf(entry("a"), entry("b")), 0)
        val state = queue.clear(keepCurrent = true)
        assertEquals(listOf("a"), state.entries.map { it.itemId })
        assertEquals(0, state.currentIndex)
    }
}
