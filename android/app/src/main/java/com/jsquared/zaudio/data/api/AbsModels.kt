package com.jsquared.zaudio.data.api

import java.util.Base64
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

// ---------------------------------------------------------------------------
// Auth / session payloads
// ---------------------------------------------------------------------------

@Serializable
data class AbsUser(
    val id: String = "",
    val username: String = "",
    val email: String? = null,
    val type: String? = null,
    val token: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val mediaProgress: List<AbsMediaProgress> = emptyList(),
    val seriesHideFromContinueListening: List<String> = emptyList(),
    val bookmarks: List<AbsBookmark> = emptyList(),
    val isActive: Boolean? = null,
    val isLocked: Boolean? = null,
    val lastSeen: Long? = null,
    val createdAt: Long? = null,
    val librariesAccessible: List<String> = emptyList(),
    val itemTagsSelected: List<String> = emptyList(),
    val permissions: AbsUserPermissions? = null,
    val hasOpenIDLink: Boolean? = null,
) {
    fun effectiveAccessToken(): String? = accessToken ?: token
}

@Serializable
data class AbsUserPermissions(
    val download: Boolean? = null,
    val update: Boolean? = null,
    val delete: Boolean? = null,
    val upload: Boolean? = null,
    val accessAllLibraries: Boolean? = null,
    val accessAllTags: Boolean? = null,
    val accessExplicitContent: Boolean? = null,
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
    val serverSettings: JsonElement? = null,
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
    val authFormData: JsonElement? = null,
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
    val folders: List<AbsLibraryFolder> = emptyList(),
)

@Serializable
data class AbsLibraryFolder(
    val id: String? = null,
    val fullPath: String? = null,
    val libraryId: String? = null,
    val addedAt: Long? = null,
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
    val libraryFiles: List<AbsLibraryFile> = emptyList(),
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
    val collapseseries: Boolean? = null,
    val collapseSeries: Boolean? = null,
    val include: String? = null,
    val offset: Int? = null,
)

/** Answer of /api/libraries/:id/recent-episodes. */
@Serializable
data class RecentEpisodesResponse(
    val episodes: List<AbsPodcastEpisode> = emptyList(),
    val limit: Int? = null,
    val page: Int? = null,
)

@Serializable
data class AbsLibraryFile(
    val ino: String? = null,
    val metadata: AbsFileMetadata? = null,
    val isSupplementary: Boolean? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
    val fileType: String? = null,
)

@Serializable
data class AbsFileMetadata(
    val filename: String? = null,
    val ext: String? = null,
    val path: String? = null,
    val relPath: String? = null,
    val size: Long? = null,
    val mtimeMs: Long? = null,
    val ctimeMs: Long? = null,
    val birthtimeMs: Long? = null,
)

// ---------------------------------------------------------------------------
// Media, books, episodes, chapters, tracks, authors, series
// ---------------------------------------------------------------------------

@Serializable
data class AbsMedia(
    val id: String? = null,
    val libraryItemId: String? = null,
    val metadata: AbsBookMetadata? = null,
    val coverPath: String? = null,
    val tags: List<String> = emptyList(),
    val numTracks: Int? = null,
    val numAudioFiles: Int? = null,
    val numChapters: Int? = null,
    val numEpisodes: Int? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    val size: Long? = null,
    val ebookFile: AbsEbookFile? = null,
    val audioFiles: List<AbsAudioTrack> = emptyList(),
    val tracks: List<AbsAudioTrack> = emptyList(),
    val chapters: List<AbsChapter> = emptyList(),
    val episodes: List<AbsPodcastEpisode> = emptyList(),
    val autoDownloadEpisodes: Boolean? = null,
    val autoDownloadSchedule: String? = null,
    val lastEpisodeCheck: Long? = null,
    val maxEpisodesToKeep: Int? = null,
    val maxNewEpisodesToDownload: Int? = null,
)

