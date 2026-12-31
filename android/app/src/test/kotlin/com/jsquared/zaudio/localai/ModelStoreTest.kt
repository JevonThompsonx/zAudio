package com.jsquared.zaudio.localai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class ModelStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(600_000) { (it % 251).toByte() }
    private val model =
        LocalModel(
            id = "test",
            credit = "",
            files = listOf(ModelFile("a.bin", "https://example.com/a.bin", content.size.toLong(), sha(content))),
        )
    private val offsets = mutableListOf<Long>()

    private fun sha(bytes: ByteArray) =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun store(
        free: Long = Long.MAX_VALUE,
        serve: (Long) -> ModelResponse = { offset ->
            ModelResponse(ByteArrayInputStream(content, offset.toInt(), content.size), offset > 0)
        },
    ) = ModelStore(folder.root, { _, offset ->
        offsets += offset
        serve(offset)
    }, { free })

    private fun part() = File(folder.root, "test/a.bin.part")

    @Test
    fun `a download is verified and becomes installed`() =
        runTest {
            val store = store()
            assertFalse(store.isInstalled(model))
            var last = 0L
            store.download(model) { last = it }
            assertTrue(store.isInstalled(model))
            assertEquals(content.size.toLong(), last)
            assertArrayEquals(content, File(store.directory(model), "a.bin").readBytes())
            assertFalse(part().exists())
        }

    @Test
    fun `an interrupted download resumes where it stopped`() =
        runTest {
            part().parentFile!!.mkdirs()
            part().writeBytes(content.copyOf(200_000))
            val store = store()
            assertEquals(200_000L, store.downloadedBytes(model))
            store.download(model) {}
            assertEquals(listOf(200_000L), offsets)
            assertArrayEquals(content, File(store.directory(model), "a.bin").readBytes())
        }

    @Test
    fun `a server that ignores the range restarts cleanly`() =
        runTest {
            part().parentFile!!.mkdirs()
            part().writeBytes(ByteArray(200_000))
            val store = store { ModelResponse(ByteArrayInputStream(content), resumed = false) }
            store.download(model) {}
            assertTrue(store.isInstalled(model))
        }

    @Test
    fun `a damaged file is removed and never installed`() =
        runTest {
            val bad = content.copyOf().also { it[5] = 99 }
            val store = store { ModelResponse(ByteArrayInputStream(bad), resumed = false) }
            val error = runCatching { store.download(model) {} }.exceptionOrNull()
            assertTrue(error is IOException && error.message!!.contains("damaged"))
            assertFalse(store.isInstalled(model))
            assertFalse(part().exists())
        }

    @Test
    fun `a dropped connection keeps the partial file`() =
        runTest {
            val store = store { ModelResponse(ByteArrayInputStream(content, 0, 100_000), resumed = false) }
            val error = runCatching { store.download(model) {} }.exceptionOrNull()
            assertTrue(error is IOException && error.message!!.contains("stopped early"))
            assertEquals(100_000L, part().length())
        }

    @Test
    fun `a full phone is reported before downloading`() =
        runTest {
            val error = runCatching { store(free = 10).download(model) {} }.exceptionOrNull()
            assertTrue(error is IOException && error.message!!.contains("free space"))
            assertTrue(offsets.isEmpty())
        }

    @Test
    fun `delete removes finished and partial files`() =
        runTest {
            val store = store()
            store.download(model) {}
            store.delete(model)
            assertFalse(store.isInstalled(model))
            assertEquals(0L, store.downloadedBytes(model))
        }

    @Test
    fun `the catalogue is pinned and complete`() {
        assertEquals(
            LocalModels.all.size,
            LocalModels.all
                .map { it.id }
                .toSet()
                .size,
        )
        LocalModels.all.flatMap { it.files }.forEach { file ->
            assertTrue(file.url, Regex("https://huggingface\\.co/.+/resolve/[0-9a-f]{40}/.+").matches(file.url))
            assertTrue(file.sha256, Regex("[0-9a-f]{64}").matches(file.sha256))
            assertTrue(file.bytes > 0)
        }
    }
}
