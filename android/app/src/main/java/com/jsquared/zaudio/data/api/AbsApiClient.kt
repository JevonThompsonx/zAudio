package com.jsquared.zaudio.data.api

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
private data class PingResponse(val success: Boolean? = null)

@Serializable
private data class CreateCollectionRequest(
    val libraryId: String,
    val name: String,
    val description: String? = null,
)

@Serializable
private data class CreatePlaylistRequest(
    val libraryId: String,
    val name: String,
    val description: String? = null,
)

data class ServerConnection(
    val baseUrl: String? = null,
    val authHeaders: Map<String, String>? = null,
    val trustAllCerts: Boolean = false,
)

class AbsApiClient(
    private val baseUrl: String? = null,
    var authHeaders: Map<String, String>? = null,
    private val trustAllCerts: Boolean = false,
    private val onUnauthorized: (suspend () -> Boolean)? = null,
) {
    private val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
        if (trustAllCerts) {
            val trustManager = TrustAllTrustManager()
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf(trustManager), null)
            builder.sslSocketFactory(sslContext.socketFactory, trustManager)
        }
        builder.build()
    }

    // ------------------------------------------------------------------
    // plumbing
    // ------------------------------------------------------------------

    private fun isAuthPath(path: String): Boolean {
        return path.startsWith("/login") || path.startsWith("/auth/") || path.startsWith("/api/authorize")
    }

    private fun buildQuery(vararg pairs: Pair<String, Any?>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((key, value) in pairs) {
            if (value != null) {
                result[key] = value.toString()
            }
        }
        return result
    }

    private fun buildUrl(path: String, query: Map<String, String>): String {
        val base = baseUrl ?: throw IllegalStateException("AbsApiClient has no baseUrl")
        val url = base.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid baseUrl: $base")
        val resolved = url.resolve(path) ?: throw IllegalArgumentException("Cannot resolve $path against $base")
        var result = resolved
        if (query.isNotEmpty()) {
            val builder = result.newBuilder()
            for ((key, value) in query) {
                builder.addQueryParameter(key, value)
            }
            result = builder.build()
        }
        return result.toString()
    }

    private fun jsonBody(body: Any?): RequestBody? {
        if (body == null) return null
        val text = when (body) {
            is LoginRequest -> AbsJson.encodeToString(LoginRequest.serializer(), body)
            is PlayRequest -> AbsJson.encodeToString(PlayRequest.serializer(), body)
            is SyncSessionRequest -> AbsJson.encodeToString(SyncSessionRequest.serializer(), body)
            is ProgressPatchRequest -> AbsJson.encodeToString(ProgressPatchRequest.serializer(), body)
            is BookmarkRequest -> AbsJson.encodeToString(BookmarkRequest.serializer(), body)
            is CreateCollectionRequest -> AbsJson.encodeToString(CreateCollectionRequest.serializer(), body)
            is CreatePlaylistRequest -> AbsJson.encodeToString(CreatePlaylistRequest.serializer(), body)
            is LocalSessionSyncRequest -> AbsJson.encodeToString(LocalSessionSyncRequest.serializer(), body)
            else -> throw IllegalArgumentException("Unsupported request body: ${body.javaClass}")
        }
        return text.toRequestBody(JSON_MEDIA_TYPE)
    }

    private suspend fun execute(request: Request): Response {
        return suspendCancellableCoroutine { waiting ->
            val call = client.newCall(request)
            waiting.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (waiting.isActive) {
                            waiting.resumeWithException(e)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (waiting.isActive) {
                            waiting.resume(response) { _, res, _ -> res.close() }
                        } else {
                            response.close()
                        }
                    }
                },
            )
        }
    }

    private suspend fun http(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: Any? = null,
        allowUnauthorizedRecovery: Boolean = true,
    ): String {
        val url = buildUrl(path, query)
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .method(method, jsonBody(body))
            .apply {
                val headers = authHeaders
                if (headers != null) {
                    for ((key, value) in headers) {
                        header(key, value)
                    }
                }
            }
            .build()
        val response = try {
            execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(0, "Network error: ${e.message}")
        }
        return try {
            if (!response.isSuccessful) {
                val code = response.code
                val text = response.body?.string() ?: ""
                if (code == 401 && !isAuthPath(path) && allowUnauthorizedRecovery) {
                    val hook = onUnauthorized
                    val proceed = if (hook != null) hook() else false
                    if (proceed) {
                        return http(method, path, query, body, false)
                    }
                }
                throw ApiException(code, "API error $code: $text")
            }
            response.body?.string() ?: ""
        } finally {
            response.close()
        }
    }

    private inline fun <reified T> decode(text: String): T = AbsJson.decodeFromString(serializer<T>(), text)

    // ------------------------------------------------------------------
    // endpoints
    // ------------------------------------------------------------------

    suspend fun ping(): Boolean {
        val text = http("GET", "/ping")
        val response = decode<PingResponse>(text)
        return response.success ?: false
    }

    suspend fun serverStatus(): ServerStatus {
        val text = http("GET", "/status")
        return decode(text)
    }

    suspend fun login(username: String, password: String): LoginResponse {
        val text = http("POST", "/login", body = LoginRequest(username, password))
        return decode(text)
    }

    suspend fun authorize(): LoginResponse {
        val text = http("POST", "/api/authorize")
        return decode(text)
    }

    suspend fun refresh(): RefreshResponse {
        val text = http("POST", "/auth/refresh")
        return decode(text)
    }

    suspend fun logout() {
        http("POST", "/logout")
    }

    suspend fun completeOidcCallback(code: String, state: String, codeVerifier: String): LoginResponse {
        val text = http(
            "GET",
            "/auth/openid/callback",
            buildQuery(
                "code" to code,
                "state" to state,
                "code_verifier" to codeVerifier,
            ),
        )
        return decode(text)
    }

    suspend fun getLibraries(): LibrariesResponse {
        val text = http("GET", "/api/libraries")
        return decode(text)
    }

    suspend fun getPersonalized(libraryId: String): List<AbsPersonalizedShelf> {
        val text = http("GET", "/api/libraries/$libraryId/personalized")
        return AbsJson.decodeFromString(ListSerializer(AbsPersonalizedShelf.serializer()), text)
    }

    suspend fun getLibraryItems(
        libraryId: String,
        limit: Int?,
        page: Int?,
        sort: String?,
        desc: Boolean?,
        filter: String?,
    ): LibraryItemsResponse {
        val q = buildQuery(
            "limit" to limit,
            "offset" to page,
            "sort" to sort,
            "desc" to desc?.toString(),
            "filter" to filter,
        )
        val text = http("GET", "/api/libraries/$libraryId/items", q)
        return decode(text)
    }

    suspend fun search(libraryId: String, query: String): AbsSearchResponse {
        val text = http("GET", "/api/libraries/$libraryId/search", buildQuery("q" to query))
        return decode(text)
    }

    suspend fun getItem(itemId: String): AbsLibraryItem {
        val text = http("GET", "/api/items/$itemId")
        return decode(text)
    }

    suspend fun getSeries(
        libraryId: String,
        limit: Int?,
        page: Int?,
        sort: String?,
        desc: Boolean?,
    ): SeriesListResponse {
        val q = buildQuery(
            "limit" to limit,
            "offset" to page,
            "sort" to sort,
            "desc" to desc?.toString(),
        )
        val text = http("GET", "/api/libraries/$libraryId/series", q)
        return decode(text)
    }

    suspend fun getSeriesDetail(seriesId: String): AbsSeries {
        val text = http("GET", "/api/series/$seriesId")
        return decode(text)
    }

    suspend fun getAuthors(libraryId: String): AuthorsListResponse {
        val text = http("GET", "/api/libraries/$libraryId/authors")
        return decode(text)
    }

    suspend fun getAuthorDetail(authorId: String): AbsAuthor {
        val text = http("GET", "/api/authors/$authorId")
        return decode(text)
    }

    suspend fun getCollections(libraryId: String): CollectionsResponse {
        val text = http("GET", "/api/libraries/$libraryId/collections")
        return decode(text)
    }

    suspend fun getCollectionDetail(id: String): AbsCollection {
        val text = http("GET", "/api/collections/$id")
        return decode(text)
    }

    suspend fun createCollection(libraryId: String, name: String?, description: String?): AbsCollection {
        val text = http(
            "POST",
            "/api/collections",
            body = CreateCollectionRequest(libraryId, name ?: "", description),
        )
        return decode(text)
    }

    suspend fun deleteCollection(id: String) {
        http("DELETE", "/api/collections/$id")
    }

    suspend fun getPlaylists(libraryId: String): PlaylistsResponse {
        val text = http("GET", "/api/libraries/$libraryId/playlists")
        return decode(text)
    }

    suspend fun getPlaylistDetail(id: String): AbsPlaylist {
        val text = http("GET", "/api/playlists/$id")
        return decode(text)
    }

    suspend fun createPlaylist(libraryId: String, name: String?, description: String?): AbsPlaylist {
        val text = http(
            "POST",
            "/api/playlists",
            body = CreatePlaylistRequest(libraryId, name ?: "", description),
        )
        return decode(text)
    }

    suspend fun deletePlaylist(id: String) {
        http("DELETE", "/api/playlists/$id")
    }

    suspend fun startPlaybackSession(itemId: String, episodeId: String?, forceDirectPlay: Boolean): AbsPlaybackSession {
        val path = if (episodeId == null) "/api/items/$itemId/play" else "/api/items/$itemId/play/$episodeId"
        val text = http("POST", path, body = PlayRequest(forceDirectPlay = forceDirectPlay))
        return decode(text)
    }

    suspend fun syncPlaybackSession(
        sessionId: String,
        currentTime: Long?,
        timeListened: Long?,
        duration: Long?,
    ) {
        val body = SyncSessionRequest(currentTime = currentTime, timeListened = timeListened, duration = duration)
        http("POST", "/api/session/$sessionId/sync", body = body)
    }

    suspend fun closePlaybackSession(
        sessionId: String,
        currentTime: Long?,
        timeListened: Long?,
        duration: Long?,
    ) {
        val body = SyncSessionRequest(currentTime = currentTime, timeListened = timeListened, duration = duration)
        http("POST", "/api/session/$sessionId/close", body = body)
    }

    suspend fun syncLocalSession(request: LocalSessionSyncRequest) {
        http("POST", "/api/session/local", body = request)
    }

    suspend fun getMe(): AbsUser {
        val text = http("GET", "/api/me")
        return decode(text)
    }

    /** Saved progress of one item or episode. The server answers 404 when there is none. */
    suspend fun getProgress(itemId: String, episodeId: String?): AbsMediaProgress {
        val path = if (episodeId == null) "/api/me/progress/$itemId" else "/api/me/progress/$itemId/$episodeId"
        val text = http("GET", path)
        return decode(text)
    }

    suspend fun updateProgress(
        itemId: String,
        episodeId: String?,
        currentTime: Long?,
        duration: Long?,
        isFinished: Boolean?,
    ) {
        val path = if (episodeId == null) "/api/me/progress/$itemId" else "/api/me/progress/$itemId/$episodeId"
        val body = ProgressPatchRequest(currentTime = currentTime, duration = duration, isFinished = isFinished)
        http("PATCH", path, body = body)
    }

    suspend fun removeProgress(progressId: String) {
        http("DELETE", "/api/me/progress/$progressId/remove-from-continue-listening")
    }

    suspend fun createBookmark(itemId: String, time: Long?, title: String?): AbsBookmark {
        val text = http(
            "POST",
            "/api/me/item/$itemId/bookmark",
            body = BookmarkRequest(time = time, title = title),
        )
        return decode(text)
    }

    suspend fun updateBookmark(itemId: String, time: Long?, title: String?): AbsBookmark {
        val text = http(
            "PATCH",
            "/api/me/item/$itemId/bookmark",
            body = BookmarkRequest(time = time, title = title),
        )
        return decode(text)
    }

    suspend fun deleteBookmark(itemId: String, time: Long?) {
        val path = "/api/me/item/$itemId/bookmark" + (time?.let { "/$it" } ?: "")
        http("DELETE", path)
    }

    suspend fun getListeningStats(): AbsListeningStats {
        val text = http("GET", "/api/me/listening-stats")
        return decode(text)
    }

    suspend fun getListeningSessions(itemsPerPage: Int?, page: Int?): ListeningSessionsResponse {
        val q = buildQuery(
            "itemsPerPage" to itemsPerPage,
            "page" to page,
        )
        val text = http("GET", "/api/me/listening-sessions", q)
        return decode(text)
    }
}

private class TrustAllTrustManager : X509TrustManager {
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