@Serializable
data class AbsBookMetadata(
    val title: String? = null,
    val titleIgnorePrefix: String? = null,
    val subtitle: String? = null,
    val authors: List<AbsAuthorRef> = emptyList(),
    val narrators: List<String> = emptyList(),
    @Serializable(with = SeriesRefListOrObjectSerializer::class)
    val series: List<AbsSeriesRef> = emptyList(),
    val genres: List<String> = emptyList(),
    val publishedYear: String? = null,
    val publishedDate: String? = null,
    val publisher: String? = null,
    val description: String? = null,
    val isbn: String? = null,
    val asin: String? = null,
    val language: String? = null,
    val explicit: Boolean? = null,
    val abridged: Boolean? = null,
    // Minified book fields
    val authorName: String? = null,
    val authorNameLF: String? = null,
    val narratorName: String? = null,
    val seriesName: String? = null,
    val descriptionPlain: String? = null,
    // Podcast fields
    val author: String? = null,
    val releaseDate: String? = null,
    val feedUrl: String? = null,
    val imageUrl: String? = null,
    val itunesPageUrl: String? = null,
    val itunesId: String? = null,
    val itunesArtistId: String? = null,
    val type: String? = null,
)

@Serializable
data class AbsEbookFile(
    val ino: String? = null,
    val metadata: AbsFileMetadata? = null,
    val ebookFormat: String? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
)

@Serializable
data class AbsPodcastEpisode(
    val libraryItemId: String? = null,
    val podcastId: String? = null,
    val id: String? = null,
    val oldEpisodeId: String? = null,
    val index: Int? = null,
    val season: String? = null,
    val episode: String? = null,
    val episodeType: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val description: String? = null,
    val pubDate: String? = null,
    val enclosure: JsonElement? = null,
    val guid: String? = null,
    val publishedAt: Long? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
    val audioFile: AbsAudioTrack? = null,
    val audioTrack: AbsAudioTrack? = null,
    val chapters: List<AbsChapter> = emptyList(),
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    val size: Long? = null,
    val podcast: AbsMedia? = null,
    val libraryId: String? = null,
)

@Serializable
data class AbsChapter(
    val id: Int? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val start: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val end: Double? = null,
    val title: String? = null,
)

@Serializable
data class AbsAudioTrack(
    val index: Int? = null,
    val ino: String? = null,
    val metadata: AbsFileMetadata? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
    val trackNumFromMeta: Int? = null,
    val discNumFromMeta: Int? = null,
    val trackNumFromFilename: Int? = null,
    val discNumFromFilename: Int? = null,
    val manuallyVerified: Boolean? = null,
    val exclude: Boolean? = null,
    val error: String? = null,
    val format: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    val bitRate: Int? = null,
    val language: String? = null,
    val codec: String? = null,
    val timeBase: String? = null,
    val channels: Int? = null,
    val channelLayout: String? = null,
    val chapters: List<AbsChapter> = emptyList(),
    val embeddedCoverArt: String? = null,
    val metaTags: JsonElement? = null,
    val mimeType: String? = null,
    // track-only (play/session)
    val title: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val startOffset: Double? = null,
    val contentUrl: String? = null,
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
    val sequence: String? = null,
)

@Serializable
data class AbsMediaProgress(
    val id: String? = null,
    val userId: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    val mediaItemId: String? = null,
    val mediaItemType: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    val progress: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val currentTime: Double? = null,
    val isFinished: Boolean? = null,
    val hideFromContinueListening: Boolean? = null,
    val ebookLocation: String? = null,
    val ebookProgress: Double? = null,
    val lastUpdate: Long? = null,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
)

@Serializable
data class AbsBookmark(
    val libraryItemId: String? = null,
    val title: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val time: Double? = null,
    val createdAt: Long? = null,
)

@Serializable
data class AbsSeries(
    val id: String? = null,
    val name: String? = null,
    val nameIgnorePrefix: String? = null,
    val libraryId: String? = null,
    val description: String? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
    val sequence: String? = null,
    val numBooks: Int? = null,
    val books: List<AbsLibraryItem> = emptyList(),
    val rssFeed: JsonElement? = null,
    val progress: AbsSeriesProgress? = null,
)

@Serializable
data class AbsSeriesProgress(
    val libraryItemIds: List<String> = emptyList(),
    val libraryItemIdsFinished: List<String> = emptyList(),
    val isFinished: Boolean? = null,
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
    val asin: String? = null,
    val name: String? = null,
    val lastFirst: String? = null,
    val description: String? = null,
    val imagePath: String? = null,
    val libraryId: String? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
    val numBooks: Int? = null,
    val series: List<AbsAuthorSeries> = emptyList(),
    val libraryItems: List<AbsLibraryItem> = emptyList(),
)

