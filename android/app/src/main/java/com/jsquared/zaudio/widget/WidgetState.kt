package com.jsquared.zaudio.widget

import android.content.Context
import android.content.SharedPreferences
import com.jsquared.zaudio.playback.PlayerUiState

/**
 * What the home-screen widget shows. Position and buffering are left out on purpose: they
 * change many times a second, and the widget must not be redrawn for each change.
 */
data class WidgetState(
    val itemId: String? = null,
    val episodeId: String? = null,
    val title: String = "",
    val author: String = "",
    val coverUrl: String? = null,
    val isPlaying: Boolean = false,
) {
    val hasBook: Boolean get() = !itemId.isNullOrBlank()
}

fun widgetStateFrom(player: PlayerUiState): WidgetState = WidgetState(
    itemId = player.itemId,
    episodeId = player.episodeId,
    title = player.title,
    author = player.author,
    coverUrl = player.coverUrl,
    // The button does what a tap on play or pause does next: it follows the player's intent.
    isPlaying = player.playWhenReady,
)

/**
 * What to store after the player reports [now], or null to keep what is stored. Nothing is
 * stored when nothing changed, and an empty player never erases a book the widget shows: the
 * player has no book until it has restored the last one.
 */
fun stateToStore(stored: WidgetState, now: WidgetState): WidgetState? = when {
    now == stored -> null
    !now.hasBook && stored.hasBook -> null
    else -> now
}

/** True when the widget needs a new cover picture. */
fun coverChanged(before: WidgetState, after: WidgetState): Boolean = before.coverUrl != after.coverUrl

/** The last state, kept in preferences so the widget still shows the book when the app is not running. */
class WidgetStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(): WidgetState = WidgetState(
        itemId = prefs.getString(KEY_ITEM, null),
        episodeId = prefs.getString(KEY_EPISODE, null),
        title = prefs.getString(KEY_TITLE, "").orEmpty(),
        author = prefs.getString(KEY_AUTHOR, "").orEmpty(),
        coverUrl = prefs.getString(KEY_COVER, null),
        isPlaying = prefs.getBoolean(KEY_PLAYING, false),
    )

    fun write(state: WidgetState) {
        prefs.edit()
            .putString(KEY_ITEM, state.itemId)
            .putString(KEY_EPISODE, state.episodeId)
            .putString(KEY_TITLE, state.title)
            .putString(KEY_AUTHOR, state.author)
            .putString(KEY_COVER, state.coverUrl)
            .putBoolean(KEY_PLAYING, state.isPlaying)
            .apply()
    }

    private companion object {
        const val PREFS = "zaudio_widget"
        const val KEY_ITEM = "item_id"
        const val KEY_EPISODE = "episode_id"
        const val KEY_TITLE = "title"
        const val KEY_AUTHOR = "author"
        const val KEY_COVER = "cover_url"
        const val KEY_PLAYING = "playing"
    }
}
