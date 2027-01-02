package com.jsquared.zaudio.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogsLogicTest {
    @Test
    fun anEmptyLogHasNothingToCopyOrShare() {
        assertNull(shareableLog("   \n"))
    }

    @Test
    fun aLogWithLinesIsSharedAsItIs() {
        assertEquals("12:00 [Sync] done", shareableLog("12:00 [Sync] done"))
    }
}
