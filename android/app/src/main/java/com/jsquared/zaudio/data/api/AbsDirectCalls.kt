package com.jsquared.zaudio.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Server calls that [AbsApiClient] does not offer: bookmarks with fractional seconds and the
 * recap session. Same rules as the client: only the account's own server, the sign-in header,
 * and failures as [ApiException]. Swap these for client methods when those exist.
 *
 * Paths are relative to the server. An absolute address is refused, so the sign-in header never
 * goes to another host.
 */
class AbsDirectCalls(
    private val baseUrl: () -> String?,
    private val headers: () -> Map<String, String>,
    private val http: OkHttpClient,
    /** Gets a new sign-in. True when the call may be tried again. */
    private val onUnauthorized: (suspend () -> Boolean)? = null,
) {
    /** The bookmarks of one item. Seconds stay fractional, as the server keeps them. */
    suspend fun bookmarks(itemId: String): List<ServerBookmark> {
        val me = read({ request("GET", "/api/me") }) { decode<MeBookmarks>(it) }
        return me.bookmarks
            .filter { it.libraryItemId == itemId }
            .mapNotNull { raw ->
                val time = raw.time ?: return@mapNotNull null
                ServerBookmark(itemId = itemId, title = raw.title.orEmpty(), timeSec = time, createdAt = raw.createdAt)
            }
    }

    suspend fun addBookmark(itemId: String, timeSec: Double, title: String) {
        val body = BookmarkBody(time = timeSec, title = title)
        read({ request("POST", "/api/me/item/$itemId/bookmark", jsonBody(BookmarkBody.serializer(), body)) }) { }
    }

    suspend fun renameBookmark(itemId: String, timeSec: Double, title: String) {
        val body = BookmarkBody(time = timeSec, title = title)
        read({ request("PATCH", "/api/me/item/$itemId/bookmark", jsonBody(BookmarkBody.serializer(), body)) }) { }
    }

    suspend fun deleteBookmark(itemId: String, timeSec: Double) {
        read({ request("DELETE", "/api/me/item/$itemId/bookmark/${secondsText(timeSec)}") }) { }
    }

    /**
     * Starts a transcoded session for the recap on its own device, so that the session of the
     * book that plays is not ended. Close it with [closeSession] without a sync.
     */
    suspend fun startRecapSession(itemId: String, episodeId: String?): RecapPlayResponse {
        val path = "/api/items/$itemId/play" + (episodeId?.let { "/$it" } ?: "")
        val body = RecapPlayBody(
            forceTranscode = true,
            mediaPlayer = "recap",
            supportedMimeTypes = emptyList(),
            deviceInfo = RecapDeviceInfo(deviceId = "zaudio-recap", clientName = "zAudio"),
        )
        return read({ request("POST", path, jsonBody(RecapPlayBody.serializer(), body)) }) { decode<RecapPlayResponse>(it) }
    }

    suspend fun getText(path: String): String = read({ request("GET", path) }) { it.toString(Charsets.UTF_8) }

    suspend fun getBytes(path: String): ByteArray = read({ request("GET", path) }) { it }

    /** Closes a session with no body, so that the place in the book does not move. */
    suspend fun closeSession(sessionId: String) {
        read({ request("POST", "/api/session/$sessionId/close", RequestBody.EMPTY) }) { }
    }

    private fun request(method: String, path: String, body: RequestBody? = null): Request {
        val builder = Request.Builder()
            .url(resolve(path))
            .header("Accept", "application/json")
        for ((key, value) in headers()) {
            builder.header(key, value)
        }
        return builder.method(method, body).build()
    }

    private fun resolve(path: String): String {
        if ("://" in path) throw ApiException(0, "zAudio only calls the server of the account.")
        val base = baseUrl()?.trimEnd('/') ?: throw ApiException(0, "No server is set up.")
        return base + "/" + path.trimStart('/')
    }

    /** [request] is built again for the second try, so that it carries the new sign-in. */
    private suspend fun <T> read(request: () -> Request, parse: (ByteArray) -> T): T {
        val (code, bytes) = send(request())
        if (code == 401 && onUnauthorized?.invoke() == true) return parse(good(send(request())))
        return parse(good(code to bytes))
    }

    private fun good(answer: Pair<Int, ByteArray>): ByteArray {
        val (code, bytes) = answer
        if (code !in 200..299) throw ApiException.fromCode(code, bytes.toString(Charsets.UTF_8).take(200))
        return bytes
    }

    private suspend fun send(request: Request): Pair<Int, ByteArray> = try {
        execute(request).use { it.code to (it.body?.bytes() ?: ByteArray(0)) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw ApiException.network(e)
    }

    private inline fun <reified T> decode(bytes: ByteArray): T {
        return try {
            AbsJson.decodeFromString(serializer<T>(), bytes.toString(Charsets.UTF_8))
        } catch (e: SerializationException) {
            throw ApiException(0, "The server answer could not be read.")
        } catch (e: IllegalArgumentException) {
            throw ApiException(0, "The server answer could not be read.")
        }
    }

    private fun <T> jsonBody(serializer: KSerializer<T>, value: T): RequestBody {
        return AbsJson.encodeToString(serializer, value).toRequestBody(JSON_TYPE)
    }

    private suspend fun execute(request: Request): Response {
        return suspendCancellableCoroutine { waiting ->
            val call = http.newCall(request)
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (waiting.isActive) waiting.resumeWithException(e)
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

    companion object {
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Whole seconds without ".0"; otherwise the same digits the server stored. */
        fun secondsText(timeSec: Double): String {
            return if (timeSec % 1.0 == 0.0) timeSec.toLong().toString() else timeSec.toString()
        }
    }
}

data class ServerBookmark(
    val itemId: String,
    val title: String,
    val timeSec: Double,
    val createdAt: Long? = null,
)

@Serializable
private data class MeBookmarks(val bookmarks: List<RawBookmark> = emptyList())

@Serializable
private data class RawBookmark(
    val libraryItemId: String? = null,
    val title: String? = null,
    val time: Double? = null,
    val createdAt: Long? = null,
)

@Serializable
private data class BookmarkBody(val time: Double, val title: String)

@Serializable
private data class RecapPlayBody(
    val forceTranscode: Boolean,
    val mediaPlayer: String,
    val supportedMimeTypes: List<String>,
    val deviceInfo: RecapDeviceInfo,
)

@Serializable
private data class RecapDeviceInfo(val deviceId: String, val clientName: String)

@Serializable
data class RecapPlayResponse(
    val id: String,
    val audioTracks: List<RecapAudioTrack> = emptyList(),
)

@Serializable
data class RecapAudioTrack(val contentUrl: String? = null)
