package com.jsquared.zaudio.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerStateTest {
    private val chapters =
        listOf(
            ChapterInfo(id = 1, title = "Chapter 1", startMs = 0L, endMs = 10_000L),
            ChapterInfo(id = 2, title = "Chapter 2", startMs = 10_000L, endMs = 30_000L),
        )

    @Test
    fun `findChapterIndex_returnsIndexOfContainingChapter`() {
        assertEquals(0, findChapterIndex(chapters, 5_000L))
        assertEquals(1, findChapterIndex(chapters, 20_000L))
    }

    @Test
    fun `findChapterIndex_returnsMinusOneForEmptyChapters`() {
        assertEquals(-1, findChapterIndex(emptyList(), 0L))
    }

    @Test
    fun `findChapterIndex_returnsMinusOneBeforeFirstChapter`() {
        assertEquals(-1, findChapterIndex(chapters, -1L))
    }

    @Test
    fun `findChapterIndex_keepsLastChapterPastEnd`() {
        assertEquals(1, findChapterIndex(chapters, 30_000L))
        assertEquals(1, findChapterIndex(chapters, 99_000L))
    }

    @Test
    fun `formatDurationMs_formatsZeroAndUnderASecond`() {
        assertEquals("0:00", formatDurationMs(0L))
        assertEquals("00:05", formatDurationMs(5_000L))
    }

    @Test
    fun `formatDurationMs_formatsMinutesAndHours`() {
        assertEquals("01:05", formatDurationMs(65_000L))
        assertEquals("1:00:00", formatDurationMs(3_600_000L))
    }

    @Test
    fun `formatDurationMs_handlesNegativeAsZero`() {
        assertEquals("0:00", formatDurationMs(-1L))
    }

    @Test
    fun `speedAdjustedRemainingMs_atSpeedOne`() {
        assertEquals(600_000L, speedAdjustedRemainingMs(0L, 600_000L, 1.0f))
    }

    @Test
    fun `speedAdjustedRemainingMs_dividesRemainingBySpeed`() {
        assertEquals(400_000L, speedAdjustedRemainingMs(0L, 600_000L, 1.5f))
        assertEquals(250_000L, speedAdjustedRemainingMs(0L, 500_000L, 2.0f))
    }

    @Test
    fun `speedAdjustedRemainingMs_usesPosition`() {
        assertEquals(250_000L, speedAdjustedRemainingMs(100_000L, 600_000L, 2.0f))
    }

    @Test
    fun `speedAdjustedRemainingMs_clampsToZero`() {
        assertEquals(0L, speedAdjustedRemainingMs(600_000L, 600_000L, 1.5f))
        assertEquals(0L, speedAdjustedRemainingMs(0L, 0L, 1.5f))
    }
}
