package com.jsquared.zaudio.ui.screens.assistant

import com.jsquared.zaudio.assistant.AiCancelled
import com.jsquared.zaudio.assistant.AiException
import com.jsquared.zaudio.assistant.AiPlace
import com.jsquared.zaudio.assistant.AiReader
import com.jsquared.zaudio.assistant.BookInfo
import com.jsquared.zaudio.assistant.FoundBook
import com.jsquared.zaudio.assistant.Service
import com.jsquared.zaudio.assistant.ZMedia
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantStateTest {

    @Test
    fun askWithoutModelGivesRulesAnswerAndNoError() = runTest {
        val library = FakeLibrary(
            listOf(
                book("1", "Dune", genres = listOf("Science Fiction")),
                book("2", "Pride and Prejudice", genres = listOf("Romance")),
            ),
        )
        val state = AssistantState(library, { AiReader(AiPlace.PHONE_ONLY, null) }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))

        state.ask("science fiction")
        advanceUntilIdle()

        val ui = state.ask.value
        assertFalse(ui.loading)
        assertNull(ui.error)
        assertEquals(listOf("1"), ui.answer?.books?.map { it.id })
        assertNull(ui.answer?.tier)
    }

    @Test
    fun failingModelKeepsRulesAnswerAndShowsFailure() = runTest {
        val library = FakeLibrary(
            listOf(
                book("1", "Dune", genres = listOf("Science Fiction")),
                book("2", "Pride and Prejudice", genres = listOf("Romance")),
            ),
        )
        val reader = AiReader(AiPlace.SERVER, server = FailingServer("Server is down"))
        val state = AssistantState(library, { reader }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))

        state.ask("science fiction")
        advanceUntilIdle()
        val rulesBooks = state.ask.value.answer?.books?.map { it.id }

        state.askModel("science fiction")
        advanceUntilIdle()

        val ui = state.ask.value
        assertFalse(ui.loading)
        assertNotNull(ui.error)
        assertEquals(rulesBooks, ui.answer?.books?.map { it.id })
    }

    @Test
    fun renamesThatFailAreCountedAndUndoTouchesOnlyThoseThatWorked() = runTest {
        val library = FakeLibrary(
            listOf(
                book("1", "01 - First Book"),
                book("2", "02 - Second Book"),
            ),
        ).apply {
            failSetTitleFor.add("2")
        }
        val state = AssistantState(library, { AiReader() }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))
        state.loadTidy()
        advanceUntilIdle()

        val renames = listOf(
            com.jsquared.zaudio.assistant.Rename("1", "01 - First Book", "First Book"),
            com.jsquared.zaudio.assistant.Rename("2", "02 - Second Book", "Second Book"),
        )
        state.renameSelected(renames)
        advanceUntilIdle()

        val afterRename = state.tidy.value
        assertEquals(1, afterRename.renamed?.done?.size)
        assertEquals(2, afterRename.renamed?.total)
        assertNotNull(afterRename.error)
        assertEquals("First Book", library.books.single { it.id == "1" }.title)
        assertEquals("02 - Second Book", library.books.single { it.id == "2" }.title)

        library.failSetTitleFor.clear()
        library.setTitleCalls.clear()
        state.undoRename()
        advanceUntilIdle()

        assertEquals(listOf("1" to "01 - First Book"), library.setTitleCalls)
        assertEquals("01 - First Book", library.books.single { it.id == "1" }.title)
    }

    @Test
    fun undoStaysPossibleWhenTheListCannotBeReadAgain() = runTest {
        val library = FakeLibrary(listOf(book("1", "01 - First Book")))
        val state = AssistantState(library, { AiReader() }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))
        state.loadTidy()
        advanceUntilIdle()
        library.failBooks = true
        state.renameSelected(listOf(com.jsquared.zaudio.assistant.Rename("1", "01 - First Book", "First Book")))
        advanceUntilIdle()
        assertNotNull(state.tidy.value.error)
        assertEquals(1, state.tidy.value.renamed?.done?.size)
        assertFalse(state.tidy.value.busy)

        state.undoRename()
        advanceUntilIdle()
        assertTrue(state.tidy.value.renamed?.undone ?: false)
        assertEquals("01 - First Book", library.books.single().title)
    }

    @Test
    fun undoReportsFailuresAndKeepsThoseForAnotherTry() = runTest {
        val library = FakeLibrary(listOf(book("1", "01 - First Book")))
        val state = AssistantState(library, { AiReader() }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))
        state.loadTidy()
        advanceUntilIdle()
        state.renameSelected(listOf(com.jsquared.zaudio.assistant.Rename("1", "01 - First Book", "First Book")))
        advanceUntilIdle()

        library.failSetTitleFor.add("1")
        state.undoRename()
        advanceUntilIdle()

        val ui = state.tidy.value
        assertNotNull(ui.error)
        assertTrue(ui.error!!.contains("could not be undone"))
        assertFalse(ui.renamed?.undone ?: true)
        assertEquals(1, ui.renamed?.done?.size)

        library.failSetTitleFor.clear()
        library.setTitleCalls.clear()
        state.undoRename()
        advanceUntilIdle()
        assertEquals(listOf("1" to "01 - First Book"), library.setTitleCalls)
        assertTrue(state.tidy.value.renamed?.undone ?: false)
    }

    @Test
    fun genresAreNotWrittenBeforeApplyGenres() = runTest {
        val library = FakeLibrary(
            listOf(
                book("1", "Dune", genres = emptyList(), description = "A desert planet story"),
                book("2", "Other", genres = listOf("Science Fiction"), description = "x"),
            ),
        )
        val reader = AiReader(AiPlace.SERVER, server = GenreServer("""{"genres":["Science Fiction"]}"""))
        val state = AssistantState(library, { reader }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))
        state.loadTidy()
        advanceUntilIdle()

        state.suggestGenres(library.books.first { it.id == "1" })
        advanceUntilIdle()

        assertTrue(library.setGenresCalls.isEmpty())
        assertEquals(listOf("Science Fiction"), state.tidy.value.suggestions["1"])

        state.applyGenres(library.books.first { it.id == "1" }, listOf("Science Fiction"))
        advanceUntilIdle()

        assertEquals(listOf("1" to listOf("Science Fiction")), library.setGenresCalls)
    }

    @Test
    fun zmediaErrorIsShownAndRetryWorks() = runTest {
        val zmedia = FakeZMedia()
        zmedia.failSearch = true
        val state = AssistantState(FakeLibrary(emptyList()), { AiReader() }, { zmedia }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))

        state.searchBooks("dune")
        advanceUntilIdle()
        assertNotNull(state.getBooks.value.error)
        assertTrue(state.getBooks.value.results.isEmpty())

        zmedia.failSearch = false
        zmedia.searchResults = listOf(FoundBook("k1", "Dune", "Frank Herbert"))
        state.searchBooks("dune")
        advanceUntilIdle()

        assertNull(state.getBooks.value.error)
        assertEquals(listOf("k1"), state.getBooks.value.results.map { it.key })
    }

    @Test
    fun stopAskingEndsInNonLoadingState() = runTest {
        val library = FakeLibrary(listOf(book("1", "Dune", genres = listOf("Science Fiction"))))
        val server = HangingServer()
        val reader = AiReader(AiPlace.SERVER, server = server)
        val state = AssistantState(library, { reader }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))

        state.askModel("science fiction")
        advanceUntilIdle() // reaches suspension point inside server
        assertTrue(state.ask.value.loading)

        state.stopAsking()
        advanceUntilIdle()

        assertFalse(state.ask.value.loading)
        server.reply.completeExceptionally(AiCancelled("Cancelled"))
        advanceUntilIdle()
        assertFalse(state.ask.value.loading)
    }

    @Test
    fun genreSuggestionFailureIsShown() = runTest {
        val library = FakeLibrary(listOf(book("1", "Dune", genres = emptyList(), description = "Desc")))
        val reader = AiReader(AiPlace.SERVER, server = FailingServer("No model"))
        val state = AssistantState(library, { reader }, { null }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))
        state.loadTidy()
        advanceUntilIdle()

        state.suggestGenres(library.books.first())
        advanceUntilIdle()

        assertNotNull(state.tidy.value.error)
        assertTrue(state.tidy.value.suggestions.isEmpty())
        assertFalse(state.tidy.value.suggesting.contains("1"))
    }

    @Test
    fun loadAskedStartsWithoutSearchResults() = runTest {
        val zmedia = FakeZMedia().apply {
            askedResults = listOf(com.jsquared.zaudio.assistant.AskedBook("Dune", "open", "queued"))
        }
        val state = AssistantState(FakeLibrary(emptyList()), { AiReader() }, { zmedia }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))

        state.loadAsked()
        advanceUntilIdle()

        val ui = state.getBooks.value
        assertFalse(ui.loading)
        assertTrue(ui.results.isEmpty())
        assertEquals(listOf("Dune"), ui.asked.map { it.title })
    }

    @Test
    fun requestBookMarksRowRequestedAndBlocksDuplicate() = runTest {
        val zmedia = FakeZMedia().apply {
            searchResults = listOf(FoundBook("k1", "Dune", "Frank Herbert"))
        }
        val state = AssistantState(FakeLibrary(emptyList()), { AiReader() }, { zmedia }, canEdit = true, scope = this, work = UnconfinedTestDispatcher(testScheduler))
        state.searchBooks("dune")
        advanceUntilIdle()

        state.requestBook(FoundBook("k1", "Dune", "Frank Herbert"))
        advanceUntilIdle()

        assertTrue(state.getBooks.value.requested.contains("k1"))
        assertEquals(1, zmedia.requestCalls.size)

        state.requestBook(FoundBook("k1", "Dune", "Frank Herbert"))
        advanceUntilIdle()
        assertEquals(1, zmedia.requestCalls.size)
    }

    private fun book(
        id: String,
        title: String,
        genres: List<String> = emptyList(),
        description: String = "",
        hasCover: Boolean = false,
    ): BookInfo = BookInfo(
        id = id,
        title = title,
        authors = listOf("Author"),
        genres = genres,
        description = description,
        hasCover = hasCover,
    )
}

