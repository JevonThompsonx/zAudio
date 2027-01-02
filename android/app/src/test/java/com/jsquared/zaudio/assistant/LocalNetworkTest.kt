package com.jsquared.zaudio.assistant

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkTest {
    private fun isLocal(url: String): Boolean = url.toHttpUrl().isLocalHost

    @Test
    fun `localhost variants`() {
        assertTrue(isLocal("http://localhost:8080"))
        assertTrue(isLocal("http://127.0.0.1"))
        assertTrue(isLocal("http://[::1]"))
    }

    @Test
    fun mDNS() {
        assertTrue(isLocal("http://myserver.local"))
    }

    @Test
    fun `RFC1918 ranges`() {
        assertTrue(isLocal("http://10.0.0.5"))
        assertTrue(isLocal("http://172.16.0.1"))
        assertTrue(isLocal("http://172.31.255.255"))
        assertFalse(isLocal("http://172.32.0.1"))
        assertTrue(isLocal("http://192.168.1.1"))
    }

    @Test
    fun public() {
        assertFalse(isLocal("http://8.8.8.8"))
        assertFalse(isLocal("https://example.com"))
    }

    @Test
    fun `bare hostname no dot`() {
        assertTrue(isLocal("http://myserver"))
    }

    @Test
    fun `a key outside the local network over plain http is exposed`() {
        assertTrue(isUnencryptedRemoteAddress("http://8.8.8.8"))
        assertFalse(isUnencryptedRemoteAddress("https://example.com"))
        assertFalse(isUnencryptedRemoteAddress("http://192.168.1.10:8766"))
        assertFalse(isUnencryptedRemoteAddress("http://localhost:8080"))
        // A bare host is upgraded to https before the rule is read.
        assertFalse(isUnencryptedRemoteAddress(" ai.example.com "))
    }
}
