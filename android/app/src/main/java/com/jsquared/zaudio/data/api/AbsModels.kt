package com.jsquared.zaudio.data.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

// ---------------------------------------------------------------------------
// Auth / session payloads
// ---------------------------------------------------------------------------

@Serializable
data class AbsUser(
    val id: String = "",
    val username: String = "",
    val email: String? = null,
    val type: String? = null,
    val mediaProgress: List<AbsMediaProgress> = emptyList(),
    val seriesHideFromContinueListening: List<String> = emptyList(),
    val bookmarks: List<AbsBookmark> = emptyList(),
    val isActive: Boolean? = null,
    val isLocked: Boolean? = null,
    val lastSeen: Long? = null,
    val createdAt: Long? = null,
    val librariesAccessible: List<String> = emptyList(),
    val itemTagsSelected: List<String> = emptyList(),
    val accessToken: String? = null,
    val refreshToken: String? = null,
)

@Serializable
data class LoginRequest(
    val username: String = "",
    val password: String = "",
)

@Serializable
data class LoginResponse(
    val user: AbsUser? = null,
    val userDefaultLibraryId: String? = null,
    val source: String? = null,
)

@Serializable
data class RefreshResponse(
    val user: AbsUser? = null,
    val userDefaultLibraryId: String? = null,
)

@Serializable
data class ServerStatus(
    val app: String? = null,
    val serverVersion: String? = null,
    val isInit: Boolean? = null,
    val language: String? = null,
    val authMethods: List<String>? = null,
    @SerialName("ConfigPath") val configPath: String? = null,
    @SerialName("MetadataPath") val metadataPath: String? = null,
)

// ---------------------------------------------------------------------------
// Libraries and items
// ---------------------------------------------------------------------------

@Serializable
data class AbsLibrary(
    val id: String? = null,
    val name: String? = null,
    val displayOrder: Int? = null,
    val icon: String? = null,
    val mediaType: String? = null,
    val provider: String? = null,
    val createdAt: Long? = null,
    val lastUpdate: Long? = null,
)

@Serializable
data class LibrariesResponse(
    val libraries: List<AbsLibrary> = emptyList(),
)

@Serializable
data class AbsLibraryItem(
    val id: String? = null,
    val libraryId: String? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
    val isMissing: Boolean? = null,
    val isInvalid: Boolean? = null,
    val mediaType: String? = null,
    val media: AbsMedia? = null,
    val path: String? = null,
    val relPath: String? = null,
    val isFile: Boolean? = null,
    val size: Long? = null,
    val numEpisodesIncomplete: Int? = null,
    val sequence: String? = null,
    val seriesSequence: String? = null,
    val userMediaProgress: AbsMediaProgress? = null,
    val collapsedSeries: AbsSeries? = null,
    val recentEpisode: AbsPodcastEpisode? = null,
)

@Serializable
data class LibraryItemsResponse(
    val results: List<AbsLibraryItem> = emptyList(),
    val total: Int? = null,
    val limit: Int? = null,
    val page: Int? = null,
    val sortBy: String? = null,
    val sortDesc: Boolean? = null,
    val filterBy: String? = null,
    val mediaType: String? = null,
    val minified: Boolean? = null,
    val collapseSeries: Boolean? = null,
    val include: String? = null,
)

// ---------------------------------------------------------------------------
// Media, books, episodes, chapters, tracks, authors, series
// ---------------------------------------------------------------------------

@Serializable
data class AbsMedia(
    val id: String? = null,
    val libraryItemId: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val description: String? = null,
    val author: String? = null,
    val authors: List<AbsAuthorRef> = emptyList(),
    val narrator: String? = null,
    val publisher: String? = null,
    val publishedYear: String? = null,
    val language: String? = null,
    val isPodcast: Boolean? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    val numEpisodes: Int? = null,
    val episodes: List<AbsPodcastEpisode> = emptyList(),
    val coverPath: String? = null,
)

@Serializable
data class AbsBookMetadata(
    val title: String? = null,
    val titleIgnorePrefix: String? = null,
    val subtitle: String? = null,
    val authors: List<AbsAuthorRef> = emptyList(),
    val narrators: List<String> = emptyList(),
    val series: List<AbsSeriesRef> = emptyList(),
    val genres: List<String> = emptyList(),
    val publishedYear: String? = null,
    val publishedDate: String? = null,
    val publisher: String? = null,
    val description: String? = null,
    val language: String? = null,
)

