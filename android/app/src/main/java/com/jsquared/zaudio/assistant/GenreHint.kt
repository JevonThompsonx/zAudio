package com.jsquared.zaudio.assistant

/** Asks which of the library's own genres fit a book that has none. */
fun genrePrompt(book: BookInfo, genres: List<String>): AiPrompt = AiPrompt(
    "Pick the one to three genres that fit the book. Choose only from this " +
        "list: ${genreList(genres)}. Answer with JSON only: {\"genres\":[]}",
    "Title: ${cut(book.title, 150)}\nAuthor: ${cut(book.author, 100)}\n" +
        "About: ${cut(book.description, 600)}",
)

/**
 * Genres that the library already has; anything else the model says is dropped.
 * Null when nothing is left.
 */
fun genresFrom(answer: String, genres: List<String>): List<String>? {
    val said = jsonIn(answer)?.get("genres") as? kotlinx.serialization.json.JsonArray
        ?: return null
    val named = said.mapNotNull { element ->
        val primitive = element as? kotlinx.serialization.json.JsonPrimitive
        if (primitive == null || !primitive.isString) null
        else primitive.content.lowercase()
    }.toSet()
    val known = genres.filter { it.lowercase() in named }
    return if (known.isEmpty()) null else known.take(3)
}
