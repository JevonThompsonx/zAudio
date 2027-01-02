package com.jsquared.zaudio.assistant

import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections

class ServicesTest {
    private lateinit var http: RecordingHttpServer

    @Before
    fun setUp() {
        http = RecordingHttpServer()
    }

    @After
    fun tearDown() {
        http.close()
    }

    @Test
    fun `a failure is told in words, without the address or the key`() = runBlocking {
        val ai = AiServer(Service(http.base, "k"))

        http.respondJson(401, "{}")
        assertEquals(
            SERVER_KEY_REFUSED,
            assertThrowsSuspend(AiException::class.java) { ai.chat("s", "u") }.message,
        )

        http.respondJson(503, """{"detail":"Busy."}""")
        assertEquals(
            "Busy.",
            assertThrowsSuspend(AiException::class.java) { ai.chat("s", "u") }.message,
        )

        http.respondText(500, "<html>")
        assertEquals(
            serverAnswered(500),
            assertThrowsSuspend(AiException::class.java) { ai.chat("s", "u") }.message,
        )

        val dead = RecordingHttpServer()
        val deadBase = dead.base
        dead.close()
        val unreachable = AiServer(Service(deadBase, "k"))
        assertEquals(
            SERVER_UNREACHABLE,
            assertThrowsSuspend(AiException::class.java) { unreachable.chat("s", "u") }.message,
        )
    }

    @Test
    fun `the server says whether its text model is ready`() = runBlocking<Unit> {
        val ai = AiServer(Service(http.base, "k"))

        http.respondJson(200, """{"text":{"model":"small","ready":true}}""")
        assertEquals("small", ai.textModel())

        http.respondJson(200, """{"text":{"model":"small","ready":false}}""")
        assertNull(ai.textModel())

        http.respondJson(200, """{"ok":true}""")
        assertThrowsSuspend(AiException::class.java) { ai.textModel() }
    }

