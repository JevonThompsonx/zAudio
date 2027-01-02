package com.jsquared.zaudio.data.api

import java.io.IOException
import kotlinx.serialization.json.Json

class ApiException(
    val code: Int,
    override val message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    val canRetry: Boolean
        get() = code == 0 || code == 408 || code == 429 || code >= 500

    companion object {
        fun fromCode(code: Int, rawBody: String? = null): ApiException {
            val message = when (code) {
                401 -> "Your sign-in expired or is not valid. Sign in again."
                403 -> "You do not have access to do that."
                404 -> "That item could not be found on the server."
                408 -> "The server took too long to answer. Try again."
                429 -> "Too many requests. Wait a moment and try again."
                in 500..599 -> "The server had a problem (error $code). Try again."
                else -> "The server returned an error ($code). Try again."
            }
            return ApiException(code, message)
        }

        fun network(cause: Throwable?): ApiException {
            val detail = cause?.message?.takeIf { it.isNotBlank() }
            val message = when (cause) {
                is java.net.SocketTimeoutException -> "The server took too long to answer. Check your connection and try again."
                is java.net.UnknownHostException -> "Could not reach the server. Check the address and your connection."
                is java.net.ConnectException -> "Could not connect to the server. Check the address and your connection."
                is javax.net.ssl.SSLException -> "The secure connection to the server failed. Check the server certificate."
                is java.io.InterruptedIOException -> "The connection was interrupted. Try again."
                else -> "Could not reach the server. Check your connection and try again."
            }
            return ApiException(0, if (detail != null && message == "Could not reach the server. Check your connection and try again.") "Could not reach the server: $detail" else message, cause)
        }
    }
}

// One Json for the whole app: partial API responses must never crash a decode.
val AbsJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}
