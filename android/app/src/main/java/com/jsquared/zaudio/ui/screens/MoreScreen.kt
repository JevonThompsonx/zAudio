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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.NewReleases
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

/** One link on the More tab. */
internal data class MoreRow(
    val title: String,
    val icon: ImageVector,
    val route: Route,
)

/** The More tab's groups, in order. Upload is listed only for a person with the upload right. */
internal fun moreSections(canUpload: Boolean): List<Pair<String, List<MoreRow>>> = listOf(
    "Library" to listOf(
        MoreRow("Authors", Icons.Filled.Person, Route.Authors),
        MoreRow("Collections", Icons.Filled.Collections, Route.Collections),
        MoreRow("Playlists", Icons.AutoMirrored.Filled.QueueMusic, Route.Playlists),
        MoreRow("Latest episodes", Icons.Filled.NewReleases, Route.LatestEpisodes),
    ),
    "Assistant" to listOf(
        MoreRow("Assistant", Icons.Filled.AutoAwesome, Route.Assistant),
        MoreRow("AI and zMedia servers", Icons.Filled.Hub, Route.AssistantServers),
    ),
    "Activity" to listOf(
        MoreRow("Listening statistics", Icons.Filled.BarChart, Route.Stats),
    ),
    "Account" to buildList {
        add(MoreRow("Accounts", Icons.Filled.ManageAccounts, Route.Accounts))
        if (canUpload) add(MoreRow("Upload a book", Icons.Filled.CloudUpload, Route.Upload))
    },
    "App" to listOf(
        MoreRow("Settings", Icons.Filled.Settings, Route.Settings),
        MoreRow("Diagnostics logs", Icons.Filled.BugReport, Route.Logs),
        MoreRow("About", Icons.Filled.Info, Route.About),
    ),
)

/**
 * The More tab: the active server and grouped links to the secondary screens.
 */
@Composable
fun MoreScreen(container: AppContainer, onNavigate: (Route) -> Unit) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val user by container.user.collectAsStateWithLifecycle()
    val canUpload = user != null && container.canUpload()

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

        AccountSummary(authState = authState, onClick = { onNavigate(Route.Accounts) })

        moreSections(canUpload).forEach { (heading, rows) ->
            SectionHeader(title = heading)
            NavGroup(rows = rows, onNavigate = onNavigate)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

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
private fun NavGroup(rows: List<MoreRow>, onNavigate: (Route) -> Unit) {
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