    @Test
    fun `zMedia lists the books asked for, and knows what is there`() = runBlocking {
        val zmedia = ZMedia(Service(http.base, "k"))

        http.respondJson(
            200,
            """
            {"requests":[
              {"kind":"book","title":"Dune","state":"searching"},
              {"kind":"comic","title":"Saga","state":"searching"},
              {"kind":"book","title":"Emma","state":"cancelled"}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("Dune"), zmedia.asked().map { it.title })

        http.respondJson(
            200,
            """
            {"results":[
              {"key":"1","title":"Dune","have":{"id":"x"}},
              {"key":"2","title":"Emma","have":null}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf(true, false), zmedia.searchBooks("x").map { it.have })

        http.respondJson(200, """{"name":"other"}""")
        assertThrowsSuspend(AiException::class.java) { zmedia.check() }

        http.respondJson(200, """{"api":1}""")
        zmedia.check()
    }

    @Test
    fun `the home server gets the secret and no leave to pay`() = runBlocking {
        http.respondJson(200, """{"content":"yes","paid":false}""")
        val ai = AiServer(Service("${http.base}/", "sesame"))

        val answer = ai.chat("system", "user")

        assertEquals("yes", answer)
        val request = http.requests.single()
        assertEquals("/chat", request.path)
        assertEquals("sesame", request.headers.getFirst("X-Auth-Secret"))
        assertNull(request.headers.getFirst("X-Allow-Paid"))
        assertFalse(ai.http.followRedirects)
        val sentBody = String(request.body)
        assertTrue(sentBody.contains("system"))
        assertTrue(sentBody.contains("user"))
        assertEquals(
            "http://ai.home:8766/chat",
            Service("http://ai.home:8766/", "k").uri("chat").toString(),
        )
    }

    @Test
    fun `redirects are not followed, so the secret cannot leave for another host`() = runBlocking {
        val ai = AiServer(Service(http.base, "sesame"))
        http.handler = handler@{ exchange, recorded ->
            if (recorded.path == "/chat") {
                exchange.redirect("${http.base}/elsewhere")
            } else {
                exchange.respondJson(200, """{"content":"followed"}""")
            }
        }

        val error = assertThrowsSuspend(AiException::class.java) { ai.chat("s", "u") }
        assertEquals(serverAnswered(302), error.message)
        assertEquals(listOf("/chat"), http.requests.map { it.path })
    }

    @Test
    fun `zMedia is asked for books only, then to fetch one`() = runBlocking {
        http.handler = { exchange, recorded ->
            when (recorded.path) {
                "/v1/search" -> exchange.respondJson(
                    200,
                    """{"results":[{"key":"readmeabook:book:B1","title":"Dune","by":"Frank Herbert"}]}""",
                )

                "/v1/requests" -> exchange.respondJson(200, "{}")
                else -> exchange.respondJson(404, "{}")
            }
        }
        val zmedia = ZMedia(Service(http.base, "zmm-1"))

        val found = zmedia.searchBooks("dune")
        assertEquals("Dune", found.single().title)
        zmedia.request(found.single().key)

        val search = http.requests.first { it.path == "/v1/search" }
        assertEquals("GET", search.method)
        assertEquals(mapOf("q" to "dune", "kind" to "book"), search.query)

        val request = http.requests.last { it.path == "/v1/requests" }
        assertEquals("""{"key":"readmeabook:book:B1"}""", String(request.body))
        assertEquals("Bearer zmm-1", request.headers.getFirst("Authorization"))
    }

    @Test
    fun `transcribe posts the raw audio and warm posts with no body requirement`() = runBlocking {
        val audio = byteArrayOf(0, 1, 2, 3, 9)
        http.handler = { exchange, recorded ->
            when (recorded.path) {
                "/transcribe" -> exchange.respondJson(200, """{"text":"hello"}""")
                "/warm" -> exchange.respondText(500, "busy")
                else -> exchange.respondJson(404, "{}")
            }
        }
        val ai = AiServer(Service(http.base, "sesame"))

        assertEquals("hello", ai.transcribe(audio))
        val upload = http.requests.first { it.path == "/transcribe" }
        assertEquals("POST", upload.method)
        assertEquals("sesame", upload.headers.getFirst("X-Auth-Secret"))
        assertTrue(
            upload.headers.getFirst("Content-Type")?.startsWith("application/octet-stream") == true,
        )
        assertArrayEquals(audio, upload.body)

        // Warm only saves time: its failure is swallowed.
        ai.warm()
        val warm = http.requests.first { it.path == "/warm" }
        assertEquals("POST", warm.method)
        assertEquals("sesame", warm.headers.getFirst("X-Auth-Secret"))
    }

    @Test
    fun `a bare host name is reached over https`() {
        assertEquals("https://ai.example.com", Service.address(" ai.example.com "))
        assertEquals("http://10.0.0.5:8766", Service.address("http://10.0.0.5:8766"))
        assertEquals("", Service.address(""))
    }
}

class RecordedRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Headers,
    val body: ByteArray,
)

class RecordingHttpServer : AutoCloseable {
    private val server: HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    val port: Int = server.address.port
    val base: String = "http://127.0.0.1:$port"
    val requests = Collections.synchronizedList(mutableListOf<RecordedRequest>())

    @Volatile
    var handler: ((HttpExchange, RecordedRequest) -> Unit)? = null

    fun respondJson(code: Int, body: String) {
        handler = { exchange, _ -> exchange.respondJson(code, body) }
    }

    fun respondText(code: Int, body: String) {
        handler = { exchange, _ -> exchange.respondText(code, body) }
    }

    init {
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.use { it.readBytes() }
            val query = exchange.requestURI.rawQuery
                ?.split("&")
                ?.filter { it.isNotEmpty() }
                ?.associate { part ->
                    val (key, value) = part.split("=", limit = 2)
                    URLDecoder.decode(key, Charsets.UTF_8) to
                        URLDecoder.decode(value ?: "", Charsets.UTF_8)
                }
                ?: emptyMap()
            val recorded = RecordedRequest(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                query = query,
                headers = exchange.requestHeaders,
                body = body,
            )
            requests.add(recorded)
            try {
                (handler ?: { ex, _ -> ex.respondJson(404, "{}") })(exchange, recorded)
            } finally {
                exchange.close()
            }
        }
        server.start()
    }

    override fun close() {
        server.stop(0)
    }
}

fun HttpExchange.respondJson(code: Int, body: String) {
    respond(code, body, "application/json; charset=utf-8")
}

fun HttpExchange.respondText(code: Int, body: String) {
    respond(code, body, "text/plain; charset=utf-8")
}

fun HttpExchange.redirect(location: String) {
    responseHeaders.set("Location", location)
    sendResponseHeaders(302, -1)
}

private fun HttpExchange.respond(code: Int, body: String, contentType: String) {
    val bytes = body.toByteArray(Charsets.UTF_8)
    responseHeaders.set("Content-Type", contentType)
    sendResponseHeaders(code, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}
