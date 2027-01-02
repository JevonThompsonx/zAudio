package com.jsquared.zaudio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenMemoryTest {
    @Test
    fun `a screen finds what it loaded before`() {
        val memory = ScreenMemory()
        memory.state("library/a") { 0 }.value = 7

        assertEquals(7, memory.state("library/a") { 0 }.value)
        assertEquals(0, memory.state("library/b") { 0 }.value)
    }

    @Test
    fun `the screen used longest ago is dropped first`() {
        val memory = ScreenMemory(most = 2)
        memory.state("a") { 0 }.value = 1
        memory.state("b") { 0 }.value = 2
        memory.state("a") { 0 }
        memory.state("c") { 0 }

        assertEquals(1, memory.state("a") { 0 }.value)
        assertEquals(0, memory.state("b") { 0 }.value)
    }

    @Test
    fun `nothing is left after clear`() {
        val memory = ScreenMemory()
        memory.state("a") { 0 }.value = 1
        memory.clear()

        assertEquals(0, memory.state("a") { 0 }.value)
    }
}
