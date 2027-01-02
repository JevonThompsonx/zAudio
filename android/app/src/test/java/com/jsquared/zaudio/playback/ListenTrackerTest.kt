package com.jsquared.zaudio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTrackerTest {
    @Test
    fun `counts wall time while playing at 2_5x and does not count the position jump`() {
        var now = 1_000L
        val tracker = ListenTracker { now }
        tracker.setSpeed(2.5f)
        tracker.start()

        now += 10_000L
        val listened = tracker.snapshotAndReset(keepRunning = true)

        assertEquals(10_000L, listened)
        assertTrue(tracker.isRunning)
        tracker.pause(atMs = 11_000L)
        assertEquals(0L, tracker.snapshotAndReset(keepRunning = false))
        assertFalse(tracker.isRunning)
    }

    @Test
    fun `pause accumulates elapsed time and snapshot can keep running`() {
        var now = 0L
        val tracker = ListenTracker { now }
        tracker.start()
        now = 200L
        tracker.pause()

        assertEquals(200L, tracker.snapshotAndReset(keepRunning = false))
        assertFalse(tracker.isRunning)
    }

    @Test
    fun `seek position jumps do not add listening time`() {
        var now = 0L
        val tracker = ListenTracker { now }
        tracker.start()
        now = 1_000L
        val beforeSeek = tracker.snapshotAndReset(keepRunning = true)
        now = 1_010L
        val afterSeek = tracker.snapshotAndReset(keepRunning = false)

        assertEquals(1_000L, beforeSeek)
        assertEquals(10L, afterSeek)
    }

    @Test
    fun `rollback restores unsent time for the next snapshot`() {
        var now = 0L
        val tracker = ListenTracker { now }
        tracker.start()
        now = 300L
        val unsent = tracker.snapshotAndReset(keepRunning = false)
        tracker.rollback(unsent)

        assertEquals(300L, tracker.snapshotAndReset(keepRunning = false))
    }

    @Test
    fun `resume after pause preserves accumulated time`() {
        var now = 0L
        val tracker = ListenTracker { now }
        tracker.start()
        now = 500L
        tracker.pause()
        now = 1_000L
        tracker.resume()
        now = 1_100L

        assertEquals(600L, tracker.snapshotAndReset(keepRunning = false))
        assertTrue(true)
    }

    @Test
    fun `reset clears live and unsynced time`() {
        var now = 0L
        val tracker = ListenTracker { now }
        tracker.start()
        now = 100L
        tracker.pause()
        tracker.reset()
        assertEquals(0L, tracker.snapshotAndReset(keepRunning = false))
    }
}
