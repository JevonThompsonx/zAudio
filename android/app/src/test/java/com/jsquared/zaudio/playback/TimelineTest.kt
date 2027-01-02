package com.jsquared.zaudio.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineTest {
    private val timeline = Timeline.fromStartOffsets(
        startOffsetsMs = listOf(0L, 120_370L, 240_740L),
        durationsMs = listOf(120_370L, 120_370L, 120_370L),
    )

    @Test
    fun `server offsets are global and are not combined with previous durations again`() {
        assertEquals(121_370L, timeline.globalPosition(1, 1_000L))
        assertEquals(250_000L, timeline.globalPosition(2, 9_260L))
    }

    @Test
    fun `seek uses media item index and position inside that item`() {
        val target = timeline.seek(130_000L)
        assertEquals(1, target.mediaIndex)
        assertEquals(9_630L, target.positionInTrackMs)
        assertEquals(130_000L, target.globalPositionMs)
    }

    @Test
    fun `file border belongs to the next file`() {
        val firstEnd = timeline.positionForGlobal(120_370L)
        assertEquals(1, firstEnd.mediaIndex)
        assertEquals(0L, firstEnd.positionInTrackMs)

        val secondEnd = timeline.positionForGlobal(240_740L)
        assertEquals(2, secondEnd.mediaIndex)
        assertEquals(0L, secondEnd.positionInTrackMs)
    }

    @Test
    fun `positions before zero and after the book are clamped`() {
        assertEquals(0L, timeline.seek(-500L).globalPositionMs)
        val end = timeline.seek(999_999L)
        assertEquals(2, end.mediaIndex)
        assertEquals(120_370L, end.positionInTrackMs)
        assertEquals(361_110L, end.globalPositionMs)
    }

    @Test
    fun `missing offsets become one contiguous timeline`() {
        val local = Timeline.fromStartOffsets(
            startOffsetsMs = listOf(0L, 0L, 0L),
            durationsMs = listOf(10L, 20L, 30L),
        )
        assertEquals(15L, local.globalPosition(1, 5L))
        assertEquals(35L, local.globalPosition(2, 5L))
        assertEquals(60L, local.durationMs)
    }
}
