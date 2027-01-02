package com.jsquared.zaudio.playback

/**
 * A chapter of an item or episode: the chapter covers [startMs]..[endMs).
 */
data class ChapterInfo(
    val id: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * One playable track of a queue entry. `startOffsetMs` is the offset of the
 * track inside the global timeline of the item; tracks of a multi-track
 * audiobook are concatenated on top of each other.
 */
data class QueueTrack(
    val itemId: String,
    val episodeId: String? = null,
    val title: String,
    val author: String,
    val coverUrl: String? = null,
    val streamUrl: String,
    val localPath: String? = null,
    val isHls: Boolean = false,
    val startOffsetMs: Long = 0L,
    val durationMs: Long = 0L,
    val mimeType: String? = null,
)

/**
 * Everything the data layer needs to prepare a playback: the queue tracks,
 * the chapter list and the initial position.
 */
data class PlaybackStartInfo(
    val sessionId: String?,
    val itemId: String,
    val episodeId: String?,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val tracks: List<QueueTrack>,
    val chapters: List<ChapterInfo>,
    val initialPositionMs: Long,
    val durationMs: Long,
    val isOffline: Boolean,
)

/**
 * State of the sleep timer.
 */
data class SleepTimerState(
    val active: Boolean = false,
    val endOfChapter: Boolean = false,
    val remainingMs: Long = 0L,
    val totalDurationMs: Long = 0L,
    val fadeOutEnabled: Boolean = true,
)

/**
 * Snapshot of the player UI state, published by [PlayerController].
 */
data class PlayerUiState(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val itemId: String? = null,
    val episodeId: String? = null,
    val sessionId: String? = null,
    val title: String = "",
    val author: String = "",
    val coverUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val chapters: List<ChapterInfo> = emptyList(),
    val currentChapterIndex: Int = -1,
    val queue: List<QueueTrack> = emptyList(),
    val queueIndex: Int = 0,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val audioSessionId: Int = 0,
    val sleepTimer: SleepTimerState = SleepTimerState(),
)

/**
 * Index of the chapter that contains [positionMs]. Returns -1 for an empty
 * chapter list or for a position before the first chapter. A position at or
 * past the end of the last chapter stays on the last chapter.
 */
fun findChapterIndex(chapters: List<ChapterInfo>, positionMs: Long): Int {
    if (chapters.isEmpty()) return -1
    for ((index, chapter) in chapters.withIndex()) {
        if (positionMs >= chapter.startMs && positionMs < chapter.endMs) return index
    }
    if (positionMs >= chapters.last().endMs) return chapters.lastIndex
    return -1
}

/**
 * Formats a duration in milliseconds as `mm:ss`, or `h:mm:ss` when the
 * duration has hours.
 */
fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}

/**
 * Remaining milliseconds of a duration when it is played at [speed].
 * The remaining playback time is divided by the speed, so at 1.5x the
 * remaining wall-clock time is 2/3 of the remaining playback time.
 */
fun speedAdjustedRemainingMs(positionMs: Long, durationMs: Long, speed: Float): Long {
    if (durationMs <= 0L || positionMs >= durationMs) return 0L
    val remaining = durationMs - positionMs
    val effectiveSpeed = if (speed > 0f) speed else 1f
    return (remaining / effectiveSpeed).toLong()
}

/**
 * Data access boundary to the data layer. The playback package never talks
 * to the data package directly; the data layer implements this interface.
 */
interface PlaybackBridge {
    suspend fun authHeaders(): Map<String, String>

    suspend fun preparePlayback(itemId: String, episodeId: String?): Result<PlaybackStartInfo>

    suspend fun syncSession(sessionId: String, currentTimeSec: Double, timeListenedSec: Double, durationSec: Double)

    suspend fun closeSession(sessionId: String, currentTimeSec: Double, timeListenedSec: Double, durationSec: Double)

    suspend fun recordLocalProgress(
        itemId: String,
        episodeId: String?,
        currentTimeSec: Double,
        timeListenedSec: Double,
        durationSec: Double,
        isFinished: Boolean,
    )

    fun defaultSkipBackSeconds(): Int

    fun defaultSkipForwardSeconds(): Int

    fun defaultSpeed(): Float
}

/**
 * Auth headers for media requests. Written by the data layer; read by the
 * PlaybackService OkHttp interceptor. Thread-safe: always read the current
 * value, never cache it.
 */
object PlaybackSessionHeaders {
    @Volatile
    var headers: Map<String, String> = emptyMap()
}
