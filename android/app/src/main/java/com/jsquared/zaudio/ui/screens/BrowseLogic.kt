package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsJson
import com.jsquared.zaudio.data.api.AbsAuthor
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPersonalizedShelf
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.api.AbsSearchResponse
import com.jsquared.zaudio.data.api.AbsSeries
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.LibraryItemsResponse
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** Items per library page. The server numbers pages from 0. */
const val LIBRARY_PAGE_SIZE = 50

/** Sort keys understood by the Audiobookshelf items endpoint. */
enum class LibrarySort(val label: String, val apiKey: String, val defaultDesc: Boolean) {
    TITLE("Title", "media.metadata.title", false),
    AUTHOR("Author", "media.metadata.authorNameLF", false),
    ADDED("Added", "addedAt", true),
    DURATION("Duration", "media.duration", true),
    PROGRESS("Last listened", "progress", true),
    YEAR("Year", "media.metadata.publishedYear", true),
    ;

    /** The saved direction wins; without one, the sort's own default is used. */
    fun effectiveDesc(saved: Boolean?): Boolean = saved ?: defaultDesc
}

fun librarySortFromName(name: String?): LibrarySort =
    LibrarySort.entries.firstOrNull { it.name == name } ?: LibrarySort.TITLE

/** One choice in a library filter group. [group] "all" means no filter at all. */
data class FilterOption(
    val group: String,
    val value: String,
    val label: String,
) {
    /** Audiobookshelf filter text: `group.` plus base64 of the value. Null for "all". */
    fun apiFilter(): String? =
        if (group == "all") null else "$group.${base64(value)}"
}

/** A group of filter choices, such as all genres or all authors of the library. */
data class FilterGroup(
    val group: String,
    val label: String,
    val options: List<FilterOption>,
)

/** The filter the library shows: a group and a value inside it. "all" and blank mean none. */
data class FilterChoice(val group: String, val value: String) {
    val isAll: Boolean get() = group == "all"
}

fun filterChoiceFrom(group: String?, value: String?): FilterChoice =
    if (group.isNullOrBlank() || value.isNullOrBlank() || group == "all") {
        FilterChoice("all", "")
    } else {
        FilterChoice(group, value)
    }

private fun base64(value: String): String =
    java.util.Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

/** Progress choices, with "All" first. */
fun progressFilterGroup(): FilterGroup = FilterGroup(
    group = "progress",
    label = "Progress",
    options = listOf(
        FilterOption("all", "", "All"),
        FilterOption("progress", "not-started", "Not started"),
        FilterOption("progress", "in-progress", "In progress"),
        FilterOption("progress", "finished", "Finished"),
    ),
)

/**
 * Filter groups from `/api/libraries/:id/filterdata`. Genres, narrators, tags, languages and
 * publishers are plain strings; authors and series are `{id, name}` and filter by id.
 */
