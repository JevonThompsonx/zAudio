package com.jsquared.zaudio.data.api

import java.io.File
import java.nio.file.Files
import java.util.Collections
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsApiUploadTest {
    private fun tempDir(): File = Files.createTempDirectory("zaudio-upload").toFile()

    @Test
    fun uploadBookSendsTheBookFieldsAndEveryFile() = runTest {
        LocalServer().use { server ->
            server.on("POST", "/api/upload", body = "{}")
            val dir = tempDir()
            val audio = File(dir, "part-1.m4b").apply { writeBytes(ByteArray(2_000) { 7 }) }
            val cover = File(dir, "cover.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val client = AbsApiClient(baseUrl = server.baseUrl, authHeaders = mapOf("Authorization" to "Bearer t"))

            client.uploadBook(
                libraryId = "lib-1",
                folderId = "folder-1",
                title = "Dune",
                author = "Frank Herbert",
                series = "",
                files = listOf(audio, cover),
            )

            val seen = server.seen.single()
            assertEquals("POST", seen.method)
            assertEquals("/api/upload", seen.path)
            assertEquals("Bearer t", seen.authorization)
            assertTrue(seen.body.contains("name=\"library\""))
            assertTrue(seen.body.contains("name=\"folder\""))
            assertTrue(seen.body.contains("name=\"title\""))
            assertTrue(seen.body.contains("Dune"))
            assertTrue(seen.body.contains("name=\"author\""))
            assertTrue(seen.body.contains("Frank Herbert"))
            assertTrue("an empty series is not sent", !seen.body.contains("name=\"series\""))
            assertTrue(seen.body.contains("filename=\"part-1.m4b\""))
            assertTrue(seen.body.contains("filename=\"cover.jpg\""))
        }
    }

    @Test
    fun progressMovesWhileTheFileIsSent() = runTest {
        LocalServer().use { server ->
            server.on("POST", "/api/upload", body = "{}")
            val audio = File(tempDir(), "book.m4b").apply { writeBytes(ByteArray(200_000) { 3 }) }
            val client = AbsApiClient(baseUrl = server.baseUrl)
            val updates = Collections.synchronizedList(mutableListOf<Pair<Long, Long>>())

            client.uploadBook(
                libraryId = "lib-1",
                folderId = "folder-1",
                title = "Big",
                author = null,
                series = null,
                files = listOf(audio),
                onProgress = { sent, total -> updates.add(sent to total) },
            )

            assertTrue("progress came only at the end: ${updates.size} update(s)", updates.size > 2)
            assertTrue(updates.first().first < updates.last().second)
            assertEquals(updates.last().second, updates.last().first)
            assertTrue(updates.zipWithNext().all { (a, b) -> b.first >= a.first })
        }
    }

    @Test
    fun scanLibraryAsksTheServerToLookAtTheFolders() = runTest {
        LocalServer().use { server ->
            server.on("POST", "/api/libraries/lib-1/scan", body = "{}")
            val client = AbsApiClient(baseUrl = server.baseUrl)

            client.scanLibrary("lib-1")

            assertEquals("POST", server.seen.single().method)
            assertEquals("/api/libraries/lib-1/scan", server.seen.single().path)
        }
    }
}
