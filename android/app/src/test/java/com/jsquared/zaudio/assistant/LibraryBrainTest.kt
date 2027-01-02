package com.jsquared.zaudio.assistant

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBrainTest {
    private val genres = listOf("Fantasy", "Science Fiction", "History")

    private fun book(
        id: String,
        title: String? = null,
        author: String = "Ann",
        series: String? = null,
        sequence: Double? = null,
        genres: List<String> = listOf("Fantasy"),
        hours: Int = 10,
        state: ReadState = ReadState.NOT_STARTED,
        hasCover: Boolean = true,
        description: String = "About a thing.",
    ): BookInfo = BookInfo(
        id = id,
        title = title ?: id,
        authors = listOf(author),
        series = series,
        sequence = sequence,
        genres = genres,
        description = description,
        durationSeconds = hours * 3600L,
        hasCover = hasCover,
        finished = state == ReadState.FINISHED,
        progress = if (state == ReadState.IN_PROGRESS) 0.5 else 0.0,
    )

    private fun ids(books: List<BookInfo>): List<String> = books.map { it.id }

    private fun ask(text: String, library: List<BookInfo>): List<String> =
        ids(library.filter { SmartQuery.parse(text, genres).matches(it) })

    @Test
    fun `length, genre and state combine`() {
        val books = listOf(
            book("short", hours = 4),
            book("long", hours = 30),
            book("started", hours = 4, state = ReadState.IN_PROGRESS),
            book("space", hours = 4, genres = listOf("Science Fiction")),
            book("dragons", hours = 4, title = "The Dragon Road"),
        )
        assertEquals(listOf("short", "dragons"), ask("a short fantasy I have not started", books))
    }

    @Test
    fun `hours are read as given`() {
        val books = listOf(
            book("short", hours = 4),
            book("long", hours = 30),
            book("space", hours = 4, genres = listOf("Science Fiction")),
        )
        assertEquals(listOf("long"), ask("over 20 hours", books))
        assertEquals(listOf("space"), ask("under 5 hours science fiction", books))
    }

    @Test
    fun `other words must appear in the book`() {
        val books = listOf(book("dragons", hours = 4, title = "The Dragon Road"))
        assertEquals(listOf("dragons"), ask("something with a dragon", books))
    }

    @Test
    fun `started books`() {
        val books = listOf(
            book("started", hours = 4, state = ReadState.IN_PROGRESS),
            book("fresh", hours = 4),
        )
        assertEquals(listOf("started"), ask("what am I in the middle of", books))
    }

    @Test
    fun `a model answer is kept only where it names known values`() {
        val query = SmartQuery.fromModel(
            "```json\n{\"genres\":[\"history\",\"Cooking\"],\"state\":\"finished\", " +
                "\"max_hours\":99,\"words\":[\"rome\"]}\n```",
            input = "that roman history one I finished",
            genres = genres,
        )!!

        assertEquals(listOf("History"), query.genres)
        assertEquals(ReadState.FINISHED, query.state)
        // 99 was never said.
        assertNull(query.maxHours)
        // Neither was "rome".
        assertTrue(query.words.isEmpty())
    }

    @Test
    fun `a word starts where a word starts, and plurals are found`() {
        val books = listOf(book("dragons", title = "The Dragon Road"))
        assertEquals(listOf("dragons"), ask("dragons", books))
        assertEquals(emptyList<String>(), ask("ragon", books))
    }

    @Test
    fun `a long genre is not read as the short one inside it`() {
        val query = SmartQuery.parse(
            "science fiction",
            listOf("Fiction", "Science Fiction"),
        )
        assertEquals(listOf("Science Fiction"), query.genres)
        assertTrue(query.words.isEmpty())
    }

    @Test
    fun `not finished is not the same as finished`() {
        val shelf = listOf(
            book("new"),
            book("half", state = ReadState.IN_PROGRESS),
            book("done", state = ReadState.FINISHED),
        )
        val query = SmartQuery.parse("books I have not finished", genres)
        assertEquals(listOf("half", "new"), ids(query.search(shelf)))
    }

    @Test
    fun `a title with short in it is found whatever its length`() {
        val shelf = listOf(
            book("1", title = "A Short History of Nearly Everything", hours = 18),
            book("2", hours = 2),
        )
        assertEquals(listOf("1"), ids(answerWithRules("a short history", shelf).books))
        assertEquals(listOf("2"), ids(answerWithRules("short", shelf).books))
    }

    @Test
    fun `a title that has the word comes before a description`() {
        val found = SmartQuery.parse("rome", genres).search(
            listOf(
                book("a", description = "Set in Rome."),
                book("b", title = "Rome"),
            ),
        )
        assertEquals(listOf("b", "a"), ids(found))
    }

    @Test
    fun `a model that adds nothing is no answer, not every book`() {
        for (empty in listOf("{}", "{\"genres\":[],\"words\":[\"the moon\"]}")) {
            assertNull(
                SmartQuery.fromModel(empty, input = "something nice", genres = genres),
            )
        }
    }

    @Test
    fun `the prompt fits the small model, however many genres there are`() {
        val prompt = SmartQuery.prompt(
            "wish ".repeat(200),
            List(500) { "Genre number $it" },
        )
        assertTrue(prompt.system.length + prompt.user.length < 2400)
    }

    @Test
    fun `an answer that is not JSON is no answer`() {
        assertNull(SmartQuery.fromModel("sure!", input = "x", genres = genres))
    }

    // ----- what next -----

    @Test
    fun `the next book of a series comes first, with its reason`() {
        val picks = whatNext(
            listOf(
                book("one", series = "Road", sequence = 1.0, state = ReadState.FINISHED),
                book("three", series = "Road", sequence = 3.0),
                book("two", series = "Road", sequence = 2.0),
                book("other", author = "Bo", genres = listOf("History")),
            ),
        )

        assertEquals("two", picks.first().book.id)
        assertEquals(PickReason.NEXT_IN_SERIES, picks.first().reason)
        assertEquals("Road", picks.first().detail)
        assertTrue("other" !in ids(picks.map { it.book }))
    }

    @Test
    fun `the one after the last finished, not one skipped long ago`() {
        val picks = whatNext(
            listOf(
                book("one", series = "Road", sequence = 1.0),
                book("two", series = "Road", sequence = 2.0, state = ReadState.FINISHED),
                book("three", series = "Road", sequence = 3.0),
            ),
        )
        assertEquals(listOf("three"), ids(picks.map { it.book }))
    }

    @Test
    fun `a series that is being heard waits`() {
        val picks = whatNext(
            listOf(
                book("one", series = "Road", sequence = 1.0, state = ReadState.FINISHED),
                book("two", series = "Road", sequence = 2.0, state = ReadState.IN_PROGRESS),
                book("three", series = "Road", sequence = 3.0),
            ),
        )
        assertTrue(picks.isEmpty())
    }

    @Test
    fun `same author beats same genre`() {
        val picks = whatNext(
            listOf(
                book("read", state = ReadState.FINISHED),
                book("genre", author = "Bo"),
                book("author", genres = listOf("History")),
            ),
        )
        assertEquals(listOf("author", "genre"), ids(picks.map { it.book }))
    }

    @Test
    fun `nothing finished means nothing to suggest`() {
        assertTrue(whatNext(listOf(book("a"))).isEmpty())
    }

    // ----- cleanup -----

    @Test
    fun `a file name is tidied, a clean title is left alone`() {
        assertEquals("The Dragon Road", tidyTitle("01 - The_Dragon_Road (Unabridged)"))
        assertNull(tidyTitle("The Dragon Road"))
        assertNull(tidyTitle("1984"))
        assertNull(tidyTitle("11.22.63"))
        assertNull(tidyTitle("2001 - A Space Odyssey"))
    }

    @Test
    fun `only the titles that were changed can be undone`() = runBlocking {
        val sent = mutableListOf<String>()
        val done = renameAll(
            listOf(
                Rename("1", "a_b", "a b"),
                Rename("2", "c_d", "c d"),
            ),
        ) { id, title ->
            if (id == "2") throw RuntimeException("offline")
            sent += title
        }
        assertEquals(listOf("a b"), sent)
        assertEquals(Rename("1", "a b", "a_b"), done.single().undone)
    }

    @Test
    fun `the same title and author twice is a duplicate`() {
        val groups = findDuplicates(
            listOf(
                book("1", title = "01 - The_Road (Unabridged)"),
                book("2", title = "The Road"),
                book("3", title = "The Road", author = "Bo"),
            ),
        )
        assertEquals(listOf("1", "2"), ids(groups.single()))
    }

    @Test
    fun `a suggested genre must be one the library has`() {
        assertEquals(listOf("History"), genresFrom("{\"genres\":[\"history\",\"Cooking\"]}", genres))
        assertNull(genresFrom("{\"genres\":[\"Cooking\"]}", genres))
    }

    @Test
    fun `books with something missing are listed with what`() {
        val issues = findIssues(
            listOf(
                book("fine"),
                book(
                    "bare",
                    author = "",
                    hasCover = false,
                    description = "",
                    genres = emptyList(),
                ),
            ),
        )
        assertEquals("bare", issues.single().book.id)
        assertEquals(Missing.entries, issues.single().missing)
    }
}
