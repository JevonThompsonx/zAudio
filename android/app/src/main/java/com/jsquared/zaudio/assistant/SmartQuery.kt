package com.jsquared.zaudio.assistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale
import java.util.regex.Pattern

private const val SHORT_HOURS = 6.0
private const val LONG_HOURS = 15.0

private val APOSTROPHES = Regex("['’]")

/** Words that say nothing about which book is wanted. */
private val FILLER = setOf(
    "a", "an", "and", "am", "any", "are", "audiobook", "audiobooks", "book",
    "books", "by", "can", "do", "find", "for", "from", "give", "have", "haven",
    "i", "im", "in", "is", "it", "listen", "me", "my", "new", "not", "novel",
    "of", "on", "one", "or", "please", "read", "show", "some", "something",
    "story", "that", "the", "to", "want", "what", "with", "yet", "you",
)

/** A word to look for at the start of words. */
private class Word(word: String) {
    // "dragons" finds "dragon", and "war" does not find "toward".
    val stem: String =
        if (word.length > 3 && word.endsWith("s") && !word.endsWith("ss")) {
            word.substring(0, word.length - 1)
        } else {
            word
        }

    private val start =
        Regex("(^|[^\\p{L}\\p{N}])" + Pattern.quote(stem))

    /** Most texts do not have the letters at all, which is quick to see. */
    fun isIn(text: String): Boolean = text.contains(stem) && start.containsMatchIn(text)
}

/** The texts of a book as they are searched, each made once when needed. */
private class BookText(book: BookInfo) {
    val title = plain(book.title)
    val author = plain(book.author)
    val series = plain(book.series ?: "")
    val narrator = plain(book.narrator)
    val description = plain(book.description)
    val genres = book.genres.map { plain(it) }

    fun inTitle(word: Word): Boolean = word.isIn(title)

    fun weight(word: Word): Int = when {
        word.isIn(title) -> 4
        word.isIn(author) || word.isIn(series) -> 3
        word.isIn(narrator) -> 2
        word.isIn(description) || genres.any { word.isIn(it) } -> 1
        else -> 0
    }

    companion object {
        fun plain(text: String): String {
            val low = text.lowercase(Locale.ROOT)
            return if (low.contains("'") || low.contains("’")) {
                low.replace(APOSTROPHES, "")
            } else {
                low
            }
        }
    }
}

