package com.jsquared.zaudio.assistant

import kotlinx.coroutines.CancellationException

enum class Missing { AUTHOR, COVER, DESCRIPTION, GENRES }

data class Issue(
    val book: BookInfo,
    val missing: List<Missing>,
    val betterTitle: String?,
)

/** A title before and after. */
data class Rename(val id: String, val from: String, val to: String) {
    val undone: Rename get() = copy(from = to, to = from)
}

private val UNABRIDGED = Regex("""\s*[(\[](un)?abridged[)\]]""", RegexOption.IGNORE_CASE)
private val TRACK_NUMBER = Regex("""^0\d*\s*[-.]\s*""")
private val WHITESPACE = Regex("""\s+""")
private val NON_LETTER_NUMBER = Regex("""[^\p{L}\p{N}]+""")

/**
 * A cleaner title, or null when the title looks fine. Only clear leftovers of
 * file names are removed, so that titles with numbers stay as they are.
 */
fun tidyTitle(title: String): String? {
    var better = UNABRIDGED.replace(title, "")
    if (better.contains('_')) better = better.replace("_", " ")
    // A track number starts with a zero: "01 - ".
    better = TRACK_NUMBER.replaceFirst(better, "")
    better = WHITESPACE.replace(better, " ").trim()
    return if (better.isEmpty() || better == title) null else better
}

fun findIssues(books: List<BookInfo>): List<Issue> {
    val issues = ArrayList<Issue>()
    for (book in books) {
        val missing = buildList {
            if (book.author.isEmpty()) add(Missing.AUTHOR)
            if (!book.hasCover) add(Missing.COVER)
            if (book.description.isEmpty()) add(Missing.DESCRIPTION)
            if (book.genres.isEmpty()) add(Missing.GENRES)
        }
        val better = tidyTitle(book.title)
        if (missing.isNotEmpty() || better != null) {
            issues += Issue(book, missing, better)
        }
    }
    return issues
}

/**
 * Changes titles one after the other and returns those that worked, so that
 * exactly these can be undone.
 */
suspend fun renameAll(
    renames: List<Rename>,
    change: suspend (id: String, title: String) -> Unit,
): List<Rename> {
    val done = ArrayList<Rename>()
    for (rename in renames) {
        try {
            change(rename.id, rename.to)
            done += rename
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The others may still work; the caller compares the numbers.
        }
    }
    return done
}

/** Books that are there more than once, by title and author. */
fun findDuplicates(books: List<BookInfo>): List<List<BookInfo>> {
    fun plain(text: String): String =
        text.lowercase().replace(NON_LETTER_NUMBER, "")

    val same = LinkedHashMap<String, MutableList<BookInfo>>()
    for (book in books) {
        val title = plain(tidyTitle(book.title) ?: book.title)
        if (title.isEmpty()) continue
        val key = "$title|${plain(book.author)}"
        same.getOrPut(key) { mutableListOf() }.add(book)
    }
    return same.values.filter { it.size > 1 }
}
