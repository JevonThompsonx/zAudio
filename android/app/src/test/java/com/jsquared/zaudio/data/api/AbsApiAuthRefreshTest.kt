package com.jsquared.zaudio.data.api

import com.jsquared.zaudio.data.auth.AuthRepository
import com.jsquared.zaudio.data.auth.AuthSessionStore
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.auth.AuthType
import com.jsquared.zaudio.data.auth.ServerAccount
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AbsApiAuthRefreshTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `an account removed while its token refreshes stays removed`() = runBlocking {
        LocalServer().use { server ->
            val repo = AuthRepository(InMemoryAuthSessionStore())
            val account = ServerAccount(
                id = "u1", name = "test", baseUrl = server.baseUrl, username = "root",
                authType = AuthType.PASSWORD, accessToken = "old", refreshToken = "refresh-1",
            )
            repo.saveForTest(account)
            server.onRoute("POST", "/auth/refresh") { exchange ->
                repo.removeAccount("u1")
                server.reply(exchange, 200, """{"user":{"id":"u1","username":"root","accessToken":"new"}}""".toByteArray())
            }

            assertEquals(false, repo.refreshToken("u1"))
            assertEquals(com.jsquared.zaudio.data.auth.AuthState.SignedOut, repo.authState.value)
            assertTrue(repo.authHeaders("u1").isEmpty())
        }
    }

    @Test
    fun `parallel 401s trigger one refresh and retries use the new token`() = runBlocking {
        val refreshCalls = AtomicInteger(0)
        val seenAuthHeaders = Collections.synchronizedList(mutableListOf<String>())
        val releaseRefresh = CountDownLatch(1)
        val refreshStarted = CountDownLatch(1)

        server.createContext("/auth/refresh") { exchange ->
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val refreshHeader = exchange.requestHeaders.getFirst("x-refresh-token")
            refreshCalls.incrementAndGet()
            refreshStarted.countDown()
            // Hold the refresh so parallel requests pile up behind it.
            releaseRefresh.await(5, TimeUnit.SECONDS)
            val response = """
                {
                  "user": {
                    "id": "u1",
                    "username": "root",
                    "accessToken": "new-access",
                    "refreshToken": "new-refresh"
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            // Sanity: refresh must present the refresh token.
            if (refreshHeader != "refresh-1" || !body.contains("{}")) {
                exchange.sendResponseHeaders(500, 0)
                exchange.responseBody.close()
                return@createContext
            }
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }

        server.createContext("/api/me") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            seenAuthHeaders += auth
            val responseBody: String
            val status: Int
            if (auth == "Bearer new-access") {
                status = 200
                responseBody = """{"id":"u1","username":"root"}"""
            } else {
                status = 401
                responseBody = """{"error":"Unauthorized"}"""
            }
            val bytes = responseBody.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        val store = InMemoryAuthSessionStore()
        val repo = AuthRepository(store)
        repo.saveForTest(
            ServerAccount(
                id = "u1",
                name = "test",
                baseUrl = baseUrl,
                username = "root",
                authType = AuthType.PASSWORD,
                accessToken = "old-access",
                refreshToken = "refresh-1",
            ),
        )
        // Use a real client against the local server for refresh.
        repo.refreshClientFactory = { account ->
            AbsApiClient(
                baseUrl = account.baseUrl,
                trustAllCerts = account.trustAllCerts,
            )
        }

        val api = AbsApiClient(
            baseUrl = baseUrl,
            authHeadersProvider = { repo.authHeaders() },
            onUnauthorized = { repo.refreshActiveToken() },
        )

        // Release refresh after the first refresh request has actually started.
        val releaser = async(Dispatchers.IO) {
            assertTrue(refreshStarted.await(5, TimeUnit.SECONDS))
            // Give the other requests time to hit 401 and pile up.
            Thread.sleep(150)
            releaseRefresh.countDown()
        }

        val results = (1..4).map {
            async(Dispatchers.IO) { api.getMe() }
        }.awaitAll()
        releaser.await()

        assertEquals(4, results.size)
        assertTrue(results.all { it.username == "root" })
        assertEquals("Only one refresh call should be made", 1, refreshCalls.get())

        // Every successful response came after a retry with the new token.
        assertTrue(seenAuthHeaders.any { it == "Bearer old-access" })
        assertTrue(seenAuthHeaders.any { it == "Bearer new-access" })
        assertTrue("No request should keep using the old token after refresh", seenAuthHeaders.takeLast(4).all { it == "Bearer new-access" })

        val state = repo.authState.value as AuthState.SignedIn
        assertEquals("new-access", state.account.accessToken)
        assertEquals("new-refresh", state.account.refreshToken)
    }
}

private class InMemoryAuthSessionStore : AuthSessionStore {
    private var json: String? = null
    override fun loadJson(): String? = json
    override fun saveJson(json: String) { this.json = json }
    override fun clear() { json = null }
}

private fun AuthRepository.saveForTest(account: ServerAccount) {
    addAccount(account)
}
