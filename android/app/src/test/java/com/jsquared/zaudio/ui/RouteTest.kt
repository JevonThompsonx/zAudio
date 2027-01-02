package com.jsquared.zaudio.ui

import com.jsquared.zaudio.ui.navigation.AppTab
import com.jsquared.zaudio.ui.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteTest {

    @Test
    fun appTabs_haveExpectedLabelsInOrder() {
        assertEquals(
            listOf("Home", "Library", "Series", "Downloads", "More"),
            AppTab.entries.map { it.label },
        )
    }

    @Test
    fun routeKeys_areStableAndUniqueForDistinctDestinations() {
        val routes =
            listOf(
                Route.Home,
                Route.Library,
                Route.Series,
                Route.Downloads,
                Route.More,
                Route.Authors,
                Route.Collections,
                Route.Playlists,
                Route.Search,
                Route.Stats,
                Route.Servers,
                Route.Settings,
                Route.Logs,
                Route.About,
                Route.AuthorDetail("a1", "Alice"),
                Route.SeriesDetail("s1", "Saga"),
                Route.CollectionDetail("c1", "Favorites"),
                Route.PlaylistDetail("p1", "Road Trip"),
                Route.ItemDetail("i1"),
            )
        assertEquals(routes.size, routes.map { it.key }.toSet().size)
    }

    @Test
    fun detailRoutes_equalityIsStructural() {
        assertEquals(Route.ItemDetail("book-1"), Route.ItemDetail("book-1"))
        assertNotEquals(Route.ItemDetail("book-1"), Route.ItemDetail("book-2"))
        assertEquals(Route.AuthorDetail("a1", "Alice"), Route.AuthorDetail("a1", "Alice"))
        assertNotEquals(Route.AuthorDetail("a1", "Alice"), Route.AuthorDetail("a1", "Bob"))
    }

    @Test
    fun tabFor_mapsOnlyTopLevelTabs() {
        assertEquals(AppTab.HOME, Route.tabFor(Route.Home))
        assertEquals(AppTab.LIBRARY, Route.tabFor(Route.Library))
        assertEquals(AppTab.SERIES, Route.tabFor(Route.Series))
        assertEquals(AppTab.DOWNLOADS, Route.tabFor(Route.Downloads))
        assertEquals(AppTab.MORE, Route.tabFor(Route.More))
        assertNull(Route.tabFor(Route.Settings))
        assertNull(Route.tabFor(Route.ItemDetail("x")))
    }

    @Test
    fun tabRoutes_matchBottomBarOrder() {
        assertEquals(
            listOf(Route.Home, Route.Library, Route.Series, Route.Downloads, Route.More),
            Route.tabRoutes,
        )
    }
}
