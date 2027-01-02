package com.jsquared.zaudio.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.text.input.KeyboardType
import com.jsquared.zaudio.ui.components.exactText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.assistant.isLocalHost
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.ServerStatus
import com.jsquared.zaudio.data.api.normalizeBaseUrl
import com.jsquared.zaudio.data.auth.AuthType
import com.jsquared.zaudio.data.auth.ServerAccount
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val OIDC_REDIRECT_URI = "zaudio://oauth"

/** The ways a person can sign in. The server decides which of them are offered. */
enum class LoginMethod(val label: String) {
    PASSWORD("Username and password"),
    SSO("Single sign-on"),
    API_TOKEN("API token"),
}

/** One row of the "Advanced" request headers. */
data class HeaderRow(val key: String, val value: String)

/** Ways to sign in that the server offers. An API token always works if the server takes one. */
fun signInMethods(status: ServerStatus?): List<LoginMethod> {
    val offered = status?.authMethods ?: listOf("local")
    return buildList {
        if ("local" in offered) add(LoginMethod.PASSWORD)
        if ("openid" in offered) add(LoginMethod.SSO)
        add(LoginMethod.API_TOKEN)
    }
}

/** True for plain http:// to an address outside the home network. Such a warning is shown, not a block. */
fun insecureAddressWarning(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return parsed.scheme != "https" && !parsed.isLocalHost
}

/** Turns a failed sign-in into words a person can act on. */
fun loginProblem(error: Throwable, method: LoginMethod): String {
    if (error is ApiException) {
        return when (error.code) {
            400, 401 -> if (method == LoginMethod.API_TOKEN) {
                "The server did not accept that API token."
            } else {
                "The username or password is not right."
            }
            403 -> "This account is not allowed to sign in here. Ask the server admin."
            else -> error.message
        }
    }
    if (error is IllegalArgumentException) {
        return "That is not a web address. Check it, for example http://192.168.1.20:13378."
    }
    return error.message?.takeIf { it.isNotBlank() } ?: "Sign-in failed. Try again."
}

/** Request headers from the form. Rows without a name are left out. */
fun headersFrom(rows: List<HeaderRow>): Map<String, String> {
    val headers = LinkedHashMap<String, String>()
    for (row in rows) {
        val key = row.key.trim()
        if (key.isNotEmpty()) headers[key] = row.value.trim()
    }
    return headers
}

/** An account whose token was dropped after a failed refresh. Only the password (or SSO) can sign it in again. */
fun ServerAccount.needsSignIn(): Boolean = accessToken.isNullOrBlank() && apiToken.isNullOrBlank()

private fun methodFor(account: ServerAccount): LoginMethod = when (account.authType) {
    AuthType.PASSWORD -> LoginMethod.PASSWORD
    AuthType.OIDC -> LoginMethod.SSO
    AuthType.API_TOKEN -> LoginMethod.API_TOKEN
}

