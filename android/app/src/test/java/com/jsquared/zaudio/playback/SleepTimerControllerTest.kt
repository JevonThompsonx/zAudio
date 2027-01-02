package com.jsquared.zaudio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerControllerTest {
    @Test
    fun `startMinutes_setsRemainingToTotal`() {
        val controller = SleepTimerController()
        controller.startMinutes(1, fadeOut = false)
        val state = controller.state.value
        assertTrue(state.active)
        assertEquals(60_000L, state.remainingMs)
        assertEquals(60_000L, state.totalDurationMs)
        assertFalse(state.endOfChapter)
    }

    @Test
    fun `addMinutes_extendsRemaining`() {
        val controller = SleepTimerController()
        controller.startMinutes(1, fadeOut = false)
        controller.addMinutes(1)
        assertEquals(120_000L, controller.state.value.remainingMs)
    }

    @Test
    fun `cancel_deactivatesTimer`() {
        val controller = SleepTimerController()
        controller.startMinutes(5, fadeOut = false)
        controller.cancel()
        assertFalse(controller.state.value.active)
    }

    @Test
    fun `startEndOfChapter_targetsEndOfCurrentChapter`() {
        val controller = SleepTimerController()
        controller.chapters =
            listOf(
                ChapterInfo(id = 1, title = "Chapter 1", startMs = 0L, endMs = 10_000L),
                ChapterInfo(id = 2, title = "Chapter 2", startMs = 10_000L, endMs = 30_000L),
            )
        controller.startEndOfChapter(fadeOut = false)
        val state = controller.state.value
        assertTrue(state.active)
        assertTrue(state.endOfChapter)
        assertEquals(10_000L, state.remainingMs)
    }

    @Test
    fun `fadeVolume_followsQuartricCurveToMinVolume`() {
        val atFadeStart = fadeVolume(10_000L, originalVolume = 1.0f)
        assertEquals(1.0f, atFadeStart, 0.0001f)
        val mid = fadeVolume(5_000L, originalVolume = 1.0f)
        assertEquals(0.3f + 0.7f * 0.5f * 0.5f * 0.5f * 0.5f, mid, 0.0001f)
        val atZero = fadeVolume(0L, originalVolume = 1.0f)
        assertEquals(0.3f, atZero, 0.0001f)
    }
}
