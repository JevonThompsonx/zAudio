package com.jsquared.zaudio.data.auth

import kotlinx.serialization.Serializable

enum class AuthType {
    PASSWORD,
    API_TOKEN,
    OIDC,
}

@Serializable
data class ServerAccount(
    val id: String,
    val name: String,
    val baseUrl: String,
    val localUrl: String? = null,
    val username: String,
    val authType: AuthType,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val apiToken: String? = null,
    val trustAllCerts: Boolean = false,
    val customHeaders: Map<String, String> = emptyMap(),
    val activeLibraryId: String? = null,
    val lastSyncMs: Long = 0L,
)

sealed interface AuthState {
    data object SignedOut : AuthState

    data class SignedIn(
        val account: ServerAccount,
        val accounts: List<ServerAccount>,
    ) : AuthState
}

interface AuthSessionStore {
    fun loadJson(): String?
    fun saveJson(json: String)
    fun clear()
}

