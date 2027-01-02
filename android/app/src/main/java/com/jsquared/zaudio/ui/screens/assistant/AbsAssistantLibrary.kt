package com.jsquared.zaudio.ui.screens.assistant

import com.jsquared.zaudio.assistant.BookInfo
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.coverUrl
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The books of the chosen library, read once and again after a change. */
class AbsAssistantLibrary(
    private val api: () -> AbsApiClient,
    private val baseUrl: () -> String,
    private val libraryId: () -> String?,
) : AssistantLibrary {
    private val lock = Mutex()
    private var items: List<AbsLibraryItem>? = null

    override suspend fun books(): List<BookInfo> {
        val read = lock.withLock { items ?: readAll().also { items = it } }
        val progress = api().getMe().mediaProgress.filter { it.episodeId == null }.associateBy { it.libraryItemId }
        return read.mapNotNull { bookInfo(it, progress[it.id]) }
    }

    override suspend fun setTitle(id: String, title: String) =
        change(id, buildJsonObject { putJsonObject("metadata") { put("title", title) } }.toString())

    override suspend fun setGenres(id: String, genres: List<String>) =
        change(
            id,
            buildJsonObject {
                putJsonObject("metadata") { put("genres", JsonArray(genres.map(::JsonPrimitive))) }
            }.toString(),
        )

    override fun coverUrl(id: String): String = "${baseUrl()}/api/items/$id/cover"

    private suspend fun change(id: String, body: String) {
        api().updateMediaMetadata(id, body)
        lock.withLock { items = null }
    }

    private suspend fun readAll(): List<AbsLibraryItem> {
        val library = libraryId() ?: return emptyList()
        // Without a limit the server gives every item at once.
        return api().getLibraryItems(libraryId = library, limit = 0, page = 0).results
    }
}

/** Null for a podcast: the assistant works with books only. */
internal fun bookInfo(item: AbsLibraryItem, progress: AbsMediaProgress?): BookInfo? {
    val id = item.id ?: return null
    val media = item.media ?: return null
    if (item.mediaType == "podcast") return null
    val metadata = media.metadata
    // A short answer has "Tidewalkers #2" and a long one has a list.
    val named = metadata?.series?.firstOrNull()
    val short = metadata?.seriesName.orEmpty()
    return BookInfo(
        id = id,
        title = metadata?.title.orEmpty(),
        subtitle = metadata?.subtitle,
        authors = metadata?.authors?.mapNotNull { it.name }?.ifEmpty { null }
            ?: metadata?.authorName.orEmpty().split(", ").filter { it.isNotBlank() },
        series = named?.name ?: short.substringBeforeLast(" #").ifBlank { null },
        sequence = (named?.sequence ?: short.substringAfterLast(" #", "")).toDoubleOrNull(),
        genres = metadata?.genres.orEmpty(),
        description = metadata?.description.orEmpty(),
        year = metadata?.publishedYear?.toIntOrNull(),
        durationSeconds = (media.duration ?: 0.0).toLong(),
        progress = progress?.progress ?: 0.0,
        finished = progress?.isFinished == true,
        addedAtEpochMs = item.addedAt,
        updatedAtEpochMs = item.updatedAt,
        hasCover = media.coverPath != null,
        narrators = metadata?.narratorName.orEmpty().split(", ").filter { it.isNotBlank() },
    )
}