@Serializable
data class AbsAuthorSeries(
    val id: String? = null,
    val name: String? = null,
    val items: List<AbsLibraryItem> = emptyList(),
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
    val lastUpdate: Long? = null,
    val createdAt: Long? = null,
    val books: List<AbsLibraryItem> = emptyList(),
)

@Serializable
data class CollectionsResponse(
    val results: List<AbsCollection> = emptyList(),
)

@Serializable
data class AbsPlaylistItem(
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    val libraryItem: AbsLibraryItem? = null,
    val episode: AbsPodcastEpisode? = null,
)

@Serializable
data class AbsPlaylist(
    val id: String? = null,
    val name: String? = null,
    val libraryId: String? = null,
    val userId: String? = null,
    val description: String? = null,
    val lastUpdate: Long? = null,
    val createdAt: Long? = null,
    val items: List<AbsPlaylistItem> = emptyList(),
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
    val entities: List<JsonElement> = emptyList(),
    val total: Int? = null,
    val category: String? = null,
)

@Serializable
data class AbsSearchResultItem(
    val name: String? = null,
    val numBooks: Int? = null,
    // Genres and tags count their items here, narrators count books in numBooks.
    val numItems: Int? = null,
)

@Serializable
data class AbsSearchBookWrapper(
    val libraryItem: AbsLibraryItem? = null,
    val matchKey: String? = null,
    val matchText: String? = null,
) {
    val id: String? get() = libraryItem?.id
    val title: String? get() = libraryItem?.displayTitle
    val author: String? get() = libraryItem?.displayAuthor
}

@Serializable
data class AbsSearchPodcastWrapper(
    val libraryItem: AbsLibraryItem? = null,
    val matchKey: String? = null,
    val matchText: String? = null,
) {
    val id: String? get() = libraryItem?.id
    val title: String? get() = libraryItem?.displayTitle
    val author: String? get() = libraryItem?.displayAuthor
}

@Serializable
data class AbsSearchEpisodeWrapper(
    val libraryItem: AbsLibraryItem? = null,
    val libraryItemId: String? = null,
    val episode: AbsPodcastEpisode? = null,
)

@Serializable
data class AbsSearchSeriesWrapper(
    val series: AbsSeries? = null,
    val books: List<AbsLibraryItem> = emptyList(),
) {
    val id: String? get() = series?.id
    val name: String? get() = series?.name
    val numBooks: Int? get() = series?.numBooks ?: books.size.takeIf { it > 0 }
}

@Serializable
data class AbsSearchResponse(
    val book: List<AbsSearchBookWrapper> = emptyList(),
    val podcast: List<AbsSearchPodcastWrapper> = emptyList(),
    val series: List<AbsSearchSeriesWrapper> = emptyList(),
    val authors: List<AbsAuthor> = emptyList(),
    val narrators: List<AbsSearchResultItem> = emptyList(),
    val tags: List<AbsSearchResultItem> = emptyList(),
    val genres: List<AbsSearchResultItem> = emptyList(),
    val episodes: List<AbsSearchEpisodeWrapper> = emptyList(),
) {
    // Compat for existing screens that read .books/.podcasts
    val books: List<AbsSearchBookWrapper> get() = book
    val podcasts: List<AbsSearchPodcastWrapper> get() = podcast
}

// ---------------------------------------------------------------------------
// Playback, progress and bookmark requests
// ---------------------------------------------------------------------------

@Serializable
data class AbsDeviceInfo(
    val id: String? = null,
    val userId: String? = null,
    val deviceId: String? = null,
    val clientName: String? = null,
    val clientVersion: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
    val sdkVersion: Int? = null,
    val deviceName: String? = null,
)

@Serializable
data class PlayRequest(
    val deviceInfo: AbsDeviceInfo? = null,
    val forceDirectPlay: Boolean? = null,
    val forceTranscode: Boolean? = null,
    val supportedMimeTypes: List<String> = emptyList(),
    val mediaPlayer: String? = null,
)

