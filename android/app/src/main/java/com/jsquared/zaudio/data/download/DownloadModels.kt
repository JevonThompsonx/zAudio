package com.jsquared.zaudio.data.download

import kotlinx.serialization.Serializable

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED,
    WAITING,
}

@Serializable
data class DownloadChapter(
    val title: String = "",
    val startMs: Long = 0L,
    val endMs: Long = 0L,
)

@Serializable
data class DownloadTrack(
    val index: Int,
    val contentUrl: String,
    val filename: String,
    val localPath: String? = null,
    val sizeBytes: Long = 0L,
    val startOffsetMs: Long = 0L,
    val durationMs: Long = 0L,
    val mimeType: String? = null,
)

@Serializable
data class DownloadEntry(
    val id: String,
    val itemId: String,
    val episodeId: String? = null,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val localCoverPath: String? = null,
    val tracks: List<DownloadTrack> = emptyList(),
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
    val createdAtMs: Long = 0L,
    val accountServerId: String? = null,
    val libraryId: String? = null,
    val podcastTitle: String? = null,
    val chapters: List<DownloadChapter> = emptyList(),
    val totalDurationMs: Long = 0L,
    val waitingReason: String? = null,
)

fun downloadEntryKey(itemId: String, episodeId: String?): String =
    if (episodeId.isNullOrBlank()) itemId else "$itemId/$episodeId"
