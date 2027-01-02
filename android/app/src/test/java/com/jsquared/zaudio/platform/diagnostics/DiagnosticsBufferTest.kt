package com.jsquared.zaudio.platform.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsBufferTest {
    @Test
    fun `redacts bearer tokens and auth headers`() {
        val buffer = DiagnosticsBuffer(maxLines = 10)

        buffer.append("Authorization: Bearer abc.def.ghi")
        buffer.append("Bearer topsecret")
        buffer.append("authorization: Basic xyz")

        val text = buffer.snapshot().joinToString("\n")
        assertFalse(text.contains("abc.def.ghi"))
        assertFalse(text.contains("topsecret"))
        assertFalse(text.contains("Basic xyz"))
        assertTrue(text.contains("Authorization: <redacted>"))
        assertTrue(text.contains("Bearer <redacted>"))
    }

    @Test
    fun `redacts sensitive keys and oidc code`() {
        val buffer = DiagnosticsBuffer(maxLines = 10)

        buffer.append("password=hunter2 apiToken=tok refreshToken=r accessToken=a")
        buffer.append("https://example.com/cb?code=abc123&state=ok")

        val text = buffer.snapshot().joinToString("\n")
        assertFalse(text.contains("hunter2"))
        assertFalse(text.contains("tok"))
        assertFalse(text.contains("abc123"))
        assertTrue(text.contains("password=<redacted>"))
        assertTrue(text.contains("apiToken=<redacted>"))
        assertTrue(text.contains("refreshToken=<redacted>"))
        assertTrue(text.contains("accessToken=<redacted>"))
        assertTrue(text.contains("code=<redacted>"))
        assertTrue(text.contains("state=ok"))
    }

    @Test
    fun `keeps only newest lines when capped`() {
        val buffer = DiagnosticsBuffer(maxLines = 2)
        buffer.append("one")
        buffer.append("two")
        buffer.append("three")

        assertEquals(listOf("two", "three"), buffer.snapshot())
    }
}
