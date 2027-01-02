package com.jsquared.zaudio.data.api

import android.util.Log
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okio.buffer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "AbsApi"

private fun safeLogDebug(message: String) {
    try {
        Log.d(TAG, message)
    } catch (_: RuntimeException) {
        // Unit tests run without Android runtime; logging is optional.
    }
}
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

data class ServerConnection(
    val baseUrl: String? = null,
    val authHeaders: Map<String, String>? = null,
    val trustAllCerts: Boolean = false,
)

/**
 * OkHttp client for one Audiobookshelf server.
 *
 * [authHeadersProvider] is read on every request so a refreshed token is used
 * automatically (including retries). [onUnauthorized] performs a single-flight
 * refresh owned by the auth layer and returns true when a retry should happen.
 */
class AbsApiClient(
    baseUrl: String? = null,
    authHeaders: Map<String, String>? = null,
    private val trustAllCerts: Boolean = false,
    private val authHeadersProvider: (() -> Map<String, String>)? = null,
    private val onUnauthorized: (suspend () -> Boolean)? = null,
) {
    private val base: String? = baseUrl?.let { normalizeBaseUrl(it) }

    @Volatile
    var authHeaders: Map<String, String>? = authHeaders

    private val client: OkHttpClient = sharedClient(trustAllCerts)

    /** A book takes minutes to send, and the server works on it before it answers. */
    private val uploadClient: OkHttpClient by lazy {
        client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES).build()
    }

    private fun effectiveHeaders(): Map<String, String> {
        return authHeadersProvider?.invoke() ?: authHeaders ?: emptyMap()
    }

    // ------------------------------------------------------------------ plumbing

    private fun isAuthPath(path: String): Boolean {
        return path.startsWith("/login") ||
            path.startsWith("/auth/") ||
            path.startsWith("/api/authorize") ||
            path.startsWith("/status") ||
            path.startsWith("/ping") ||
            path.startsWith("/healthcheck")
    }

    private fun buildQuery(vararg pairs: Pair<String, Any?>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((key, value) in pairs) {
            if (value != null) result[key] = value.toString()
        }
        return result
    }

    private fun buildUrl(path: String, query: Map<String, String> = emptyMap()): String {
        val root = base ?: throw IllegalStateException("AbsApiClient has no baseUrl")
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val url = StringBuilder(root).append(cleanPath)
        if (query.isNotEmpty()) {
            url.append('?')
            url.append(query.entries.joinToString("&") { (k, v) -> encodeQuery(k) + "=" + encodeQuery(v) })
        }
        return url.toString()
    }

    private fun jsonBody(body: Any?): RequestBody? {
        if (body == null) return null
        val text = when (body) {
            is String -> body
            is LoginRequest -> AbsJson.encodeToString(LoginRequest.serializer(), body)
            is PlayRequest -> AbsJson.encodeToString(PlayRequest.serializer(), body)
            is SyncSessionRequest -> AbsJson.encodeToString(SyncSessionRequest.serializer(), body)
            is LocalSessionSyncRequest -> AbsJson.encodeToString(LocalSessionSyncRequest.serializer(), body)
            is BatchLocalSessionRequest -> AbsJson.encodeToString(BatchLocalSessionRequest.serializer(), body)
            is ProgressPatchRequest -> AbsJson.encodeToString(ProgressPatchRequest.serializer(), body)
            is BookmarkRequest -> AbsJson.encodeToString(BookmarkRequest.serializer(), body)
            is CreateCollectionRequest -> AbsJson.encodeToString(CreateCollectionRequest.serializer(), body)
            is CreatePlaylistRequest -> AbsJson.encodeToString(CreatePlaylistRequest.serializer(), body)
            is AddToCollectionRequest -> AbsJson.encodeToString(AddToCollectionRequest.serializer(), body)
            is BatchCollectionRequest -> AbsJson.encodeToString(BatchCollectionRequest.serializer(), body)
            is AddPlaylistItemRequest -> AbsJson.encodeToString(AddPlaylistItemRequest.serializer(), body)
            is BatchPlaylistRequest -> AbsJson.encodeToString(BatchPlaylistRequest.serializer(), body)
            is UpdateCollectionRequest -> AbsJson.encodeToString(UpdateCollectionRequest.serializer(), body)
            is UpdatePlaylistRequest -> AbsJson.encodeToString(UpdatePlaylistRequest.serializer(), body)
            else -> throw IllegalArgumentException("Unsupported request body: ${body.javaClass}")
        }
        return text.toRequestBody(JSON_MEDIA_TYPE)
    }

    private suspend fun execute(request: Request): Response = client.newCall(request).await()

    private fun requestBuilder(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: Any? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Request.Builder {
        val url = buildUrl(path, query)
        val requestBody = jsonBody(body)
        return Request.Builder()
            .url(url)
            .method(method, requestBody)
            .header("Accept", "application/json")
            .apply {
                for ((k, v) in effectiveHeaders()) header(k, v)
                for ((k, v) in extraHeaders) header(k, v)
            }
    }

    private suspend fun httpRaw(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: Any? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        allowUnauthorizedRecovery: Boolean = true,
    ): String {
        safeLogDebug("$method $path")
        val request = requestBuilder(method, path, query, body, extraHeaders).build()
        val response = try {
            execute(request)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ApiException.network(e)
        }
        response.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.isSuccessful) return text
            val code = resp.code
            if (code == 401 && !isAuthPath(path) && allowUnauthorizedRecovery && onUnauthorized != null) {
                val refreshed = try {
                    onUnauthorized.invoke()
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    // Network failure during refresh must not sign the user out.
                    // Propagate it so the caller sees a connection problem, not a fake 401.
                    if (e.code == 0 || e.canRetry) throw e
                    false
                } catch (_: Exception) {
                    false
                }
                if (refreshed) {
                    // Rebuild the request so it picks up the NEW token from the provider.
                    val retry = requestBuilder(method, path, query, body, extraHeaders).build()
                    val retryResp = try {
                        execute(retry)
                    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        throw ApiException.network(e)
                    }
                    retryResp.use { rr ->
                        val retryText = rr.body?.string().orEmpty()
                        if (rr.isSuccessful) return retryText
                        throw ApiException.fromCode(rr.code, retryText)
                    }
                }
            }
            throw ApiException.fromCode(code, text)
        }
    }

    private suspend inline fun <reified T> http(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: Any? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        allowUnauthorizedRecovery: Boolean = true,
    ): T {
        val text = httpRaw(method, path, query, body, extraHeaders, allowUnauthorizedRecovery)
        if (T::class == String::class) return text as T
        return try {
            // A large library is some megabytes of text. Reading it on the main thread stops the screen.
            withContext(Dispatchers.Default) { AbsJson.decodeFromString<T>(text) }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(-2, "The server returned an unexpected answer.", e)
        }
    }

    private suspend fun httpEmpty(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: Any? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        httpRaw(method, path, query, body, extraHeaders)
    }

    // ------------------------------------------------------------------ Login / status

    suspend fun ping(): Boolean {
        return try {
            val text = httpRaw("GET", "/ping")
            val r = AbsJson.decodeFromString(PingResponse.serializer(), text)
            r.success == true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun serverStatus(): ServerStatus = getStatus()
    suspend fun getStatus(): ServerStatus = http("GET", "/status", allowUnauthorizedRecovery = false)

    suspend fun login(username: String, password: String): LoginResponse {
        return http(
            "POST",
            "/login",
            body = LoginRequest(username = username, password = password),
            extraHeaders = mapOf("x-return-tokens" to "true"),
            allowUnauthorizedRecovery = false,
        )
    }

    suspend fun authorize(): LoginResponse = http("POST", "/api/authorize", body = "{}", allowUnauthorizedRecovery = false)

    /** API token sign-in: use the token as Bearer and check it with POST /api/authorize. */
    suspend fun authorizeWithApiToken(token: String): LoginResponse {
        return http(
            "POST",
            "/api/authorize",
            body = "{}",
            extraHeaders = mapOf("Authorization" to bearer(token)),
            allowUnauthorizedRecovery = false,
        )
    }

    suspend fun refresh(): RefreshResponse = http("POST", "/auth/refresh", body = "{}", allowUnauthorizedRecovery = false)

    suspend fun refreshWithToken(refreshToken: String): RefreshResponse =
        http(
            "POST",
            "/auth/refresh",
            body = "{}",
            extraHeaders = mapOf("x-refresh-token" to refreshToken),
            allowUnauthorizedRecovery = false,
        )

    suspend fun logout() {
        httpEmpty("POST", "/logout", body = "{}")
    }

    /**
     * OIDC step 1: ask the server for the provider redirect. Returns (redirectLocation, cookieHeader).
     * Caller opens redirectLocation in browser. Cookie must be sent with the callback.
     */
    suspend fun oauthRequest(
        codeChallenge: String,
        redirectUri: String,
        clientId: String = "zAudio",
        state: String,
        codeChallengeMethod: String = "S256",
    ): Pair<String?, String?> {
        val url = buildUrl(
            "/auth/openid",
            buildQuery(
                "code_challenge" to codeChallenge,
                "code_challenge_method" to codeChallengeMethod,
                "response_type" to "code",
                "redirect_uri" to redirectUri,
                "client_id" to clientId,
                "state" to state,
            ),
        )
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("x-return-tokens", "true")
            .build()
        val response = try {
            noRedirectClient().newCall(request).await()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ApiException.network(e)
        }
        response.use { resp ->
            val location = resp.header("Location")
            val cookies = resp.headers("Set-Cookie")
                .mapNotNull { it.substringBefore(';').trim().takeIf(String::isNotBlank) }
                .joinToString("; ")
                .ifBlank { null }
            if (resp.code in 300..399 && !location.isNullOrBlank()) {
                return Pair(location, cookies)
            }
            // Some servers may answer 200 with JSON containing redirect_url; be tolerant.
            if (resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                val redirect = runCatching { AbsJson.decodeFromString(JsonElement.serializer(), body) }
                    .getOrNull()?.let { el ->
                        (el as? kotlinx.serialization.json.JsonObject)?.get("redirect_url")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    }
                return Pair(redirect, cookies)
            }
            throw ApiException.fromCode(resp.code, resp.body?.string().orEmpty())
        }
    }

    /**
     * OIDC callback: exchange the code for tokens. Sends cookies and x-return-tokens.
     */
    suspend fun oauthCallback(
        code: String,
        state: String,
        codeVerifier: String,
        cookie: String? = null,
    ): LoginResponse {
        val url = buildUrl(
            "/auth/openid/callback",
            buildQuery("code" to code, "state" to state, "code_verifier" to codeVerifier),
        )
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("x-return-tokens", "true")
            .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
            .build()
        val response = try {
            noRedirectClient().newCall(request).await()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ApiException.network(e)
        }
        response.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException.fromCode(resp.code, text)
            return try {
                AbsJson.decodeFromString(text)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ApiException(-2, "The server returned an unexpected answer.", e)
            }
        }
    }

    // Legacy name kept for compatibility.
    suspend fun completeOidcCallback(code: String, state: String, codeVerifier: String): LoginResponse =
        oauthCallback(code, state, codeVerifier, null)

    // ------------------------------------------------------------------ Libraries

    suspend fun getLibraries(): LibrariesResponse = http("GET", "/api/libraries")

    suspend fun getLibrary(libraryId: String): AbsLibrary =
        http("GET", "/api/libraries/${encodePath(libraryId)}")

    suspend fun getLibraryFilterData(libraryId: String): JsonElement =
        http("GET", "/api/libraries/${encodePath(libraryId)}/filterdata")

    suspend fun getPersonalized(libraryId: String, limit: Int = 10): List<AbsPersonalizedShelf> =
        http("GET", "/api/libraries/${encodePath(libraryId)}/personalized", buildQuery("limit" to limit, "minified" to 1))

    /**
     * Library items. [page] is a 0-based PAGE NUMBER (not an offset).
     */
    suspend fun getLibraryItems(
        libraryId: String,
        limit: Int? = null,
        page: Int? = null,
        sort: String? = null,
        desc: Boolean? = null,
        filter: String? = null,
        minified: Int? = 1,
        collapseSeries: Boolean? = null,
        include: String? = null,
    ): LibraryItemsResponse {
        val q = buildQuery(
            "limit" to limit,
            "page" to page,
            "sort" to sort,
            "desc" to desc?.let { if (it) 1 else 0 },
            "filter" to filter,
            "minified" to minified,
            "collapseseries" to collapseSeries?.let { if (it) 1 else 0 },
            "include" to include,
        )
        return http("GET", "/api/libraries/${encodePath(libraryId)}/items", q)
    }

    suspend fun getItemsInProgress(limit: Int = 25): List<AbsLibraryItem> =
        http("GET", "/api/me/items-in-progress", buildQuery("limit" to limit))

    suspend fun searchLibrary(libraryId: String, query: String, limit: Int = 12): AbsSearchResponse =
        http("GET", "/api/libraries/${encodePath(libraryId)}/search", buildQuery("q" to query, "limit" to limit))

    // Legacy name kept for compatibility.
    suspend fun search(libraryId: String, query: String): AbsSearchResponse = searchLibrary(libraryId, query)

    /** Newest podcast episodes of a library. [page] is a 0-based page number. */
    suspend fun getRecentEpisodes(libraryId: String, page: Int = 0, limit: Int = 25): RecentEpisodesResponse =
        http("GET", "/api/libraries/${encodePath(libraryId)}/recent-episodes", buildQuery("page" to page, "limit" to limit))

    // ------------------------------------------------------------------ Items

    suspend fun getItem(
        itemId: String,
        expanded: Int = 1,
        include: String = "progress,authors",
        episodeId: String? = null,
    ): AbsLibraryItem {
        val q = buildQuery(
            "expanded" to expanded,
            "include" to include.ifBlank { null },
            "episode" to episodeId,
        )
        return http("GET", "/api/items/${encodePath(itemId)}", q)
    }

    suspend fun scanItem(itemId: String) {
        httpEmpty("POST", "/api/items/${encodePath(itemId)}/scan", body = "{}")
    }

    suspend fun deleteItem(itemId: String, hard: Boolean = false) {
        val q = if (hard) buildQuery("hard" to 1) else emptyMap()
        httpEmpty("DELETE", "/api/items/${encodePath(itemId)}", q)
    }

    // legacy alias
    suspend fun delete(libraryItemId: String, deleteFiles: Boolean = false) = deleteItem(libraryItemId, deleteFiles)

    suspend fun updateMediaMetadata(itemId: String, bodyJson: String): JsonElement =
        http("PATCH", "/api/items/${encodePath(itemId)}/media", body = bodyJson)

    suspend fun updateLibraryItem(itemId: String, bodyJson: String): JsonElement =
        http("PATCH", "/api/items/${encodePath(itemId)}", body = bodyJson)

    suspend fun updateBookMetadata(itemId: String, bodyJson: String): JsonElement =
        updateMediaMetadata(itemId, """{"metadata":$bodyJson}""")

    suspend fun uploadCoverFromUrl(itemId: String, url: String): JsonElement =
        http("POST", "/api/items/${encodePath(itemId)}/cover", body = mapOf("url" to url))

    suspend fun removeCover(itemId: String) {
        httpEmpty("DELETE", "/api/items/${encodePath(itemId)}/cover")
    }

    suspend fun uploadCoverFile(
        itemId: String,
        file: File,
        mimeType: String = "image/jpeg",
        onProgress: ((sent: Long, total: Long) -> Unit)? = null,
    ): JsonElement {
        val body = file.asRequestBody(mimeType.toMediaType())
        val wrapped: RequestBody = if (onProgress != null) ProgressRequestBody(body, onProgress) else body
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("cover", file.name, wrapped)
            .build()
        return httpMultipart("POST", "/api/items/${encodePath(itemId)}/cover", multipart)
    }

    suspend fun matchItem(itemId: String, provider: String, fields: Map<String, String> = emptyMap()): JsonElement =
        http("POST", "/api/items/${encodePath(itemId)}/match", body = mapOf("provider" to provider) + fields)

    /** The metadata sources the server offers for books, covers and podcasts. */
    suspend fun getMetadataProviders(): AbsMetadataProviders = http("GET", "/api/search/providers")

    /** Book matches from one source. Nothing is saved until the person picks fields. */
    suspend fun searchBooks(
        provider: String,
        itemId: String,
        title: String,
        author: String? = null,
    ): List<AbsSearchBook> = http(
        "GET",
        "/api/search/books",
        buildQuery("provider" to provider, "id" to itemId, "title" to title, "author" to author),
    )

    /** Cover links from one source. */
    suspend fun searchCovers(
        provider: String,
        itemId: String,
        title: String,
        author: String? = null,
        isPodcast: Boolean = false,
    ): List<String> {
        val answer: AbsCoverSearchResponse = http(
            "GET",
            "/api/search/covers",
            buildQuery(
                "provider" to provider,
                "id" to itemId,
                "title" to title,
                "author" to author,
                "isPodcast" to if (isPodcast) 1 else null,
            ),
        )
        return answer.results
    }

    // ------------------------------------------------------------------ Series / authors

    suspend fun getSeries(
        libraryId: String,
        limit: Int? = null,
        page: Int? = null,
        sort: String? = null,
        desc: Boolean? = null,
    ): SeriesListResponse {
        val q = buildQuery(
            "limit" to limit,
            "page" to page,
            "sort" to sort,
            "desc" to desc?.let { if (it) 1 else 0 },
        )
        return http("GET", "/api/libraries/${encodePath(libraryId)}/series", q)
    }

    suspend fun getSeriesById(seriesId: String, include: String? = "progress"): AbsSeries =
        http("GET", "/api/series/${encodePath(seriesId)}", buildQuery("include" to include))

    // legacy alias
    suspend fun getSeriesDetail(seriesId: String): AbsSeries = getSeriesById(seriesId)

    /**
     * Series books come from the library items endpoint filtered by series.<base64(id)>.
     */
    suspend fun getSeriesItems(
        libraryId: String,
        seriesId: String,
        page: Int = 0,
        limit: Int = 200,
        sort: String = "sequence",
        desc: Int = 0,
    ): LibraryItemsResponse {
        val filter = "series.${encodeBase64Url(seriesId)}"
        val q = buildQuery(
            "page" to page,
            "limit" to limit,
            "sort" to sort,
            "desc" to desc,
            "minified" to 1,
            "filter" to filter,
        )
        return http("GET", "/api/libraries/${encodePath(libraryId)}/items", q)
    }

    suspend fun getLibraryAuthors(libraryId: String): List<AbsAuthor> =
        http<AuthorsListResponse>("GET", "/api/libraries/${encodePath(libraryId)}/authors").authors

    // legacy wrapper
    suspend fun getAuthors(libraryId: String): AuthorsListResponse =
        http("GET", "/api/libraries/${encodePath(libraryId)}/authors")

    suspend fun getAuthor(authorId: String, include: String? = "items,series", libraryId: String? = null): AbsAuthor =
        http("GET", "/api/authors/${encodePath(authorId)}", buildQuery("include" to include, "library" to libraryId))

    // legacy alias
    suspend fun getAuthorDetail(authorId: String): AbsAuthor = getAuthor(authorId)

    suspend fun getNarrators(libraryId: String): JsonElement =
        http("GET", "/api/libraries/${encodePath(libraryId)}/narrators")

    // ------------------------------------------------------------------ Collections

    suspend fun getCollections(libraryId: String): CollectionsResponse =
        http("GET", "/api/libraries/${encodePath(libraryId)}/collections")

    suspend fun getCollection(collectionId: String): AbsCollection =
        http("GET", "/api/collections/${encodePath(collectionId)}")

    // legacy alias
    suspend fun getCollectionDetail(id: String): AbsCollection = getCollection(id)

    suspend fun createCollection(
        libraryId: String,
        name: String,
        description: String? = null,
        bookIds: List<String> = emptyList(),
    ): AbsCollection =
        http(
            "POST",
            "/api/collections",
            body = CreateCollectionRequest(
                libraryId = libraryId,
                name = name,
                description = description,
                books = bookIds,
            ),
        )

    suspend fun updateCollection(
        collectionId: String,
        name: String? = null,
        description: String? = null,
        bookIds: List<String>? = null,
    ): AbsCollection =
        http(
            "PATCH",
            "/api/collections/${encodePath(collectionId)}",
            body = UpdateCollectionRequest(name = name, description = description, books = bookIds),
        )

    suspend fun deleteCollection(id: String) {
        httpEmpty("DELETE", "/api/collections/${encodePath(id)}")
    }

    suspend fun addBookToCollection(collectionId: String, bookId: String): AbsCollection =
        http("POST", "/api/collections/${encodePath(collectionId)}/book", body = AddToCollectionRequest(id = bookId))

    suspend fun removeBookFromCollection(collectionId: String, bookId: String): AbsCollection =
        http("DELETE", "/api/collections/${encodePath(collectionId)}/book/${encodePath(bookId)}")

    suspend fun batchAddToCollection(collectionId: String, bookIds: List<String>): AbsCollection =
        http("POST", "/api/collections/${encodePath(collectionId)}/batch/add", body = BatchCollectionRequest(books = bookIds))

    suspend fun batchRemoveFromCollection(collectionId: String, bookIds: List<String>): AbsCollection =
        http("POST", "/api/collections/${encodePath(collectionId)}/batch/remove", body = BatchCollectionRequest(books = bookIds))

    // ------------------------------------------------------------------ Playlists

    suspend fun getPlaylists(libraryId: String): PlaylistsResponse =
        http("GET", "/api/libraries/${encodePath(libraryId)}/playlists")

    suspend fun getPlaylist(playlistId: String): AbsPlaylist =
        http("GET", "/api/playlists/${encodePath(playlistId)}")

    // legacy alias
    suspend fun getPlaylistDetail(id: String): AbsPlaylist = getPlaylist(id)

    suspend fun createPlaylist(
        libraryId: String,
        name: String,
        description: String? = null,
        items: List<AbsPlaylistItem> = emptyList(),
    ): AbsPlaylist =
        http(
            "POST",
            "/api/playlists",
            body = CreatePlaylistRequest(
                libraryId = libraryId,
                name = name,
                description = description,
                items = items.map { PlaylistItemRequest(libraryItemId = it.libraryItemId, episodeId = it.episodeId) },
            ),
        )

    suspend fun updatePlaylist(
        playlistId: String,
        name: String? = null,
        description: String? = null,
        items: List<AbsPlaylistItem>? = null,
    ): AbsPlaylist =
        http(
            "PATCH",
            "/api/playlists/${encodePath(playlistId)}",
            body = UpdatePlaylistRequest(
                name = name,
                description = description,
                items = items?.map { PlaylistItemRequest(libraryItemId = it.libraryItemId, episodeId = it.episodeId) },
            ),
        )

    suspend fun deletePlaylist(id: String) {
        httpEmpty("DELETE", "/api/playlists/${encodePath(id)}")
    }

    suspend fun addItemToPlaylist(playlistId: String, libraryItemId: String, episodeId: String? = null): AbsPlaylist =
        http("POST", "/api/playlists/${encodePath(playlistId)}/item", body = AddPlaylistItemRequest(libraryItemId = libraryItemId, episodeId = episodeId))

    suspend fun removeItemFromPlaylist(playlistId: String, libraryItemId: String, episodeId: String? = null): AbsPlaylist {
        val path = "/api/playlists/${encodePath(playlistId)}/item/${encodePath(libraryItemId)}" +
            (episodeId?.let { "/${encodePath(it)}" } ?: "")
        return http("DELETE", path)
    }

    suspend fun batchAddToPlaylist(playlistId: String, items: List<AbsPlaylistItem>): AbsPlaylist =
        http("POST", "/api/playlists/${encodePath(playlistId)}/batch/add", body = BatchPlaylistRequest(items = items.map { PlaylistItemRequest(libraryItemId = it.libraryItemId, episodeId = it.episodeId) }))

    suspend fun batchRemoveFromPlaylist(playlistId: String, items: List<AbsPlaylistItem>): AbsPlaylist =
        http("POST", "/api/playlists/${encodePath(playlistId)}/batch/remove", body = BatchPlaylistRequest(items = items.map { PlaylistItemRequest(libraryItemId = it.libraryItemId, episodeId = it.episodeId) }))

    // ------------------------------------------------------------------ /api/me

    suspend fun getMe(): AbsUser = http("GET", "/api/me")

    suspend fun getMyListeningSessions(page: Int = 0, itemsPerPage: Int = 10): ListeningSessionsResponse =
        http("GET", "/api/me/listening-sessions", buildQuery("page" to page, "itemsPerPage" to itemsPerPage))

    // legacy alias
    suspend fun getListeningSessions(itemsPerPage: Int? = null, page: Int? = null): ListeningSessionsResponse =
        http("GET", "/api/me/listening-sessions", buildQuery("itemsPerPage" to itemsPerPage, "page" to page))

    suspend fun getMyListeningStats(): AbsListeningStats = http("GET", "/api/me/listening-stats")
    // legacy alias
    suspend fun getListeningStats(): AbsListeningStats = getMyListeningStats()

    suspend fun getItemProgress(libraryItemId: String, episodeId: String? = null): AbsMediaProgress? {
        return try {
            val path = "/api/me/progress/${encodePath(libraryItemId)}" + (episodeId?.let { "/${encodePath(it)}" } ?: "")
            http(path = path, method = "GET")
        } catch (e: ApiException) {
            if (e.code == 404) null else throw e
        }
    }

    suspend fun patchProgress(
        libraryItemId: String,
        request: ProgressPatchRequest,
        episodeId: String? = null,
    ) {
        val path = "/api/me/progress/${encodePath(libraryItemId)}" + (episodeId?.let { "/${encodePath(it)}" } ?: "")
        httpEmpty("PATCH", path, body = request)
    }

    /** Legacy positional call kept for existing screens. */
    suspend fun updateProgress(
        itemId: String,
        episodeId: String?,
        currentTime: Long?,
        duration: Long?,
        isFinished: Boolean?,
    ) {
        patchProgress(
            itemId,
            ProgressPatchRequest(
                currentTime = currentTime?.toDouble(),
                duration = duration?.toDouble(),
                isFinished = isFinished,
            ),
            episodeId,
        )
    }

    suspend fun batchUpdateProgressRaw(bodyJson: String): JsonElement =
        http("PATCH", "/api/me/progress/batch/update", body = bodyJson)

    /**
     * Removes one progress entry from Continue listening. [progressId] is the id of the progress
     * row (AbsMediaProgress.id). The library item id does not work: the server answers 404.
     * ABS uses GET on this endpoint.
     */
    suspend fun removeFromContinueListening(progressId: String): AbsUser =
        http("GET", "/api/me/progress/${encodePath(progressId)}/remove-from-continue-listening")

    // legacy alias
    suspend fun removeProgress(progressId: String): AbsUser = removeFromContinueListening(progressId)

    suspend fun createBookmark(libraryItemId: String, time: Double, title: String): AbsBookmark =
        http("POST", "/api/me/item/${encodePath(libraryItemId)}/bookmark", body = BookmarkRequest(time = time, title = title))

    // legacy positional call (Long seconds)
    suspend fun createBookmark(itemId: String, time: Long?, title: String?): AbsBookmark =
        createBookmark(itemId, (time ?: 0L).toDouble(), title.orEmpty())

    suspend fun updateBookmark(libraryItemId: String, time: Double, title: String): AbsBookmark =
        http("PATCH", "/api/me/item/${encodePath(libraryItemId)}/bookmark", body = BookmarkRequest(time = time, title = title))

    suspend fun updateBookmark(itemId: String, time: Long?, title: String?): AbsBookmark =
        updateBookmark(itemId, (time ?: 0L).toDouble(), title.orEmpty())

    suspend fun deleteBookmark(libraryItemId: String, time: Double) {
        httpEmpty("DELETE", "/api/me/item/${encodePath(libraryItemId)}/bookmark/${formatTimeForPath(time)}")
    }

    // legacy positional call (Long seconds)
    suspend fun deleteBookmark(itemId: String, time: Long?) {
        deleteBookmark(itemId, (time ?: 0L).toDouble())
    }

    suspend fun getPersonalizedShelves(): List<AbsPersonalizedShelf> = http("GET", "/api/me/personalized")

    // ------------------------------------------------------------------ Playback / sessions

    suspend fun startPlaybackSession(
        itemId: String,
        request: PlayRequest = PlayRequest(),
        episodeId: String? = null,
    ): AbsPlaybackSession {
        val path = "/api/items/${encodePath(itemId)}/play" + (episodeId?.let { "/${encodePath(it)}" } ?: "")
        return http("POST", path, body = request)
    }

    /** Legacy signature kept for existing call sites. */
    suspend fun startPlaybackSession(itemId: String, episodeId: String?, forceDirectPlay: Boolean): AbsPlaybackSession {
        return startPlaybackSession(
            itemId = itemId,
            request = PlayRequest(
                deviceInfo = defaultDeviceInfo(),
                forceDirectPlay = forceDirectPlay,
                supportedMimeTypes = DEFAULT_SUPPORTED_MIME_TYPES,
                mediaPlayer = "ExoPlayer",
            ),
            episodeId = episodeId,
        )
    }

    suspend fun syncPlaybackSession(sessionId: String, request: SyncSessionRequest) {
        httpEmpty("POST", "/api/session/${encodePath(sessionId)}/sync", body = request)
    }

    // legacy positional
    suspend fun syncPlaybackSession(sessionId: String, currentTime: Long?, timeListened: Long?, duration: Long?) {
        syncPlaybackSession(
            sessionId,
            SyncSessionRequest(
                currentTime = currentTime?.toDouble(),
                timeListened = timeListened?.toDouble(),
                duration = duration?.toDouble(),
            ),
        )
    }

    suspend fun closePlaybackSession(sessionId: String, request: SyncSessionRequest? = null) {
        httpEmpty("POST", "/api/session/${encodePath(sessionId)}/close", body = (request ?: SyncSessionRequest()))
    }

    // legacy positional
    suspend fun closePlaybackSession(sessionId: String, currentTime: Long?, timeListened: Long?, duration: Long?) {
        closePlaybackSession(
            sessionId,
            SyncSessionRequest(
                currentTime = currentTime?.toDouble(),
                timeListened = timeListened?.toDouble(),
                duration = duration?.toDouble(),
            ),
        )
    }

    suspend fun syncLocalSession(request: LocalSessionSyncRequest): JsonElement =
        http("POST", "/api/session/local", body = request)

    suspend fun syncLocalSessions(requests: List<LocalSessionSyncRequest>): LocalSessionSyncResponse =
        http("POST", "/api/session/local-all", body = BatchLocalSessionRequest(requests))

    suspend fun getSessions(page: Int = 0, itemsPerPage: Int = 10, user: String? = null): ListeningSessionsResponse =
        http("GET", "/api/sessions", buildQuery("page" to page, "itemsPerPage" to itemsPerPage, "user" to user))

    suspend fun deleteSession(sessionId: String) {
        httpEmpty("DELETE", "/api/sessions/${encodePath(sessionId)}")
    }

    // ------------------------------------------------------------------ Upload

    suspend fun uploadLibraryItem(
        libraryId: String,
        folderId: String?,
        file: File,
        mediaType: String = "book",
        metadataJson: String? = null,
        onProgress: ((sent: Long, total: Long) -> Unit)? = null,
    ): JsonElement {
        val body = file.asRequestBody("application/octet-stream".toMediaType())
        val wrapped: RequestBody = if (onProgress != null) ProgressRequestBody(body, onProgress) else body
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("library", libraryId)
            .apply { if (!folderId.isNullOrBlank()) addFormDataPart("folder", folderId) }
            .addFormDataPart("title", file.nameWithoutExtension)
            .apply { if (!metadataJson.isNullOrBlank()) addFormDataPart("metadata", metadataJson) }
            .addFormDataPart("0", file.name, wrapped)
            .build()
        return httpMultipart("POST", "/api/upload", multipart)
    }

    /**
     * Uploads a book with its title, optional author and series, and one or more files
     * (audio and an optional cover image), as the old app did. Files go in order: "0", "1", ...
     */
    suspend fun uploadBook(
        libraryId: String,
        folderId: String,
        title: String,
        author: String?,
        series: String?,
        files: List<File>,
        onProgress: ((sent: Long, total: Long) -> Unit)? = null,
    ): JsonElement {
        require(files.isNotEmpty()) { "No files were chosen." }
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("library", libraryId)
            .addFormDataPart("folder", folderId)
            .addFormDataPart("title", title)
            .apply {
                if (!author.isNullOrBlank()) addFormDataPart("author", author)
                if (!series.isNullOrBlank()) addFormDataPart("series", series)
            }
        files.forEachIndexed { index, file ->
            val body = file.asRequestBody("application/octet-stream".toMediaType())
            multipart.addFormDataPart("$index", file.name, body)
        }
        val built: RequestBody = multipart.build()
        val wrapped: RequestBody = if (onProgress != null) ProgressRequestBody(built, onProgress) else built
        return httpMultipart("POST", "/api/upload", wrapped)
    }

    /** Asks the server to look for new files in a library's folders. */
    suspend fun scanLibrary(libraryId: String) {
        httpEmpty("POST", "/api/libraries/${encodePath(libraryId)}/scan", body = "{}")
    }

    // ------------------------------------------------------------------ Downloads / URLs

    fun downloadItemUrl(itemId: String): String = buildUrl("/api/items/${encodePath(itemId)}/download")

    fun downloadLibraryFileUrl(itemId: String, fileIno: String): String =
        buildUrl("/api/items/${encodePath(itemId)}/file/${encodePath(fileIno)}/download")

    fun trackContentUrl(contentUrl: String?, token: String? = null): String? {
        if (contentUrl.isNullOrBlank()) return null
        val absolute = if (contentUrl.startsWith("http://") || contentUrl.startsWith("https://")) contentUrl else (base ?: "") + contentUrl
        val tok = token ?: effectiveHeaders()["Authorization"]?.removePrefix("Bearer ")?.removePrefix("bearer ")
        if (tok.isNullOrBlank()) return absolute
        val sep = if (absolute.contains("?")) "&" else "?"
        return absolute + sep + "token=" + encodeQuery(tok)
    }

    // ------------------------------------------------------------------ helpers

    private fun bearer(token: String): String = if (token.startsWith("Bearer ", true)) token else "Bearer $token"

    private suspend fun httpMultipart(method: String, path: String, multipart: RequestBody): JsonElement {
        val request = Request.Builder()
            .url(buildUrl(path))
            .method(method, multipart)
            .header("Accept", "application/json")
            .apply { for ((k, v) in effectiveHeaders()) header(k, v) }
            .build()
        val text = try {
            uploadClient.newCall(request).await().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException.fromCode(resp.code, body)
                body
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException.network(e)
        }
        return try {
            AbsJson.decodeFromString(JsonElement.serializer(), text)
        } catch (e: Exception) {
            throw ApiException(-2, "The server returned an unexpected answer.", e)
        }
    }

    private fun noRedirectClient(): OkHttpClient = client.newBuilder().apply { interceptors().removeAll { it is SafeRedirectInterceptor } }.build()

    companion object {
        private val clients = ConcurrentHashMap<Boolean, OkHttpClient>()

        fun sharedClient(trustAllCerts: Boolean = false): OkHttpClient {
            return clients.computeIfAbsent(trustAllCerts) { trust ->
                val builder = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .callTimeout(60, TimeUnit.SECONDS)
                    .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
                    // SafeRedirectInterceptor follows them, without the sign-in for another host.
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .retryOnConnectionFailure(true)
                    .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                    .addInterceptor(SafeRedirectInterceptor())

                if (trust) {
                    val trustManager = object : javax.net.ssl.X509TrustManager {
                        override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                        override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                        override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                    }
                    val sslContext = javax.net.ssl.SSLContext.getInstance("TLS")
                    sslContext.init(null, arrayOf(trustManager), java.security.SecureRandom())
                    builder.sslSocketFactory(sslContext.socketFactory, trustManager)
                    builder.hostnameVerifier { _, _ -> true }
                }
                builder.build()
            }
        }

        fun encodeQuery(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

        fun encodePath(value: String): String =
            URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

        fun formatTimeForPath(time: Double): String {
            return if (time % 1.0 == 0.0) time.toLong().toString() else time.toString()
        }

        /** One id for each install. The server ends the sessions of the same device when a new one starts. */
        @Volatile
        var deviceId: String = "zaudio-android"

        fun defaultDeviceInfo(deviceId: String = this.deviceId): AbsDeviceInfo {
            return AbsDeviceInfo(
                id = deviceId,
                deviceId = deviceId,
                clientName = "zAudio",
                clientVersion = com.jsquared.zaudio.BuildConfig.VERSION_NAME,
                manufacturer = android.os.Build.MANUFACTURER,
                model = android.os.Build.MODEL,
                sdkVersion = android.os.Build.VERSION.SDK_INT,
                deviceName = android.os.Build.MODEL,
            )
        }

        val DEFAULT_SUPPORTED_MIME_TYPES = listOf(
            "audio/mpeg",
            "audio/mp4",
            "audio/m4a",
            "audio/aac",
            "audio/x-m4a",
            "audio/flac",
            "audio/ogg",
            "audio/opus",
            "audio/webm",
            "audio/wav",
            "audio/x-wav",
        )
    }
}

// ---------------------------------------------------------------------------
// Request body models kept local to the client for compatibility
// ---------------------------------------------------------------------------

@Serializable
private data class PingResponse(val success: Boolean? = null)

@Serializable
private data class CreateCollectionRequest(
    val libraryId: String,
    val name: String,
    val description: String? = null,
    val books: List<String> = emptyList(),
)

@Serializable
private data class UpdateCollectionRequest(
    val name: String? = null,
    val description: String? = null,
    val books: List<String>? = null,
)

@Serializable
private data class AddToCollectionRequest(val id: String)

@Serializable
private data class BatchCollectionRequest(val books: List<String>)

@Serializable
private data class PlaylistItemRequest(val libraryItemId: String? = null, val episodeId: String? = null)

@Serializable
private data class CreatePlaylistRequest(
    val libraryId: String,
    val name: String,
    val description: String? = null,
    val items: List<PlaylistItemRequest> = emptyList(),
)

@Serializable
private data class UpdatePlaylistRequest(
    val name: String? = null,
    val description: String? = null,
    val items: List<PlaylistItemRequest>? = null,
)

@Serializable
private data class AddPlaylistItemRequest(val libraryItemId: String, val episodeId: String? = null)

@Serializable
private data class BatchPlaylistRequest(val items: List<PlaylistItemRequest>)

/** Strips auth/custom headers when a redirect crosses hosts. */
private class SafeRedirectInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        var redirects = 0
        while (response.code in REDIRECT_CODES && redirects < 10) {
            redirects++
            val location = response.header("Location") ?: break
            val nextUrl = request.url.resolve(location) ?: break
            val sameHost = nextUrl.host.equals(request.url.host, ignoreCase = true) &&
                nextUrl.scheme == request.url.scheme &&
                nextUrl.port == request.url.port
            val builder = request.newBuilder().url(nextUrl)
            if (!sameHost) {
                // A password, or anything else that is sent, goes to no other server.
                if (request.method != "GET" && request.method != "HEAD") break
                // Any header may be a secret: the owner can add his own for a gateway.
                builder.headers(Headers.headersOf("Accept", request.header("Accept") ?: "*/*"))
            }
            if (response.code == 303 || ((response.code == 301 || response.code == 302) && request.method != "GET" && request.method != "HEAD")) {
                builder.method("GET", null)
            }
            response.close()
            request = builder.build()
            response = chain.proceed(request)
        }
        return response
    }

    private companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}

private class ProgressRequestBody(
    private val delegate: RequestBody,
    private val onProgress: (sent: Long, total: Long) -> Unit,
) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength(): Long = delegate.contentLength()
    override fun writeTo(sink: okio.BufferedSink) {
        val total = contentLength()
        var sent = 0L
        // Count the bytes as they leave for the network, so progress moves during the upload.
        val counting = object : okio.ForwardingSink(sink) {
            override fun write(source: okio.Buffer, byteCount: Long) {
                super.write(source, byteCount)
                sent += byteCount
                onProgress(sent, total)
            }
        }
        val buffered = counting.buffer()
        delegate.writeTo(buffered)
        buffered.flush()
    }
}

/**
 * Runs the call and reads the whole answer on the network thread. The screens call this from the main
 * thread, where Android forbids reading from a socket: small answers slip through, larger ones fail.
 */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) {
            val whole = try {
                response.use { it.newBuilder().body(it.body.bytes().toResponseBody(it.body.contentType())).build() }
            } catch (e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
                return
            }
            if (cont.isActive) cont.resume(whole)
        }
    })
}
