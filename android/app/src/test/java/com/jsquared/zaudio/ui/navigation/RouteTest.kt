package com.jsquared.zaudio.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteTest {
    @Test
    fun `open screens come back after a rotation`() {
        val stack = listOf(Route.More, Route.SeriesDetail("s1", "The \"Long\" One"), Route.ItemDetail("i1"), Route.FilteredLibrary("genres", "Crime"))
        assertEquals(stack, Route.restore(Route.save(stack)))
    }

    @Test
    fun `text from another version opens home`() {
        assertEquals(listOf(Route.Home), Route.restore("[{\"type\":\"gone\"}]"))
    }
}
