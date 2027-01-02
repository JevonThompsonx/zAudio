package com.jsquared.zaudio.data.api

import java.io.IOException
import kotlinx.serialization.json.Json

class ApiException(val code: Int, override val message: String) : IOException(message) {
    val canRetry: Boolean
        get() = code == 408 || code == 429 || code >= 500
}

// One Json for the whole app: partial API responses must never crash a decode.
val AbsJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}