@Serializable
data class AbsPlaybackSession(
    val id: String? = null,
    val userId: String? = null,
    val libraryId: String? = null,
    val libraryItemId: String? = null,
    val bookId: String? = null,
    val episodeId: String? = null,
    val mediaType: String? = null,
    val mediaMetadata: AbsBookMetadata? = null,
    val chapters: List<AbsChapter> = emptyList(),
    val displayTitle: String? = null,
    val displayAuthor: String? = null,
    val coverPath: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    val playMethod: Int? = null,
    val mediaPlayer: String? = null,
    val deviceInfo: JsonElement? = null,
    val serverVersion: String? = null,
    val date: String? = null,
    val dayOfWeek: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val timeListening: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val startTime: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val currentTime: Double? = null,
    val startedAt: Long? = null,
    val updatedAt: Long? = null,
    val audioTracks: List<AbsAudioTrack> = emptyList(),
    val libraryItem: AbsLibraryItem? = null,
)

@Serializable
data class SyncSessionRequest(
    @Serializable(with = FlexibleDoubleSerializer::class)
    val currentTime: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val timeListened: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
)

@Serializable
data class LocalSessionSyncRequest(
    val id: String? = null,
    val sessionId: String? = null,
    val libraryId: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    val mediaType: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val currentTime: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val startTime: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val timeListening: Double? = null,
    val startedAt: Long? = null,
    val updatedAt: Long? = null,
    /** Day of the listening, for the server's statistics: "2027-01-31" and "Sunday". */
    val date: String? = null,
    val dayOfWeek: String? = null,
    val displayTitle: String? = null,
    val displayAuthor: String? = null,
    val mediaMetadata: AbsBookMetadata? = null,
    val deviceInfo: AbsDeviceInfo? = null,
)

@Serializable
data class LocalSessionSyncResult(
    val id: String? = null,
    val success: Boolean? = null,
    val progressSynced: Boolean? = null,
    val error: String? = null,
)

@Serializable
data class LocalSessionSyncResponse(
    val results: List<LocalSessionSyncResult> = emptyList(),
)

@Serializable
data class BatchLocalSessionRequest(
    val sessions: List<LocalSessionSyncRequest> = emptyList(),
)

@Serializable
data class ProgressPatchRequest(
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    val progress: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val currentTime: Double? = null,
    val isFinished: Boolean? = null,
    val hideFromContinueListening: Boolean? = null,
    val finishedAt: Long? = null,
    val startedAt: Long? = null,
    // local-only convenience; server ignores unknown keys
    val ebookLocation: String? = null,
    val ebookProgress: Double? = null,
)

@Serializable
data class BookmarkRequest(
    @Serializable(with = FlexibleDoubleSerializer::class)
    val time: Double? = null,
    val title: String? = null,
)

// ---------------------------------------------------------------------------
// Listening stats and sessions
// ---------------------------------------------------------------------------

@Serializable
data class AbsListeningSession(
    val id: String? = null,
    val userId: String? = null,
    val libraryId: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    val mediaType: String? = null,
    val mediaMetadata: AbsBookMetadata? = null,
    val chapters: List<AbsChapter> = emptyList(),
    val displayTitle: String? = null,
    val displayAuthor: String? = null,
    val coverPath: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val duration: Double? = null,
    val playMethod: Int? = null,
    val mediaPlayer: String? = null,
    val deviceInfo: JsonElement? = null,
    val date: String? = null,
    val dayOfWeek: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val timeListening: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val startTime: Double? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val currentTime: Double? = null,
    val startedAt: Long? = null,
    val updatedAt: Long? = null,
)

@Serializable
data class AbsItemsListenedTo(
    val id: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val timeListening: Double? = null,
    val mediaMetadata: AbsBookMetadata? = null,
)

@Serializable
data class AbsListeningStats(
    @Serializable(with = FlexibleDoubleSerializer::class)
    val totalTime: Double? = null,
    val items: Map<String, AbsItemsListenedTo> = emptyMap(),
    val days: Map<String, Double> = emptyMap(),
    val dayOfWeek: Map<String, Double> = emptyMap(),
    @Serializable(with = FlexibleDoubleSerializer::class)
    val today: Double? = null,
    val recentSessions: List<AbsListeningSession> = emptyList(),
)

@Serializable
data class ListeningSessionsResponse(
    val total: Int? = null,
    val numPages: Int? = null,
    val page: Int? = null,
    val itemsPerPage: Int? = null,
    val sessions: List<AbsListeningSession> = emptyList(),
)

