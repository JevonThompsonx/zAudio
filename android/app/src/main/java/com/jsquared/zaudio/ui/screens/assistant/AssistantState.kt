package com.jsquared.zaudio.ui.screens.assistant

import com.jsquared.zaudio.ui.counted
import com.jsquared.zaudio.assistant.AiCancelled
import com.jsquared.zaudio.assistant.AiReader
import com.jsquared.zaudio.assistant.AskAnswer
import com.jsquared.zaudio.assistant.BookInfo
import com.jsquared.zaudio.assistant.AskedBook
import com.jsquared.zaudio.assistant.FoundBook
import com.jsquared.zaudio.assistant.Issue
import com.jsquared.zaudio.assistant.Pick
import com.jsquared.zaudio.assistant.Rename
import com.jsquared.zaudio.assistant.ZMedia
import com.jsquared.zaudio.assistant.answerWithRules
import com.jsquared.zaudio.assistant.askModel
import com.jsquared.zaudio.assistant.findDuplicates
import com.jsquared.zaudio.assistant.findIssues
import com.jsquared.zaudio.assistant.genrePrompt
import com.jsquared.zaudio.assistant.genresByCount
import com.jsquared.zaudio.assistant.genresFrom
import com.jsquared.zaudio.assistant.renameAll
import com.jsquared.zaudio.assistant.whatNext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface AssistantLibrary {
    suspend fun books(): List<BookInfo>
    suspend fun setTitle(id: String, title: String)
    suspend fun setGenres(id: String, genres: List<String>)
    fun coverUrl(id: String): String
}

data class WhatNextState(
    val loading: Boolean = false,
    val error: String? = null,
    val picks: List<Pick> = emptyList(),
    val books: List<BookInfo> = emptyList(),
)

data class AskState(
    val input: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val answer: AskAnswer? = null,
)

data class TidyState(
    val loading: Boolean = false,
    val error: String? = null,
    val books: List<BookInfo> = emptyList(),
    val issues: List<Issue> = emptyList(),
    val duplicates: List<List<BookInfo>> = emptyList(),
    val genres: List<String> = emptyList(),
    val suggestions: Map<String, List<String>> = emptyMap(),
    val suggesting: Set<String> = emptySet(),
    val renamed: RenameResult? = null,
    val busy: Boolean = false,
)

data class RenameResult(
    val done: List<Rename>,
    val total: Int,
    val undone: Boolean = false,
)

data class GetBooksState(
    val loading: Boolean = false,
    val error: String? = null,
    val query: String = "",
    val results: List<FoundBook> = emptyList(),
    val requested: Set<String> = emptySet(),
    val requesting: Set<String> = emptySet(),
    val asked: List<AskedBook> = emptyList(),
    val askedLoading: Boolean = false,
)

