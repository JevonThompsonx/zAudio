package com.jsquared.zaudio.data.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jsquared.zaudio.data.store.SettingsStore
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DownloadManagerTest {

    private lateinit var context: Context
    private lateinit var settings: SettingsStore
    private val servers = mutableListOf<HttpServer>()
    private val scopes = mutableListOf<CoroutineScope>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        settings = SettingsStore(context)
        settings.update {
            it.copy(
                wifiOnlyDownloads = false,
                autoDeleteFinished = false,
            )
        }
        File(context.filesDir, "downloads").deleteRecursively()
        File(context.filesDir, "cache").deleteRecursively()
    }

    @After
    fun tearDown() {
        scopes.forEach { runCatching { it.cancel() } }
        servers.forEach { runCatching { it.stop(0) } }
        File(context.filesDir, "downloads").deleteRecursively()
        File(context.filesDir, "cache").deleteRecursively()
    }

    @Test
    fun `resume continues from part file when server supports range`() {
        val body = bytes(2_000_000, 7)
        val servedRanges = CopyOnWriteArrayList<String?>()
        val server = startServer { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            servedRanges += range
            if ("HEAD" == exchange.requestMethod) {
                exchange.responseHeaders.add("Content-Length", body.size.toString())
                exchange.sendResponseHeaders(200, -1)
                return@startServer
            }
            if (range == null) {
                val bytesToSend = body.copyOfRange(0, 800_000)
                exchange.responseHeaders.add("Content-Length", body.size.toString())
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(bytesToSend) }
                return@startServer
            } else {
                val start = range.substringAfter("bytes=").substringBefore("-").toLong().toInt()
                val bytesToSend = body.copyOfRange(start, body.size)
                exchange.responseHeaders.add("Content-Range", "bytes $start-${body.size - 1}/${body.size}")
                exchange.responseHeaders.add("Content-Length", bytesToSend.size.toString())
                exchange.sendResponseHeaders(206, bytesToSend.size.toLong())
                exchange.responseBody.use { it.write(bytesToSend) }
            }
        }
        val base = baseUrl(server)

        val scope = newScope()
        val manager = manager(scope = scope, baseUrl = base)
        val entry = bookEntry(base, itemId = "item-resume", bytes = body).let {
            it.copy(tracks = it.tracks.map { t -> t.copy(sizeBytes = body.size.toLong()) })
        }

        // First response is truncated; manager retries and should resume with Range.
        manager.enqueueDownload(entry)
        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.COMPLETED }

        val done = manager.downloads.value[entry.id]
        assertNotNull(done)
        val localPath = done!!.tracks.single().localPath!!
        val saved = File(localPath).readBytes()
        assertTrue(saved.contentEquals(body))
        assertTrue(servedRanges.any { it != null && it.startsWith("bytes=") })
        // The partial file must not have been treated as complete before resume.
        assertTrue(servedRanges.size >= 2)
    }

    @Test
    fun `ignored range restarts from zero`() {
        val body = bytes(300_000, 3)
        val requests = AtomicInteger(0)
        val server = startServer { exchange ->
            requests.incrementAndGet()
            // Always return full body, even when Range is present.
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val base = baseUrl(server)
        val manager = manager(scope = newScope(), baseUrl = base)
        val entry = bookEntry(base, itemId = "item-range-ignored", bytes = body)

        val dir = File(context.filesDir, "downloads/${DownloadManager.sanitizeId(entry.itemId)}").apply { mkdirs() }
        File(dir, "book-track-001.bin.part").writeBytes(body.copyOfRange(0, 50_000))

        manager.enqueueDownload(entry)
        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.COMPLETED }

        val saved = File(manager.downloads.value[entry.id]!!.tracks.single().localPath!!).readBytes()
        assertTrue(saved.contentEquals(body))
        assertTrue(requests.get() >= 1)
    }

    @Test
    fun `truncated file is not marked completed`() {
        val body = bytes(500_000, 9)
        val server = startServer { exchange ->
            val partial = body.copyOfRange(0, 120_000)
            exchange.responseHeaders.add("Content-Length", body.size.toString())
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(partial) }
            // close early
        }
        val base = baseUrl(server)
        val manager = manager(scope = newScope(), baseUrl = base)
        val entry = bookEntry(base, itemId = "item-truncated", bytes = body)

        manager.enqueueDownload(entry)
        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.FAILED }

        val failed = manager.downloads.value[entry.id]
        assertNotNull(failed)
        assertEquals(DownloadStatus.FAILED, failed!!.status)
        assertTrue((failed.errorMessage ?: "").isNotBlank())
        // Must not look complete.
        assertFalse(manager.getLocalTracks(entry.itemId, null) != null)
    }

    @Test
    fun `html response is treated as failure`() {
        val server = startServer { exchange ->
            val html = "<html><body>login</body></html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            exchange.sendResponseHeaders(200, html.size.toLong())
            exchange.responseBody.use { it.write(html) }
        }
        val base = baseUrl(server)
        val manager = manager(scope = newScope(), baseUrl = base)
        val entry = bookEntry(base, itemId = "item-html", bytes = bytes(100, 1)).let {
            it.copy(tracks = it.tracks.map { t -> t.copy(sizeBytes = 100L) })
        }

        manager.enqueueDownload(entry)
        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.FAILED }

        val failed = manager.downloads.value[entry.id]!!
        assertTrue(failed.errorMessage?.contains("web page", ignoreCase = true) == true)
        assertFalse(File(itemDir(entry), "book-track-001.bin").exists())
    }

    @Test
    fun `401 uses newest token on retry`() {
        val body = bytes(120_000, 5)
        val seenAuth = CopyOnWriteArrayList<String?>()
        val server = startServer { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization")
            seenAuth += auth
            if (auth != "Bearer new-token") {
                val msg = "unauthorized".toByteArray()
                exchange.sendResponseHeaders(401, msg.size.toLong())
                exchange.responseBody.use { it.write(msg) }
                return@startServer
            }
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val base = baseUrl(server)
        val token = AtomicInteger(0)
        val manager = manager(
            scope = newScope(),
            baseUrl = base,
            headerProvider = {
                // First call (probe or first download) returns old token, refresh makes it new.
                val t = if (token.get() >= 1) "new-token" else "old-token"
                mapOf("Authorization" to "Bearer $t")
            },
            refreshAuth = {
                token.set(1)
                true
            },
        )
        val entry = bookEntry(base, itemId = "item-401", bytes = body)

        manager.enqueueDownload(entry)
        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.COMPLETED }

        assertTrue(seenAuth.contains("Bearer old-token"))
        assertTrue(seenAuth.contains("Bearer new-token"))
        val saved = File(manager.downloads.value[entry.id]!!.tracks.single().localPath!!).readBytes()
        assertTrue(saved.contentEquals(body))
    }

    @Test
    fun `full disk fails cleanly`() {
        val body = bytes(50_000, 2)
        val server = startServer { exchange ->
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val base = baseUrl(server)
        val manager = manager(
            scope = newScope(),
            baseUrl = base,
            freeSpaceProvider = { 0L },
        )
        val entry = bookEntry(base, itemId = "item-nospace", bytes = body).copy(
            tracks = listOf(
                bookEntry(base, itemId = "item-nospace", bytes = body).tracks.single().copy(sizeBytes = body.size.toLong())
            )
        )

        manager.enqueueDownload(entry)
        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.FAILED }

        val failed = manager.downloads.value[entry.id]!!
        assertTrue(failed.errorMessage?.contains("free space", ignoreCase = true) == true)
    }

    @Test
    fun `cancel stops download`() {
        val body = bytes(2_000_000, 4)
        val started = CountDownLatch(1)
        val server = startServer { exchange ->
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { out ->
                var sent = 0
                val chunk = ByteArray(16_384)
                while (sent < body.size) {
                    val n = minOf(chunk.size, body.size - sent)
                    System.arraycopy(body, sent, chunk, 0, n)
                    out.write(chunk, 0, n)
                    out.flush()
                    sent += n
                    if (sent >= 64_000) started.countDown()
                    Thread.sleep(10)
                }
            }
        }
        val base = baseUrl(server)
        val manager = manager(scope = newScope(), baseUrl = base)
        val entry = bookEntry(base, itemId = "item-cancel", bytes = body)

        manager.enqueueDownload(entry)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        manager.cancelDownload(entry.id)

        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.CANCELLED }
        val cancelled = manager.downloads.value[entry.id]!!
        assertEquals(DownloadStatus.CANCELLED, cancelled.status)
    }

    @Test
    fun `new manager resumes interrupted download after restart`() {
        val body = bytes(600_000, 6)
        val server = startServer { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            if ("HEAD" == exchange.requestMethod) {
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.responseHeaders.add("Content-Length", body.size.toString())
                exchange.sendResponseHeaders(200, -1)
                return@startServer
            }
            val start = if (range == null) 0 else range.substringAfter("bytes=").substringBefore("-").toInt()
            val toSend = body.copyOfRange(start, body.size)
            if (range != null) {
                exchange.responseHeaders.add("Content-Range", "bytes $start-${body.size - 1}/${body.size}")
                exchange.sendResponseHeaders(206, toSend.size.toLong())
            } else {
                exchange.responseHeaders.add("Content-Length", body.size.toString())
                exchange.sendResponseHeaders(200, toSend.size.toLong())
            }
            exchange.responseBody.use { out ->
                out.write(toSend)
            }
        }
        val base = baseUrl(server)

        // Simulate a previous process: a partial .part file and an index that says DOWNLOADING.
        val entry = bookEntry(base, itemId = "item-restart", bytes = body).copy(
            tracks = listOf(
                bookEntry(base, itemId = "item-restart", bytes = body).tracks.single().copy(sizeBytes = body.size.toLong())
            ),
            status = DownloadStatus.DOWNLOADING,
            accountServerId = "acct-1",
            libraryId = "lib-1",
            createdAtMs = System.currentTimeMillis(),
        )
        val dir = itemDir(entry)
        dir.mkdirs()
        val part = File(dir, "book-track-001.bin.part")
        part.writeBytes(body.copyOfRange(0, 120_000))
        val index = File(context.filesDir, "downloads/index.json")
        index.writeText(
            """
            [{"id":"${entry.id}","itemId":"${entry.itemId}","title":"${entry.title}","author":"${entry.author}","coverUrl":"${entry.coverUrl}","tracks":[{"index":0,"contentUrl":"${entry.tracks[0].contentUrl}","filename":"book-track-001.bin","sizeBytes":${body.size},"startOffsetMs":0,"durationMs":0}],"status":"DOWNLOADING","downloadedBytes":120000,"totalBytes":${body.size},"createdAtMs":${entry.createdAtMs},"accountServerId":"acct-1","libraryId":"lib-1","chapters":[],"totalDurationMs":0}]
            """.trimIndent()
        )

        val scope2 = newScope()
        val manager2 = manager(scope = scope2, baseUrl = base)
        // New manager reconciles interrupted entries as queued and resumes them.
        waitFor(20000) { manager2.downloads.value[entry.id]?.status == DownloadStatus.COMPLETED }

        val e = manager2.downloads.value[entry.id]
        if (e?.status != DownloadStatus.COMPLETED) {
            val idxTxt = if (index.exists()) index.readText() else "noindex"
            val kids = dir.listFiles()?.map { "${it.name}:${it.length()}" } ?: emptyList()
            throw AssertionError("status=${e?.status} err=${e?.errorMessage} waiting=${e?.waitingReason} bytes=${e?.downloadedBytes} total=${e?.totalBytes} kids=$kids idx=$idxTxt")
        }

        val saved = File(manager2.downloads.value[entry.id]!!.tracks.single().localPath!!).readBytes()
        assertTrue(saved.contentEquals(body))
    }

    @Test
    fun `two accounts keep separate entries`() {
        val bodyA = bytes(20_000, 1)
        val bodyB = bytes(30_000, 2)
        val server = startServer { exchange ->
            val path = exchange.requestURI.path
            val bytes = if (path.contains("item-a")) bodyA else bodyB
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        val base = baseUrl(server)

        val scopeA = newScope()
        val managerA = manager(scope = scopeA, baseUrl = base, accountId = "acct-a")
        val entryA = bookEntry(base, itemId = "item-a", bytes = bodyA, accountId = "acct-a")
        managerA.enqueueDownload(entryA)
        waitFor { managerA.downloads.value[entryA.id]?.status == DownloadStatus.COMPLETED }

        val scopeB = newScope()
        val managerB = manager(scope = scopeB, baseUrl = base, accountId = "acct-b")
        val entryB = bookEntry(base, itemId = "item-b", bytes = bodyB, accountId = "acct-b")
        managerB.enqueueDownload(entryB)
        waitFor { managerB.downloads.value[entryB.id]?.status == DownloadStatus.COMPLETED }

        // Account B must not see account A's entries.
        assertNull(managerB.downloads.value[entryA.id])
        assertEquals("acct-b", managerB.downloads.value[entryB.id]?.accountServerId)

        // Reload as A and make sure A still has its own entry, but not B's.
        val scopeA2 = newScope()
        val managerA2 = manager(scope = scopeA2, baseUrl = base, accountId = "acct-a")
        assertNotNull(managerA2.downloads.value[entryA.id])
        assertEquals("acct-a", managerA2.downloads.value[entryA.id]?.accountServerId)
        assertNull(managerA2.downloads.value[entryB.id])
    }

    @Test
    fun `path escape is blocked`() {
        val server = startServer { exchange ->
            val bytes = bytes(100, 1)
            if ("HEAD" == exchange.requestMethod) {
                exchange.responseHeaders.add("Content-Length", bytes.size.toString())
                exchange.sendResponseHeaders(200, -1)
                return@startServer
            }
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        val base = baseUrl(server)
        val manager = manager(scope = newScope(), baseUrl = base)
        val bad = DownloadEntry(
            id = "../escape",
            itemId = "../escape",
            title = "Bad",
            tracks = listOf(
                DownloadTrack(
                    index = 0,
                    contentUrl = "$base/file.bin",
                    filename = "../../evil.mp3",
                    sizeBytes = 100,
                )
            ),
        )

        manager.enqueueDownload(bad)
        waitFor {
            val e = manager.downloads.value["../escape"]
            e?.status == DownloadStatus.FAILED || e?.status == DownloadStatus.COMPLETED
        }
        // No file outside downloads root.
        assertFalse(File(context.filesDir, "evil.mp3").exists())
        assertFalse(File(context.filesDir, "downloads/../evil.mp3").exists())
        val entry = manager.downloads.value["../escape"]
        entry?.tracks?.forEach { t ->
            val p = t.localPath ?: return@forEach
            val f = File(p).canonicalFile
            val root = File(context.filesDir, "downloads").canonicalFile
            assertTrue("file escaped: ${f.path}", f.path.startsWith(root.path + File.separator))
        }
    }


    @Test
    fun `real download from throwaway server when ABS_URL is set`() {
        val base = System.getenv("ABS_URL")?.takeIf { it.isNotBlank() }
        org.junit.Assume.assumeTrue("ABS_URL not set", !base.isNullOrBlank())
        val baseUrl = base!!.trimEnd('/')
        val user = System.getenv("ABS_USER") ?: "root"
        val password = System.getenv("ABS_PASSWORD") ?: "throwaway"
        val client = OkHttpClient()

        fun req(url: String, token: String? = null, postJson: String? = null): String {
            val builder = Request.Builder().url(url)
            if (token != null) builder.addHeader("Authorization", "Bearer $token")
            if (postJson != null) {
                val mediaType = "application/json; charset=utf-8".toMediaType()
                builder.post(postJson.toRequestBody(mediaType))
                builder.addHeader("x-return-tokens", "true")
            }
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) throw AssertionError("HTTP ${resp.code} for $url")
                return resp.body?.string().orEmpty()
            }
        }

        val loginJson = req("$baseUrl/login", postJson = """{"username":"$user","password":"$password"}""")
        val token = Regex("\"accessToken\"\\s*:\\s*\"([^\"]+)\"").find(loginJson)?.groupValues?.getOrNull(1)
            ?: throw AssertionError("no accessToken in login response")
        val authHeaders = mapOf("Authorization" to "Bearer $token")

        val libsJson = req("$baseUrl/api/libraries", token = token)
        val libId = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(libsJson)?.groupValues?.getOrNull(1)
            ?: throw AssertionError("no library id")
        val itemsJson = req("$baseUrl/api/libraries/$libId/items?limit=1&minified=1", token = token)
        val itemId = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(itemsJson)?.groupValues?.getOrNull(1)
            ?: throw AssertionError("no item id")

        val manager = DownloadManager(
            context = context,
            settingsStore = settings,
            scope = newScope(),
            headerProvider = { authHeaders },
            clientProvider = { client },
            baseUrlProvider = { baseUrl },
            accountIdProvider = { "real-server" },
            libraryIdProvider = { libId },
            rootDirProvider = { File(context.filesDir, "downloads-real") },
            networkAllowedProvider = { true },
        )

        runBlocking { manager.enqueueItemDownload(itemId) }
        waitFor(60_000) {
            val e = manager.downloads.value[itemId]
            e?.status == DownloadStatus.COMPLETED || e?.status == DownloadStatus.FAILED
        }
        val entry = manager.downloads.value[itemId] ?: throw AssertionError("no entry after real download")
        if (entry.status != DownloadStatus.COMPLETED) {
            throw AssertionError("real download failed: ${entry.errorMessage}")
        }
        val tracks = manager.getLocalTracks(itemId, null)
        assertTrue("expected local tracks", !tracks.isNullOrEmpty())
        tracks!!.forEach { t ->
            val f = File(t.localPath!!)
            assertTrue("file missing ${f.path}", f.exists())
            assertTrue("file empty ${f.path}", f.length() > 0L)
        }
    }
    @Test
    fun `damaged index does not crash and resets safely`() {
        val root = File(context.filesDir, "downloads").apply { mkdirs() }
        File(root, "index.json").writeText("{not-json")
        val manager = manager(scope = newScope(), baseUrl = "http://127.0.0.1:1")
        assertTrue(manager.downloads.value.isEmpty())
        // app can still use manager
        val body = bytes(10, 1)
        val server = startServer { exchange ->
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val base = baseUrl(server)
        val ok = managerWithServer(newScope(), base)
        val entry = bookEntry(base, "item-after-corrupt", body)
        ok.enqueueDownload(entry)
        waitFor { ok.downloads.value[entry.id]?.status == DownloadStatus.COMPLETED }
    }

    @Test
    fun `redirect to another host does not leak auth header`() {
        val body = bytes(40_000, 8)
        val seenOtherHostAuth = CopyOnWriteArrayList<String?>()
        val other = startServer { exchange ->
            seenOtherHostAuth += exchange.requestHeaders.getFirst("Authorization")
            if ("HEAD" == exchange.requestMethod) {
                exchange.responseHeaders.add("Content-Length", body.size.toString())
                exchange.sendResponseHeaders(200, -1)
                return@startServer
            }
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val otherUrl = baseUrl(other)
        val server = startServer { exchange ->
            if ("HEAD" == exchange.requestMethod) {
                exchange.responseHeaders.add("Location", "$otherUrl/file.bin")
                exchange.sendResponseHeaders(302, -1)
                return@startServer
            }
            exchange.responseHeaders.add("Location", "$otherUrl/file.bin")
            exchange.sendResponseHeaders(302, -1)
        }
        val base = baseUrl(server)
        val manager = manager(
            scope = newScope(),
            baseUrl = base,
            headerProvider = { mapOf("Authorization" to "Bearer secret") },
        )
        val entry = bookEntry(base, itemId = "item-redirect", bytes = body)

        manager.enqueueDownload(entry)
        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.COMPLETED }

        // HEAD probe may follow redirect too; no request to the other host may carry auth.
        assertTrue(seenOtherHostAuth.isNotEmpty())
        assertTrue(seenOtherHostAuth.all { it == null })
    }

    @Test
    fun `auto delete removes finished completed download but not playing item`() {
        val body = bytes(10_000, 1)
        val server = startServer { exchange ->
            if ("HEAD" == exchange.requestMethod) {
                exchange.responseHeaders.add("Content-Length", body.size.toString())
                exchange.sendResponseHeaders(200, -1)
                return@startServer
            }
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val base = baseUrl(server)
        settings.update { it.copy(autoDeleteFinished = true) }
        val manager = manager(
            scope = newScope(),
            baseUrl = base,
            isPlaying = { itemId, _ -> itemId == "item-playing" },
        )
        val finished = bookEntry(base, "item-finished", body)
        val active = bookEntry(base, "item-playing", body)
        manager.enqueueDownload(finished)
        manager.enqueueDownload(active)

        waitFor { manager.downloads.value[active.id]?.status == DownloadStatus.COMPLETED }
        waitFor { manager.downloads.value[finished.id]?.status == DownloadStatus.COMPLETED }
        manager.onFinished(finished.itemId, null)
        manager.onFinished(active.itemId, null)

        // The playing item must not be auto-deleted even though it is marked finished.
        assertNotNull(manager.downloads.value[active.id])
        assertNull(manager.downloads.value[finished.id])
    }

    @Test
    fun `deleting one episode keeps the other episodes of the podcast`() {
        val body = bytes(5_000, 3)
        val base = baseUrl(startServer { it.sendResponseHeaders(200, body.size.toLong()); it.responseBody.use { o -> o.write(body) } })
        val manager = manager(scope = newScope(), baseUrl = base)
        fun episode(id: String) = bookEntry(base, "pod", body).let {
            it.copy(id = "pod/$id", episodeId = id, tracks = it.tracks.map { t -> t.copy(filename = "$id-track-001.mp3") })
        }
        manager.enqueueDownload(episode("one"))
        manager.enqueueDownload(episode("two"))
        waitFor { manager.getLocalTracks("pod", "one") != null && manager.getLocalTracks("pod", "two") != null }

        manager.deleteDownload("pod/one")

        assertNull(manager.getLocalTracks("pod", "one"))
        assertNotNull(manager.getLocalTracks("pod", "two"))
        assertFalse(File(context.filesDir, "downloads/pod/one-track-001.mp3").exists())
    }

    @Test
    fun `cancel then retry gives one whole file`() {
        val body = bytes(600_000, 11)
        val first = CountDownLatch(1)
        val base = baseUrl(
            startServer { exchange ->
                val start = exchange.requestHeaders.getFirst("Range")?.substringAfter("bytes=")?.substringBefore("-")?.toInt() ?: 0
                exchange.sendResponseHeaders(if (start > 0) 206 else 200, (body.size - start).toLong())
                exchange.responseBody.use { out ->
                    var sent = start
                    while (sent < body.size) {
                        val n = minOf(20_000, body.size - sent)
                        out.write(body, sent, n)
                        out.flush()
                        sent += n
                        if (sent >= 100_000) first.countDown()
                        Thread.sleep(5)
                    }
                }
            },
        )
        val manager = manager(scope = newScope(), baseUrl = base)
        val entry = bookEntry(base, "item-again", body).let {
            it.copy(coverUrl = null, tracks = it.tracks.map { t -> t.copy(sizeBytes = body.size.toLong()) })
        }
        manager.enqueueDownload(entry)
        assertTrue(first.await(5, TimeUnit.SECONDS))
        manager.cancelDownload(entry.id)
        manager.retryDownload(entry.id)

        waitFor { manager.downloads.value[entry.id]?.status == DownloadStatus.COMPLETED }
        assertTrue(File(manager.getLocalTracks("item-again", null)!!.single().localPath!!).readBytes().contentEquals(body))
    }

    @Test
    fun `a cancelled download stops at once and can be removed`() {
        val body = bytes(4_000_000, 12)
        val written = AtomicInteger(0)
        val started = CountDownLatch(1)
        val base = baseUrl(
            startServer { exchange ->
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { out ->
                    for (at in body.indices step 20_000) {
                        out.write(body, at, minOf(20_000, body.size - at))
                        out.flush()
                        written.addAndGet(20_000)
                        started.countDown()
                        Thread.sleep(10)
                    }
                }
            },
        )
        val manager = manager(scope = newScope(), baseUrl = base)
        manager.enqueueDownload(bookEntry(base, "item-stop", body).copy(coverUrl = null))
        assertTrue(started.await(5, TimeUnit.SECONDS))
        Thread.sleep(200)
        manager.deleteDownload("item-stop")
        Thread.sleep(600)
        assertTrue("the server kept sending", written.get() < body.size / 2)
        assertNull(manager.downloads.value["item-stop"])
        assertFalse(File(context.filesDir, "downloads/item-stop").exists())
    }

    @Test
    fun `a damaged index does not delete the files`() {
        val kept = File(context.filesDir, "downloads/some-book").apply { mkdirs() }
        File(kept, "book-track-001.mp3").writeText("audio")
        File(context.filesDir, "downloads/index.json").writeText("{not-json")
        manager(scope = newScope(), baseUrl = "http://127.0.0.1:1")
        assertTrue(File(kept, "book-track-001.mp3").exists())
    }

    @Test
    fun `another account's unfinished download waits for that account`() {
        val body = bytes(5_000, 13)
        val hits = AtomicInteger(0)
        val base = baseUrl(startServer { hits.incrementAndGet(); it.sendResponseHeaders(200, body.size.toLong()); it.responseBody.use { o -> o.write(body) } })
        var account = "acct-2"
        val manager = manager(scope = newScope(), baseUrl = base, account = { account })
        manager.enqueueDownload(bookEntry(base, "item-other", body, accountId = "acct-1"))
        Thread.sleep(300)
        assertEquals(0, hits.get())

        account = "acct-1"
        manager.onAccountChanged()
        waitFor { manager.downloads.value["item-other"]?.status == DownloadStatus.COMPLETED }
    }

    @Test
    fun `a cancel stays a cancel`() {
        val started = CountDownLatch(1)
        val hits = AtomicInteger(0)
        val base = baseUrl(
            startServer { exchange ->
                hits.incrementAndGet()
                started.countDown()
                Thread.sleep(1_500)
                exchange.sendResponseHeaders(200, 5)
                exchange.responseBody.use { it.write(ByteArray(5)) }
            },
        )
        val manager = manager(scope = newScope(), baseUrl = base)
        manager.enqueueDownload(bookEntry(base, "item-cancel", bytes(5, 1)).copy(coverUrl = null))
        assertTrue(started.await(5, TimeUnit.SECONDS))
        manager.cancelDownload("item-cancel")
        Thread.sleep(1_200)
        assertEquals(DownloadStatus.CANCELLED, manager.downloads.value["item-cancel"]?.status)
        assertEquals(1, hits.get())
    }

    @Test
    fun `a second account uses the finished download instead of replacing it`() {
        val body = bytes(5_000, 14)
        val hits = AtomicInteger(0)
        val base = baseUrl(startServer { hits.incrementAndGet(); it.sendResponseHeaders(200, body.size.toLong()); it.responseBody.use { o -> o.write(body) } })
        var account = "acct-1"
        val manager = manager(scope = newScope(), baseUrl = base, account = { account })
        manager.enqueueDownload(bookEntry(base, "item-both", body, accountId = "acct-1").copy(coverUrl = null))
        waitFor { manager.downloads.value["item-both"]?.status == DownloadStatus.COMPLETED }
        val before = hits.get()

        account = "acct-2"
        manager.onAccountChanged()
        assertNull(manager.downloads.value["item-both"])
        manager.enqueueDownload(bookEntry(base, "item-both", body, accountId = "acct-2"))

        assertEquals(DownloadStatus.COMPLETED, manager.downloads.value["item-both"]?.status)
        assertEquals(before, hits.get())
        account = "acct-1"
        manager.onAccountChanged()
        assertEquals(DownloadStatus.COMPLETED, manager.downloads.value["item-both"]?.status)
    }

    private fun manager(
        scope: CoroutineScope,
        baseUrl: String,
        accountId: String = "acct-1",
        account: () -> String = { accountId },
        headerProvider: () -> Map<String, String> = { emptyMap() },
        refreshAuth: suspend () -> Boolean = { false },
        freeSpaceProvider: (File) -> Long = { Long.MAX_VALUE },
        isPlaying: (String, String?) -> Boolean = { _, _ -> false },
        networkAllowedProvider: (() -> Boolean)? = { true },
    ): DownloadManager {
        return DownloadManager(
            context = context,
            settingsStore = settings,
            scope = scope,
            headerProvider = headerProvider,
            clientProvider = { OkHttpClient() },
            baseUrlProvider = { baseUrl },
            accountIdProvider = account,
            libraryIdProvider = { "lib-1" },
            freeSpaceProvider = freeSpaceProvider,
            nowMs = { System.currentTimeMillis() },
            sleep = { ms -> kotlinx.coroutines.delay(ms) },
            isPlaying = isPlaying,
            refreshAuth = refreshAuth,
            rootDirProvider = { File(context.filesDir, "downloads") },
            trustAllCertsProvider = { false },
            networkAllowedProvider = networkAllowedProvider,
        )
    }

    private fun managerWithServer(scope: CoroutineScope, baseUrl: String): DownloadManager =
        manager(scope = scope, baseUrl = baseUrl)

    private fun newScope(): CoroutineScope {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        return scope
    }

    private fun startServer(handler: (com.sun.net.httpserver.HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                handler(exchange)
            } finally {
                runCatching { exchange.close() }
            }
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
        servers += server
        return server
    }

    private fun baseUrl(server: HttpServer): String =
        "http://127.0.0.1:${server.address.port}"

    private fun bytes(size: Int, seed: Int): ByteArray {
        val out = ByteArray(size)
        var v = seed
        for (i in 0 until size) {
            v = (v * 1103515245 + 12345) and 0x7fffffff
            out[i] = (v % 256).toByte()
        }
        return out
    }

    private fun bookEntry(base: String, itemId: String, bytes: ByteArray, accountId: String = "acct-1"): DownloadEntry {
        return DownloadEntry(
            id = itemId,
            itemId = itemId,
            title = "Title $itemId",
            author = "Author",
            coverUrl = "$base/cover.jpg",
            accountServerId = accountId,
            libraryId = "lib-1",
            tracks = listOf(
                DownloadTrack(
                    index = 0,
                    contentUrl = "$base/items/$itemId/file/1/download",
                    filename = "book-track-001.bin",
                    sizeBytes = 0L,
                )
            ),
        )
    }

    private fun partFile(entry: DownloadEntry, name: String): File {
        val dir = File(context.filesDir, "downloads/${DownloadManager.sanitizeId(entry.itemId)}")
        return File(dir, "$name.part")
    }

    private fun itemDir(entry: DownloadEntry): File =
        File(context.filesDir, "downloads/${DownloadManager.sanitizeId(entry.itemId)}")

    private fun waitFor(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        assertTrue("condition not met in time", condition())
    }

    private fun waitForStatus(manager: DownloadManager, id: String, timeoutMs: Long = 15_000, predicate: (DownloadStatus?) -> Boolean): DownloadEntry? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val entry = manager.downloads.value[id]
            if (predicate(entry?.status)) return entry
            Thread.sleep(50)
        }
        val entry = manager.downloads.value[id]
        assertTrue("status=${entry?.status} error=${entry?.errorMessage} downloaded=${entry?.downloadedBytes}/${entry?.totalBytes}", predicate(entry?.status))
        return entry
    }
}
