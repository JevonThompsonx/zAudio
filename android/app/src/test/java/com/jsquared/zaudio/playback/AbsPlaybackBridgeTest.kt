package com.jsquared.zaudio.playback

import android.content.Context
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.auth.AuthType
import com.jsquared.zaudio.data.auth.ServerAccount
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadTrack
import com.jsquared.zaudio.data.store.LocalCacheStore
import com.jsquared.zaudio.data.store.PlaybackProgress
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Runs the bridge against a real local HTTP server that answers like Audiobookshelf. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AbsPlaybackBridgeTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val servers = mutableListOf<FakeAbs>()

    @After
    fun stopServers() {
        servers.forEach { it.close() }
    }

    @Test
    fun offlineEventsThenFlushSendsEachSecondOnce() = runBlocking {
        val server = newServer()
        val env = FakeEnvironment(account("acc-a", closedUrl()))
        val bridge = bridge(env)
        repeat(5) { i ->
            val result = bridge.reportPlaybackEvent(event(position = 10_000L + i * 1000L, listened = 1_000L, at = T0 + i * 1000L))
            assertFalse(result.sent)
        }
        env.account = account("acc-a", server.baseUrl)

        assertEquals(1, bridge.flushPendingEvents())
        val syncs = server.syncCalls()
        assertEquals(1, syncs.size)
        assertEquals(5L, syncs.single().listenedSeconds())
        assertEquals(0, bridge.flushPendingEvents())
        assertEquals(1, server.syncCalls().size)
    }

    @Test
    fun fiftyParallelEventsLoseNoListenedTime() = runBlocking {
        val server = newServer()
        val env = FakeEnvironment(account("acc-a", server.baseUrl))
        val bridge = bridge(env)

        coroutineScope {
            (0 until 50).map { i ->
                async(Dispatchers.Default) {
                    bridge.reportPlaybackEvent(event(position = 10_000L + i, listened = 100L, at = T0 + i))
                }
            }.awaitAll()
        }

        assertEquals(5L, server.syncCalls().sumOf { it.listenedSeconds() })
        assertEquals(0, bridge.flushPendingEvents())
    }

    @Test
    fun notFoundOnSyncBecomesLocalSessionSentOnce() = runBlocking {
        val server = newServer()
        server.reply = { call ->
            if (call.path == "/api/session/srv-1/sync") 404 to "{}" else standardReply(call)
        }
        val env = FakeEnvironment(account("acc-a", server.baseUrl))
        val bridge = bridge(env)

        val first = bridge.reportPlaybackEvent(event(position = 10_000L, listened = 2_000L, at = T0))
        assertTrue(first.sent)
        val localId = first.sessionId.orEmpty()
        assertTrue(localId.startsWith("local:"))
        val second = bridge.reportPlaybackEvent(
            event(position = 12_000L, listened = 3_000L, at = T0 + 5_000L, sessionId = localId),
        )
        assertTrue(second.sent)

        val sessionPaths = server.calls.map { it.path }.filter { it.startsWith("/api/session") }
        assertEquals(listOf("/api/session/srv-1/sync", "/api/session/local", "/api/session/local"), sessionPaths)
        val localSends = server.calls.filter { it.path == "/api/session/local" }
        // The server keeps the last number of a local session, so each report carries the sum.
        assertEquals(listOf(2L, 5L), localSends.map { it.listenedSeconds() })
        assertEquals(1, localSends.map { Regex("\"id\":\"([0-9a-f-]{36})\"").find(it.body)!!.groupValues[1] }.distinct().size)
        assertTrue(localSends.all { "\"startedAt\"" in it.body && "\"date\":\"" in it.body })
        assertEquals(0, bridge.flushPendingEvents())
    }

    @Test
    fun finishedWhileOfflineIsSentLater() = runBlocking {
        val server = newServer()
        val env = FakeEnvironment(account("acc-a", closedUrl()))
        val bridge = bridge(env)
        val result = bridge.reportPlaybackEvent(
            event(position = DURATION_MS, listened = 1_000L, at = T0, finished = true),
        )
        assertFalse(result.sent)

        env.account = account("acc-a", server.baseUrl)
        assertEquals(1, bridge.flushPendingEvents())

        assertEquals(1L, server.syncCalls().single().listenedSeconds())
        val patch = server.calls.single { it.method == "PATCH" }
        assertEquals("/api/me/progress/$ITEM_ID", patch.path)
        assertTrue(patch.body.contains("\"isFinished\":true"))
        assertEquals(0, bridge.flushPendingEvents())
    }

    @Test
    fun twoAccountsDoNotMixPendingProgressOrSnapshot() = runBlocking {
        val serverA = newServer()
        val serverB = newServer()
        serverA.reply = { call -> if (call.path.endsWith("/sync")) 500 to "{}" else standardReply(call) }
        val env = FakeEnvironment(account("acc-a", serverA.baseUrl))
        val cache = LocalCacheStore(context)
        val bridgeA = bridge(env, cache)

        assertFalse(bridgeA.reportPlaybackEvent(event(position = 90_000L, listened = 1_000L, at = T0)).sent)
        bridgeA.saveSnapshot(snapshot(positionMs = 12_000L))

        env.account = account("acc-b", serverB.baseUrl)
        val bridgeB = bridge(env, cache)
        assertEquals(0, bridgeB.flushPendingEvents())
        assertTrue(serverB.syncCalls().isEmpty())
        assertNull(bridgeB.loadSnapshot())
        assertEquals(0L, bridgeB.preparePlayback(ITEM_ID, null).getOrThrow().initialPositionMs)

        env.account = account("acc-a", serverA.baseUrl)
        assertEquals(12_000L, bridgeA.loadSnapshot()?.positionMs)
        serverA.reply = { call -> standardReply(call) }
        assertEquals(1, bridgeA.flushPendingEvents())
        // Two sync calls in all: the refused one, then the flush that sends the second.
        assertEquals(1L, serverA.syncCalls().last().listenedSeconds())
    }

    @Test
    fun newBridgeOnSameFilesSendsWhatWasLeft() = runBlocking {
        val server = newServer()
        val env = FakeEnvironment(account("acc-a", closedUrl()))
        val first = bridge(env, LocalCacheStore(context))
        repeat(3) { i ->
            assertFalse(first.reportPlaybackEvent(event(position = 10_000L + i, listened = 1_000L, at = T0 + i)).sent)
        }

        env.account = account("acc-a", server.baseUrl)
        val restarted = bridge(env, LocalCacheStore(context))

        assertEquals(1, restarted.flushPendingEvents())
        assertEquals(3L, server.syncCalls().sumOf { it.listenedSeconds() })
    }

    @Test
    fun unsentLocalPositionWinsOverOlderServerPosition() = runBlocking {
        val server = newServer()
        server.reply = { call -> if (call.path.endsWith("/sync")) 500 to "{}" else standardReply(call) }
        server.progress = progressJson(currentTimeSec = 20L, lastUpdateMs = T0 - 1_000L)
        val bridge = bridge(FakeEnvironment(account("acc-a", server.baseUrl)))
        assertFalse(bridge.reportPlaybackEvent(event(position = 50_000L, listened = 1_000L, at = T0)).sent)

        assertEquals(50_000L, bridge.preparePlayback(ITEM_ID, null).getOrThrow().initialPositionMs)
    }

    @Test
    fun unsentLocalPositionLosesAgainstNewerServerPosition() = runBlocking {
        val server = newServer()
        server.reply = { call -> if (call.path.endsWith("/sync")) 500 to "{}" else standardReply(call) }
        server.progress = progressJson(currentTimeSec = 120L, lastUpdateMs = T0 + 1_000L)
        val bridge = bridge(FakeEnvironment(account("acc-a", server.baseUrl)))
        assertFalse(bridge.reportPlaybackEvent(event(position = 50_000L, listened = 1_000L, at = T0)).sent)

        assertEquals(120_000L, bridge.preparePlayback(ITEM_ID, null).getOrThrow().initialPositionMs)
    }

    @Test
    fun millisecondsAreCarriedOverBetweenSyncs() = runBlocking {
        val server = newServer()
        val env = FakeEnvironment(account("acc-a", server.baseUrl))
        val bridge = bridge(env)

        repeat(15) { i ->
            assertTrue(bridge.reportPlaybackEvent(event(position = 10_000L + i * 1400L, listened = 1_400L, at = T0 + i * 1400L)).sent)
        }

        assertEquals(21L, server.syncCalls().sumOf { it.listenedSeconds() })
        assertEquals(0, bridge.flushPendingEvents())
    }

    @Test
    fun listeningStaysWithTheAccountItStartedWith() = runBlocking {
        val serverA = newServer()
        val serverB = newServer()
        val env = FakeEnvironment(account("acc-a", serverA.baseUrl))
        val cache = LocalCacheStore(context)
        val bridge = bridge(env, cache)
        bridge.preparePlayback(ITEM_ID, null).getOrThrow()

        env.account = account("acc-b", serverB.baseUrl)
        assertFalse(bridge.reportPlaybackEvent(event(position = 50_000L, listened = 4_000L, at = T0)).sent)
        assertTrue(serverB.calls.isEmpty())
        assertNull(cache.getProgress(ITEM_ID, null, "acc-b"))

        env.account = account("acc-a", serverA.baseUrl)
        assertEquals(1, bridge.flushPendingEvents())
        assertEquals(4L, serverA.syncCalls().single().listenedSeconds())
    }

    @Test
    fun aRefusedEntryDoesNotHoldUpTheOthers() = runBlocking {
        val server = newServer()
        val env = FakeEnvironment(account("acc-a", closedUrl()))
        val bridge = bridge(env)
        bridge.reportPlaybackEvent(event(position = DURATION_MS, listened = 1_000L, at = T0, sessionId = "srv-gone", finished = true))
        bridge.reportPlaybackEvent(event(position = 9_000L, listened = 2_000L, at = T0 + 1, sessionId = "srv-2"))
        server.reply = { call -> if (call.method == "PATCH") 404 to "{}" else standardReply(call) }
        env.account = account("acc-a", server.baseUrl)

        assertEquals(1, bridge.flushPendingEvents())
        assertTrue(server.syncCalls().any { it.path == "/api/session/srv-2/sync" })
    }

    @Test
    fun aBookStoppedJustBeforeTheEndKeepsItsPlace() = runBlocking {
        val server = newServer()
        server.progress = progressJson(currentTimeSec = 297L, lastUpdateMs = T0)
        val bridge = bridge(FakeEnvironment(account("acc-a", server.baseUrl)))

        assertEquals(297_000L, bridge.preparePlayback(ITEM_ID, null).getOrThrow().initialPositionMs)
    }

    @Test
    fun oneUnreadableEntryDoesNotCostTheOtherPlaces() {
        val cache = LocalCacheStore(context)
        fun progress(item: String, at: Long) = PlaybackProgress(item, "acc-a", null, at, DURATION_MS, updatedAtMs = T0)
        cache.saveProgress(progress("one", 1_000L))
        cache.saveProgress(progress("two", 2_000L))
        val file = File(context.filesDir, "cache/playback_progress.json")
        file.writeText(file.readText().replace("\"positionMs\":1000", "\"positionMs\":\"?\""))

        cache.saveProgress(progress("three", 3_000L))

        assertEquals(2_000L, cache.getProgress("two", null, "acc-a")?.positionMs)
        assertEquals(3_000L, cache.getProgress("three", null, "acc-a")?.positionMs)
        assertTrue(File(context.filesDir, "cache/playback_progress.json.damaged").exists())
    }

    private fun newServer(): FakeAbs = FakeAbs().also { servers += it }

    private fun closedUrl(): String {
        val socket = ServerSocket(0)
        val port = socket.localPort
        socket.close()
        return "http://127.0.0.1:$port"
    }

    private fun account(id: String, baseUrl: String) = ServerAccount(
        id = id,
        name = id,
        baseUrl = baseUrl,
        username = "user-$id",
        authType = AuthType.API_TOKEN,
        accessToken = "token-$id",
        activeLibraryId = "lib-1",
    )

    private fun bridge(env: FakeEnvironment, cache: LocalCacheStore = LocalCacheStore(context)) = AbsPlaybackBridge(
        appContext = context,
        env = env,
        cacheStore = cache,
        apiClientProvider = {
            AbsApiClient(
                baseUrl = env.account?.baseUrl,
                authHeaders = env.authHeaders(),
                trustAllCerts = false,
            )
        },
    )

    private fun event(
        position: Long,
        listened: Long,
        at: Long,
        sessionId: String? = SERVER_SESSION,
        finished: Boolean = false,
    ) = PlaybackEvent(
        eventId = UUID.randomUUID().toString(),
        sessionId = sessionId,
        itemId = ITEM_ID,
        episodeId = null,
        positionMs = position,
        listenedMs = listened,
        durationMs = DURATION_MS,
        reason = PlaybackEventReason.PERIODIC,
        markFinished = finished,
        occurredAtMs = at,
    )

    private fun snapshot(positionMs: Long) = PlaybackSnapshot(
        entry = QueueEntry(ITEM_ID, null, "The Salt Crown", "Mara Ellison", null, DURATION_MS),
        sessionId = SERVER_SESSION,
        positionMs = positionMs,
        durationMs = DURATION_MS,
        queue = listOf(QueueEntry(ITEM_ID, null, "The Salt Crown", "Mara Ellison", null, DURATION_MS)),
        queueIndex = 0,
    )

    private fun progressJson(currentTimeSec: Long, lastUpdateMs: Long): String =
        """{"libraryItemId":"$ITEM_ID","currentTime":$currentTimeSec,"lastUpdate":$lastUpdateMs,"isFinished":false,"duration":361.11}"""

    private class FakeEnvironment(var account: ServerAccount?) : PlaybackEnvironment {
        override fun activeAccount(): ServerAccount? = account

        override fun authHeaders(): Map<String, String> =
            account?.let { mapOf("Authorization" to "Bearer ${it.accessToken}") }.orEmpty()

        override fun activeLibraryId(): String? = account?.activeLibraryId

        override fun rememberLibrary(libraryId: String) = Unit

        override fun playbackSettings(): PlaybackSettings = PlaybackSettings()

        override fun localTracks(itemId: String, episodeId: String?): List<DownloadTrack>? = null

        override fun completedDownloads(): List<DownloadEntry> = emptyList()
    }

    private class FakeAbs : AutoCloseable {
        data class Call(val method: String, val path: String, val body: String) {
            fun listenedSeconds(): Long = Regex("\"timeListen(?:ed|ing)\":(-?\\d+)").find(body)!!.groupValues[1].toLong()
        }

        val calls = CopyOnWriteArrayList<Call>()
        @Volatile
        var reply: (Call) -> Pair<Int, String> = { call -> standardReply(call) }

        @Volatile
        var progress: String? = null
        private val http: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        val baseUrl: String

        init {
            http.createContext("/") { exchange ->
                val call = Call(
                    method = exchange.requestMethod,
                    path = exchange.requestURI.path,
                    body = exchange.requestBody.bufferedReader().readText(),
                )
                calls += call
                val (code, text) = if (call.method == "GET" && call.path.startsWith("/api/me/progress/")) {
                    progress?.let { 200 to it } ?: (404 to "{}")
                } else {
                    reply(call)
                }
                val bytes = text.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1L else bytes.size.toLong())
                exchange.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
                exchange.close()
            }
            http.executor = Executors.newCachedThreadPool()
            http.start()
            baseUrl = "http://127.0.0.1:${http.address.port}"
        }

        fun syncCalls(): List<Call> = calls.filter { it.method == "POST" && it.path.endsWith("/sync") }

        override fun close() {
            http.stop(0)
        }
    }

    private companion object {
        const val ITEM_ID = "4c0fedbd-621d-48b0-b43d-eac1ca84b418"
        const val SERVER_SESSION = "srv-1"
        const val DURATION_MS = 361_110L
        const val T0 = 1_800_000_000_000L

        val playJson: String by lazy {
            checkNotNull(AbsPlaybackBridgeTest::class.java.getResourceAsStream("/abs/play.json")) {
                "abs/play.json is missing from the test resources"
            }.bufferedReader().use { it.readText() }
        }

        fun standardReply(call: FakeAbs.Call): Pair<Int, String> = when {
            call.method == "POST" && call.path == "/api/items/$ITEM_ID/play" -> 200 to playJson
            call.path.endsWith("/sync") || call.path == "/api/session/local" -> 200 to "{}"
            call.method == "PATCH" -> 200 to "{}"
            else -> 404 to "{}"
        }
    }
}
