package com.jsquared.zaudio.data.auth

import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsJson
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.LoginResponse
import com.jsquared.zaudio.data.api.RefreshResponse
import com.jsquared.zaudio.data.api.normalizeBaseUrl
import com.jsquared.zaudio.security.SecretStore
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
private data class StoredAccounts(
    val accounts: List<ServerAccount> = emptyList(),
    val activeId: String? = null,
)

class AuthRepository(
    private val secretStore: AuthSessionStore,
    private val unused: AbsApiClient? = null,
) {
    private val _authState = MutableStateFlow<AuthState>(AuthState.SignedOut)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val refreshMutex = Mutex()
    private val oidcVerifiers = HashMap<String, String>()
    private val oidcCookies = HashMap<String, String>()
    private var oidcBaseUrl: String? = null
    private var oidcTrustAllCerts: Boolean = false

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

    fun activeBaseUrl(): String? = activeAccount()?.baseUrl

    fun currentToken(): String? {
        val account = activeAccount() ?: return null
        return account.accessToken ?: account.apiToken
    }

    fun authHeaders(): Map<String, String> = activeAccount()?.let(::headersOf).orEmpty()

    /** Headers of one account, also when another is active. Empty once the account is removed. */
    fun authHeaders(accountId: String): Map<String, String> =
        currentAccounts().firstOrNull { it.id == accountId }?.let(::headersOf).orEmpty()

    private fun headersOf(account: ServerAccount): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        val token = account.accessToken ?: account.apiToken
        if (!token.isNullOrBlank()) {
            headers["Authorization"] = if (token.startsWith("Bearer ", true)) token else "Bearer $token"
        }
        for ((key, value) in account.customHeaders) {
            headers[key] = value
        }
        return headers
    }

    fun setActiveLibrary(libraryId: String) {
        val account = activeAccount() ?: return
        if (account.activeLibraryId == libraryId) return
        updateAccount(account.id) { it.copy(activeLibraryId = libraryId) }
    }

    @Synchronized
    fun switchAccount(id: String) {
        val accounts = currentAccounts()
        val target = accounts.firstOrNull { it.id == id } ?: return
        saveAccounts(accounts, id)
        _authState.value = AuthState.SignedIn(target, accounts)
    }

    @Synchronized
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
        val activeId =
            if (wasActive) remaining.first().id
            else (state as? AuthState.SignedIn)?.account?.id ?: remaining.first().id
        saveAccounts(remaining, activeId)
        val newActive =
            if (wasActive) remaining.first()
            else remaining.firstOrNull { it.id == activeId } ?: remaining.first()
        _authState.value = AuthState.SignedIn(newActive, remaining)
    }

    @Synchronized
    fun signOut() {
        secretStore.clear()
        _authState.value = AuthState.SignedOut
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
        customHeaders: Map<String, String> = emptyMap(),
    ): Result<ServerAccount> {
        return runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val client = AbsApiClient(baseUrl = normalized, authHeaders = customHeaders, trustAllCerts = trustAllCerts)
            val response = client.login(username, password)
            val user = response.user ?: throw ApiException(-2, "The server did not return a user after sign-in.")
            val access = user.accessToken ?: user.token
                ?: throw ApiException(-2, "The server did not return a sign-in token.")
            val account = ServerAccount(
                id = user.id.ifBlank { "$normalized|$username" },
                name = name?.takeIf { it.isNotBlank() } ?: normalized,
                baseUrl = normalized,
                localUrl = localUrl?.let { normalizeBaseUrl(it) }?.takeIf { it.isNotBlank() },
                username = username,
                authType = AuthType.PASSWORD,
                accessToken = access,
                refreshToken = user.refreshToken,
                trustAllCerts = trustAllCerts,
                customHeaders = customHeaders,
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
        customHeaders: Map<String, String> = emptyMap(),
    ): Result<ServerAccount> {
        return runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val client = AbsApiClient(baseUrl = normalized, authHeaders = customHeaders, trustAllCerts = trustAllCerts)
            val response = client.authorizeWithApiToken(token)
            val user = response.user ?: throw ApiException(-2, "The server did not accept that API token.")
            val access = user.accessToken ?: user.token ?: token
            val account = ServerAccount(
                id = user.id.ifBlank { "$normalized|api-token" },
                name = name?.takeIf { it.isNotBlank() } ?: normalized,
                baseUrl = normalized,
                localUrl = localUrl?.let { normalizeBaseUrl(it) }?.takeIf { it.isNotBlank() },
                username = user.username.ifBlank { "api-token" },
                authType = AuthType.API_TOKEN,
                accessToken = access,
                refreshToken = user.refreshToken,
                apiToken = token,
                trustAllCerts = trustAllCerts,
                customHeaders = customHeaders,
            )
            addAccount(account)
            account
        }
    }

    suspend fun buildOidcAuthUrl(baseUrl: String, redirectUri: String): Result<String> {
        return runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val verifier = generateCodeVerifier()
            val challenge = codeChallenge(verifier)
            val state = generateCodeVerifier()
            val account = activeAccount()?.takeIf { normalizeBaseUrl(it.baseUrl) == normalized }
            val trust = account?.trustAllCerts ?: false
            val client = AbsApiClient(baseUrl = normalized, trustAllCerts = trust)
            val (location, cookie) = client.oauthRequest(
                codeChallenge = challenge,
                redirectUri = redirectUri,
                clientId = "zAudio",
                state = state,
            )
            val redirect = location ?: throw ApiException(-2, "The server did not start single sign-on.")
            oidcVerifiers[state] = verifier
            if (!cookie.isNullOrBlank()) oidcCookies[state] = cookie
            oidcBaseUrl = normalized
            oidcTrustAllCerts = trust
            redirect
        }
    }

    suspend fun completeOidcCallback(callbackUrl: String): Result<ServerAccount> {
        return runCatching {
            val uri = URI(callbackUrl)
            val queryParams = parseQueryParams(uri.rawQuery)
            val code = queryParams["code"] ?: throw IllegalArgumentException("Missing sign-in code.")
            val state = queryParams["state"] ?: throw IllegalArgumentException("Missing sign-in state.")
            val verifier = oidcVerifiers.remove(state)
                ?: throw IllegalArgumentException("This sign-in request is no longer valid. Try again.")
            val cookie = oidcCookies.remove(state)
            val baseUrl = oidcBaseUrl ?: throw IllegalStateException("Missing server address for sign-in.")
            val trust = oidcTrustAllCerts
            val client = AbsApiClient(baseUrl = baseUrl, trustAllCerts = trust)
            val response = client.oauthCallback(
                code = code,
                state = state,
                codeVerifier = verifier,
                cookie = cookie,
            )
            val user = response.user ?: throw ApiException(-2, "The server did not return a user after sign-in.")
            val access = user.accessToken ?: user.token
                ?: throw ApiException(-2, "The server did not return a sign-in token.")
            val account = ServerAccount(
                id = user.id.ifBlank { baseUrl },
                name = user.username.ifBlank { baseUrl },
                baseUrl = baseUrl,
                localUrl = null,
                username = user.username,
                authType = AuthType.OIDC,
                accessToken = access,
                refreshToken = user.refreshToken,
                trustAllCerts = trust,
            )
            addAccount(account)
            account
        }
    }

    /**
     * Single-flight refresh for the active account.
     *
     * Returns true when a valid token is available after this call (including when
     * another call already refreshed it). Returns false only when the server says the
     * sign-in is no longer valid. Throws on network failure so callers do not sign out.
     */
    internal var refreshClientFactory: (ServerAccount) -> AbsApiClient = { account ->
        AbsApiClient(
            baseUrl = account.baseUrl,
            trustAllCerts = account.trustAllCerts,
        )
    }

    suspend fun refreshActiveToken(): Boolean = activeAccount()?.let { refreshToken(it.id) } ?: false

    /** Refreshes one account's token, so a switch in between never mixes two accounts. */
    suspend fun refreshToken(accountId: String): Boolean {
        fun now() = currentAccounts().firstOrNull { it.id == accountId }
        val before = now() ?: return false
        val beforeToken = before.accessToken ?: before.apiToken
        return refreshMutex.withLock {
            val account = now() ?: return@withLock false
            val currentTokenNow = account.accessToken ?: account.apiToken
            if (!beforeToken.isNullOrBlank() && currentTokenNow != beforeToken) {
                // Another call already refreshed.
                return@withLock true
            }
            val refreshToken = account.refreshToken ?: return@withLock false
            val client = refreshClientFactory(account)
            val response = try {
                client.refreshWithToken(refreshToken)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: ApiException) {
                when {
                    e.code == 401 || e.code == 403 -> {
                        // Definitive auth failure: clear tokens.
                        clearTokensForAccount(account.id)
                        return@withLock false
                    }
                    e.code == 0 || e.canRetry -> throw e // network/server issue: do not sign out
                    else -> return@withLock false
                }
            }
            val user = response.user
            val newAccess = user?.accessToken ?: user?.token
            if (newAccess.isNullOrBlank()) {
                clearTokensForAccount(account.id)
                return@withLock false
            }
            val newRefresh = user?.refreshToken ?: refreshToken
            // The account may have changed or gone while the server answered.
            updateAccount(accountId) { it.copy(accessToken = newAccess, refreshToken = newRefresh) }
        }
    }

    @Synchronized
    private fun clearTokensForAccount(accountId: String) {
        if (currentAccounts().none { it.id == accountId }) return
        val accounts = currentAccounts().map {
            if (it.id == accountId) it.copy(accessToken = null, refreshToken = null) else it
        }
        val activeId = (authState.value as? AuthState.SignedIn)?.account?.id ?: accounts.firstOrNull()?.id
        saveAccounts(accounts, activeId)
        val active = accounts.firstOrNull { it.id == activeId } ?: accounts.firstOrNull()
        if (active == null) {
            _authState.value = AuthState.SignedOut
        } else {
            _authState.value = AuthState.SignedIn(active, accounts)
        }
    }

    // ------------------------------------------------------------------
    // private helpers
    // ------------------------------------------------------------------

    private fun currentAccounts(): List<ServerAccount> {
        val state = _authState.value
        return if (state is AuthState.SignedIn) state.accounts else emptyList()
    }

    @Synchronized
    internal fun addAccount(account: ServerAccount) {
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

    /** Changes the account as it is now. False when it was removed in the meantime. */
    @Synchronized
    private fun updateAccount(accountId: String, change: (ServerAccount) -> ServerAccount): Boolean {
        val updated = currentAccounts().firstOrNull { it.id == accountId }?.let(change) ?: return false
        val accounts = currentAccounts().map { if (it.id == updated.id) updated else it }
        val activeId = (authState.value as? AuthState.SignedIn)?.account?.id ?: updated.id
        val resolvedActiveId = if (activeId == updated.id) updated.id else activeId
        saveAccounts(accounts, resolvedActiveId)
        val active = accounts.firstOrNull { it.id == resolvedActiveId } ?: updated
        _authState.value = AuthState.SignedIn(active, accounts)
        return true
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
