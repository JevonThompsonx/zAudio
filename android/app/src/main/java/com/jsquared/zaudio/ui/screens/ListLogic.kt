package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsAuthor
import com.jsquared.zaudio.data.api.AbsCollection
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPlaylist
import com.jsquared.zaudio.data.api.AbsPlaylistItem
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.playback.QueueEntry

/** Sorts series books by sequence number, then title. Missing sequences go last. */
internal fun sortSeriesBooks(books: List<AbsLibraryItem>, seriesId: String): List<AbsLibraryItem> =
    books.sortedWith(
        compareBy<AbsLibraryItem>(
            { sequenceForSeries(it, seriesId) ?: Double.MAX_VALUE },
            { it.displayTitle.orEmpty().lowercase() },
        ),
    )

internal fun sequenceForSeries(item: AbsLibraryItem, seriesId: String): Double? =
    rawSequenceForSeries(item, seriesId)?.toDoubleOrNull()

/** The sequence as the server wrote it, such as "2" or "1.5". Null when the book has none. */
internal fun rawSequenceForSeries(item: AbsLibraryItem, seriesId: String): String? {
    val raw = item.seriesSequence
        ?: item.media?.metadata?.series?.firstOrNull { it.id == seriesId }?.sequence
    return raw?.trim()?.takeIf { it.isNotEmpty() }
}

/** Sets each book's sequence text for this series, so the row can show "Book 2". */
internal fun withSeriesSequence(books: List<AbsLibraryItem>, seriesId: String): List<AbsLibraryItem> =
    books.map { it.copy(seriesSequence = rawSequenceForSeries(it, seriesId)) }

/**
 * Copies the person's progress onto each book. The items endpoints do not send it,
 * so it comes from the account's own progress list. Episode rows are ignored.
 */
internal fun withUserProgress(items: List<AbsLibraryItem>, progress: List<AbsMediaProgress>): List<AbsLibraryItem> {
    val byItem = progress.filter { it.episodeId == null }.associateBy { it.libraryItemId }
    return items.map { item ->
        item.copy(userMediaProgress = item.id?.let(byItem::get) ?: item.userMediaProgress)
    }
}

/** First book in series order that is not finished. */
internal fun firstUnfinishedSeriesBook(books: List<AbsLibraryItem>, seriesId: String): AbsLibraryItem? {
    val ordered = sortSeriesBooks(books, seriesId)
    return ordered.firstOrNull { !it.isBookFinished() } ?: ordered.firstOrNull()
}

internal fun AbsLibraryItem.isBookFinished(): Boolean {
    val progress = userMediaProgress ?: return false
    return progress.isFinished == true || (progress.progress ?: 0.0) >= 0.999
}

/** Author sort modes for the list screen. */
internal enum class AuthorSort(val label: String) {
    NAME("Name"),
    COUNT("Book count"),
}

internal fun sortAuthorsByName(authors: List<AbsAuthor>): List<AbsAuthor> =
    authors.sortedWith(compareBy({ it.name.orEmpty().lowercase() }, { it.id.orEmpty() }))

internal fun sortAuthorsByCount(authors: List<AbsAuthor>): List<AbsAuthor> =
    authors.sortedWith(compareByDescending<AbsAuthor> { it.numBooks ?: 0 }
        .thenBy { it.name.orEmpty().lowercase() }
        .thenBy { it.id.orEmpty() })

internal fun moveIndex(size: Int, from: Int, delta: Int): Int? {
    val to = from + delta
    if (from !in 0 until size || to !in 0 until size) return null
    return to
}

internal fun <T> moveItem(items: List<T>, from: Int, to: Int): List<T> {
    if (from !in items.indices || to !in items.indices || from == to) return items
    val copy = items.toMutableList()
    val item = copy.removeAt(from)
    copy.add(to, item)
    return copy
}

internal fun collectionBookIds(collection: AbsCollection): List<String> =
    collection.books.mapNotNull { it.id }

internal fun playlistItemsPayload(playlist: AbsPlaylist): List<AbsPlaylistItem> =
    playlist.items.map { AbsPlaylistItem(libraryItemId = it.libraryItemId, episodeId = it.episodeId) }

internal fun collectionItemCountLabel(count: Int): String =
    "$count ${if (count == 1) "book" else "books"}"

internal fun playlistItemCountLabel(count: Int): String =
    "$count ${if (count == 1) "item" else "items"}"

internal fun authorBookCountLabel(count: Int?): String {
    val n = count ?: 0
    return "$n ${if (n == 1) "book" else "books"}"
}

internal fun isEpisodePlaylistItem(item: AbsPlaylistItem): Boolean = !item.episodeId.isNullOrBlank()

internal fun playlistEntryTitle(item: AbsPlaylistItem): String {
    val episodeTitle = item.episode?.title?.takeIf { it.isNotBlank() }
    val bookTitle = item.libraryItem?.displayTitle?.takeIf { it.isNotBlank() }
    return when {
        episodeTitle != null && bookTitle != null -> "$episodeTitle — $bookTitle"
        episodeTitle != null -> episodeTitle
        bookTitle != null -> bookTitle
        else -> "Unknown item"
    }
}

internal fun playlistEntrySubtitle(item: AbsPlaylistItem): String {
    val author = item.libraryItem?.displayAuthor?.takeIf { it.isNotBlank() }
    return when {
        isEpisodePlaylistItem(item) && author != null -> "Podcast episode • $author"
        isEpisodePlaylistItem(item) -> "Podcast episode"
        author != null -> author
        else -> "Book"
    }
}

/** The person's progress for one playlist row: a book row or one episode. */
internal fun playlistEntryProgress(item: AbsPlaylistItem, progress: List<AbsMediaProgress>): AbsMediaProgress? =
    progress.firstOrNull { it.libraryItemId == item.libraryItemId && it.episodeId == item.episodeId }

/** Queue entries for "Play all", in playlist order. Rows without an item id are skipped. */
internal fun playlistQueueEntries(items: List<AbsPlaylistItem>, baseUrl: String?): List<QueueEntry> =
    items.mapNotNull { entry ->
        val itemId = entry.libraryItemId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        QueueEntry(
            itemId = itemId,
            episodeId = entry.episodeId?.takeIf { it.isNotBlank() },
            title = playlistEntryTitle(entry),
            author = entry.libraryItem?.displayAuthor.orEmpty(),
            coverUrl = entry.libraryItem?.let { coverUrlFor(it, baseUrl) },
        )
    }
