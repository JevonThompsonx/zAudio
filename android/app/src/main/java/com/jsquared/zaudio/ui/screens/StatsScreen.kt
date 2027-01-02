package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.counted
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsItemsListenedTo
import com.jsquared.zaudio.data.api.AbsListeningSession
import com.jsquared.zaudio.data.api.AbsListeningStats
import com.jsquared.zaudio.data.store.UnsyncedSession
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.SectionHeader
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** One day of the week chart. [seconds] is 0.0 for a day without listening. */
internal data class DayBar(val date: LocalDate, val seconds: Double)

/** Hours and minutes: "0m", "2m", "1h 5m". Seconds under a minute count as 0m. */
internal fun formatListenedSeconds(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0m"
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
}

/** The last seven days, oldest first, ending with [today]. The server keys days as yyyy-MM-dd. */
internal fun lastSevenDays(today: LocalDate, days: Map<String, Double>): List<DayBar> =
    (6 downTo 0).map { back ->
        val day = today.minusDays(back.toLong())
        DayBar(day, days[day.toString()] ?: 0.0)
    }

/** The words TalkBack reads for one bar, e.g. "Saturday 2 January, listened 1h 5m". */
internal fun dayDescription(bar: DayBar, locale: Locale = Locale.getDefault()): String {
    val day = bar.date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale))
    return "$day, listened ${formatListenedSeconds(bar.seconds.toLong())}"
}

/** Books by listening time, most first. Books with no listening are left out. */
internal fun mostListened(
    items: Map<String, AbsItemsListenedTo>,
    limit: Int = 3,
): List<Pair<String, Double>> = items.values
    .filter { (it.timeListening ?: 0.0) > 0.0 }
    .sortedByDescending { it.timeListening ?: 0.0 }
    .take(limit)
    .map { item ->
        val title = item.mediaMetadata?.title?.takeIf { it.isNotBlank() } ?: "Unknown title"
        title to (item.timeListening ?: 0.0)
    }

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
    var finishedBooks by remember { mutableStateOf<Int?>(null) }
    var unsynced by remember { mutableStateOf<List<UnsyncedSession>>(emptyList()) }
    var syncing by remember { mutableStateOf(false) }
    var syncMessage by remember { mutableStateOf<String?>(null) }

    val load: suspend () -> Unit = {
        loading = true
        error = null
        try {
            coroutineScope {
                val api = container.apiClient()
                val statsDeferred = async { api.getListeningStats() }
                val meDeferred = async { api.getMe() }
                stats = statsDeferred.await()
                finishedBooks = meDeferred.await().mediaProgress.count { it.isFinished == true }
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            error = failure.message?.takeIf { it.isNotBlank() } ?: "Could not load listening stats. Try again."
        }
        unsynced = container.unsyncedSessions()
        loading = false
    }

    LaunchedEffect(Unit) { load() }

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
                text = "Listening statistics",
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
        } else {
            val current = stats
            val week = lastSevenDays(LocalDate.now(), current?.days.orEmpty())
            LazyColumn(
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
                            text = formatListenedSeconds((current?.totalTime ?: 0.0).toLong()),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Today: ${formatListenedSeconds((current?.today ?: 0.0).toLong())}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Finished books: ${finishedBooks?.toString() ?: "not known"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item { SectionHeader(title = "Last 7 days") }
                item {
                    Panel(tone = PanelTone.QUIET) {
                        WeekChart(week)
                    }
                }

                item { SectionHeader(title = "Most listened") }
                val top = mostListened(current?.items.orEmpty())
                if (top.isEmpty()) {
                    item { Text(text = "No listening yet.", style = MaterialTheme.typography.bodyMedium) }
                }
                itemsIndexed(top, key = { index, row -> "$index-${row.first}" }) { index, (title, seconds) ->
                    GroupedRow(
                        title = "${index + 1}. $title",
                        subtitle = formatListenedSeconds(seconds.toLong()),
                    )
                }

                item { SectionHeader(title = "Unsynced local sessions") }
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
                                text = "${counted(unsynced.size, "session")} waiting to reach the server.",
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
                                        } catch (failure: CancellationException) {
                                            throw failure
                                        } catch (failure: Exception) {
                                            syncMessage = failure.message ?: "Sync failed. Try again."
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

                item { SectionHeader(title = "Recent sessions") }
                val sessions = current?.recentSessions.orEmpty()
                if (sessions.isEmpty() && error == null) {
                    item {
                        Text(
                            text = "No sessions yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(sessions, key = { index, session -> session.id ?: "session-$index" }) { _, session ->
                    SessionRow(session)
                }
                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun WeekChart(week: List<DayBar>) {
    val largest = week.maxOfOrNull { it.seconds } ?: 0.0
    Row(
        modifier = Modifier.fillMaxWidth().height(150.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        week.forEach { bar ->
            val fraction = if (largest > 0.0) (bar.seconds / largest).toFloat() else 0f
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics(mergeDescendants = true) {
                        contentDescription = dayDescription(bar)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    text = formatListenedSeconds(bar.seconds.toLong()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height((4 + 90 * fraction).dp)
                        .background(MaterialTheme.colorScheme.primary),
                )
                Text(
                    text = bar.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SessionRow(session: AbsListeningSession) {
    val listened = (session.timeListening ?: 0.0).toLong()
    val title = session.displayTitle?.takeIf { it.isNotBlank() } ?: "Unknown title"
    GroupedRow(
        title = title,
        subtitle = "Listened ${formatListenedSeconds(listened)}" +
            (session.startedAt?.let { " · Started ${formatDate(it)}" } ?: ""),
    )
}

private fun formatDate(epochMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMs))
