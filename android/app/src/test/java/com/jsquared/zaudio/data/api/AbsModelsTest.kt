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
        val json =
            """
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
    fun `login response accepts fractional media progress seconds`() {
        val json =
            """
            {
              "user": {
                "id": "u1",
                "username": "Jevonx",
                "mediaProgress": [
                  {
                    "id": "p1",
                    "duration": 103493.851429,
                    "progress": 0.968488075,
                    "currentTime": 100274.25
                  }
                ]
              }
            }
            """.trimIndent()

        val response = AbsJson.decodeFromString(LoginResponse.serializer(), json)
        val progress = response.user?.mediaProgress?.single()

        // Fractional seconds are preserved (server sends them).
        assertEquals(103493.851429, progress?.duration ?: 0.0, 0.000001)
        assertEquals(100274.25, progress?.currentTime ?: 0.0, 0.000001)
        assertEquals(0.968488075, progress?.progress!!, 0.0000001)
    }

    @Test
    fun `library media durations accept fractional seconds`() {
        val json =
            """
            {
              "id": "i1",
              "media": {
                "duration": 103493.85,
                "episodes": [
                  {
                    "id": "e1",
                    "duration": 12.25,
                    "audioTrack": {
                      "startOffset": 1.5,
                      "duration": 10.75
                    },
                    "chapters": [
                      {"id": 1, "start": 0.25, "end": 9.5}
                    ]
                  }
                ]
              }
            }
            """.trimIndent()

        val item = AbsJson.decodeFromString(AbsLibraryItem.serializer(), json)
        val episode = item.media?.episodes?.single()

        assertEquals(103493L, item.durationSeconds)
        assertEquals(12.25, episode?.duration ?: 0.0, 0.0001)
        assertEquals(1.5, episode?.audioTrack?.startOffset ?: 0.0, 0.0001)
        assertEquals(10.75, episode?.audioTrack?.duration ?: 0.0, 0.0001)
        assertEquals(0.25, episode?.chapters?.single()?.start ?: 0.0, 0.0001)
        assertEquals(9.5, episode?.chapters?.single()?.end ?: 0.0, 0.0001)
    }

    @Test
    fun `LibraryItemsResponse decodes results and total`() {
        val json = """{"results":[{"id":"i1"},{"id":"i2"}],"total":2,"page":0,"limit":50}"""
        val response = AbsJson.decodeFromString(LibraryItemsResponse.serializer(), json)
        assertEquals(2, response.total)
        assertEquals(2, response.results.size)
        assertEquals("i1", response.results[0].id)
        assertEquals(0, response.page)
        assertEquals(50, response.limit)
    }

    @Test
    fun `AbsLibraryItem helpers read media metadata and cover endpoint`() {
        val json =
            """
            {"id":"i1","updatedAt":1234,"mediaType":"book","media":{"metadata":{"title":"The Book","authors":[{"name":"Author One"}]},"coverPath":"/covers/a.jpg","duration":3600}}
            """.trimIndent()
        val item = AbsJson.decodeFromString(AbsLibraryItem.serializer(), json)
        assertEquals("The Book", item.displayTitle)
        assertEquals("Author One", item.displayAuthor)
        assertEquals(3600L, item.durationSeconds)
        assertFalse(item.isPodcast)
        assertEquals("https://server/api/items/i1/cover?ts=1234", item.coverUrl("https://server"))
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