@Serializable
data class AbsPodcastEpisode(
    val libraryItemId: String? = null,
    val podcastId: String? = null,
    val id: String? = null,
    val index: Int? = null,
    val season: String? = null,
    val episode: String? = null,
    val episodeType: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val description: String? = null,
    val pubDate: String? = null,
    val audioTrack: AbsAudioTrack? = null,
    val chapters: List<AbsChapter> = emptyList(),
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    val size: Long? = null,
)

@Serializable
data class AbsChapter(
    val id: Int? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val start: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val end: Long? = null,
    val title: String? = null,
)

@Serializable
data class AbsAudioTrack(
    val index: Int? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val startOffset: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    val title: String? = null,
    val contentUrl: String? = null,
    val mimeType: String? = null,
    val ino: String? = null,
    val language: String? = null,
    val codec: String? = null,
    val bitRate: Int? = null,
)

@Serializable
data class AbsAuthorRef(
    val id: String? = null,
    val name: String? = null,
    val lastFirst: String? = null,
)

@Serializable
data class AbsSeriesRef(
    val id: String? = null,
    val name: String? = null,
)

@Serializable
data class AbsMediaProgress(
    val id: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    val progress: Double? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val currentTime: Long? = null,
    val isFinished: Boolean? = null,
    val hideFromContinueListening: Boolean? = null,
    val lastUpdate: Long? = null,
    val finishedAt: Long? = null,
)

@Serializable
data class AbsBookmark(
    val libraryItemId: String? = null,
    val title: String? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val time: Long? = null,
    val createdAt: Long? = null,
)

@Serializable
data class AbsSeries(
    val id: String? = null,
    val name: String? = null,
    val libraryId: String? = null,
    val description: String? = null,
    val sequence: String? = null,
    val numBooks: Int? = null,
    val books: List<AbsLibraryItem> = emptyList(),
)

@Serializable
data class SeriesListResponse(
    val results: List<AbsSeries> = emptyList(),
    val total: Int? = null,
    val limit: Int? = null,
    val page: Int? = null,
)

@Serializable
data class AbsAuthor(
    val id: String? = null,
    val name: String? = null,
    val lastFirst: String? = null,
    val description: String? = null,
)

@Serializable
data class AuthorsListResponse(
    val authors: List<AbsAuthor> = emptyList(),
)

@Serializable
data class AbsCollection(
    val id: String? = null,
    val libraryId: String? = null,
    val name: String? = null,
    val description: String? = null,
)

@Serializable
data class CollectionsResponse(
    val results: List<AbsCollection> = emptyList(),
)

@Serializable
data class AbsPlaylist(
    val id: String? = null,
    val name: String? = null,
    val libraryId: String? = null,
)

@Serializable
data class PlaylistsResponse(
    val results: List<AbsPlaylist> = emptyList(),
)

// ---------------------------------------------------------------------------
// Shelves, search
// ---------------------------------------------------------------------------

@Serializable
data class AbsPersonalizedShelf(
    val id: String? = null,
    val label: String? = null,
    val labelStringKey: String? = null,
    val type: String? = null,
    val total: Int? = null,
    val entities: List<JsonElement> = emptyList(),
)

@Serializable
data class AbsSearchResultItem(
    val name: String? = null,
    val numBooks: Int? = null,
)

@Serializable
data class AbsSearchBookResult(
    val title: String? = null,
    val subtitle: String? = null,
    val author: String? = null,
    val narrator: String? = null,
    val publisher: String? = null,
    val publishedYear: String? = null,
    val description: String? = null,
    val cover: String? = null,
    val asin: String? = null,
    val isbn: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val language: String? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    val matchConfidence: Double? = null,
)

@Serializable
data class AbsSearchPodcastResult(
    val title: String? = null,
    val description: String? = null,
    val author: String? = null,
    val feedUrl: String? = null,
    val imageUrl: String? = null,
)

@Serializable
data class AbsSearchResponse(
    val books: List<AbsSearchBookResult> = emptyList(),
    val podcasts: List<AbsSearchPodcastResult> = emptyList(),
    val series: List<AbsSeries> = emptyList(),
    val authors: List<AbsAuthor> = emptyList(),
)

