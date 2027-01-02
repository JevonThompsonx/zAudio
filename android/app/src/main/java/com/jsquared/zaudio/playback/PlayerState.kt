package com.jsquared.zaudio.playback

import kotlinx.serialization.Serializable

@Serializable
data class ChapterInfo(
    val id: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long,
)

@Serializable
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

/** The URI the player reads: a downloaded file when there is one, otherwise the stream. */
fun QueueTrack.playbackUri(): String = localPath?.let { java.io.File(it).toURI().toString() } ?: streamUrl

@Serializable
data class QueueEntry(
    val itemId: String,
    val episodeId: String? = null,
    val title: String,
    val author: String,
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
)

@Serializable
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
    val coverBytes: ByteArray? = null,
)

@Serializable
data class PlaybackSnapshot(
    val entry: QueueEntry,
    val sessionId: String? = null,
    val tracks: List<QueueTrack> = emptyList(),
    val chapters: List<ChapterInfo> = emptyList(),
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val isOffline: Boolean = false,
    val queue: List<QueueEntry> = emptyList(),
    val queueIndex: Int = 0,
    val savedAtMs: Long = 0L,
    /** Server account the snapshot belongs to. Null in files written before accounts were stored. */
    val accountId: String? = null,
)

data class SleepTimerState(
    val active: Boolean = false,
    val endOfChapter: Boolean = false,
    val remainingMs: Long = 0L,
    val totalDurationMs: Long = 0L,
    val fadeOutEnabled: Boolean = true,
)

data class PlayerUiState(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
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
    val queue: List<QueueEntry> = emptyList(),
    val queueIndex: Int = 0,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val audioSessionId: Int = 0,
    val sleepTimer: SleepTimerState = SleepTimerState(),
)

enum class PlaybackEventReason {
    PLAY,
    PAUSE,
    SEEK,
    PERIODIC,
    CLOSE,
    SWITCH,
    END,
    ERROR,
}

@Serializable
data class PlaybackEvent(
    val eventId: String,
    val sessionId: String?,
    val itemId: String,
    val episodeId: String? = null,
    val positionMs: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val reason: PlaybackEventReason,
    val close: Boolean = false,
    val markFinished: Boolean = false,
    val occurredAtMs: Long,
)

data class PlaybackEventResult(
    val sent: Boolean,
    val sessionId: String?,
    val errorMessage: String? = null,
    /** The server answered and refused this entry. Others may still go through. */
    val refused: Boolean = false,
)

@Serializable
data class PlaybackHistoryEvent(
    val id: String,
    val itemId: String,
    val episodeId: String? = null,
    val kind: String,
    val positionMs: Long,
    val listenedMs: Long = 0L,
    val atMs: Long,
)

data class PlaybackSettings(
    val skipBackSeconds: Int = 10,
    val skipForwardSeconds: Int = 30,
    val defaultSpeed: Float = 1.0f,
    val shakeToAdd: Boolean = false,
    val sleepFadeOut: Boolean = true,
)

data class BrowseNode(
    val mediaId: String,
    val title: String,
    val subtitle: String? = null,
    val itemId: String? = null,
    val episodeId: String? = null,
    val coverUrl: String? = null,
    val playable: Boolean = false,
    val browsable: Boolean = false,
    val groupTitle: String? = null,
)

interface PlaybackBridge {
    suspend fun preparePlayback(itemId: String, episodeId: String?): Result<PlaybackStartInfo>

    suspend fun reportPlaybackEvent(event: PlaybackEvent): PlaybackEventResult

    suspend fun saveSnapshot(snapshot: PlaybackSnapshot)

    suspend fun loadSnapshot(): PlaybackSnapshot?

    suspend fun recordHistoryEvent(event: PlaybackHistoryEvent)

    suspend fun saveEqualizer(state: EqualizerState)

    suspend fun loadEqualizer(): EqualizerState?

    suspend fun flushPendingEvents(): Int

    fun playbackSettings(): PlaybackSettings
}

interface PlaybackBrowser {
    suspend fun children(parentId: String, page: Int = 0, pageSize: Int = 80): List<BrowseNode>

    suspend fun search(query: String): List<BrowseNode>

    /** The node for a media id, or null when the server and the downloads do not know it. */
    suspend fun describe(mediaId: String): BrowseNode?
}

object PlaybackSessionHeaders {
    @Volatile
    var headers: Map<String, String> = emptyMap()

    @Volatile
    var host: String? = null

    @Volatile
    var trustAllCertificates: Boolean = false
}

fun findChapterIndex(chapters: List<ChapterInfo>, positionMs: Long): Int {
    if (chapters.isEmpty()) return -1
    for ((index, chapter) in chapters.withIndex()) {
        if (positionMs >= chapter.startMs && positionMs < chapter.endMs) return index
    }
    if (positionMs >= chapters.last().endMs) return chapters.lastIndex
    return -1
}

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

fun speedAdjustedRemainingMs(positionMs: Long, durationMs: Long, speed: Float): Long {
    if (durationMs <= 0L || positionMs >= durationMs) return 0L
    val remaining = durationMs - positionMs
    val effectiveSpeed = if (speed > 0f) speed else 1f
    return (remaining / effectiveSpeed).toLong()
}
