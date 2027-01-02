package com.jsquared.zaudio.ui.screens.player

import com.jsquared.zaudio.assistant.AiTier
import com.jsquared.zaudio.assistant.RecapStage
import com.jsquared.zaudio.data.store.PlaybackHistoryRecord
import com.jsquared.zaudio.playback.ChapterInfo
import com.jsquared.zaudio.playback.PlayerController
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.playback.speedAdjustedRemainingMs

/** What the slider of the player covers: the whole book, or the chapter that holds the position. */
enum class SeekScope { BOOK, CHAPTER }

/** A stretch of the book. [lengthMs] is 0 when it is not known, and then nothing can be sought. */
data class SeekSpan(val startMs: Long, val lengthMs: Long) {
    val known: Boolean get() = lengthMs > 0L
}

fun seekSpan(
    scope: SeekScope,
    durationMs: Long,
    chapters: List<ChapterInfo>,
    chapterIndex: Int,
): SeekSpan {
    if (scope == SeekScope.BOOK) return SeekSpan(0L, durationMs.coerceAtLeast(0L))
    val chapter = chapters.getOrNull(chapterIndex) ?: return SeekSpan(0L, durationMs.coerceAtLeast(0L))
    val length = chapter.endMs - chapter.startMs
    if (length <= 0L) return SeekSpan(0L, durationMs.coerceAtLeast(0L))
    return SeekSpan(chapter.startMs, length)
}

/** The slider value, 0f..1f, for a book position inside [span]. */
fun spanFraction(span: SeekSpan, positionMs: Long): Float {
    if (!span.known) return 0f
    return (elapsedIn(span, positionMs).toFloat() / span.lengthMs).coerceIn(0f, 1f)
}

/** The book position for a slider value inside [span]. */
fun positionAtFraction(span: SeekSpan, fraction: Float): Long {
    return span.startMs + (fraction.coerceIn(0f, 1f) * span.lengthMs).toLong()
}

/** Time played inside [span], never negative and never past its end. */
fun elapsedIn(span: SeekSpan, positionMs: Long): Long {
    return (positionMs - span.startMs).coerceIn(0L, span.lengthMs.coerceAtLeast(0L))
}

/** Time left inside [span] at the playback speed. */
fun remainingIn(span: SeekSpan, positionMs: Long, speed: Float): Long {
    return speedAdjustedRemainingMs(elapsedIn(span, positionMs), span.lengthMs, speed)
}

/** Why the equalizer cannot be changed right now, or null when it can be. */
fun equalizerNotice(audioSessionId: Int, bandCount: Int): String? {
    return when {
        audioSessionId == 0 -> "Start a book to use the equalizer."
        bandCount <= 0 -> "This phone has no equalizer that zAudio can use."
        else -> null
    }
}

/** The name a new bookmark gets when the person does not type one. */
fun defaultBookmarkName(chapterTitle: String?, positionMs: Long): String {
    val time = formatDurationMs(positionMs)
    val chapter = chapterTitle?.trim()?.takeIf { it.isNotEmpty() }
    return if (chapter != null) "$chapter - $time" else "Bookmark at $time"
}

/** The typed name, or [fallback] when the person left it empty. */
fun bookmarkNameOrDefault(typed: String, fallback: String): String {
    return typed.trim().ifEmpty { fallback }
}

/** The places this item was jumped from, newest first. Tapping one goes back there. */
fun jumpsFor(
    records: List<PlaybackHistoryRecord>,
    itemId: String,
    episodeId: String?,
): List<PlaybackHistoryRecord> {
    return records
        .filter { it.itemId == itemId && it.episodeId == episodeId && it.kind == PlayerController.HISTORY_SEEK }
        .sortedByDescending { it.atMs }
}

fun recapStageWords(stage: RecapStage?): String? {
    return when (stage) {
        RecapStage.AUDIO -> "Cutting the last minutes from the server..."
        RecapStage.WORDS -> "Writing down what was said..."
        RecapStage.SUMMARY -> "Summing up..."
        null -> null
    }
}

/** Names where a recap was made. Null when no model made it. */
fun recapMadeBy(tier: AiTier?): String? {
    return when (tier) {
        AiTier.PHONE -> "Made on this phone"
        AiTier.SERVER -> "Made by your AI server"
        null -> null
    }
}