// ---------------------------------------------------------------------------
// Playback, progress and bookmark requests
// ---------------------------------------------------------------------------

@Serializable
data class PlayRequest(
    val forceDirectPlay: Boolean = false,
    val forceTranscode: Boolean = false,
    val mediaPlayer: String = "unknown",
)

@Serializable
data class AbsPlaybackSession(
    val id: String? = null,
    val userId: String? = null,
    val libraryId: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    val mediaType: String? = null,
    val displayTitle: String? = null,
    val displayAuthor: String? = null,
    val chapters: List<AbsChapter> = emptyList(),
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val currentTime: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val timeListening: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val startTime: Long? = null,
    val startedAt: Long? = null,
    val updatedAt: Long? = null,
    val audioTracks: List<AbsAudioTrack> = emptyList(),
)

@Serializable
data class AbsPlaybackAudioTrack(
    val index: Int? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val startOffset: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    val title: String? = null,
    val contentUrl: String? = null,
)

@Serializable
data class SyncSessionRequest(
    @Serializable(with = LenientSecondsSerializer::class)
    val currentTime: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val timeListened: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
)

@Serializable
data class LocalSessionSyncRequest(
    val id: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val currentTime: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val timeListened: Long? = null,
)

@Serializable
data class ProgressPatchRequest(
    @Serializable(with = LenientSecondsSerializer::class)
    val currentTime: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    val isFinished: Boolean? = null,
)

@Serializable
data class BookmarkRequest(
    @Serializable(with = LenientSecondsSerializer::class)
    val time: Long? = null,
    val title: String? = null,
)

// ---------------------------------------------------------------------------
// Listening stats and sessions
// ---------------------------------------------------------------------------

@Serializable
data class AbsListeningSession(
    val id: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val duration: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val currentTime: Long? = null,
    @Serializable(with = LenientSecondsSerializer::class)
    val timeListening: Long? = null,
    val startedAt: Long? = null,
)

@Serializable
data class AbsListeningStats(
    @Serializable(with = LenientSecondsSerializer::class)
    val totalTime: Long? = null,
)

@Serializable
data class ListeningSessionsResponse(
    val total: Int? = null,
    val numPages: Int? = null,
    val itemsPerPage: Int? = null,
    val sessions: List<AbsListeningSession> = emptyList(),
)

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

/** Reads whole-second fields that Audiobookshelf may return as fractional seconds. */
object LenientSecondsSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientSeconds", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long {
        if (decoder !is JsonDecoder) return decoder.decodeLong()
        val element = decoder.decodeJsonElement()
        val primitive =
            element as? JsonPrimitive
                ?: throw SerializationException("Expected a numeric seconds value, got $element")
        val raw = primitive.content
        return raw.toLongOrNull()
            ?: raw.toDoubleOrNull()?.toLong()
            ?: throw SerializationException("Invalid seconds value: $raw")
    }

    override fun serialize(
        encoder: Encoder,
        value: Long,
    ) {
        encoder.encodeLong(value)
    }
}

/** Normalizes a server address: trims, adds a scheme when missing, strips trailing slashes. */
fun normalizeBaseUrl(raw: String): String {
    var url = raw.trim()
    if (url.isEmpty()) return url
    if (!url.contains("://")) {
        url = "http://$url"
    }
    while (url.endsWith("/")) {
        url = url.dropLast(1)
    }
    return url
}

val AbsLibraryItem.displayTitle: String?
    get() = media?.title

val AbsLibraryItem.displayAuthor: String?
    get() {
        val media = this.media ?: return null
        return media.authors.firstOrNull()?.name ?: media.author
    }

val AbsLibraryItem.durationSeconds: Long
    get() {
        val media = this.media ?: return 0L
        val duration = media.duration
        if (duration != null) return duration
        var total = 0L
        for (episode in media.episodes) {
            total += episode.duration ?: 0L
        }
        return total
    }

val AbsLibraryItem.isPodcast: Boolean
    get() = media?.isPodcast ?: (mediaType == "podcast")

fun AbsLibraryItem.coverUrl(baseUrl: String): String? {
    val coverPath = media?.coverPath ?: return null
    return baseUrl.trimEnd('/') + "/" + coverPath.trimStart('/')
}
