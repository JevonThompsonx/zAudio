package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreSectionsTest {
    private fun routesFor(canUpload: Boolean): List<Route> =
        moreSections(canUpload).flatMap { (_, rows) -> rows.map { it.route } }

    @Test
    fun everySecondaryScreenHasARowOnTheMoreTab() {
        val routes = routesFor(canUpload = true)

        listOf(
            Route.Authors,
            Route.Collections,
            Route.Playlists,
            Route.LatestEpisodes,
            Route.Assistant,
            Route.AssistantServers,
            Route.Stats,
            Route.Accounts,
            Route.Settings,
            Route.Logs,
            Route.About,
        ).forEach { route -> assertTrue("missing $route", route in routes) }
    }

    @Test
    fun uploadIsListedOnlyForAPersonWithTheRight() {
        assertTrue(Route.Upload in routesFor(canUpload = true))
        assertFalse(Route.Upload in routesFor(canUpload = false))
    }

    @Test
    fun theGroupsComeInTheAgreedOrder() {
        assertEquals(
            listOf("Library", "Assistant", "Activity", "Account", "App"),
            moreSections(canUpload = false).map { it.first },
        )
    }
}