// ---------------------------------------------------------------------------
// Helpers and serializers
// ---------------------------------------------------------------------------

/** Reads numeric fields that may arrive as int or float (seconds). */
object FlexibleDoubleSerializer : KSerializer<Double> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleDouble", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double {
        if (decoder !is JsonDecoder) return decoder.decodeDouble()
        val element = decoder.decodeJsonElement()
        val primitive = element as? JsonPrimitive
            ?: throw SerializationException("Expected a numeric value, got $element")
        return primitive.content.toDoubleOrNull()
            ?: throw SerializationException("Invalid numeric value: ${primitive.content}")
    }

    override fun serialize(encoder: Encoder, value: Double) {
        if (value % 1.0 == 0.0) encoder.encodeLong(value.toLong()) else encoder.encodeDouble(value)
    }
}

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

/** Series metadata can be a list, a single object, or null. */
object SeriesRefListOrObjectSerializer : KSerializer<List<AbsSeriesRef>> {
    private val listSerializer = ListSerializer(AbsSeriesRef.serializer())
    override val descriptor: SerialDescriptor = listSerializer.descriptor

    override fun deserialize(decoder: Decoder): List<AbsSeriesRef> {
        if (decoder !is JsonDecoder) return decoder.decodeSerializableValue(listSerializer)
        val element = decoder.decodeJsonElement()
        return when (element) {
            is JsonNull -> emptyList()
            is JsonArray -> decoder.json.decodeFromJsonElement(listSerializer, element)
            is JsonObject -> listOf(decoder.json.decodeFromJsonElement(AbsSeriesRef.serializer(), element))
            is JsonPrimitive -> emptyList()
        }
    }

    override fun serialize(encoder: Encoder, value: List<AbsSeriesRef>) {
        encoder.encodeSerializableValue(listSerializer, value)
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

fun encodeBase64Url(value: String): String {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
}

val AbsLibraryItem.displayTitle: String?
    get() = media?.metadata?.title ?: recentEpisode?.title

val AbsLibraryItem.displayAuthor: String?
    get() {
        val metadata = media?.metadata
        return metadata?.authorName
            ?: metadata?.authors?.firstOrNull()?.name
            ?: metadata?.author
            ?: metadata?.narrators?.firstOrNull()
    }

val AbsLibraryItem.durationSeconds: Long
    get() {
        val media = this.media ?: return 0L
        val duration = media.duration
        if (duration != null) return duration.toLong()
        var total = 0.0
        for (episode in media.episodes) {
            total += episode.duration ?: 0.0
        }
        return total.toLong()
    }

val AbsLibraryItem.durationSecondsDouble: Double
    get() {
        val media = this.media ?: return 0.0
        val duration = media.duration
        if (duration != null) return duration
        var total = 0.0
        for (episode in media.episodes) {
            total += episode.duration ?: 0.0
        }
        return total
    }

val AbsLibraryItem.isPodcast: Boolean
    get() = (mediaType == "podcast") || (media?.episodes?.isNotEmpty() == true) || (media?.metadata?.author != null && mediaType != "book")

fun AbsLibraryItem.coverUrl(baseUrl: String, width: Int? = null): String? {
    val id = this.id ?: return null
    if (media?.coverPath.isNullOrBlank()) return null
    val base = baseUrl.trimEnd('/') + "/api/items/$id/cover"
    val params = buildList {
        val ts = updatedAt ?: addedAt
        if (ts != null) add("ts=$ts")
        if (width != null) add("width=$width")
    }
    return if (params.isEmpty()) base else base + "?" + params.joinToString("&")
}

fun AbsAuthor.imageUrl(baseUrl: String): String? {
    val id = this.id ?: return null
    if (imagePath.isNullOrBlank()) return null
    return baseUrl.trimEnd('/') + "/api/authors/$id/image?ts=${updatedAt ?: addedAt ?: 0L}"
}

fun AbsAuthor.displayName(): String = name?.takeIf { it.isNotBlank() } ?: "Unknown author"

fun AbsSeriesRef.displayLabel(): String {
    val base = name.orEmpty()
    val seq = sequence?.takeIf { it.isNotBlank() }
    return if (seq != null) "$base #$seq" else base
}
