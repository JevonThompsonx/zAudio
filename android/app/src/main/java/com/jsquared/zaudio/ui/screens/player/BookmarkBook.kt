package com.jsquared.zaudio.ui.screens.player

import com.jsquared.zaudio.data.api.AbsDirectCalls
import com.jsquared.zaudio.data.api.ServerBookmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The bookmarks of one item on the server. Every change is followed by a reload, and all of them
 * run one at a time, so an old list never lands after a newer one. Call these from a coroutine.
 */
class BookmarkBook(
    private val itemId: String,
    private val calls: AbsDirectCalls,
) {
    data class State(
        /** False until the first list arrives. "Not loaded yet" is not the same as "no bookmarks". */
        val loaded: Boolean = false,
        val loading: Boolean = false,
        val busy: Boolean = false,
        val marks: List<ServerBookmark> = emptyList(),
        val message: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val lock = Mutex()

    suspend fun refresh() = lock.withLock { reload() }

    suspend fun add(name: String, timeSec: Double) {
        change("Could not add the bookmark") { calls.addBookmark(itemId, timeSec, name) }
    }

    suspend fun rename(mark: ServerBookmark, name: String) {
        change("Could not rename the bookmark") { calls.renameBookmark(itemId, mark.timeSec, name) }
    }

    suspend fun remove(mark: ServerBookmark) {
        change("Could not remove the bookmark") { calls.deleteBookmark(itemId, mark.timeSec) }
    }

    private suspend fun change(failure: String, write: suspend () -> Unit) = lock.withLock {
        _state.update { it.copy(busy = true, message = null) }
        try {
            write()
        } catch (e: CancellationException) {
            _state.update { it.copy(busy = false) }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(busy = false, message = "$failure: ${e.message ?: "unknown error"}") }
            return@withLock
        }
        reload()
    }

    private suspend fun reload() {
        _state.update { it.copy(loading = true, busy = false) }
        try {
            val marks = calls.bookmarks(itemId).sortedBy { it.timeSec }
            _state.update { it.copy(loaded = true, loading = false, marks = marks) }
        } catch (e: CancellationException) {
            _state.update { it.copy(loading = false) }
            throw e
        } catch (e: Exception) {
            _state.update {
                it.copy(loading = false, message = "Could not load the bookmarks: ${e.message ?: "unknown error"}")
            }
        }
    }
}
