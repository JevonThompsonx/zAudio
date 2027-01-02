package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsListeningSession
import com.jsquared.zaudio.data.api.AbsListeningStats
import com.jsquared.zaudio.data.store.UnsyncedSession
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.SectionHeader
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/**
 * Listening statistics from the server plus local sessions that have not reached the
 * server yet.
 */
@Composable
fun StatsScreen(container: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var stats by remember { mutableStateOf<AbsListeningStats?>(null) }
    var sessions by remember { mutableStateOf<List<AbsListeningSession>>(emptyList()) }
    var unsynced by remember { mutableStateOf<List<UnsyncedSession>>(emptyList()) }
    var syncing by remember { mutableStateOf(false) }
    var syncMessage by remember { mutableStateOf<String?>(null) }

    val load: suspend () -> Unit = {
        loading = true
        error = null
        try {
            coroutineScope {
                val statsDeferred = async { container.apiClient().getListeningStats() }
                val sessionsDeferred = async { container.apiClient().getListeningSessions(20, 0).sessions }
                stats = statsDeferred.await()
                sessions = sessionsDeferred.await()
            }
        } catch (failure: Exception) {
            error = failure.message ?: "Could not load listening stats"
        }
        unsynced = container.unsyncedSessions()
        loading = false
    }

    LaunchedEffect(Unit) { load() }

    val todayStartMs = remember { startOfTodayMs() }
    val todaySeconds = sessions
        .filter { (it.startedAt ?: 0L) >= todayStartMs }
        .sumOf { (it.timeListening ?: 0.0).toLong() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "Listening stats",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { scope.launch { load() } }, enabled = !loading) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh stats")
            }
        }

        if (loading && stats == null) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            error?.let { message ->
                item {
                    ErrorBanner(message = message, onRetry = { scope.launch { load() } })
                }
            }

            item {
                Panel {
                    Text(
                        text = "Total listening",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatListenedSeconds((stats?.totalTime ?: 0.0).toLong()),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Today: ${formatListenedSeconds(todaySeconds)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Today counts the most recent 20 sessions only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionHeader(title = "Unsynced local sessions")
            }
            item {
                Panel(tone = PanelTone.QUIET) {
                    if (unsynced.isEmpty()) {
                        Text(
                            text = "Everything is synced.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "${unsynced.size} session(s) waiting to reach the server.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        PrimaryButton(
                            label = if (syncing) "Syncing..." else "Sync now",
                            enabled = !syncing,
                            onClick = {
                                scope.launch {
                                    syncing = true
                                    syncMessage = null
                                    try {
                                        container.flushUnsyncedSessions()
                                        syncMessage = "Sync finished."
                                    } catch (failure: Exception) {
                                        syncMessage = failure.message ?: "Sync failed."
                                    }
                                    unsynced = container.unsyncedSessions()
                                    syncing = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        syncMessage?.let { message ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            itemsIndexed(unsynced, key = { _, session -> session.id }) { _, session ->
                GroupedRow(
                    title = "Listened ${formatListenedSeconds(session.timeListenedSec.toLong())}",
                    subtitle = "Recorded ${formatDate(session.recordedAtMs)}",
                )
            }

            item {
                SectionHeader(title = "Recent sessions")
            }
            if (sessions.isEmpty() && error == null) {
                item {
                    Text(
                        text = "No sessions yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(sessions) { _, session ->
                val listened = (session.timeListening ?: 0.0).toLong()
                GroupedRow(
                    title = "Listened ${formatListenedSeconds(listened)}",
                    subtitle = session.startedAt?.let { "Started ${formatDate(it)}" },
                    modifier = Modifier.semantics {
                        contentDescription = "Session, listened ${formatListenedSeconds(listened)}"
                    },
                )
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

private fun formatListenedSeconds(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0m"
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
}

private fun formatDate(epochMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMs))

private fun startOfTodayMs(): Long {
    val calendar = Calendar.getInstance()
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}
