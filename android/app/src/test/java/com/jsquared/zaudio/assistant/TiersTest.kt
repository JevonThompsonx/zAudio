package com.jsquared.zaudio.assistant

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TiersTest {
    @Test
    fun `phone first then server`() = runBlocking {
        val result = runTiers(AiPlace.AUTO) { tier ->
            if (tier == AiTier.PHONE) "phone" else "server"
        }
        assertEquals(AiTier.PHONE, result.tier)
        assertEquals("phone", result.value)
    }
}