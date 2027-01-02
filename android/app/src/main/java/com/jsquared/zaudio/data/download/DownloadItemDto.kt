package com.jsquared.zaudio.data.download

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Small private decode models for GET /api/items/<id>?expanded=1.
// Kept inside data/download so the download module owns its decode shape.

@Serializable
internal data class DownloadItemResponse(
    val id: String? = null,
    val libraryId: String? = null,
    val mediaType: String? = null,
    val media: DownloadMedia? = null,
)

@Serializable
internal data class DownloadMedia(
    val metadata: DownloadMetadata? = null,
    val coverPath: String? = null,
    val duration: Double? = null,
    val tracks: List<DownloadAudioTrack>? = null,
    val chapters: List<DownloadChapterDto>? = null,
    val episodes: List<DownloadEpisodeDto>? = null,
)

@Serializable
internal data class DownloadMetadata(
    val title: String? = null,
    val authorName: String? = null,
    val authors: List<DownloadAuthorDto>? = null,
    @SerialName("podcastTitle") val podcastTitle: String? = null,
)

@Serializable
internal data class DownloadAuthorDto(
    val name: String? = null,
)

@Serializable
internal data class DownloadAudioTrack(
    val index: Int? = null,
    val ino: String? = null,
    val startOffset: Double? = null,
    val duration: Double? = null,
    val title: String? = null,
    val contentUrl: String? = null,
    val mimeType: String? = null,
    val metadata: DownloadTrackMeta? = null,
)

@Serializable
internal data class DownloadTrackMeta(
    val filename: String? = null,
    val ext: String? = null,
    val size: Long? = null,
)

@Serializable
internal data class DownloadChapterDto(
    val id: Int? = null,
    val start: Double? = null,
    val end: Double? = null,
    val title: String? = null,
)

@Serializable
internal data class DownloadEpisodeDto(
    val id: String? = null,
    val title: String? = null,
    val audioTrack: DownloadAudioTrack? = null,
    val duration: Double? = null,
    val chapters: List<DownloadChapterDto>? = null,
    val podcastId: String? = null,
)