/** Runs a call and keeps cancellation working: a cancelled call is never shown as a failure. */
private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/**
 * Sign-in and server setup. Shown when signed out, and from Accounts to add a server (then [onBack] is set).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    container: AppContainer,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var serverUrl by rememberSaveable { mutableStateOf("") }
    var friendlyName by rememberSaveable { mutableStateOf("") }
    var localUrl by rememberSaveable { mutableStateOf("") }
    var trustAllCerts by rememberSaveable { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(LoginMethod.PASSWORD) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    val headerRows = remember { mutableStateListOf<HeaderRow>() }
    var password by remember { mutableStateOf("") }
    var apiToken by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    // The answer of /status, kept only for the address and trust setting it was asked with.
    var checked by remember { mutableStateOf<ServerStatus?>(null) }
    var checkedKey by remember { mutableStateOf<String?>(null) }

    val normalizedUrl = normalizeBaseUrl(serverUrl)
    val headers = headersFrom(headerRows.toList())
    val key = "$normalizedUrl|$trustAllCerts"
    val serverChecked = checked != null && checkedKey == key
    val methods = if (serverChecked) signInMethods(checked) else emptyList()
    val activeMode = if (mode in methods) mode else methods.firstOrNull() ?: LoginMethod.PASSWORD
    val credentialsReady = when (activeMode) {
        LoginMethod.PASSWORD -> username.isNotBlank() && password.isNotEmpty()
        LoginMethod.API_TOKEN -> apiToken.isNotBlank()
        LoginMethod.SSO -> true
    }

    fun checkAddress() {
        busy = true
        errorMessage = null
        notice = null
        scope.launch {
            val result = attempt {
                withContext(Dispatchers.IO) {
                    AbsApiClient(baseUrl = normalizedUrl, authHeaders = headers, trustAllCerts = trustAllCerts)
                        .serverStatus()
                }
            }
            result
                .onSuccess { status ->
                    checked = status
                    checkedKey = key
                    notice = "Connected to Audiobookshelf ${status.serverVersion ?: "(version unknown)"}."
                }
                .onFailure {
                    checked = null
                    errorMessage = loginProblem(it, LoginMethod.PASSWORD)
                }
            busy = false
        }
    }

    fun signIn() {
        busy = true
        errorMessage = null
        notice = null
        val name = friendlyName.trim().ifEmpty { null }
        val local = normalizeBaseUrl(localUrl).ifEmpty { null }
        scope.launch {
            val result: Result<ServerAccount> = withContext(Dispatchers.IO) {
                when (activeMode) {
                    LoginMethod.PASSWORD -> container.authRepository.loginWithPassword(
                        baseUrl = normalizedUrl,
                        username = username.trim(),
                        password = password,
                        name = name,
                        localUrl = local,
                        trustAllCerts = trustAllCerts,
                        customHeaders = headers,
                    )
                    LoginMethod.API_TOKEN -> container.authRepository.loginWithApiToken(
                        baseUrl = normalizedUrl,
                        token = apiToken.trim(),
                        name = name,
                        localUrl = local,
                        trustAllCerts = trustAllCerts,
                        customHeaders = headers,
                    )
                    LoginMethod.SSO -> Result.failure(IllegalStateException("SSO starts in the browser."))
                }
            }
            result
                .onSuccess {
                    // Secrets leave the form as soon as the account is stored.
                    password = ""
                    apiToken = ""
                    onBack?.invoke()
                }
                .onFailure { errorMessage = loginProblem(it, activeMode) }
            busy = false
        }
    }

    fun startSso() {
        busy = true
        errorMessage = null
        notice = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                container.authRepository.buildOidcAuthUrl(normalizedUrl, OIDC_REDIRECT_URI)
            }
            result
                .onSuccess { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        .onSuccess { notice = "Finish signing in the browser. It returns to zAudio." }
                        .onFailure { errorMessage = "No browser can open the sign-in page." }
                }
                .onFailure { errorMessage = loginProblem(it, LoginMethod.SSO) }
            busy = false
        }
    }

    Scaffold(
        topBar = {
            if (onBack != null) {
                TopAppBar(
                    title = { Text("Add a server or user") },
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (onBack == null) {
                    Text(
                        text = "zAudio",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Connect to your Audiobookshelf server.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Panel(spacing = 10.dp) {
                    Text(
                        text = "1. Server address",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    AppTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = "For example http://192.168.1.20:13378",
                        keyboardOptions = exactText(KeyboardType.Uri),
                        onDone = { if (normalizedUrl.isNotBlank() && !busy) checkAddress() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (insecureAddressWarning(normalizedUrl)) {
                        Text(
                            text = "This address is not encrypted and is not on your home network. " +
                                "Passwords and tokens sent to it can be read by others. " +
                                "Use https:// for a server outside your home.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (busy && !serverChecked) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    QuietButton(
                        label = if (serverChecked) "Check again" else "Check address",
                        onClick = { checkAddress() },
                        enabled = normalizedUrl.isNotBlank() && !busy,
                    )
                }

                if (serverChecked) {
                    Panel(spacing = 10.dp) {
                        Text(
                            text = "2. Sign in",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        PrimaryTabRow(
                            selectedTabIndex = methods.indexOf(activeMode).coerceAtLeast(0),
                            containerColor = Color.Transparent,
                        ) {
                            methods.forEach { option ->
                                Tab(
                                    selected = option == activeMode,
                                    onClick = {
                                        mode = option
                                        errorMessage = null
                                    },
                                    text = { Text(option.label) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                            }
                        }
                        when (activeMode) {
                            LoginMethod.PASSWORD -> {
                                AppTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = "Username",
                                    keyboardOptions = exactText(KeyboardType.Text),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                AppTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = "Password",
                                    keyboardOptions = exactText(KeyboardType.Password),
                                    onDone = { if (credentialsReady && !busy) signIn() },
                                    modifier = Modifier.fillMaxWidth(),
                                    visualTransformation = secretTransformation(showSecret),
                                    trailingIcon = { SecretToggle(showSecret) { showSecret = !showSecret } },
                                )
                            }

                            LoginMethod.API_TOKEN -> AppTextField(
                                value = apiToken,
                                onValueChange = { apiToken = it },
                                label = "API token",
                                keyboardOptions = exactText(KeyboardType.Password),
                                onDone = { if (credentialsReady && !busy) signIn() },
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = secretTransformation(showSecret),
                                trailingIcon = { SecretToggle(showSecret) { showSecret = !showSecret } },
                            )

                            LoginMethod.SSO -> Text(
                                text = "Sign in with your server's single sign-on. The browser returns you to zAudio.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        GroupedRow(
                            title = "Advanced",
                            subtitle = "Name, home address, self-signed certificate, request headers",
                            onClick = { advancedOpen = !advancedOpen },
                            trailing = {
                                Icon(
                                    imageVector = if (advancedOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = if (advancedOpen) "Hide advanced options" else "Show advanced options",
                                )
                            },
                        )
                        if (advancedOpen) {
                            AppTextField(
                                value = friendlyName,
                                onValueChange = { friendlyName = it },
                                label = "Name for this server (optional)",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            AppTextField(
                                value = localUrl,
                                onValueChange = { localUrl = it },
                                keyboardOptions = exactText(KeyboardType.Uri),
                                label = "Address on home Wi-Fi (optional)",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = trustAllCerts,
                                        role = Role.Switch,
                                        onValueChange = { trustAllCerts = it },
                                    )
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = "Trust self-signed certificate",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Turns off certificate checks for this server.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(checked = trustAllCerts, onCheckedChange = null)
                            }
                            if (trustAllCerts) {
                                Text(
                                    text = "Certificate checks are off. Only use this on a network you control.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            SectionHeader(title = "Request headers")
                            headerRows.forEachIndexed { index, row ->
                                AppTextField(
                                    value = row.key,
                                    onValueChange = { headerRows[index] = row.copy(key = it) },
                                    label = "Header name",
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                AppTextField(
                                    value = row.value,
                                    onValueChange = { headerRows[index] = row.copy(value = it) },
                                    label = "Header value",
                                    keyboardOptions = exactText(KeyboardType.Password),
                                    modifier = Modifier.fillMaxWidth(),
                                    visualTransformation = secretTransformation(showSecret),
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { headerRows.removeAt(index) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Remove header")
                                        }
                                    },
                                )
                            }
                            QuietButton(
                                label = "Add header",
                                onClick = { headerRows.add(HeaderRow("", "")) },
                            )
                        }

                        PrimaryButton(
                            label = if (activeMode == LoginMethod.SSO) "Continue with single sign-on" else "Sign in",
                            onClick = { if (activeMode == LoginMethod.SSO) startSso() else signIn() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = credentialsReady && !busy,
                        )
                        if (busy && serverChecked) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                notice?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                errorMessage?.let { message ->
                    ErrorBanner(message = message, onDismiss = { errorMessage = null })
                }
            }
        }
    }
}

/**
 * The password (or SSO or token) step for one saved account. Shown in a dialog.
 * The password is never saved: it lives in memory only, and leaves the field on success.
 */