fun parseFilterData(json: JsonObject?): List<FilterGroup> {
    if (json == null) return emptyList()
    val groups = mutableListOf<FilterGroup>()

    fun readStrings(key: String, group: String, label: String) {
        val names = (json[key] as? JsonArray).orEmpty().mapNotNull { element ->
            (element as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        }
        if (names.isNotEmpty()) {
            groups += FilterGroup(group, label, names.map { FilterOption(group, it, it) })
        }
    }

    fun readById(key: String, group: String, label: String) {
        val options = (json[key] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: id
            FilterOption(group, id, name)
        }
        if (options.isNotEmpty()) groups += FilterGroup(group, label, options)
    }

    readStrings("genres", "genres", "Genre")
    readById("authors", "authors", "Author")
    readById("series", "series", "Series")
    readStrings("narrators", "narrators", "Narrator")
    readStrings("tags", "tags", "Tag")
    readStrings("languages", "languages", "Language")
    readStrings("publishers", "publishers", "Publisher")
    return groups
}

/** Paging state for the library list. [nextPage] is the page number to ask for next. */
data class LibraryPages(
    val items: List<AbsLibraryItem> = emptyList(),
    val total: Int? = null,
    val nextPage: Int = 0,
    val hasMore: Boolean = true,
) {
    /** Adds one answered page. Items already shown are not added again. */
    fun withPage(response: LibraryItemsResponse, page: Int): LibraryPages {
        val merged = mergePage(items, response.results)
        val total = response.total ?: this.total
        val more = when {
            response.results.isEmpty() -> false
            response.total != null -> (page + 1) * LIBRARY_PAGE_SIZE < response.total
            else -> response.results.size >= LIBRARY_PAGE_SIZE
        }
        return LibraryPages(items = merged, total = total, nextPage = page + 1, hasMore = more)
    }
}

fun mergePage(existing: List<AbsLibraryItem>, incoming: List<AbsLibraryItem>): List<AbsLibraryItem> {
    val known = existing.mapNotNullTo(HashSet()) { it.id }
    val fresh = incoming.filter { item -> item.id == null || known.add(item.id) }
    return existing + fresh
}

fun libraryCountLabel(count: Int, total: Int?): String {
    val safeTotal = total ?: count
    return when {
        safeTotal != count -> "$count of $safeTotal items"
        count == 1 -> "1 item"
        else -> "$count items"
    }
}

/**
 * Copies saved progress onto items. Episodes match by item and episode id; books by item id.
 * An item that has no saved progress keeps what it had.
 */
fun withProgress(items: List<AbsLibraryItem>, progress: List<AbsMediaProgress>): List<AbsLibraryItem> {
    if (progress.isEmpty()) return items
    val byKey = progress.associateBy { it.libraryItemId to it.episodeId }
    return items.map { item ->
        val episodeId = item.recentEpisode?.id
        val found = byKey[item.id to episodeId]
        if (found == null) item else item.copy(userMediaProgress = found)
    }
}

/** Runs [block] and keeps its failure as a value. Cancellation is passed on, never kept. */
suspend fun <T> callCatching(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

/** True when the server could not be reached at all. A server answer with an error code is not offline. */
fun isOfflineFailure(error: Throwable): Boolean = error is IOException && error !is ApiException

/** A message a person can read. Falls back when the error has no useful text. */
fun friendlyError(error: Throwable, fallback: String): String =
    if (isOfflineFailure(error)) {
        "Could not reach the server. Check the connection."
    } else {
        error.message?.takeIf { it.isNotBlank() } ?: fallback
    }

data class SearchUiResult(
    val books: List<SearchRow> = emptyList(),
    val podcasts: List<SearchRow> = emptyList(),
    val episodes: List<SearchRow> = emptyList(),
    val series: List<SearchRow> = emptyList(),
    val authors: List<SearchRow> = emptyList(),
    val narrators: List<SearchRow> = emptyList(),
    val tags: List<SearchRow> = emptyList(),
    val genres: List<SearchRow> = emptyList(),
) {
    fun isEmpty(): Boolean =
        books.isEmpty() && podcasts.isEmpty() && episodes.isEmpty() && series.isEmpty() &&
            authors.isEmpty() && narrators.isEmpty() && tags.isEmpty() && genres.isEmpty()
}

data class SearchRow(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val kind: SearchRowKind,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    val filterGroup: String? = null,
    val filterValue: String? = null,
)

enum class SearchRowKind { BOOK, PODCAST, EPISODE, SERIES, AUTHOR, NARRATOR, TAG, GENRE }

private fun countLabel(count: Int?, unit: String): String =
    count?.let { "$it $unit" }.orEmpty()

fun mapSearchResponse(response: AbsSearchResponse): SearchUiResult {
    val books = response.book.mapNotNull { wrapper ->
        val item = wrapper.libraryItem ?: return@mapNotNull null
        val id = item.id ?: return@mapNotNull null
        SearchRow(
            id = "book:$id",
            title = item.displayTitle ?: wrapper.matchText ?: "Untitled",
            subtitle = item.displayAuthor.orEmpty(),
            kind = SearchRowKind.BOOK,
            libraryItemId = id,
        )
    }
    val podcasts = response.podcast.mapNotNull { wrapper ->
        val item = wrapper.libraryItem ?: return@mapNotNull null
        val id = item.id ?: return@mapNotNull null
        SearchRow(
            id = "podcast:$id",
            title = item.displayTitle ?: wrapper.matchText ?: "Untitled",
            subtitle = item.displayAuthor.orEmpty(),
            kind = SearchRowKind.PODCAST,
            libraryItemId = id,
        )
    }
    // The server answers an episode hit with its podcast item, whose recentEpisode is the episode.
    val episodes = response.episodes.mapNotNull { wrapper ->
        val item = wrapper.libraryItem
        val itemId = item?.id ?: wrapper.libraryItemId ?: return@mapNotNull null
        val episode = wrapper.episode ?: item?.recentEpisode ?: return@mapNotNull null
        val episodeId = episode.id ?: return@mapNotNull null
        SearchRow(
            id = "episode:$itemId:$episodeId",
            title = episode.title?.takeIf { it.isNotBlank() } ?: "Episode",
            subtitle = item?.displayTitle.orEmpty(),
            kind = SearchRowKind.EPISODE,
            libraryItemId = itemId,
            episodeId = episodeId,
        )
    }
    val series = response.series.mapNotNull { wrapper ->
        val s = wrapper.series ?: return@mapNotNull null
        val id = s.id ?: return@mapNotNull null
        SearchRow(
            id = "series:$id",
            title = s.name ?: "Series",
            subtitle = wrapper.numBooks?.let { "$it books" }.orEmpty(),
            kind = SearchRowKind.SERIES,
            filterGroup = "series",
            filterValue = id,
        )
    }
    val authors = response.authors.mapNotNull { author ->
        val id = author.id ?: return@mapNotNull null
        SearchRow(
            id = "author:$id",
            title = author.name ?: "Author",
            subtitle = countLabel(author.numBooks, "books"),
            kind = SearchRowKind.AUTHOR,
            filterGroup = "authors",
            filterValue = id,
        )
    }
    val narrators = response.narrators.mapNotNull { item ->
        val name = item.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        SearchRow(
            id = "narrator:$name",
            title = name,
            subtitle = countLabel(item.numBooks, "books"),
            kind = SearchRowKind.NARRATOR,
            filterGroup = "narrators",
            filterValue = name,
        )
    }
    val tags = response.tags.mapNotNull { item ->
        val name = item.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        SearchRow(
            id = "tag:$name",
            title = name,
            subtitle = countLabel(item.numItems ?: item.numBooks, "items"),
            kind = SearchRowKind.TAG,
            filterGroup = "tags",
            filterValue = name,
        )
    }
    val genres = response.genres.mapNotNull { item ->
        val name = item.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        SearchRow(
            id = "genre:$name",
            title = name,
            subtitle = countLabel(item.numItems ?: item.numBooks, "items"),
            kind = SearchRowKind.GENRE,
            filterGroup = "genres",
            filterValue = name,
        )
    }
    return SearchUiResult(books, podcasts, episodes, series, authors, narrators, tags, genres)
}

/** One shelf of the home screen, decoded from the server. Only one of the lists is filled. */
data class HomeShelf(
    val id: String,
    val label: String,
    val type: String,
    val items: List<AbsLibraryItem> = emptyList(),
    val series: List<AbsSeries> = emptyList(),
    val authors: List<AbsAuthor> = emptyList(),
) {
    val isEmpty: Boolean get() = items.isEmpty() && series.isEmpty() && authors.isEmpty()
}

private val itemShelfTypes = setOf("book", "podcast", "episode")

/** Decodes one shelf. Null for a shelf type this app does not show, or when nothing decodes. */
fun homeShelfFrom(raw: AbsPersonalizedShelf): HomeShelf? {
    val id = raw.id ?: return null
    val label = raw.label ?: raw.labelStringKey ?: return null
    val type = raw.type ?: return null
    val shelf = HomeShelf(id = id, label = label, type = type)
    return when (type) {
        in itemShelfTypes -> {
            val items = raw.entities.mapNotNull { element ->
                runCatching { AbsJson.decodeFromJsonElement(AbsLibraryItem.serializer(), element) }.getOrNull()
            }
            shelf.copy(items = items).takeUnless { it.isEmpty }
        }
        "series" -> {
            val series = raw.entities.mapNotNull { element ->
                runCatching { AbsJson.decodeFromJsonElement(AbsSeries.serializer(), element) }.getOrNull()
            }
            shelf.copy(series = series).takeUnless { it.isEmpty }
        }
        "authors" -> {
            val authors = raw.entities.mapNotNull { element ->
                runCatching { AbsJson.decodeFromJsonElement(AbsAuthor.serializer(), element) }.getOrNull()
            }
            shelf.copy(authors = authors).takeUnless { it.isEmpty }
        }
        else -> null
    }
}

/**
 * Id of the progress row for one book or episode, or null when the account has none.
 * Remove from Continue listening needs this id, not the library item id.
 */
fun progressIdFor(progress: List<AbsMediaProgress>, itemId: String, episodeId: String?): String? =
    progress.firstOrNull { it.libraryItemId == itemId && it.episodeId == episodeId }?.id

/** Shelves that have a play button on each card. Episodes always do. */
fun showsPlayButton(shelfId: String, shelfType: String): Boolean =
    shelfType == "episode" || shelfId in setOf("continue-listening", "continue-series", "listen-again")

/** Shelves after one entry was taken out of a shelf. Shelves left empty are dropped. */
fun removeFromShelf(
    shelves: List<HomeShelf>,
    shelfId: String,
    itemId: String,
    episodeId: String?,
): List<HomeShelf> =
    shelves.map { shelf ->
        if (shelf.id != shelfId) {
            shelf
        } else {
            shelf.copy(
                items = shelf.items.filterNot { it.id == itemId && it.recentEpisode?.id == episodeId },
            )
        }
    }.filterNot { it.isEmpty }

private val shelfCacheSerializer = ListSerializer(AbsPersonalizedShelf.serializer())

/** Text kept on the phone, so Home can show the last shelves when the server cannot be reached. */
fun encodeShelvesForCache(raw: List<AbsPersonalizedShelf>): String =
    AbsJson.encodeToString(shelfCacheSerializer, raw)

/** Reads the cached shelves. A damaged cache gives an empty list, never an error. */
fun decodeShelvesFromCache(text: String?): List<AbsPersonalizedShelf> {
    if (text.isNullOrBlank()) return emptyList()
    return runCatching { AbsJson.decodeFromString(shelfCacheSerializer, text) }.getOrDefault(emptyList())
}

fun shelfCacheKey(accountId: String, libraryId: String): String = "home-shelves/$accountId/$libraryId"

/** Plain note shown when the server cannot be reached and saved data is on screen. */
const val OFFLINE_NOTE = "You are offline. Showing what is saved on this phone."

/** Items from the end of the list at which the next page starts to load. */
const val LIBRARY_PREFETCH_ITEMS = 12

/** True when the last visible item is close enough to the end of the loaded list. */
fun isNearEnd(lastVisibleIndex: Int?, totalCount: Int): Boolean =
    totalCount > 0 && (lastVisibleIndex ?: 0) >= totalCount - LIBRARY_PREFETCH_ITEMS

/** The next page loads only when the list is near its end and nothing else is in the way. */
fun shouldLoadNextPage(
    nearEnd: Boolean,
    loaded: Boolean,
    pages: LibraryPages,
    loadingMore: Boolean,
    failed: Boolean,
): Boolean = nearEnd && loaded && pages.hasMore && !loadingMore && !failed

/** Episodes per page of the latest-episodes list. */
const val EPISODE_PAGE_SIZE = 25

/** Adds a page of episodes. An episode already shown is not added again. */
fun mergeEpisodePage(
    existing: List<AbsPodcastEpisode>,
    incoming: List<AbsPodcastEpisode>,
): List<AbsPodcastEpisode> {
    val known = existing.mapNotNullTo(HashSet()) { episodeKey(it) }
    val fresh = incoming.filter { episode -> episodeKey(episode)?.let { known.add(it) } ?: true }
    return existing + fresh
}

private fun episodeKey(episode: AbsPodcastEpisode): String? =
    episode.id?.let { "${episode.libraryItemId.orEmpty()}:$it" }

/** The recent-episodes answer has no total. A full page means there may be another one. */
fun episodePageHasMore(received: Int, pageSize: Int = EPISODE_PAGE_SIZE): Boolean =
    received > 0 && received >= pageSize
