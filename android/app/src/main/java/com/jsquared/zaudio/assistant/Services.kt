package com.jsquared.zaudio.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A server of the owner's: where it is and the key for it. */
import kotlinx.serialization.Serializable

@Serializable
data class Service(val url: String, val key: String) {
    override fun toString(): String = "Service(url=$url, key=***)"
    fun uri(path: String): HttpUrl {
        val base = url.trim().trimEnd('/')
        return "$base/$path".toHttpUrl()
    }

    companion object {
        /** A bare host name means https. */
        fun address(typed: String): String {
            val value = typed.trim()
            return if (value.isEmpty() || value.contains("://")) value else "https://$value"
        }
    }
}

enum class ServiceKind { AI, ZMEDIA }

private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
private val OCTET_MEDIA = "application/octet-stream".toMediaType()

/** The shared client configuration: no redirects, the timeouts the old app used. */
fun newServiceHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(8, TimeUnit.SECONDS)
    .writeTimeout(95, TimeUnit.SECONDS)
    .readTimeout(95, TimeUnit.SECONDS)
    // The key must not follow a redirect to another host.
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .build()

internal suspend fun executeCall(client: OkHttpClient, request: Request): Response =
    suspendCancellableCoroutine { waiting ->
        val call = client.newCall(request)
        waiting.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (waiting.isActive) waiting.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (waiting.isActive) {
                        waiting.resume(response) { _, received, _ -> received.close() }
                    } else {
                        response.close()
                    }
                }
            },
        )
    }

private fun networkWords(error: IOException): String =
    if (error is SocketTimeoutException) SERVER_TOO_SLOW else SERVER_UNREACHABLE

/** The AI server explains itself in "detail", zMedia in "error.message". */
private fun errorDetail(body: String): String? {
    val json = try {
        Json.parseToJsonElement(body) as? JsonObject
    } catch (_: Exception) {
        null
    } ?: return null
    (json["detail"] as? JsonPrimitive)?.takeIf { it.isString }?.let { return it.content }
    val error = json["error"] as? JsonObject
    return (error?.get("message") as? JsonPrimitive)?.takeIf { it.isString }?.content
}

private fun httpErrorWords(code: Int, body: String): String = when {
    code == 401 || code == 403 -> SERVER_KEY_REFUSED
    else -> errorDetail(body) ?: serverAnswered(code)
}

/** Runs one JSON request and says in words for a person what went wrong. */
internal suspend fun askJson(client: OkHttpClient, request: Request): JsonObject {
    val response = try {
        executeCall(client, request)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw AiException(networkWords(e))
    }
    response.use { received ->
        val body = received.body?.string().orEmpty()
        if (!received.isSuccessful) {
            throw AiException(httpErrorWords(received.code, body))
        }
        val parsed = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        }
        return parsed ?: throw AiException(SERVER_UNKNOWN_ANSWER)
    }
}

internal fun jsonMaps(element: JsonElement?): List<JsonObject> {
    val array = element as? JsonArray ?: return emptyList()
    return array.filterIsInstance<JsonObject>()
}