private class FakeLibrary(initial: List<BookInfo>) : AssistantLibrary {
    val books = initial.toMutableList()
    val failSetTitleFor = mutableSetOf<String>()
    val setTitleCalls = mutableListOf<Pair<String, String>>()
    val setGenresCalls = mutableListOf<Pair<String, List<String>>>()

    override suspend fun books(): List<BookInfo> {
        if (failBooks) throw AiException("offline")
        return books.map { it.copy() }
    }
    var failBooks = false

    override suspend fun setTitle(id: String, title: String) {
        setTitleCalls += id to title
        if (failSetTitleFor.contains(id)) throw RuntimeException("boom")
        val index = books.indexOfFirst { it.id == id }
        if (index >= 0) books[index] = books[index].copy(title = title)
    }

    override suspend fun setGenres(id: String, genres: List<String>) {
        setGenresCalls += id to genres
        val index = books.indexOfFirst { it.id == id }
        if (index >= 0) books[index] = books[index].copy(genres = genres)
    }

    override fun coverUrl(id: String): String = "https://example.test/$id.jpg"
}

private class FailingServer(private val message: String) : com.jsquared.zaudio.assistant.AiServer(Service("http://127.0.0.1:1", "k")) {
    override suspend fun textModel(): String? = "model"
    override suspend fun chat(system: String, user: String): String = throw AiException(message)
}

private class GenreServer(private val answer: String) : com.jsquared.zaudio.assistant.AiServer(Service("http://127.0.0.1:1", "k")) {
    override suspend fun textModel(): String? = "model"
    override suspend fun chat(system: String, user: String): String = answer
}

private class HangingServer : com.jsquared.zaudio.assistant.AiServer(Service("http://127.0.0.1:1", "k")) {
    val reply = CompletableDeferred<String>()
    override suspend fun textModel(): String? = "model"
    override suspend fun chat(system: String, user: String): String = reply.await()
}

private class FakeZMedia : ZMedia(Service("http://127.0.0.1:1", "k")) {
    var failSearch: Boolean = false
    var searchResults: List<FoundBook> = emptyList()
    var askedResults: List<com.jsquared.zaudio.assistant.AskedBook> = emptyList()
    val requestCalls = mutableListOf<String>()

    override suspend fun searchBooks(query: String): List<FoundBook> {
        if (failSearch) throw AiException("zMedia is down")
        return searchResults
    }

    override suspend fun request(key: String) {
        requestCalls += key
    }

    override suspend fun asked(): List<com.jsquared.zaudio.assistant.AskedBook> = askedResults
}
