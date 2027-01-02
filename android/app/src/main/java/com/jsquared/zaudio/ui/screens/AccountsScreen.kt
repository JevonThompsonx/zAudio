package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.auth.ServerAccount
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.SectionHeader

/** One line under an account: who, where, and its state. */
internal fun accountStatus(account: ServerAccount, isActive: Boolean): String = when {
    account.needsSignIn() -> "Sign in again to use this server"
    isActive -> "Active"
    else -> "Signed in"
}

/** Servers and users that are saved on this phone: switch, add, sign in again, remove. */
@Composable
fun AccountsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val signedIn = authState as? AuthState.SignedIn
    var pendingRemove by remember { mutableStateOf<ServerAccount?>(null) }
    var pendingSignIn by remember { mutableStateOf<ServerAccount?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "Accounts",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader(title = "Servers and users")
            Panel(tone = PanelTone.QUIET) {
                val accounts = signedIn?.accounts.orEmpty()
                if (accounts.isEmpty()) {
                    Text(
                        text = "No server is saved on this phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                accounts.forEach { account ->
                    val isActive = account.id == signedIn?.account?.id
                    GroupedRow(
                        title = account.name,
                        subtitle = "${account.username} · ${account.baseUrl}\n${accountStatus(account, isActive)}",
                        leading = if (isActive) {
                            { Icon(Icons.Filled.Check, contentDescription = "Active server") }
                        } else {
                            null
                        },
                        trailing = {
                            IconButton(
                                onClick = { pendingRemove = account },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "Remove ${account.name}")
                            }
                        },
                        onClick = {
                            when {
                                account.needsSignIn() -> pendingSignIn = account
                                !isActive -> container.authRepository.switchAccount(account.id)
                            }
                        },
                    )
                }
            }

            PrimaryButton(
                label = "Add a server or user",
                onClick = onAddAccount,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    pendingRemove?.let { account ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("Remove ${account.name}?") },
            text = {
                Text(
                    "This removes the saved sign-in for ${account.username} at ${account.baseUrl} from this phone. " +
                        "The server is not changed.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemove = null
                        container.authRepository.removeAccount(account.id)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingSignIn?.let { account ->
        AlertDialog(
            onDismissRequest = { pendingSignIn = null },
            title = { Text("Sign in again") },
            text = {
                SignInAgainFields(
                    container = container,
                    account = account,
                    onSignedIn = { pendingSignIn = null },
                )
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingSignIn = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }
}
