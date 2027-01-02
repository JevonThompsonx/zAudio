package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.SectionHeader
import com.jsquared.zaudio.ui.navigation.Route

/**
 * The More tab: account summary and grouped links to secondary screens.
 */
@Composable
fun MoreScreen(container: AppContainer, onNavigate: (Route) -> Unit) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "More",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        )

        AccountSummary(authState = authState, onClick = { onNavigate(Route.Servers) })

        SectionHeader(title = "Library")
        NavGroup(
            rows = listOf(
                NavRow("Authors", Icons.Filled.Person, Route.Authors),
                NavRow("Collections", Icons.Filled.Collections, Route.Collections),
                NavRow("Playlists", Icons.AutoMirrored.Filled.QueueMusic, Route.Playlists),
            ),
            onNavigate = onNavigate,
        )

        SectionHeader(title = "Activity")
        NavGroup(
            rows = listOf(
                NavRow("Listening Stats", Icons.Filled.BarChart, Route.Stats),
            ),
            onNavigate = onNavigate,
        )

        SectionHeader(title = "Account")
        NavGroup(
            rows = listOf(
                NavRow("Servers & Accounts", Icons.Filled.Dns, Route.Servers),
            ),
            onNavigate = onNavigate,
        )

        SectionHeader(title = "App")
        NavGroup(
            rows = listOf(
                NavRow("Settings", Icons.Filled.Settings, Route.Settings),
                NavRow("Diagnostics Logs", Icons.Filled.BugReport, Route.Logs),
                NavRow("About", Icons.Filled.Info, Route.About),
            ),
            onNavigate = onNavigate,
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

private data class NavRow(
    val title: String,
    val icon: ImageVector,
    val route: Route,
)

@Composable
private fun AccountSummary(authState: AuthState, onClick: () -> Unit) {
    Panel(tone = PanelTone.CARE, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Active server",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Spacer(modifier = Modifier.height(4.dp))
                when (authState) {
                    is AuthState.SignedIn -> {
                        val account = authState.account
                        Text(
                            text = account.name.ifBlank { account.baseUrl },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = "${account.username} on ${account.baseUrl}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    AuthState.SignedOut -> Text(
                        text = "Not signed in",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun NavGroup(rows: List<NavRow>, onNavigate: (Route) -> Unit) {
    Panel(tone = PanelTone.QUIET) {
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 40.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
            GroupedRow(
                title = row.title,
                modifier = Modifier.fillMaxWidth(),
                leading = {
                    Icon(
                        imageVector = row.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                },
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = { onNavigate(row.route) },
            )
        }
    }
}
