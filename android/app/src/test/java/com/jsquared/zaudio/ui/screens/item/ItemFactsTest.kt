package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.data.api.AbsAudioTrack
import com.jsquared.zaudio.data.api.AbsChapter
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMedia
import com.jsquared.zaudio.playback.ChapterInfo
import com.jsquared.zaudio.ui.screens.fileSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class ItemFactsTest {

    @Test
    fun `book file line names count, size, codec and chapters and skips what is unknown`() {
        val item = AbsLibraryItem(
            size = 27_370L,
            media = AbsMedia(
                audioFiles = listOf(
                    AbsAudioTrack(codec = "mp3", bitRate = 48_000),
                    AbsAudioTrack(codec = "mp3", bitRate = 48_000),
                ),
                numChapters = 3,
            ),
        )

        assertEquals(
            "2 audio files \u00B7 26.7 KB \u00B7 mp3 \u00B7 48 kbps \u00B7 3 chapters",
            fileSummary(item, isPodcast = false, episodeCount = 0),
        )
    }

    @Test
    fun `one audio file is named in the singular and missing size is left out`() {
        val item = AbsLibraryItem(media = AbsMedia(audioFiles = listOf(AbsAudioTrack(codec = "aac"))))

        assertEquals("1 audio file \u00B7 aac", fileSummary(item, isPodcast = false, episodeCount = 0))
    }

    @Test
    fun `podcast file line counts episodes and size`() {
        val item = AbsLibraryItem(size = 1_205_284L, media = AbsMedia(numEpisodes = 5))

        assertEquals("5 episodes \u00B7 1.1 MB", fileSummary(item, isPodcast = true, episodeCount = 0))
    }

    @Test
    fun `server chapters become player chapters in milliseconds`() {
        val chapters = chapterInfos(
            listOf(
                AbsChapter(id = 0, start = 0.0, end = 1.5, title = "Intro"),
                AbsChapter(id = null, start = 1.5, end = 2.25, title = ""),
            ),
        )

        assertEquals(
            listOf(
                ChapterInfo(id = 0, title = "Intro", startMs = 0L, endMs = 1500L),
                ChapterInfo(id = 1, title = "", startMs = 1500L, endMs = 2250L),
            ),
            chapters,
        )
    }
}
