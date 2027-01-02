package com.jsquared.zaudio.data.auth

import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsJson
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.security.SecretStore
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
private data class StoredAccounts(
    val accounts: List<ServerAccount> = emptyList(),
    val activeId: String? = null,
)

class AuthRepository(
    private val secretStore: SecretStore,
    private val apiClient: AbsApiClient,
) {
    private val _authState = MutableStateFlow<AuthState>(AuthState.SignedOut)

    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val oidcVerifiers = HashMap<String, String>()
    private var oidcBaseUrl: String? = null

    // ------------------------------------------------------------------
    // state
    // ------------------------------------------------------------------

    fun load() {
        val raw = secretStore.loadJson() ?: return
        val stored = runCatching { AbsJson.decodeFromString(StoredAccounts.serializer(), raw) }.getOrNull()
            ?: return
        val accounts = stored.accounts
        if (accounts.isEmpty()) {
            _authState.value = AuthState.SignedOut
            return
        }
        val activeId = stored.activeId ?: accounts.first().id
        val active = accounts.firstOrNull { it.id == activeId } ?: accounts.first()
        _authState.value = AuthState.SignedIn(active, accounts)
    }

    fun activeAccount(): ServerAccount? {
        val state = _authState.value
        return if (state is AuthState.SignedIn) state.account else null
    }

    fun activeBaseUrl(): String? {
        return activeAccount()?.baseUrl
    }

    fun currentToken(): String? {
        val account = activeAccount() ?: return null
        return account.accessToken ?: account.apiToken
    }

    fun authHeaders(): Map<String, String> {
        val account = activeAccount() ?: return emptyMap()
        val headers = HashMap<String, String>()
        val token = currentToken()
        if (token != null) {
            headers["Authorization"] = "Bearer $token"
        }
        for ((key, value) in account.customHeaders) {
            headers[key] = value
        }
        return headers
    }

    fun setActiveLibrary(libraryId: String) {
        val account = activeAccount() ?: return
        if (account.activeLibraryId == libraryId) return
        replaceAccount(account.copy(activeLibraryId = libraryId))
    }

    fun switchAccount(id: String) {
        val accounts = currentAccounts()
        val target = accounts.firstOrNull { it.id == id } ?: return
        saveAccounts(accounts, id)
        val state = _authState.value
        if (state is AuthState.SignedIn) {
            _authState.value = AuthState.SignedIn(target, accounts)
        }
    }

    fun removeAccount(id: String) {
        val state = _authState.value
        val wasActive = state is AuthState.SignedIn && state.account.id == id
        val accounts = currentAccounts()
        val remaining = accounts.filter { it.id != id }
        if (remaining.isEmpty()) {
            secretStore.clear()
            _authState.value = AuthState.SignedOut
            return
        }
        val activeId = if (wasActive) remaining.first().id else (if (state is AuthState.SignedIn) state.account.id else null)
        saveAccounts(remaining, activeId)
        val newActive = if (wasActive) remaining.first() else (if (state is AuthState.SignedIn) state.account else null)
        if (newActive != null) {
            _authState.value = AuthState.SignedIn(newActive, remaining)
        }
    }

    // ------------------------------------------------------------------
    // login
    // ------------------------------------------------------------------

    suspend fun loginWithPassword(
        baseUrl: String,
        username: String,
        password: String,
        name: String? = null,
        localUrl: String? = null,
        trustAllCerts: Boolean = false,
    ): Result<ServerAccount> {
        return runCatching {
            val client = AbsApiClient(baseUrl = baseUrl, trustAllCerts = trustAllCerts)
            val response = client.login(username, password)
            val user = response.user
            val account = ServerAccount(
                id = user?.id ?: baseUrl,
                name = name ?: baseUrl,
                baseUrl = baseUrl,
                localUrl = localUrl,
                username = username,
                authType = AuthType.PASSWORD,
                accessToken = user?.accessToken,
                refreshToken = user?.refreshToken,
                trustAllCerts = trustAllCerts,
            )
            addAccount(account)
            account
        }
    }

    suspend fun loginWithApiToken(
        baseUrl: String,
        token: String,
        name: String? = null,
        localUrl: String? = null,
        trustAllCerts: Boolean = false,
    ): Result<ServerAccount> {
        return runCatching {
            val client = AbsApiClient(baseUrl = baseUrl, trustAllCerts = trustAllCerts)
            val response = client.login(token, "")
            val user = response.user
            val account = ServerAccount(
                id = user?.id ?: baseUrl,
                name = name ?: baseUrl,
                baseUrl = baseUrl,
                localUrl = localUrl,
                username = token,
                authType = AuthType.API_TOKEN,
                accessToken = user?.accessToken ?: token,
                refreshToken = user?.refreshToken,
                apiToken = token,
                trustAllCerts = trustAllCerts,
            )
            addAccount(account)
            account
        }
    }

    fun buildOidcAuthUrl(baseUrl: String, redirectUri: String): Result<String> {
        val verifier = generateCodeVerifier()
        val challenge = codeChallenge(verifier)
        val state = generateCodeVerifier()
        oidcVerifiers[state] = verifier
        oidcBaseUrl = baseUrl
        val target = baseUrl.trimEnd('/') + "/auth/openid"
        val params = listOf(
            "response_type" to "code",
            "client_id" to "zAudio",
            "redirect_uri" to redirectUri,
            "code_challenge" to challenge,
            "code_challenge_method" to "S256",
            "state" to state,
        )
        val query = params.joinToString("&") { (key, value) -> key + "=" + urlEncode(value) }
        return Result.success(target + "?" + query)
    }

    suspend fun completeOidcCallback(callbackUrl: String): Result<ServerAccount> {
        return runCatching {
            val uri = URI(callbackUrl)
            val queryParams = parseQueryParams(uri.rawQuery)
            val code = queryParams["code"] ?: throw IllegalArgumentException("Missing OIDC code")
            val state = queryParams["state"] ?: throw IllegalArgumentException("Missing OIDC state")
            val verifier = oidcVerifiers.remove(state)
                ?: throw IllegalArgumentException("Unknown OIDC state: $state")
            val baseUrl = oidcBaseUrl ?: throw IllegalStateException("Missing OIDC server URL")
            val client = AbsApiClient(baseUrl = baseUrl)
            val response = client.completeOidcCallback(code, state, verifier)
            val user = response.user
            val account = ServerAccount(
                id = user?.id ?: callbackUrl,
                name = user?.username ?: baseUrl,
                baseUrl = baseUrl,
                localUrl = null,
                username = user?.username ?: "",
                authType = AuthType.OIDC,
                accessToken = user?.accessToken,
                refreshToken = user?.refreshToken,
            )
            addAccount(account)
            account
        }
    }

    suspend fun refreshActiveToken(): Boolean {
        val account = activeAccount() ?: return false
        val refreshToken = account.refreshToken ?: return false
        return try {
            val client = AbsApiClient(
                baseUrl = account.baseUrl,
                authHeaders = mapOf("x-refresh-token" to refreshToken),
                trustAllCerts = account.trustAllCerts,
            )
            val response = client.refresh()
            val user = response.user
            val accessToken = user?.accessToken ?: account.accessToken
            val newRefreshToken = user?.refreshToken ?: refreshToken
            replaceAccount(account.copy(accessToken = accessToken, refreshToken = newRefreshToken))
            true
        } catch (e: ApiException) {
            false
        }
    }

    // ------------------------------------------------------------------
    // private helpers
    // ------------------------------------------------------------------

    private fun currentAccounts(): List<ServerAccount> {
        val state = _authState.value
        return if (state is AuthState.SignedIn) state.accounts else emptyList()
    }

    private fun addAccount(account: ServerAccount) {
        val accounts = currentAccounts()
        val updated =
            if (accounts.any { it.id == account.id }) {
                accounts.map { if (it.id == account.id) account else it }
            } else {
                accounts + account
            }
        saveAccounts(updated, account.id)
        _authState.value = AuthState.SignedIn(account, updated)
    }

    private fun replaceAccount(updated: ServerAccount) {
        val accounts = currentAccounts().map { if (it.id == updated.id) updated else it }
        saveAccounts(accounts, updated.id)
        val state = _authState.value
        if (state is AuthState.SignedIn) {
            _authState.value = AuthState.SignedIn(updated, accounts)
        }
    }

    private fun saveAccounts(accounts: List<ServerAccount>, activeId: String?) {
        val stored = StoredAccounts(accounts = accounts, activeId = activeId)
        secretStore.saveJson(AbsJson.encodeToString(StoredAccounts.serializer(), stored))
    }
}

private fun generateCodeVerifier(): String {
    val bytes = ByteArray(32)
    SecureRandom().nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

private fun codeChallenge(verifier: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

private fun urlEncode(value: String): String {
    return URLEncoder.encode(value, "UTF-8")
}

private fun parseQueryParams(rawQuery: String?): Map<String, String> {
    if (rawQuery.isNullOrBlank()) return emptyMap()
    return rawQuery.split('&').mapNotNull { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) {
            null
        } else {
            URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
        }
    }.toMap()
}
