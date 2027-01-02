package com.jsquared.zaudio.ui.navigation

import androidx.compose.runtime.Immutable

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
sealed interface Route {
    val key: String

    data object Home : Route {
        override val key: String = "home"
    }

    data object Library : Route {
        override val key: String = "library"
    }

    data object Series : Route {
        override val key: String = "series"
    }

    data object Downloads : Route {
        override val key: String = "downloads"
    }

    data object More : Route {
        override val key: String = "more"
    }

    data object Authors : Route {
        override val key: String = "authors"
    }

    data class AuthorDetail(val authorId: String, val name: String) : Route {
        override val key: String = "author/$authorId"
    }

    data class SeriesDetail(val seriesId: String, val name: String) : Route {
        override val key: String = "series/$seriesId"
    }

    data object Collections : Route {
        override val key: String = "collections"
    }

    data class CollectionDetail(val collectionId: String, val name: String) : Route {
        override val key: String = "collection/$collectionId"
    }

    data object Playlists : Route {
        override val key: String = "playlists"
    }

    data class PlaylistDetail(val playlistId: String, val name: String) : Route {
        override val key: String = "playlist/$playlistId"
    }

    data object Search : Route {
        override val key: String = "search"
    }

    data class ItemDetail(val itemId: String) : Route {
        override val key: String = "item/$itemId"
    }

    data object LatestEpisodes : Route {
        override val key: String = "latest-episodes"
    }

    data object Assistant : Route {
        override val key: String = "assistant"
    }

    data object AssistantServers : Route {
        override val key: String = "assistant-servers"
    }

    data object Accounts : Route {
        override val key: String = "accounts"
    }

    data object Upload : Route {
        override val key: String = "upload"
    }

    data class EditItem(val itemId: String) : Route {
        override val key: String = "edit/$itemId"
    }

    /** The library with one filter, such as group "genres" and a genre as value. */
    data class FilteredLibrary(val group: String, val value: String) : Route {
        override val key: String = "library/$group/$value"
    }

    data object Stats : Route {
        override val key: String = "stats"
    }

    data object Servers : Route {
        override val key: String = "servers"
    }

    data object Settings : Route {
        override val key: String = "settings"
    }

    data object Logs : Route {
        override val key: String = "logs"
    }

    data object About : Route {
        override val key: String = "about"
    }

    companion object {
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
