package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ItemLogicTest {

    private fun progress(currentSec: Double, durationSec: Double = 0.0, finished: Boolean = false) = AbsMediaProgress(
        currentTime = currentSec,
        duration = durationSec,
        progress = if (durationSec > 0) currentSec / durationSec else 0.0,
        isFinished = finished,
    )

    private fun entry(status: DownloadStatus) = DownloadEntry(
        id = "d", itemId = "i", title = "t", author = "a", status = status,
    )

    @Test
    fun `play button shows pause only for the item that is playing`() {
        assertEquals(PlayStep.PAUSE, playStep(isThisPlaying = true, hasPlace = true, finished = false))
        assertEquals(PlayStep.RESUME, playStep(isThisPlaying = false, hasPlace = true, finished = false))
        assertEquals(PlayStep.PLAY, playStep(isThisPlaying = false, hasPlace = false, finished = false))
    }

    @Test
    fun `finished item starts from the top`() {
        assertEquals(PlayStep.PLAY, playStep(isThisPlaying = false, hasPlace = true, finished = true))
    }

    @Test
    fun `live player position wins over progress when it holds this item`() {
        val place = currentPlace(
            isLoadedHere = true, livePositionMs = 95_000L, liveDurationMs = 3_600_000L,
            progress = progress(10.0, 3600.0), fallbackDurationMs = 0L,
        )
        assertEquals(ItemPlace(95_000L, 3_600_000L), place)
    }

    @Test
    fun `progress answers when the player holds another item`() {
        val place = currentPlace(
            isLoadedHere = false, livePositionMs = 95_000L, liveDurationMs = 3_600_000L,
            progress = progress(600.0, 3600.0), fallbackDurationMs = 0L,
        )
        assertEquals(ItemPlace(600_000L, 3_600_000L), place)
    }

    @Test
    fun `duration falls back to the item length when progress has none`() {
        val place = currentPlace(false, 0L, 0L, progress(30.0, 0.0), fallbackDurationMs = 7_200_000L)
        assertEquals(ItemPlace(30_000L, 7_200_000L), place)
    }

    @Test
    fun `place line shows the place and time left at the current speed`() {
        assertEquals(
            "At 10:00 \u00B7 50:00 left",
            placeLine(ItemPlace(placeMs = 600_000L, durationMs = 3_600_000L), speed = 1f),
        )
        assertEquals(
            "At 10:00 \u00B7 25:00 left",
            placeLine(ItemPlace(placeMs = 600_000L, durationMs = 3_600_000L), speed = 2f),
        )
    }

    @Test
    fun `place line is empty before anything was played`() {
        assertNull(placeLine(ItemPlace(0L, 3_600_000L), speed = 1f))
    }

    @Test
    fun `download state follows the entry and a cancelled one counts as none`() {
        assertEquals(DownloadShown.NONE, downloadShown(null))
        assertEquals(DownloadShown.NONE, downloadShown(entry(DownloadStatus.CANCELLED)))
        assertEquals(DownloadShown.QUEUED, downloadShown(entry(DownloadStatus.QUEUED)))
        assertEquals(DownloadShown.RUNNING, downloadShown(entry(DownloadStatus.DOWNLOADING)))
        assertEquals(DownloadShown.DONE, downloadShown(entry(DownloadStatus.COMPLETED)))
        assertEquals(DownloadShown.FAILED, downloadShown(entry(DownloadStatus.FAILED)))
    }

    @Test
    fun `episode date comes from the server number or the feed text`() {
        assertEquals(1_700_000_000_000L, episodeDateMs(AbsPodcastEpisode(publishedAt = 1_700_000_000_000L)))
        assertEquals(
            1_704_067_200_000L,
            episodeDateMs(AbsPodcastEpisode(pubDate = "Mon, 01 Jan 2024 00:00:00 GMT")),
        )
        assertNull(episodeDateMs(AbsPodcastEpisode(pubDate = "next tuesday")))
        assertNull(episodeDateMs(AbsPodcastEpisode()))
    }

    private fun facts(
        id: String,
        dateMs: Long?,
        finished: Boolean = false,
        started: Boolean = false,
        downloaded: Boolean = false,
    ) = EpisodeFacts(AbsPodcastEpisode(id = id), finished, started, downloaded, dateMs)

    private val rows = listOf(
        facts("old", 100L, started = true),
        facts("undated", null, downloaded = true),
        facts("new", 300L, finished = true),
        facts("mid", 200L, started = true, downloaded = true),
    )

    private fun ids(list: List<EpisodeFacts>) = list.map { it.episode.id }

    @Test
    fun `filter keeps the episodes that match`() {
        assertEquals(listOf("old", "undated", "new", "mid"), ids(arrangeEpisodes(rows, EpisodeFilter.ALL, EpisodeSort.SERVER)))
        assertEquals(listOf("old", "undated", "mid"), ids(arrangeEpisodes(rows, EpisodeFilter.UNFINISHED, EpisodeSort.SERVER)))
        assertEquals(listOf("old", "mid"), ids(arrangeEpisodes(rows, EpisodeFilter.IN_PROGRESS, EpisodeSort.SERVER)))
        assertEquals(listOf("undated", "mid"), ids(arrangeEpisodes(rows, EpisodeFilter.DOWNLOADED, EpisodeSort.SERVER)))
    }

    @Test
    fun `newest first puts undated episodes last`() {
        assertEquals(
            listOf("new", "mid", "old", "undated"),
            ids(arrangeEpisodes(rows, EpisodeFilter.ALL, EpisodeSort.NEWEST)),
        )
    }

    @Test
    fun `oldest first puts undated episodes last too`() {
        assertEquals(
            listOf("old", "mid", "new", "undated"),
            ids(arrangeEpisodes(rows, EpisodeFilter.ALL, EpisodeSort.OLDEST)),
        )
    }
}
