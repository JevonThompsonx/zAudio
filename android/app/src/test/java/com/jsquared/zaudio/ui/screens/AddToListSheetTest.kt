package com.jsquared.zaudio.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class AddToListSheetTest {

    @Test
    fun episodesOnlyGoToPlaylists() {
        assertEquals(listOf(ListKind.PLAYLIST), listKindsFor("episode-1"))
    }

    @Test
    fun booksGoToCollectionsAndPlaylists() {
        assertEquals(listOf(ListKind.COLLECTION, ListKind.PLAYLIST), listKindsFor(null))
        assertEquals(listOf(ListKind.COLLECTION, ListKind.PLAYLIST), listKindsFor(""))
        assertEquals(listOf(ListKind.COLLECTION, ListKind.PLAYLIST), listKindsFor(" "))
    }

    @Test
    fun addedMessage_namesTheList() {
        assertEquals("Added to \u201CRainy days\u201D.", addedMessage(ListKind.COLLECTION, "Rainy days"))
        assertEquals("Added to \u201Cyour playlist\u201D.", addedMessage(ListKind.PLAYLIST, "  "))
    }
}
