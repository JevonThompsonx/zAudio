package com.jsquared.zaudio.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jsquared.zaudio.playback.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetStateTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun player(
        itemId: String? = "book-1",
        title: String = "Dune",
        playWhenReady: Boolean = true,
        positionMs: Long = 0L,
    ) = PlayerUiState(
        itemId = itemId,
        title = title,
        author = "Frank Herbert",
        coverUrl = "https://books.example.com/api/items/book-1/cover?token=x",
        playWhenReady = playWhenReady,
        positionMs = positionMs,
    )

    @Test
    fun aPlayerWithoutABookShowsNoBook() {
        assertFalse(widgetStateFrom(player(itemId = null)).hasBook)
    }

    @Test
    fun thePlayerPositionDoesNotChangeTheWidget() {
        assertEquals(
            widgetStateFrom(player(positionMs = 1_000L)),
            widgetStateFrom(player(positionMs = 9_000L)),
        )
    }

    @Test
    fun theWidgetStateSurvivesARestartOfTheProcess() {
        val store = WidgetStore(context)
        val state = widgetStateFrom(player())

        store.write(state)

        assertEquals(state, WidgetStore(context).read())
    }

    @Test
    fun aWidgetThatWasNeverWrittenShowsNoBook() {
        context.getSharedPreferences("zaudio_widget", Context.MODE_PRIVATE).edit().clear().commit()

        val state = WidgetStore(context).read()

        assertFalse(state.hasBook)
        assertNull(state.coverUrl)
    }

    @Test
    fun aCoverIsDownloadedOnlyWhenTheBookChanges() {
        val first = widgetStateFrom(player(itemId = "a"))
        val sameBook = widgetStateFrom(player(itemId = "a", playWhenReady = false))
        val otherBook = first.copy(itemId = "b", coverUrl = "https://books.example.com/b.jpg")

        assertFalse(coverChanged(first, sameBook))
        assertTrue(coverChanged(first, otherBook))
    }

    @Test
    fun anUnchangedOrEmptyPlayerKeepsWhatTheWidgetShows() {
        val book = widgetStateFrom(player())
        val empty = widgetStateFrom(player(itemId = null))

        assertNull(stateToStore(stored = book, now = book))
        assertNull(stateToStore(stored = book, now = empty))
        assertNull(stateToStore(stored = empty, now = empty))
    }

    @Test
    fun aNewBookOrAPauseIsStored() {
        val book = widgetStateFrom(player())
        val paused = widgetStateFrom(player(playWhenReady = false))
        val other = widgetStateFrom(player(itemId = "book-2", title = "Hyperion"))

        assertEquals(paused, stateToStore(stored = book, now = paused))
        assertEquals(other, stateToStore(stored = book, now = other))
        assertEquals(book, stateToStore(stored = WidgetState(), now = book))
    }

    @Test
    fun thePlayButtonFollowsWhatThePlayerWillDo() {
        assertTrue(widgetStateFrom(player(playWhenReady = true)).isPlaying)
        assertFalse(widgetStateFrom(player(playWhenReady = false)).isPlaying)
    }
}

