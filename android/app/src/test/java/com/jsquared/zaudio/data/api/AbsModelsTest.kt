package com.jsquared.zaudio.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsModelsTest {
    @Test
    fun `partial AbsUser decodes with defaults`() {
        val user = AbsJson.decodeFromString(AbsUser.serializer(), "{}")
        assertEquals("", user.id)
        assertEquals("", user.username)
        assertNull(user.email)
        assertTrue(user.mediaProgress.isEmpty())
        assertNull(user.accessToken)
    }

    @Test
    fun `AbsUser decodes known fields`() {
        val json = """
            {"id":"u1","username":"ada","email":"ada@example.com","accessToken":"at","refreshToken":"rt"}
        """.trimIndent()
        val user = AbsJson.decodeFromString(AbsUser.serializer(), json)
        assertEquals("u1", user.id)
        assertEquals("ada", user.username)
        assertEquals("ada@example.com", user.email)
        assertEquals("at", user.accessToken)
        assertEquals("rt", user.refreshToken)
    }

    @Test
    fun `unknown keys are ignored`() {
        val json = """{"id":"u1","somethingElse":42}"""
        val user = AbsJson.decodeFromString(AbsUser.serializer(), json)
        assertEquals("u1", user.id)
    }

    @Test
    fun `LibraryItemsResponse decodes results and total`() {
        val json = """{"results":[{"id":"i1"},{"id":"i2"}],"total":2}"""
        val response = AbsJson.decodeFromString(LibraryItemsResponse.serializer(), json)
        assertEquals(2, response.total)
        assertEquals(2, response.results.size)
        assertEquals("i1", response.results[0].id)
    }

    @Test
    fun `AbsLibraryItem helpers read media`() {
        val json = """
            {"id":"i1","media":{"title":"The Book","isPodcast":false,"duration":3600,"authors":[{"name":"Author One"}],"coverPath":"/covers/a.jpg"}}
        """.trimIndent()
        val item = AbsJson.decodeFromString(AbsLibraryItem.serializer(), json)
        assertEquals("The Book", item.displayTitle)
        assertEquals("Author One", item.displayAuthor)
        assertEquals(3600L, item.durationSeconds)
        assertFalse(item.isPodcast)
        assertEquals("https://server/covers/a.jpg", item.coverUrl("https://server"))
    }

    @Test
    fun `AbsLibraryItem defaults for an empty item`() {
        val item = AbsJson.decodeFromString(AbsLibraryItem.serializer(), "{}")
        assertNull(item.displayTitle)
        assertNull(item.displayAuthor)
        assertEquals(0L, item.durationSeconds)
        assertFalse(item.isPodcast)
        assertNull(item.coverUrl("https://server"))
    }

    @Test
    fun `normalizeBaseUrl trims trailing slashes and adds a scheme`() {
        assertEquals("https://server:8080", normalizeBaseUrl("https://server:8080/"))
        assertEquals("http://server:8080", normalizeBaseUrl("server:8080"))
        assertEquals("https://server", normalizeBaseUrl("  https://server  "))
    }
}