class AssistantState(
    val library: AssistantLibrary,
    val reader: () -> AiReader,
    val zmedia: () -> ZMedia?,
    val canEdit: Boolean,
    val scope: CoroutineScope,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _whatNext = MutableStateFlow(WhatNextState())
    val whatNext: StateFlow<WhatNextState> = _whatNext.asStateFlow()

    private val _ask = MutableStateFlow(AskState())
    val ask: StateFlow<AskState> = _ask.asStateFlow()

    private val _tidy = MutableStateFlow(TidyState())
    val tidy: StateFlow<TidyState> = _tidy.asStateFlow()

    private val _getBooks = MutableStateFlow(GetBooksState())
    val getBooks: StateFlow<GetBooksState> = _getBooks.asStateFlow()

    private var askJob: Job? = null

    fun load() {
        loadWhatNext()
        loadTidy()
        loadAsked()
    }

    fun reload() = load()

    fun loadWhatNext() {
        scope.launch {
            _whatNext.update { it.copy(loading = true, error = null) }
            try {
                val books = withContext(work) { library.books() }
                val picks = withContext(work) { whatNext(books) }
                _whatNext.update { it.copy(loading = false, error = null, picks = picks, books = books) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _whatNext.update { it.copy(loading = false, error = messageOf(e)) }
            }
        }
    }

    fun ask(text: String) {
        askJob?.cancel()
        askJob = null
        val input = text.trim()
        if (input.isEmpty()) return
        _ask.update { it.copy(input = text, loading = false, error = null) }
        scope.launch {
            try {
                val books = withContext(work) { library.books() }
                val answer = withContext(work) { answerWithRules(input, books) }
                _ask.update { state ->
                    if (state.input != text) state else state.copy(answer = answer, error = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ask.update { state ->
                    if (state.input != text) state else state.copy(error = messageOf(e))
                }
            }
        }
    }

    fun askModel(text: String) {
        val input = text.trim()
        if (input.isEmpty()) return
        askJob?.cancel()
        val job = scope.launch {
            _ask.update { it.copy(input = text, loading = true, error = null) }
            try {
                val books = withContext(work) { library.books() }
                val answer = askModel(input, books, reader())
                _ask.update { state ->
                    if (state.input != text) state
                    else state.copy(loading = false, error = answer.failure, answer = answer)
                }
            } catch (e: AiCancelled) {
                _ask.update { state ->
                    if (state.input != text) state else state.copy(loading = false)
                }
            } catch (e: CancellationException) {
                _ask.update { state ->
                    if (state.input != text) state else state.copy(loading = false)
                }
                throw e
            } catch (e: Exception) {
                _ask.update { state ->
                    if (state.input != text) state
                    else state.copy(loading = false, error = messageOf(e))
                }
            }
        }
        askJob = job
        job.invokeOnCompletion {
            scope.launch {
                _ask.update { state ->
                    if (askJob === job && state.loading) state.copy(loading = false) else state
                }
            }
        }
    }

    fun stopAsking() {
        askJob?.cancel()
        askJob = null
        _ask.update { it.copy(loading = false) }
    }

    fun loadTidy() {
        scope.launch {
            _tidy.update { it.copy(loading = true, error = null) }
            try {
                val books = withContext(work) { library.books() }
                val result = withContext(work) {
                    TidySnapshot(
                        books = books,
                        issues = findIssues(books),
                        duplicates = findDuplicates(books),
                        genres = genresByCount(books),
                    )
                }
                _tidy.update {
                    it.copy(
                        loading = false,
                        error = null,
                        books = result.books,
                        issues = result.issues,
                        duplicates = result.duplicates,
                        genres = result.genres,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tidy.update { it.copy(loading = false, error = messageOf(e)) }
            }
        }
    }

    fun renameSelected(renames: List<Rename>) {
        if (renames.isEmpty()) return
        scope.launch {
            _tidy.update { it.copy(busy = true, error = null) }
            try {
                val done = renameAll(renames) { id, title -> library.setTitle(id, title) }
                // Kept before the reload, which may fail: Undo must stay possible.
                _tidy.update { it.copy(renamed = RenameResult(done = done, total = renames.size)) }
                val books = withContext(work) { library.books() }
                val snapshot = withContext(work) {
                    TidySnapshot(
                        books = books,
                        issues = findIssues(books),
                        duplicates = findDuplicates(books),
                        genres = genresByCount(books),
                    )
                }
                val failed = renames.size - done.size
                _tidy.update {
                    it.copy(
                        busy = false,
                        books = snapshot.books,
                        issues = snapshot.issues,
                        duplicates = snapshot.duplicates,
                        genres = snapshot.genres,
                        error = if (failed > 0) "${counted(failed, "title")} could not be changed." else null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tidy.update { it.copy(busy = false, error = messageOf(e)) }
            }
        }
    }

    fun undoRename() {
        val result = _tidy.value.renamed ?: return
        if (result.undone || result.done.isEmpty()) return
        scope.launch {
            _tidy.update { it.copy(busy = true, error = null) }
            try {
                val undoRenames = result.done.map { it.undone }
                val undone = renameAll(undoRenames) { id, title -> library.setTitle(id, title) }
                val notUndone = undoRenames.filter { rename -> undone.none { it.id == rename.id } }
                val stillDone = result.done.filter { rename -> notUndone.any { it.id == rename.id } }
                _tidy.update {
                    it.copy(renamed = RenameResult(stillDone, result.total, undone = stillDone.isEmpty()))
                }
                val books = withContext(work) { library.books() }
                val snapshot = withContext(work) {
                    TidySnapshot(
                        books = books,
                        issues = findIssues(books),
                        duplicates = findDuplicates(books),
                        genres = genresByCount(books),
                    )
                }
                _tidy.update {
                    it.copy(
                        busy = false,
                        books = snapshot.books,
                        issues = snapshot.issues,
                        duplicates = snapshot.duplicates,
                        genres = snapshot.genres,
                        error = if (notUndone.isNotEmpty()) {
                            "${counted(notUndone.size, "title")} could not be undone. You can try again."
                        } else {
                            null
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tidy.update { it.copy(busy = false, error = messageOf(e)) }
            }
        }
    }

    fun suggestGenres(book: BookInfo) {
        if (_tidy.value.suggesting.contains(book.id)) return
        scope.launch {
            _tidy.update { it.copy(suggesting = it.suggesting + book.id, error = null) }
            try {
                val genres = _tidy.value.genres.ifEmpty {
                    withContext(work) { genresByCount(library.books()) }
                }
                val result = reader().read<List<String>>(
                    prompt = genrePrompt(book, genres),
                    understand = { answer -> genresFrom(answer, genres) },
                )
                _tidy.update { state ->
                    state.copy(
                        suggesting = state.suggesting - book.id,
                        suggestions = state.suggestions + (book.id to result.value),
                    )
                }
            } catch (e: CancellationException) {
                _tidy.update { state -> state.copy(suggesting = state.suggesting - book.id) }
                throw e
            } catch (e: Exception) {
                _tidy.update { state ->
                    state.copy(
                        suggesting = state.suggesting - book.id,
                        error = messageOf(e),
                    )
                }
            }
        }
    }

    fun applyGenres(book: BookInfo, genres: List<String>) {
        scope.launch {
            _tidy.update { it.copy(busy = true, error = null) }
            try {
                library.setGenres(book.id, genres)
                val books = withContext(work) { library.books() }
                val snapshot = withContext(work) {
                    TidySnapshot(
                        books = books,
                        issues = findIssues(books),
                        duplicates = findDuplicates(books),
                        genres = genresByCount(books),
                    )
                }
                _tidy.update { state ->
                    state.copy(
                        busy = false,
                        books = snapshot.books,
                        issues = snapshot.issues,
                        duplicates = snapshot.duplicates,
                        genres = snapshot.genres,
                        suggestions = state.suggestions - book.id,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tidy.update { it.copy(busy = false, error = messageOf(e)) }
            }
        }
    }

    fun searchBooks(text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        val service = zmedia()
        if (service == null) {
            _getBooks.update { it.copy(query = text, loading = false, error = "zMedia is not set up.") }
            return
        }
        scope.launch {
            _getBooks.update { it.copy(query = text, loading = true, error = null) }
            try {
                val results = service.searchBooks(query)
                _getBooks.update { state ->
                    if (state.query != text) state
                    else state.copy(loading = false, error = null, results = results)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _getBooks.update { state ->
                    if (state.query != text) state
                    else state.copy(loading = false, error = messageOf(e))
                }
            }
        }
    }

    fun requestBook(found: FoundBook) {
        val key = found.key
        if (_getBooks.value.requesting.contains(key) || _getBooks.value.requested.contains(key)) return
        val service = zmedia() ?: run {
            _getBooks.update { it.copy(error = "zMedia is not set up.") }
            return
        }
        scope.launch {
            _getBooks.update { it.copy(requesting = it.requesting + key, error = null) }
            try {
                service.request(key)
                _getBooks.update { state ->
                    state.copy(
                        requesting = state.requesting - key,
                        requested = state.requested + key,
                        error = null,
                    )
                }
                loadAsked()
            } catch (e: CancellationException) {
                _getBooks.update { state -> state.copy(requesting = state.requesting - key) }
                throw e
            } catch (e: Exception) {
                _getBooks.update { state ->
                    state.copy(requesting = state.requesting - key, error = messageOf(e))
                }
            }
        }
    }

    fun loadAsked() {
        val service = zmedia() ?: return
        scope.launch {
            _getBooks.update { it.copy(askedLoading = true, error = null) }
            try {
                val asked = service.asked()
                _getBooks.update { it.copy(askedLoading = false, asked = asked, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _getBooks.update { it.copy(askedLoading = false, error = messageOf(e)) }
            }
        }
    }

    private fun messageOf(error: Exception): String {
        val text = error.message?.trim().orEmpty()
        return if (text.isEmpty()) "Something went wrong." else text
    }

    private data class TidySnapshot(
        val books: List<BookInfo>,
        val issues: List<Issue>,
        val duplicates: List<List<BookInfo>>,
        val genres: List<String>,
    )
}
