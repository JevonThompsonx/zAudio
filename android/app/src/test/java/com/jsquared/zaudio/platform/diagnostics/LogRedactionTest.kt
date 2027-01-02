package com.jsquared.zaudio.platform.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LogRedactionTest {
    @Test
    fun aTokenInAFileAddressIsRemoved() {
        val line = "GET https://books.example.com/api/items/1/file?token=abc.def.ghi&x=1"

        val clean = DiagnosticsBuffer.redact(line)

        assertFalse(clean.contains("abc.def.ghi"))
        assertEquals("GET https://books.example.com/api/items/1/file?token=<redacted>&x=1", clean)
    }

    @Test
    fun aKeyInAnAddressIsRemoved() {
        val clean = DiagnosticsBuffer.redact("stream http://192.168.1.20:13378/x?key=secret123")

        assertFalse(clean.contains("secret123"))
    }

    @Test
    fun userAndPasswordInAnAddressAreRemoved() {
        val clean = DiagnosticsBuffer.redact("open https://ada:hunter2@books.example.com/")

        assertFalse(clean.contains("hunter2"))
        assertFalse(clean.contains("ada:"))
    }

    @Test
    fun anAddressWithoutSecretsStaysReadable() {
        val line = "server http://192.168.1.20:13378/api/libraries"

        assertEquals(line, DiagnosticsBuffer.redact(line))
    }
}
