package com.jsquared.zaudio.widget

import android.content.Context
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import com.jsquared.zaudio.playback.PlaybackCoverLoader
import com.jsquared.zaudio.playback.PlayerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the widget in step with the player. It redraws only when the book, the play state or
 * the cover changes, never on a timer.
 */
class WidgetUpdater(
    private val context: Context,
    private val player: Flow<PlayerUiState>,
    private val scope: CoroutineScope,
) {
    fun start(): Job = scope.launch {
        player.map(::widgetStateFrom).distinctUntilChanged().collect { state -> apply(state) }
    }

    private suspend fun apply(state: WidgetState) {
        val store = WidgetStore(context)
        val before = store.read()
        val next = stateToStore(before, state) ?: return
        store.write(next)
        if (coverChanged(before, next)) refreshCover(next.coverUrl)
        BookWidget.renderAll(context)
    }

    private suspend fun refreshCover(url: String?) {
        val cover = WidgetCover(context.filesDir)
        if (url == null) {
            cover.clear()
            return
        }
        val bytes = PlaybackCoverLoader(context).loadArtworkBytes(url, maxSizePx = COVER_PX)
        // A slow answer for a book that is no longer current must not replace the current cover.
        if (WidgetStore(context).read().coverUrl != url) return
        if (bytes != null) {
            cover.save(bytes)
        } else {
            cover.clear()
            Diagnostics.log("Widget", "The book cover could not be loaded for the widget.")
        }
    }

    companion object {
        private const val COVER_PX = 256

        /** Empties the widget when nobody is signed in. */
        fun clear(context: Context) {
            WidgetStore(context).write(WidgetState())
            WidgetCover(context.filesDir).clear()
            BookWidget.renderAll(context)
        }
    }
}
