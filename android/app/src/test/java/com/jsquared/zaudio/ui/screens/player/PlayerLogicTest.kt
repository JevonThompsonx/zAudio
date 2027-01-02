package com.jsquared.zaudio.ui.screens.player

import com.jsquared.zaudio.assistant.AiTier
import com.jsquared.zaudio.assistant.RecapStage
import com.jsquared.zaudio.data.store.PlaybackHistoryRecord
import com.jsquared.zaudio.playback.ChapterInfo
import com.jsquared.zaudio.playback.PlayerController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerLogicTest {
    private val chapters = listOf(
        ChapterInfo(id = 0, title = "One", startMs = 0L, endMs = 100_000L),
        ChapterInfo(id = 1, title = "Two", startMs = 100_000L, endMs = 250_000L),
    )

    @Test
    fun theBookSpanCoversTheWholeDuration() {
        val span = seekSpan(SeekScope.BOOK, durationMs = 250_000L, chapters = chapters, chapterIndex = 1)

        assertEquals(SeekSpan(0L, 250_000L), span)
        assertEquals(0.4f, spanFraction(span, 100_000L), 0.0001f)
    }

    @Test
    fun theChapterSpanCoversOnlyThatChapter() {
        val span = seekSpan(SeekScope.CHAPTER, durationMs = 250_000L, chapters = chapters, chapterIndex = 1)

        assertEquals(SeekSpan(100_000L, 150_000L), span)
        assertEquals(0.5f, spanFraction(span, 175_000L), 0.0001f)
        assertEquals(175_000L, positionAtFraction(span, 0.5f))
    }

    @Test
    fun aChapterSpanWithoutChaptersFallsBackToTheBook() {
        val span = seekSpan(SeekScope.CHAPTER, durationMs = 60_000L, chapters = emptyList(), chapterIndex = -1)

        assertEquals(SeekSpan(0L, 60_000L), span)
    }

    @Test
    fun anUnknownLengthCannotBeSought() {
        val span = seekSpan(SeekScope.BOOK, durationMs = 0L, chapters = emptyList(), chapterIndex = -1)

        assertEquals(false, span.known)
        assertEquals(0f, spanFraction(span, 5_000L), 0f)
    }

    @Test
    fun timesInTheSpanNeverLeaveIt() {
        val span = SeekSpan(100_000L, 150_000L)

        assertEquals(0L, elapsedIn(span, 50_000L))
        assertEquals(150_000L, elapsedIn(span, 400_000L))
        assertEquals(25_000L, elapsedIn(span, 125_000L))
    }

    @Test
    fun remainingTimeFollowsTheSpeed() {
        val span = SeekSpan(0L, 120_000L)

        assertEquals(60_000L, remainingIn(span, 60_000L, speed = 1f))
        assertEquals(30_000L, remainingIn(span, 60_000L, speed = 2f))
    }

    @Test
    fun theEqualizerSaysWhyItCannotBeUsed() {
        assertEquals("Start a book to use the equalizer.", equalizerNotice(audioSessionId = 0, bandCount = 0))
        assertEquals(
            "This phone has no equalizer that zAudio can use.",
            equalizerNotice(audioSessionId = 42, bandCount = 0),
        )
        assertNull(equalizerNotice(audioSessionId = 42, bandCount = 5))
    }

    @Test
    fun aNewBookmarkIsNamedAfterTheChapterAndTime() {
        assertEquals("Two - 02:05", defaultBookmarkName("Two", 125_000L))
        assertEquals("Bookmark at 00:07", defaultBookmarkName(null, 7_000L))
        assertEquals("Bookmark at 00:07", defaultBookmarkName("  ", 7_000L))
    }

    @Test
    fun aTypedBookmarkNameWinsOverTheDefault() {
        assertEquals("Kept", bookmarkNameOrDefault("  Kept  ", "fallback"))
        assertEquals("fallback", bookmarkNameOrDefault("   ", "fallback"))
    }

    @Test
    fun jumpsAreOnlyTheSeeksOfThisItemNewestFirst() {
        val records = listOf(
            record("a", "book-1", null, PlayerController.HISTORY_SEEK, 10_000L, atMs = 1L),
            record("b", "book-1", null, PlayerController.HISTORY_START, 0L, atMs = 2L),
            record("c", "book-1", null, PlayerController.HISTORY_SEEK, 50_000L, atMs = 3L),
            record("d", "book-2", null, PlayerController.HISTORY_SEEK, 99_000L, atMs = 4L),
            record("e", "book-1", "ep-1", PlayerController.HISTORY_SEEK, 7_000L, atMs = 5L),
        )

        val jumps = jumpsFor(records, itemId = "book-1", episodeId = null)

        assertEquals(listOf("c", "a"), jumps.map { it.id })
    }

    @Test
    fun recapWordsNameTheStageAndTheMaker() {
        assertEquals("Writing down what was said...", recapStageWords(RecapStage.WORDS))
        assertNull(recapStageWords(null))
        assertEquals("Made on this phone", recapMadeBy(AiTier.PHONE))
        assertEquals("Made by your AI server", recapMadeBy(AiTier.SERVER))
        assertNull(recapMadeBy(null))
    }

    private fun record(
        id: String,
        itemId: String,
        episodeId: String?,
        kind: String,
        positionMs: Long,
        atMs: Long,
    ) = PlaybackHistoryRecord(
        id = id,
        itemId = itemId,
        episodeId = episodeId,
        kind = kind,
        positionMs = positionMs,
        atMs = atMs,
    )
}
