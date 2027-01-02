package com.jsquared.zaudio.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.normalizeBaseUrl
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.auth.ServerAccount
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val OIDC_REDIRECT_URI = "zaudio://oauth"

private enum class LoginAuthMode(val label: String) {
    PASSWORD("Password"),
    API_TOKEN("API token"),
    SSO("SSO"),
}

/**
 * Sign-in and server setup. Shown when signed out, and from Servers when signed in
 * (then [onBack] is set and saved accounts can be switched or removed).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    container: AppContainer,
    onBack: (() -> Unit)? = null,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val signedIn = authState as? AuthState.SignedIn
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by rememberSaveable { mutableStateOf(LoginAuthMode.PASSWORD) }
    var serverUrl by rememberSaveable { mutableStateOf("") }
    var friendlyName by rememberSaveable { mutableStateOf("") }
    var localUrl by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var apiToken by remember { mutableStateOf("") }
    var trustAllCerts by rememberSaveable { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    val normalizedUrl = normalizeBaseUrl(serverUrl)
    val urlReady = normalizedUrl.isNotBlank()
    val credentialsReady = when (mode) {
        LoginAuthMode.PASSWORD -> username.isNotBlank() && password.isNotEmpty()
        LoginAuthMode.API_TOKEN -> apiToken.isNotBlank()
        LoginAuthMode.SSO -> true
    }

    fun testConnection() {
        busy = true
        errorMessage = null
        notice = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = AbsApiClient(baseUrl = normalizedUrl, trustAllCerts = trustAllCerts)
                    check(client.ping()) { "The server did not answer the ping check." }
                    client.serverStatus()
                }
            }
            result
                .onSuccess { status ->
                    val sso = if (status.authMethods?.contains("openid") == true) " SSO is available." else ""
                    notice = "Connected to server ${status.serverVersion ?: "(version unknown)"}.$sso"
                }
                .onFailure { errorMessage = it.message ?: "Connection failed." }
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
                when (mode) {
                    LoginAuthMode.PASSWORD -> container.authRepository.loginWithPassword(
                        baseUrl = normalizedUrl,
                        username = username.trim(),
                        password = password,
                        name = name,
                        localUrl = local,
                        trustAllCerts = trustAllCerts,
                    )
                    LoginAuthMode.API_TOKEN -> container.authRepository.loginWithApiToken(
                        baseUrl = normalizedUrl,
                        token = apiToken.trim(),
                        name = name,
                        localUrl = local,
                        trustAllCerts = trustAllCerts,
                    )
                    LoginAuthMode.SSO -> Result.failure(IllegalStateException("SSO starts in the browser."))
                }
            }
            result
                .onSuccess {
                    // Secrets leave the form as soon as the account is stored.
                    password = ""
                    apiToken = ""
                }
                .onFailure { errorMessage = it.message ?: "Sign-in failed." }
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
                .onFailure { errorMessage = it.message ?: "Could not start SSO." }
            busy = false
        }
    }

    Scaffold(
        topBar = {
            if (onBack != null) {
                TopAppBar(
                    title = { Text("Servers") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (signedIn == null) {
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

                if (signedIn != null && signedIn.accounts.isNotEmpty()) {
                    SectionHeader(title = "Saved servers")
                    Panel {
                        signedIn.accounts.forEach { account ->
                            val isActive = account.id == signedIn.account.id
                            val activeIcon: (@Composable () -> Unit)? = if (isActive) {
                                { Icon(Icons.Filled.Check, contentDescription = "Active server") }
                            } else {
                                null
                            }
                            GroupedRow(
                                title = account.name,
                                subtitle = "${account.username} · ${account.baseUrl}",
                                leading = activeIcon,
                                trailing = {
                                    IconButton(onClick = { container.authRepository.removeAccount(account.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Remove ${account.name}")
                                    }
                                },
                                onClick = {
                                    if (!isActive) container.authRepository.switchAccount(account.id)
                                    onBack?.invoke()
                                },
                            )
                        }
                    }
                    SectionHeader(title = "Add a server")
                }

                Panel {
                    AppTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = "Server URL",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AppTextField(
                        value = friendlyName,
                        onValueChange = { friendlyName = it },
                        label = "Friendly name (optional)",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AppTextField(
                        value = localUrl,
                        onValueChange = { localUrl = it },
                        label = "Local URL on home Wi-Fi (optional)",
                        modifier = Modifier.fillMaxWidth(),
                    )

                    PrimaryTabRow(selectedTabIndex = mode.ordinal) {
                        LoginAuthMode.entries.forEach { option ->
                            Tab(
                                selected = option == mode,
                                onClick = {
                                    mode = option
                                    errorMessage = null
                                },
                                text = { Text(option.label) },
                            )
                        }
                    }

                    when (mode) {
                        LoginAuthMode.PASSWORD -> {
                            AppTextField(
                                value = username,
                                onValueChange = { username = it },
                                label = "Username",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            AppTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = "Password",
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = secretTransformation(showSecret),
                                trailingIcon = { SecretToggle(showSecret) { showSecret = !showSecret } },
                            )
                        }

                        LoginAuthMode.API_TOKEN -> AppTextField(
                            value = apiToken,
                            onValueChange = { apiToken = it },
                            label = "API token",
                            modifier = Modifier.fillMaxWidth(),
                            visualTransformation = secretTransformation(showSecret),
                            trailingIcon = { SecretToggle(showSecret) { showSecret = !showSecret } },
                        )

                        LoginAuthMode.SSO -> Text(
                            text = "Sign in with your server's single sign-on. The browser returns you to zAudio.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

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

                    if (busy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuietButton(
                            label = "Test connection",
                            onClick = { testConnection() },
                            enabled = urlReady && !busy,
                        )
                    }
                    PrimaryButton(
                        label = if (mode == LoginAuthMode.SSO) "Continue with SSO" else "Sign in",
                        onClick = { if (mode == LoginAuthMode.SSO) startSso() else signIn() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = urlReady && credentialsReady && !busy,
                    )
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

private fun secretTransformation(visible: Boolean): VisualTransformation =
    if (visible) VisualTransformation.None else PasswordVisualTransformation()

@Composable
private fun SecretToggle(visible: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = if (visible) "Hide secret" else "Show secret",
        )
    }
}