/** What a sentence asks for. Code does the filtering; a model may only read it. */
data class SmartQuery(
    val genres: List<String> = emptyList(),
    val state: ReadState? = null,
    val notFinished: Boolean = false,
    val minHours: Double? = null,
    val maxHours: Double? = null,
    val words: List<String> = emptyList(),
) {
    /** Length and state are not asked for again when words are dropped. */
    fun withoutWords(): SmartQuery = copy(words = emptyList())

    fun matches(book: BookInfo): Boolean =
        fits(book) && weigh(BookText(book), words.map { Word(it) }) > 0

    /** Everything except the words. */
    private fun fits(book: BookInfo): Boolean {
        val hours = book.durationHours
        if (state != null && book.state != state) return false
        if (notFinished && book.state == ReadState.FINISHED) return false
        if (minHours != null && hours < minHours) return false
        if (maxHours != null && hours > maxHours) return false
        if (genres.isNotEmpty() &&
            genres.none { wanted ->
                book.genres.any { it.equals(wanted, ignoreCase = true) }
            }
        ) {
            return false
        }
        return true
    }

    /** Books that fit, those that have the words in their title first. */
    fun search(books: List<BookInfo>): List<BookInfo> {
        val wanted = words.map { Word(it) }
        val scored = ArrayList<Pair<BookInfo, Int>>()
        for (book in books) {
            if (!fits(book)) continue
            val weight = weigh(BookText(book), wanted)
            if (weight > 0) scored += book to weight
        }
        return scored.sortedWith { a, b ->
            val better = b.second.compareTo(a.second)
            if (better != 0) better else a.first.title.compareTo(b.first.title)
        }.map { it.first }
    }

    companion object {
        /** The weights of all words together, or 0 when one is missing. */
        private fun weigh(book: BookText, words: List<Word>): Int {
            if (words.isEmpty()) return 1
            var sum = 0
            for (word in words) {
                val weight = book.weight(word)
                if (weight == 0) return 0
                sum += weight
            }
            return sum
        }

        private val MAX_HOURS =
            Regex("""\b(?:under|less than|below|at most) (\d+) ?(?:hours?|hrs?|h)\b""")
        private val MIN_HOURS =
            Regex("""\b(?:over|more than|above|at least) (\d+) ?(?:hours?|hrs?|h)\b""")

        fun parse(input: String, genres: List<String>): SmartQuery {
            var text = " ${input.lowercase(Locale.ROOT).replace(APOSTROPHES, "")} "

            fun take(pattern: String): Boolean {
                val found = Regex(pattern)
                if (!found.containsMatchIn(text)) return false
                text = found.replace(text, " ")
                return true
            }

            fun hours(pattern: Regex): Double? {
                val match = pattern.find(text) ?: return null
                text = text.replaceFirst(match.value, " ")
                return match.groupValues[1].toDouble()
            }

            var maxHours = hours(MAX_HOURS)
            var minHours = hours(MIN_HOURS)
            if (take("""\bshort\b""")) maxHours = maxHours ?: SHORT_HOURS
            if (take("""\blong\b""")) minHours = minHours ?: LONG_HOURS

            val state: ReadState?
            val notFinished = take("""\b(?:not|havent|never) (?:yet )?finished\b""")
            state = when {
                take(
                    """\b(?:not|havent|never) (?:yet )?(?:started|read|listened|heard|tried|touched)(?: to)?\b""",
                ) ||
                    take("""\bunread\b""") ||
                    take("""\bnew to me\b""") -> ReadState.NOT_STARTED

                take("""\b(?:in the middle of|in progress|started)\b""") ->
                    ReadState.IN_PROGRESS

                take("""\bfinished\b""") -> ReadState.FINISHED
                else -> null
            }

            val wantedGenres = mutableListOf<String>()
            // "Science Fiction" before "Fiction", which is a part of it.
            for (genre in genres.sortedByDescending { it.length }) {
                val pattern = "\\b" + Pattern.quote(genre.lowercase(Locale.ROOT)) + "\\b"
                if (take(pattern)) wantedGenres += genre
            }

            return SmartQuery(
                genres = wantedGenres,
                state = state,
                notFinished = notFinished,
                minHours = minHours,
                maxHours = maxHours,
                words = splitWords(text),
            )
        }

        private fun splitWords(text: String): List<String> =
            text.split(Regex("""[^\p{L}\p{N}]+"""))
                .filter { it.length > 1 && it !in FILLER }

        /** Books with all words of [input] in their title, when it has at least two. */
        fun titled(input: String, books: List<BookInfo>): List<BookInfo> {
            val words = splitWords(input.lowercase(Locale.ROOT).replace(APOSTROPHES, ""))
            if (words.size < 2) return emptyList()
            val wanted = words.map { Word(it) }
            return books.filter { book ->
                val text = BookText(book)
                wanted.all { text.inTitle(it) }
            }
        }

        /**
         * Length and state are not asked for: a small model gets those wrong, and
         * [parse] knows the ways to say them.
         */
        fun prompt(input: String, genres: List<String>): AiPrompt = AiPrompt(
            "Sort the wish of an audiobook listener into JSON: " +
                "{\"genres\":[],\"words\":[]}. genres: only from this list, those that suit " +
                "the wish: ${genreList(genres)}. words: names or subjects copied from the " +
                "wish, without the genres. Answer with JSON only.",
            cut(input, 300),
        )

        /**
         * Reads a model's answer. Values that are not in [genres] or [input] are
         * dropped, so a model cannot make up what was asked. Null when it adds
         * nothing to search with.
         */
        fun fromModel(
            answer: String,
            input: String,
            genres: List<String>,
        ): SmartQuery? {
            val json = jsonIn(answer) ?: return null
            val plain = parse(input, genres)

            val named = HashSet<String>()
            named.addAll(jsonStrings(json["genres"]))
            named.addAll(plain.genres.map { it.lowercase(Locale.ROOT) })

            val query = SmartQuery(
                genres = genres.filter { it.lowercase(Locale.ROOT) in named },
                state = plain.state,
                notFinished = plain.notFinished,
                minHours = plain.minHours,
                maxHours = plain.maxHours,
                words = jsonStrings(json["words"]).flatMap { word ->
                    word.replace(APOSTROPHES, "")
                        .split(" ")
                        .filter { it in plain.words }
                },
            )
            return if (query.genres.isEmpty() && query.words.isEmpty()) null else query
        }

        private fun jsonStrings(element: JsonElement?): List<String> {
            val array = element as? JsonArray ?: return emptyList()
            return array.mapNotNull { item ->
                val primitive = item as? JsonPrimitive ?: return@mapNotNull null
                if (!primitive.isString) null else primitive.content.lowercase(Locale.ROOT).trim()
            }
        }
    }
}
