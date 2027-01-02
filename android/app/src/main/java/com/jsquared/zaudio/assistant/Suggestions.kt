package com.jsquared.zaudio.assistant

enum class PickReason { NEXT_IN_SERIES, SAME_AUTHOR, SAME_GENRE }

data class Pick(
    val book: BookInfo,
    val reason: PickReason,
    /** The series, author or genre behind the pick. */
    val detail: String,
)

/**
 * Unstarted books that follow from what was finished. No model: the reason shown
 * is the rule that picked the book.
 */
fun whatNext(books: List<BookInfo>, limit: Int = 20): List<Pick> {
    val finished = books.filter { it.state == ReadState.FINISHED }
    if (finished.isEmpty()) return emptyList()
    val unstarted = books.filter { it.state == ReadState.NOT_STARTED }
        .sortedBy { it.title }

    val picks = LinkedHashMap<String, Pick>()
    fun add(book: BookInfo, reason: PickReason, detail: String) {
        picks.putIfAbsent(book.id, Pick(book, reason, detail))
    }

    // Series grouped once.
    val bySeries = LinkedHashMap<String, MutableList<BookInfo>>()
    for (book in books) {
        val series = book.series
        if (series != null && book.sequence != null) {
            bySeries.getOrPut(series) { mutableListOf() }.add(book)
        }
    }

    val finishedSeries = LinkedHashSet<String>()
    for (book in finished) {
        book.series?.let { finishedSeries.add(it) }
    }
    for (series in finishedSeries) {
        val parts = bySeries[series] ?: emptyList()
        // In the middle of the series already: finishing that comes first.
        if (parts.any { it.state == ReadState.IN_PROGRESS }) continue
        val last = parts.filter { it.state == ReadState.FINISHED }
            .maxOfOrNull { it.sequence!! } ?: Double.NEGATIVE_INFINITY
        val left = parts.filter { it.state == ReadState.NOT_STARTED }
            .sortedBy { it.sequence }
        // The one after the last finished, or an earlier one that was left out.
        val next = left.firstOrNull { it.sequence!! > last } ?: left.firstOrNull()
        if (next != null) add(next, PickReason.NEXT_IN_SERIES, series)
    }

    // Later books of a series wait for the earlier ones.
    val waiting = unstarted.filter { it.series == null }

    val authors = finished.map { it.author }.filter { it.isNotEmpty() }.toSet()
    for (book in waiting) {
        if (book.author in authors) add(book, PickReason.SAME_AUTHOR, book.author)
    }

    val counts = LinkedHashMap<String, Int>()
    for (genre in finished.flatMap { it.genres }) {
        counts[genre] = (counts[genre] ?: 0) + 1
    }
    val liked = counts.keys.sortedWith { a, b ->
        (counts[b] ?: 0).compareTo(counts[a] ?: 0)
    }
    for (genre in liked) {
        for (book in waiting) {
            if (genre in book.genres) add(book, PickReason.SAME_GENRE, genre)
        }
    }

    return picks.values.take(limit)
}
