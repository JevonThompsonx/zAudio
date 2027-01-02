package com.jsquared.zaudio.localai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class ModelDownloadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(600_000) { (it % 251).toByte() }
    private var opens = 0

    private fun sha(bytes: ByteArray) =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private val model =
        LocalModel(
            id = "test",
            credit = "",
            files = listOf(ModelFile("a.bin", "https://example.com/a.bin", content.size.toLong(), sha(content))),
        )

    private fun store() =
        ModelStore(folder.root, { _, offset ->
            opens++
            ModelResponse(ByteArrayInputStream(content, offset.toInt(), content.size), offset > 0)
        })

    private fun part() = File(folder.root, "test/a.bin.part")

    @Test
    fun `a start during a delete does not run`() =
        runBlocking {
            part().parentFile!!.mkdirs()
            part().writeBytes(content.copyOf(100))
            val store = store()
            val deleteStarted = CompletableDeferred<Unit>()
            val releaseDelete = CompletableDeferred<Unit>()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val downloads =
                ModelDownloads(store, scope, listOf(model), beforeDelete = {
                    deleteStarted.complete(Unit)
                    releaseDelete.await()
                })
            val initial = withTimeout(2_000) { downloads.status.first { it[model.id] is ModelStatus.NotInstalled } }
            assertEquals(100L, (initial[model.id] as ModelStatus.NotInstalled).partialBytes)

            downloads.delete(model)
            withTimeout(2_000) { deleteStarted.await() }
            downloads.start(model)
            delay(200)

            assertEquals(0, opens)
            assertFalse(downloads.isInstalled(model))
            assertFalse(downloads.status.value[model.id] is ModelStatus.Downloading)

            releaseDelete.complete(Unit)
            val finalStatus =
                withTimeout(2_000) {
                    downloads.status.first { status ->
                        val value = status[model.id]
                        value is ModelStatus.NotInstalled && value.partialBytes == 0L
                    }
                }
            assertFalse(part().exists())
            assertFalse(store.isInstalled(model))
            assertTrue(finalStatus[model.id] is ModelStatus.NotInstalled)
            assertEquals(0, opens)
            scope.cancel()
        }
}