@Composable
fun SignInAgainFields(
    container: AppContainer,
    account: ServerAccount,
    onSignedIn: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val method = methodFor(account)
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun signIn() {
        busy = true
        errorMessage = null
        scope.launch {
            val result: Result<ServerAccount> = withContext(Dispatchers.IO) {
                when (method) {
                    LoginMethod.PASSWORD -> container.authRepository.loginWithPassword(
                        baseUrl = account.baseUrl,
                        username = account.username,
                        password = password,
                        name = account.name,
                        localUrl = account.localUrl,
                        trustAllCerts = account.trustAllCerts,
                        customHeaders = account.customHeaders,
                    )
                    LoginMethod.API_TOKEN -> container.authRepository.loginWithApiToken(
                        baseUrl = account.baseUrl,
                        token = token.trim(),
                        name = account.name,
                        localUrl = account.localUrl,
                        trustAllCerts = account.trustAllCerts,
                        customHeaders = account.customHeaders,
                    )
                    LoginMethod.SSO -> Result.failure(IllegalStateException("SSO starts in the browser."))
                }
            }
            result
                .onSuccess {
                    password = ""
                    token = ""
                    onSignedIn()
                }
                .onFailure { errorMessage = loginProblem(it, method) }
            busy = false
        }
    }

    fun startSso() {
        busy = true
        errorMessage = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                container.authRepository.buildOidcAuthUrl(account.baseUrl, OIDC_REDIRECT_URI)
            }
            result
                .onSuccess { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        .onFailure { errorMessage = "No browser can open the sign-in page." }
                }
                .onFailure { errorMessage = loginProblem(it, LoginMethod.SSO) }
            busy = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Your sign-in to ${account.name} ended.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Server: ${account.baseUrl}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (method) {
            LoginMethod.PASSWORD -> {
                Text(
                    text = "Enter the password for ${account.username} to sign in again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Password for ${account.username}",
                    keyboardOptions = exactText(KeyboardType.Password),
                    onDone = { if (!busy && password.isNotEmpty()) signIn() },
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = secretTransformation(showSecret),
                    trailingIcon = { SecretToggle(showSecret) { showSecret = !showSecret } },
                )
            }
            LoginMethod.API_TOKEN -> AppTextField(
                value = token,
                onValueChange = { token = it },
                label = "API token",
                keyboardOptions = exactText(KeyboardType.Password),
                onDone = { if (!busy && token.isNotBlank()) signIn() },
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = secretTransformation(showSecret),
                trailingIcon = { SecretToggle(showSecret) { showSecret = !showSecret } },
            )
            LoginMethod.SSO -> Text(
                text = "Sign in with your server's single sign-on. The browser returns you to zAudio.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        PrimaryButton(
            label = if (method == LoginMethod.SSO) "Continue with single sign-on" else "Sign in again",
            onClick = { if (method == LoginMethod.SSO) startSso() else signIn() },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && when (method) {
                LoginMethod.PASSWORD -> password.isNotEmpty()
                LoginMethod.API_TOKEN -> token.isNotBlank()
                LoginMethod.SSO -> true
            },
        )
        errorMessage?.let { message ->
            ErrorBanner(message = message, onDismiss = { errorMessage = null })
        }
    }
}

private fun secretTransformation(visible: Boolean): VisualTransformation =
    if (visible) VisualTransformation.None else PasswordVisualTransformation()

@Composable
private fun SecretToggle(visible: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(
            imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = if (visible) "Hide secret" else "Show secret",
        )
    }
}
