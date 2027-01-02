package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadLogicTest {
    @Test
    fun aTitleIsGuessedFromTheFileNameWithoutItsExtension() {
        assertEquals("the hobbit", guessTitle("the_hobbit.m4b"))
        assertEquals("Dune", guessTitle("Dune.mp3"))
        assertEquals("Plain name", guessTitle("Plain name"))
    }

    @Test
    fun aGuessNeverReplacesATitleTheOwnerTyped() {
        assertEquals("My title", nextTitle(typed = "My title", previousGuess = "old", newGuess = "new"))
    }

    @Test
    fun aGuessReplacesAnEmptyTitleOrTheLastGuess() {
        assertEquals("new", nextTitle(typed = "", previousGuess = null, newGuess = "new"))
        assertEquals("new", nextTitle(typed = "old", previousGuess = "old", newGuess = "new"))
    }

    @Test
    fun anUploadNeedsALibraryFolderFileAndTitle() {
        assertTrue(canStartUpload(hasLibrary = true, hasFolder = true, fileCount = 1, title = "Dune", busy = false))
        assertFalse(canStartUpload(hasLibrary = false, hasFolder = true, fileCount = 1, title = "Dune", busy = false))
        assertFalse(canStartUpload(hasLibrary = true, hasFolder = false, fileCount = 1, title = "Dune", busy = false))
        assertFalse(canStartUpload(hasLibrary = true, hasFolder = true, fileCount = 0, title = "Dune", busy = false))
        assertFalse(canStartUpload(hasLibrary = true, hasFolder = true, fileCount = 1, title = "  ", busy = false))
        assertFalse(canStartUpload(hasLibrary = true, hasFolder = true, fileCount = 1, title = "Dune", busy = true))
    }

    @Test
    fun aFileTooLargeIsSaidInPlainWords() {
        assertEquals(
            "The server refused the file because it is too large.",
            uploadProblem(ApiException(413, "The server returned an error (413). Try again.")),
        )
    }

    @Test
    fun aNetworkProblemKeepsItsPlainMessage() {
        assertEquals(
            "Could not reach the server. Check your connection and try again.",
            uploadProblem(ApiException(0, "Could not reach the server. Check your connection and try again.")),
        )
    }

    @Test
    fun safeNamesKeepTheirLettersAndLoseSlashes() {
        assertEquals("part_1.m4b", safeFileName("part/1.m4b"))
        assertEquals("Björk - Ünder.mp3", safeFileName("Björk - Ünder.mp3"))
    }
}
