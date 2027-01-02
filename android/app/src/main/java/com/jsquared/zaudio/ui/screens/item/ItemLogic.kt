package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.playback.speedAdjustedRemainingMs
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

// Plain rules for the item screens. No Compose here, so they can be tested on the JVM.

/** What the main play button does for one book or episode. */
enum class PlayStep { PLAY, RESUME, PAUSE }

/**
 * [isThisPlaying]: the player holds this book or episode and is playing it.
 * [hasPlace]: it has a place to go back to. Finished items start again from the top.
 */
fun playStep(isThisPlaying: Boolean, hasPlace: Boolean, finished: Boolean): PlayStep = when {
    isThisPlaying -> PlayStep.PAUSE
    hasPlace && !finished -> PlayStep.RESUME
    else -> PlayStep.PLAY
}

/** Where a book or episode is now, and how long it runs. Zero means unknown. */
data class ItemPlace(val placeMs: Long, val durationMs: Long)

/**
 * The live player wins when it holds this item and has moved. Otherwise the server's progress
 * answers. [fallbackDurationMs] is the length from the item itself.
 */
fun currentPlace(
    isLoadedHere: Boolean,
    livePositionMs: Long,
    liveDurationMs: Long,
    progress: AbsMediaProgress?,
    fallbackDurationMs: Long,
): ItemPlace {
    if (isLoadedHere && livePositionMs > 0L) {
        return ItemPlace(livePositionMs, liveDurationMs.takeIf { it > 0L } ?: fallbackDurationMs)
    }
    val placeMs = ((progress?.currentTime ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
    val durationMs = progress?.duration?.takeIf { it > 0.0 }?.let { (it * 1000.0).toLong() } ?: fallbackDurationMs
    return ItemPlace(placeMs, durationMs)
}

/** "At 1:02:03 \u00B7 2:10:00 left". Null when there is no place yet. */
fun placeLine(place: ItemPlace, speed: Float): String? {
    if (place.placeMs <= 0L) return null
    val parts = mutableListOf("At ${formatDurationMs(place.placeMs)}")
    if (place.durationMs > 0L) {
        parts += "${formatDurationMs(speedAdjustedRemainingMs(place.placeMs, place.durationMs, speed))} left"
    }
    return parts.joinToString(" \u00B7 ")
}

/** Download state as the screen shows it. A cancelled download shows as none. */
enum class DownloadShown { NONE, QUEUED, RUNNING, DONE, FAILED }

fun downloadShown(entry: DownloadEntry?): DownloadShown = when (entry?.status) {
    null, DownloadStatus.CANCELLED -> DownloadShown.NONE
    DownloadStatus.QUEUED, DownloadStatus.WAITING -> DownloadShown.QUEUED
    DownloadStatus.DOWNLOADING -> DownloadShown.RUNNING
    DownloadStatus.COMPLETED -> DownloadShown.DONE
    DownloadStatus.FAILED -> DownloadShown.FAILED
}

enum class EpisodeFilter(val label: String) {
    ALL("All episodes"),
    UNFINISHED("Unfinished"),
    IN_PROGRESS("In progress"),
    DOWNLOADED("Downloaded"),
}

enum class EpisodeSort(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    SERVER("Order from server"),
}

/** What the episode list needs to know about one episode. */
data class EpisodeFacts(
    val episode: AbsPodcastEpisode,
    val finished: Boolean,
    val started: Boolean,
    val downloaded: Boolean,
    val dateMs: Long?,
)

/** The publish time in ms: the server's number first, then the feed's RFC 1123 text. Null if unknown. */
fun episodeDateMs(episode: AbsPodcastEpisode): Long? {
    episode.publishedAt?.takeIf { it > 0L }?.let { return it }
    val text = episode.pubDate?.takeIf { it.isNotBlank() } ?: return null
    return try {
        ZonedDateTime.parse(text.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        null
    }
}

/** Keeps the episodes the filter allows, in the order the sort gives. Undated episodes go last. */
fun arrangeEpisodes(
    rows: List<EpisodeFacts>,
    filter: EpisodeFilter,
    sort: EpisodeSort,
): List<EpisodeFacts> {
    val kept = rows.filter { row ->
        when (filter) {
            EpisodeFilter.ALL -> true
            EpisodeFilter.UNFINISHED -> !row.finished
            EpisodeFilter.IN_PROGRESS -> row.started && !row.finished
            EpisodeFilter.DOWNLOADED -> row.downloaded
        }
    }
    return when (sort) {
        EpisodeSort.SERVER -> kept
        EpisodeSort.NEWEST -> kept.sortedWith { a, b -> compareDates(a.dateMs, b.dateMs, newestFirst = true) }
        EpisodeSort.OLDEST -> kept.sortedWith { a, b -> compareDates(a.dateMs, b.dateMs, newestFirst = false) }
    }
}

private fun compareDates(a: Long?, b: Long?, newestFirst: Boolean): Int = when {
    a == null && b == null -> 0
    a == null -> 1
    b == null -> -1
    newestFirst -> b.compareTo(a)
    else -> a.compareTo(b)
}

/** Fraction read from progress, kept between 0 and 1. Null when nothing is read yet or it is finished. */
fun partialFraction(progress: AbsMediaProgress?): Float? {
    if (progress?.isFinished == true) return null
    val fraction = progress?.progress?.toFloat() ?: return null
    return fraction.takeIf { it > 0f && it < 1f }
}
