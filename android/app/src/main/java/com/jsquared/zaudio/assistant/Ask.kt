package com.jsquared.zaudio.assistant

data class AskAnswer(
    val books: List<BookInfo>,
    /** Nothing fitted every word, so these only fit the genre and the rest. */
    val closest: Boolean = false,
    /** The model that helped to read the wish, or null for plain rules. */
    val tier: AiTier? = null,
    /** Why no model could help, when one was asked. */
    val failure: String? = null,
)

/** What plain rules make of a wish. */
fun answerWithRules(input: String, books: List<BookInfo>): AskAnswer {
    // "A Short History" is a title, not a wish for something short.
    val titled = SmartQuery.titled(input, books)
    if (titled.isNotEmpty()) return AskAnswer(titled)
    return answerWith(SmartQuery.parse(input, genresByCount(books)), books)
}

fun answerWith(query: SmartQuery, books: List<BookInfo>): AskAnswer {
    val found = query.search(books)
    if (found.isNotEmpty() || query.words.isEmpty() || query.genres.isEmpty()) {
        return AskAnswer(found)
    }
    return AskAnswer(query.withoutWords().search(books), closest = true)
}

/** The library's genres, the most used first, so that a cut list keeps those. */
fun genresByCount(books: List<BookInfo>): List<String> {
    val counts = LinkedHashMap<String, Int>()
    for (genre in books.flatMap { it.genres }) {
        counts[genre] = (counts[genre] ?: 0) + 1
    }
    return counts.keys.sortedWith { a, b ->
        val more = (counts[b] ?: 0).compareTo(counts[a] ?: 0)
        if (more != 0) more else a.compareTo(b)
    }
}

/** Lets a model read the wish, then searches by rules. Without one the rules stand. */
suspend fun askModel(input: String, books: List<BookInfo>, reader: AiReader): AskAnswer {
    val genres = genresByCount(books)
    val plain = SmartQuery.parse(input, genres)
    return try {
        val result = reader.read(
            SmartQuery.prompt(input, genres),
            { answer -> SmartQuery.fromModel(answer, input, genres) },
        )
        val answer = answerWith(result.value, books)
        AskAnswer(
            answer.books,
            // A word the model left out was still asked for.
            closest = answer.closest || !result.value.words.containsAll(plain.words),
            tier = result.tier,
        )
    } catch (e: TiersExhausted) {
        answerWithRules(input, books).copy(failure = if (e.nothingSetUp) null else e.message)
    }
}
