package com.jsquared.zaudio.ui.screens.player

import com.jsquared.zaudio.data.api.AbsDirectCalls
import com.jsquared.zaudio.data.api.LocalServer
import com.jsquared.zaudio.data.api.ServerBookmark
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class BookmarkBookTest {
    private lateinit var server: LocalServer
    private lateinit var book: BookmarkBook

    /** What the server says the user has for this item. Changed by the fake writes below. */
    private val stored = CopyOnWriteArrayList<String>()

    @Before
    fun start() {
        server = LocalServer()
        val calls = AbsDirectCalls(
            baseUrl = { server.baseUrl },
            headers = { mapOf("Authorization" to "Bearer t") },
            http = OkHttpClient(),
        )
        book = BookmarkBook("item-1", calls)
        server.onRoute("GET", "/api/me") { exchange ->
            val marks = stored.joinToString(",")
            server.reply(exchange, 200, """{"id":"u","bookmarks":[$marks]}""".toByteArray())
        }
        server.onRoute("POST", "/api/me/item/item-1/bookmark") { exchange ->
            // The server has read the body already; the last request it saw is this one.
            val body = server.seen.last().body
            stored += body.replaceFirst("{", """{"libraryItemId":"item-1",""")
            server.reply(exchange, 200, "{}".toByteArray())
        }
    }

    @After
    fun stop() {
        server.close()
    }

    @Test
    fun beforeTheFirstListTheBookIsNotLoaded() {
        assertFalse(book.state.value.loaded)
    }

    @Test
    fun refreshShowsTheBookmarksOfThisItemInTimeOrder() = runBlocking {
        stored += """{"libraryItemId":"item-1","time":42.5,"title":"Late"}"""
        stored += """{"libraryItemId":"item-1","time":7,"title":"Early"}"""
        stored += """{"libraryItemId":"item-2","time":1,"title":"Other book"}"""

        book.refresh()

        val state = book.state.value
        assertTrue(state.loaded)
        assertEquals(listOf("Early", "Late"), state.marks.map { it.title })
        assertNull(state.message)
    }

    @Test
    fun addingSavesTheNameAndShowsTheNewList() = runBlocking {
        book.add("Here", 12.25)

        val state = book.state.value
        assertNull(state.message)
        assertEquals(listOf(12.25), state.marks.map { it.timeSec })
        assertEquals(listOf("Here"), state.marks.map { it.title })
        assertFalse(state.busy)
    }

    @Test
    fun aRefusedRenameKeepsTheListAndSaysWhy() = runBlocking {
        stored += """{"libraryItemId":"item-1","time":42.5,"title":"Late"}"""
        book.refresh()
        val mark: ServerBookmark = book.state.value.marks.single()
        server.on("PATCH", "/api/me/item/item-1/bookmark", status = 500, body = "broke")

        book.rename(mark, "Renamed")

        val state = book.state.value
        assertEquals(listOf("Late"), state.marks.map { it.title })
        assertTrue(state.message.orEmpty().startsWith("Could not rename the bookmark: "))
        assertFalse(state.busy)
    }

    @Test
    fun aFailedListSaysSoAndKeepsWhatWasShown() = runBlocking {
        stored += """{"libraryItemId":"item-1","time":3,"title":"Kept"}"""
        book.refresh()
        server.on("GET", "/api/me", status = 500, body = "down")

        book.refresh()

        val state = book.state.value
        assertEquals(listOf("Kept"), state.marks.map { it.title })
        assertTrue(state.message.orEmpty().startsWith("Could not load the bookmarks: "))
        assertFalse(state.loading)
    }
}
