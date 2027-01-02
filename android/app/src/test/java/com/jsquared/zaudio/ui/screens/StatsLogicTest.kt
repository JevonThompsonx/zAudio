package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsBookMetadata
import com.jsquared.zaudio.data.api.AbsItemsListenedTo
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsLogicTest {
    private val today = LocalDate.of(2027, 1, 2)

    @Test
    fun timeIsShownInHoursAndMinutes() {
        assertEquals("0m", formatListenedSeconds(0))
        assertEquals("0m", formatListenedSeconds(59))
        assertEquals("2m", formatListenedSeconds(120))
        assertEquals("1h 1m", formatListenedSeconds(3660))
        assertEquals("2h 0m", formatListenedSeconds(7200))
    }

    @Test
    fun lastSevenDaysRunsOldestFirstAndEndsToday() {
        val bars = lastSevenDays(today, mapOf("2027-01-02" to 26.0, "2026-12-27" to 600.0, "2026-12-01" to 9.0))

        assertEquals(7, bars.size)
        assertEquals(LocalDate.of(2026, 12, 27), bars.first().date)
        assertEquals(600.0, bars.first().seconds, 0.0)
        assertEquals(today, bars.last().date)
        assertEquals(26.0, bars.last().seconds, 0.0)
        assertEquals(0.0, bars[3].seconds, 0.0)
    }

    @Test
    fun aDayDescriptionNamesTheDayAndTheTime() {
        val bar = DayBar(today, 3900.0)

        assertEquals("Saturday 2 January, listened 1h 5m", dayDescription(bar, Locale.US))
    }

    @Test
    fun mostListenedBooksComeFirstAndSkipUnlistenedOnes() {
        val items = mapOf(
            "a" to AbsItemsListenedTo(id = "a", timeListening = 100.0, mediaMetadata = AbsBookMetadata(title = "Alpha")),
            "b" to AbsItemsListenedTo(id = "b", timeListening = 900.0, mediaMetadata = AbsBookMetadata(title = "Beta")),
            "c" to AbsItemsListenedTo(id = "c", timeListening = 0.0, mediaMetadata = AbsBookMetadata(title = "Gamma")),
            "d" to AbsItemsListenedTo(id = "d", timeListening = 50.0, mediaMetadata = null),
        )

        val top = mostListened(items, limit = 3)

        assertEquals(listOf("Beta" to 900.0, "Alpha" to 100.0, "Unknown title" to 50.0), top)
    }
}
