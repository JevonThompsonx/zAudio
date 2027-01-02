package com.jsquared.zaudio.localai

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [36])
class PhoneModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(600_000) { (it % 251).toByte() }
    private val opens = AtomicInteger()
    private val engine = FakeEngine()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val releaseResponse = CountDownLatch(1)
    private val serverPaused = CountDownLatch(1)
    private var serveBytes = content
    private var pauseAfterBytes = 0
    private lateinit var server: HttpServer
    private var port = 0

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/a.bin") { exchange ->
            opens.incrementAndGet()
            val data = serveBytes
            val range = exchange.requestHeaders.getFirst("Range")
            val offset = if (range != null) range.removePrefix("bytes=").substringBefore('-').toLong() else 0L
            val resumed = range != null && offset in 0..data.size
            val status = if (resumed) 206 else 200
            val bodyLength = if (resumed) data.size - offset.toInt() else data.size
            exchange.responseHeaders.set("Content-Length", bodyLength.toString())
            if (resumed) exchange.responseHeaders.set("Content-Range", "bytes $offset-${data.size - 1}/${data.size}")
            exchange.sendResponseHeaders(status, bodyLength.toLong())
            exchange.responseBody.use { out ->
                var written = 0
                val buffer = ByteArray(16_384)
                while (written < bodyLength) {
                    val chunk = minOf(buffer.size, bodyLength - written)
                    System.arraycopy(data, offset.toInt() + written, buffer, 0, chunk)
                    try {
                        out.write(buffer, 0, chunk)
                    } catch (_: IOException) {
                        return@createContext
                    }
                    written += chunk
                    if (pauseAfterBytes > 0 && written >= pauseAfterBytes) {
                        // Give the test time to cancel while the response is still open.
                        serverPaused.countDown()
                        releaseResponse.await(5, TimeUnit.SECONDS)
                    }
                }
            }
        }
        server.start()
        port = server.address.port
    }

    @After
    fun tearDown() {
        releaseResponse.countDown()
        server.stop(0)
        scope.cancel()
    }

    private fun sha(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun model(): LocalModel =
        LocalModel(
            id = "test",
            credit = "Test 0.8B · Apache 2.0",
            files = listOf(ModelFile("a.bin", "http://127.0.0.1:$port/a.bin", content.size.toLong(), sha(content))),
            minRamGb = 0,
            contextTokens = 1024,
            writes = true,
        )

    private fun prefs(): SharedPreferences {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return context.getSharedPreferences("phone_model_test_${System.nanoTime()}", Context.MODE_PRIVATE)
    }

    private fun phoneModel(
        models: List<LocalModel> = listOf(model()),
        free: Long = Long.MAX_VALUE,
        prefs: SharedPreferences = prefs(),
        idleMs: Long = 90_000L,
    ): PhoneModel {
        val store = ModelStore(File(folder.root, "store"), HttpModelSource(), { free })
        val idle = IdleEngine<TextEngine>(scope, idleMs) { engine }
        val downloads = ModelDownloads(store, scope, models, beforeDelete = { idle.release() })
        return PhoneModel(scope, store, downloads, idle, PhoneSupport(models, 8.0), prefs)
    }

    private fun part() = File(folder.root, "store/test/a.bin.part")

    private fun installedFile() = File(folder.root, "store/test/a.bin")

    private suspend fun PhoneModel.await(predicate: (PhoneModelState) -> Boolean) {
        withTimeout(5_000) { state.first(predicate) }
    }

    @Test
    fun `state describes the models this phone can run`() =
        runBlocking {
            val phone = phoneModel()
            val state = phone.state.value
            assertTrue(state.supported)
            assertNull(state.unsupportedReason)
            assertEquals(1, state.models.size)
            val info = state.models.first()
            assertEquals("test", info.id)
            assertEquals("Test 0.8B", info.name)
            assertEquals("Test 0.8B · Apache 2.0", info.credit)
            assertTrue(info.purpose.contains("sentences"))
            assertEquals(content.size.toLong(), info.bytes)
            assertFalse(info.installed)
            assertFalse(info.downloading)
            assertFalse(info.tooBig)
            assertNull(state.error)
        }

    @Test
    fun `a phone without the native library says why it is not supported`() =
        runBlocking {
            val phone = phoneModel(models = emptyList())
            val state = phone.state.value
            assertFalse(state.supported)
            assertNotNull(state.unsupportedReason)
            assertTrue(state.models.isEmpty())
        }

    @Test
    fun `choose is remembered in its own preferences`() =
        runBlocking {
            val prefs = prefs()
            val phone = phoneModel(prefs = prefs)
            phone.choose("test")
            assertEquals("test", phone.state.value.chosenId)
            assertEquals("test", prefs.getString("chosen_model", null))

            val reopened = phoneModel(prefs = prefs)
            assertEquals("test", reopened.state.value.chosenId)

            phone.choose(null)
            assertNull(phone.state.value.chosenId)
            assertNull(prefs.getString("chosen_model", null))

            val error = runCatching { phone.choose("missing") }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            val message = phone.state.value.error
            assertTrue(message!!.contains("no such model"))
        }

    @Test
    fun `remove deletes the model and clears the choice`() =
        runBlocking {
            val prefs = prefs()
            val phone = phoneModel(prefs = prefs)
            phone.download("test")
            phone.await { it.models.first().installed }
            phone.choose("test")
            phone.remove("test")
            phone.await { !it.models.first().installed }
            assertNull(phone.state.value.chosenId)
            assertNull(prefs.getString("chosen_model", null))
            assertFalse(installedFile().exists())
            assertFalse(part().exists())
        }

    @Test
    fun `cancelDownload keeps the partial file for a resume`() =
        runBlocking {
            pauseAfterBytes = 100_000
            val phone = phoneModel()
            phone.download("test")
            phone.await { it.models.first().downloading }
            assertTrue(serverPaused.await(5, TimeUnit.SECONDS))
            // The server has sent the bytes; the phone may still be writing them.
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (part().length() < 100_000 && System.nanoTime() < end) Thread.sleep(10)
            phone.cancelDownload("test")
            phone.await { !it.models.first().downloading }
            assertTrue(part().exists())
            assertTrue(part().length() >= 100_000)
            assertFalse(installedFile().exists())
            assertNull(phone.state.value.error)

            pauseAfterBytes = 0
            releaseResponse.countDown()
            phone.download("test")
            phone.await { it.models.first().installed }
            assertEquals(content.size.toLong(), installedFile().length())
        }

    @Test
    fun `a wrong hash is refused and never installed`() =
        runBlocking {
            serveBytes = content.copyOf().also { it[5] = 99 }
            val phone = phoneModel()
            phone.download("test")
            phone.await { it.error != null || it.models.first().error != null }
            val state = phone.state.value
            val error = state.error ?: state.models.first().error
            assertTrue(error!!.contains("damaged"))
            assertFalse(state.models.first().installed)
            assertFalse(part().exists())
        }

    @Test
    fun `too little space refuses the download before it starts`() =
        runBlocking {
            val phone = phoneModel(free = 10)
            phone.download("test")
            phone.await { it.error != null }
            val state = phone.state.value
            assertTrue(state.error!!.contains("free space"))
            assertEquals(0, opens.get())
            assertFalse(state.models.first().installed)
        }

    @Test
    fun `answer uses the chosen model and cancellation stops it`() =
        runBlocking {
            val phone = phoneModel()
            phone.download("test")
            phone.await { it.models.first().installed }
            phone.choose("test")

            val started = CompletableDeferred<Unit>()
            val sawCancel = CompletableDeferred<Unit>()
            engine.onGenerate = { _, _, _ ->
                started.complete(Unit)
                try {
                    delay(60_000)
                    "too late"
                } catch (e: CancellationException) {
                    sawCancel.complete(Unit)
                    throw e
                }
            }
            val job = launch { phone.answer("system", "question") }
            started.await()
            job.cancel()
            val cancelled = runCatching { job.join() }
            assertTrue(cancelled.isSuccess)
            withTimeout(2_000) { sawCancel.await() }
            val errorText = phone.state.value.error
            assertFalse(errorText?.contains("did not work") ?: false)

            engine.onGenerate = { system, user, most ->
                assertEquals("system", system)
                assertEquals("question", user)
                assertEquals(PhoneTextLimits.OUTPUT_TOKENS, most)
                "  a plain answer  "
            }
            assertEquals("a plain answer", phone.answer("system", "question"))
            assertNull(phone.state.value.error)
        }

    @Test
    fun `answer without a downloaded model fails in plain words`() =
        runBlocking {
            val phone = phoneModel()
            val error = runCatching { phone.answer("", "question") }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertTrue(error!!.message!!.contains("Download a model"))
            val message = phone.state.value.error
            assertTrue(message!!.contains("Download a model"))
        }

    @Test
    fun `low memory frees the engine`() =
        runBlocking {
            val phone = phoneModel()
            phone.download("test")
            phone.await { it.models.first().installed }
            assertEquals("ok", phone.answer("", "question"))
            assertFalse(engine.closed)
            phone.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
            withTimeout(2_000) { engine.closedSignal.await() }
            assertTrue(engine.closed)
        }

    private class FakeEngine : TextEngine {
        var onGenerate: suspend (String, String, Int) -> String = { _, _, _ -> "ok" }
        var closed = false
        val closedSignal = CompletableDeferred<Unit>()

        override suspend fun generate(
            system: String,
            user: String,
            most: Int,
        ): String = onGenerate(system, user, most)

        override fun close() {
            closed = true
            closedSignal.complete(Unit)
        }
    }
}
