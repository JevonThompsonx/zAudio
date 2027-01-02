package com.jsquared.zaudio.ui.navigation

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Bottom navigation tabs. Labels are user-facing.
 */
enum class AppTab(val label: String) {
    HOME("Home"),
    LIBRARY("Library"),
    SERIES("Series"),
    DOWNLOADS("Downloads"),
    MORE("More"),
}

/**
 * Navigation destinations. Each destination carries its own stable key/value fields so
 * equality is structural and safe for Compose/Navigation state.
 */
@Immutable
@Serializable
sealed interface Route {
    val key: String

    @Serializable
    data object Home : Route {
        override val key: String = "home"
    }

    @Serializable
    data object Library : Route {
        override val key: String = "library"
    }

    @Serializable
    data object Series : Route {
        override val key: String = "series"
    }

    @Serializable
    data object Downloads : Route {
        override val key: String = "downloads"
    }

    @Serializable
    data object More : Route {
        override val key: String = "more"
    }

    @Serializable
    data object Authors : Route {
        override val key: String = "authors"
    }

    @Serializable
    data class AuthorDetail(val authorId: String, val name: String) : Route {
        override val key: String = "author/$authorId"
    }

    @Serializable
    data class SeriesDetail(val seriesId: String, val name: String) : Route {
        override val key: String = "series/$seriesId"
    }

    @Serializable
    data object Collections : Route {
        override val key: String = "collections"
    }

    @Serializable
    data class CollectionDetail(val collectionId: String, val name: String) : Route {
        override val key: String = "collection/$collectionId"
    }

    @Serializable
    data object Playlists : Route {
        override val key: String = "playlists"
    }

    @Serializable
    data class PlaylistDetail(val playlistId: String, val name: String) : Route {
        override val key: String = "playlist/$playlistId"
    }

    @Serializable
    data object Search : Route {
        override val key: String = "search"
    }

    @Serializable
    data class ItemDetail(val itemId: String) : Route {
        override val key: String = "item/$itemId"
    }

    @Serializable
    data object LatestEpisodes : Route {
        override val key: String = "latest-episodes"
    }

    @Serializable
    data object Assistant : Route {
        override val key: String = "assistant"
    }

    @Serializable
    data object AssistantServers : Route {
        override val key: String = "assistant-servers"
    }

    @Serializable
    data object Accounts : Route {
        override val key: String = "accounts"
    }

    @Serializable
    data object Upload : Route {
        override val key: String = "upload"
    }

    @Serializable
    data class EditItem(val itemId: String) : Route {
        override val key: String = "edit/$itemId"
    }

    /** The library with one filter, such as group "genres" and a genre as value. */
    @Serializable
    data class FilteredLibrary(val group: String, val value: String) : Route {
        override val key: String = "library/$group/$value"
    }

    @Serializable
    data object Stats : Route {
        override val key: String = "stats"
    }

    @Serializable
    data object Servers : Route {
        override val key: String = "servers"
    }

    @Serializable
    data object Settings : Route {
        override val key: String = "settings"
    }

    @Serializable
    data object Logs : Route {
        override val key: String = "logs"
    }

    @Serializable
    data object About : Route {
        override val key: String = "about"
    }

    companion object {
        /** The open screens as text, so that they survive a rotation or a stopped app. */
        fun save(stack: List<Route>): String = Json.encodeToString(stack)

        fun restore(saved: String): List<Route> =
            runCatching { Json.decodeFromString<List<Route>>(saved) }.getOrNull().orEmpty().ifEmpty { listOf(Home) }

        /** Tabs shown in the bottom bar, in order. */
        val tabRoutes: List<Route> = listOf(Home, Library, Series, Downloads, More)

        fun tabFor(route: Route): AppTab? =
            when (route) {
                Home -> AppTab.HOME
                Library -> AppTab.LIBRARY
                Series -> AppTab.SERIES
                Downloads -> AppTab.DOWNLOADS
                More -> AppTab.MORE
                else -> null
            }
    }
}