internal fun jsonString(obj: JsonObject, key: String): String? =
    (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** The home AI server of the z apps. */
open class AiServer(
    val service: Service,
    client: OkHttpClient? = null,
) : TextModel {
    internal val http: OkHttpClient = client ?: newServiceHttpClient()

    override val name: String = "ai-server"

    override suspend fun answer(system: String, user: String): String = chat(system, user)

    private fun Request.Builder.secret(): Request.Builder =
        header("X-Auth-Secret", service.key)

    /** The name of the text model, or null when the server has none ready. */
    open suspend fun textModel(): String? {
        val answer = askJson(
            http,
            Request.Builder().url(service.uri("models")).get().secret().build(),
        )
        val text = answer["text"] as? JsonObject ?: throw AiException(SERVER_UNKNOWN_ANSWER)
        // A "ready" field means the server answered in the expected shape.
        val readyElement = text["ready"] ?: throw AiException(SERVER_UNKNOWN_ANSWER)
        // Only the JSON boolean true matches the ready arm; a string does not.
        val ready = readyElement is JsonPrimitive &&
            !readyElement.isString &&
            readyElement.content == "true"
        val model = jsonString(text, "model")
        return if (ready && model != null) model else null
    }

    /** Loads the speech model so the next recording is written down sooner. */
    open suspend fun warm() {
        try {
            val response = executeCall(
                http,
                Request.Builder().url(service.uri("warm")).secret()
                    .post(ByteArray(0).toRequestBody(null)).build(),
            )
            response.close()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // It only saves time, so a failure is not told.
        }
    }

    /** The words in a piece of audio. */
    open suspend fun transcribe(audio: ByteArray): String {
        val answer = askJson(
            http,
            Request.Builder().url(service.uri("transcribe")).secret()
                .post(audio.toRequestBody(OCTET_MEDIA)).build(),
        )
        return jsonString(answer, "text") ?: ""
    }

    /** Never sends the header that allows a paid model. */
    open suspend fun chat(system: String, user: String): String {
        val payload = buildJsonObject {
            putJsonArray("messages") {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", system)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", user)
                })
            }
        }
        val answer = askJson(
            http,
            Request.Builder().url(service.uri("chat")).secret()
                .post(payload.toString().toRequestBody(JSON_MEDIA)).build(),
        )
        return jsonString(answer, "content") ?: ""
    }
}

data class FoundBook(
    val key: String,
    val title: String,
    val by: String,
    /** Already in the library, as far as zMedia knows. */
    val have: Boolean = false,
)

/** A book that was asked for, and how far it is. */
data class AskedBook(
    val title: String,
    val state: String,
    val message: String,
)

/** zMedia finds and fetches books for the library. */
open class ZMedia(
    val service: Service,
    client: OkHttpClient? = null,
) {
    internal val http: OkHttpClient = client ?: newServiceHttpClient()

    private fun Request.Builder.bearer(): Request.Builder =
        header("Authorization", "Bearer ${service.key}")

    private fun get(path: String, query: Map<String, String> = emptyMap()): Request {
        val urlBuilder = service.uri(path).newBuilder()
        for ((key, value) in query) urlBuilder.addQueryParameter(key, value)
        return Request.Builder().url(urlBuilder.build()).bearer().get().build()
    }

    /** Throws when the address or key is wrong, or when it is not zMedia. */
    open suspend fun check() {
        val status = askJson(http, get("v1/status"))
        val api = (status["api"] as? JsonPrimitive)?.content?.toIntOrNull()
        if (api != 1) throw AiException(SERVER_UNKNOWN_ANSWER)
    }

    open suspend fun searchBooks(query: String): List<FoundBook> {
        val answer = askJson(http, get("v1/search", mapOf("q" to query, "kind" to "book")))
        return jsonMaps(answer["results"]).mapNotNull { record ->
            val key = jsonString(record, "key") ?: return@mapNotNull null
            val title = jsonString(record, "title") ?: return@mapNotNull null
            FoundBook(
                key = key,
                title = title,
                by = jsonString(record, "by") ?: "",
                // Says null when it is not in the library.
                have = record["have"] is JsonObject,
            )
        }
    }

    open suspend fun request(key: String) {
        val payload = buildJsonObject { put("key", key) }
        askJson(
            http,
            Request.Builder().url(service.uri("v1/requests")).bearer()
                .post(payload.toString().toRequestBody(JSON_MEDIA)).build(),
        )
    }

    /** The books that were asked for before. */
    open suspend fun asked(): List<AskedBook> {
        val answer = askJson(http, get("v1/requests"))
        return jsonMaps(answer["requests"]).mapNotNull { record ->
            if (jsonString(record, "kind") != "book") return@mapNotNull null
            if (jsonString(record, "state") == "cancelled") return@mapNotNull null
            AskedBook(
                title = jsonString(record, "title") ?: "",
                state = jsonString(record, "state") ?: "",
                message = jsonString(record, "message") ?: "",
            )
        }
    }
}
