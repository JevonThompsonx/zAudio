package com.jsquared.zaudio.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiExceptionTest {
    @Test
    fun `canRetry is true for retryable status codes`() {
        assertTrue(ApiException(408, "request timeout").canRetry)
        assertTrue(ApiException(429, "too many requests").canRetry)
        assertTrue(ApiException(500, "internal server error").canRetry)
        assertTrue(ApiException(503, "service unavailable").canRetry)
    }

    @Test
    fun `canRetry is false for client errors`() {
        assertFalse(ApiException(200, "ok").canRetry)
        assertFalse(ApiException(401, "unauthorized").canRetry)
        assertFalse(ApiException(403, "forbidden").canRetry)
        assertFalse(ApiException(404, "not found").canRetry)
    }

    @Test
    fun `keeps code and message`() {
        val exception = ApiException(404, "nope")
        assertEquals(404, exception.code)
        assertEquals("nope", exception.message)
    }
}
