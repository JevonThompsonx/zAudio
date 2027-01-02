package com.jsquared.zaudio.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.MediaListRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.SectionHeader

/** Offline library: storage use, active and failed downloads, and completed items. */
@Composable
fun DownloadsScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
) {
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }

    var pendingDelete by remember { mutableStateOf<DownloadEntry?>(null) }

    val all = downloads.values.sortedByDescending { it.createdAtMs }
    val active = all.filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
    val attention = all.filter { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }
    val completed = all.filter { it.status == DownloadStatus.COMPLETED }
    // Partial downloads also take space on the phone, so storage counts every entry.
    val storageBytes = all.sumOf { it.downloadedBytes }

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = "Downloads", onBack = null)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LazyColumn(
                modifier = Modifier.browseWidth().fillMaxHeight(),
                contentPadding = browseContentPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "storage") {
                    Panel(modifier = Modifier.fillMaxWidth()) {
                        Text(text = "Storage used", style = MaterialTheme.typography.labelLarge)
                        Text(text = formatBytes(storageBytes), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = buildString {
                                append("${completed.size} offline ${if (completed.size == 1) "item" else "items"}")
                                append(" \u00B7 ")
                                append(if (settings.wifiOnlyDownloads) "Wi-Fi only" else "Any network")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                if (all.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.Download,
                            title = "Nothing downloaded",
                            message = "Download a book or episode to listen without a connection.",
                        )
                    }
                }

                if (active.isNotEmpty()) {
                    item(key = "active-header") { SectionHeader(title = "Downloading") }
                    items(active, key = { "active-${it.id}" }) { entry ->
                        ActiveDownloadRow(
                            entry = entry,
                            onCancel = { container.downloadManager.cancelDownload(entry.id) },
                        )
                    }
                }

                if (attention.isNotEmpty()) {
                    item(key = "attention-header") { SectionHeader(title = "Needs attention") }
                    items(attention, key = { "attention-${it.id}" }) { entry ->
                        AttentionRow(
                            entry = entry,
                            onRemove = { container.downloadManager.deleteDownload(entry.id) },
                        )
                    }
                }

                if (completed.isNotEmpty()) {
                    item(key = "completed-header") { SectionHeader(title = "Offline") }
                    items(completed, key = { "done-${it.id}" }) { entry ->
                        MediaListRow(
                            title = entry.title.ifBlank { "Untitled" },
                            subtitle = entry.author,
                            meta = buildString {
                                append(formatBytes(entry.downloadedBytes))
                                if (entry.episodeId != null) append(" \u00B7 Episode")
                            },
                            coverUrl = entry.coverUrl,
                            localCoverPath = entry.localCoverPath,
                            authHeaders = authHeaders,
                            isDownloaded = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenItem(entry.itemId) },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = {
                                        container.playerController.playItem(entry.itemId, entry.episodeId)
                                    }) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play ${entry.title}")
                                    }
                                    IconButton(onClick = { pendingDelete = entry }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete download of ${entry.title}")
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete download?") },
            text = {
                Text("\u201C${entry.title}\u201D is removed from this phone. Your server copy is not changed.")
            },
            confirmButton = {
                TextButton(onClick = {
                    container.downloadManager.deleteDownload(entry.id)
                    pendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ActiveDownloadRow(
    entry: DownloadEntry,
    onCancel: () -> Unit,
) {
    val percent = downloadPercent(entry)
    val statusLine = when {
        entry.status == DownloadStatus.QUEUED -> "Queued"
        percent != null -> "Downloading $percent% \u00B7 ${formatBytes(entry.downloadedBytes)} of ${formatBytes(entry.totalBytes)}"
        else -> "Downloading\u2026"
    }
    Panel(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title.ifBlank { "Untitled" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (percent == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                } else {
                    LinearProgressIndicator(
                        progress = { percent / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Rounded.Close, contentDescription = "Cancel download of ${entry.title}")
            }
        }
    }
}

@Composable
private fun AttentionRow(
    entry: DownloadEntry,
    onRemove: () -> Unit,
) {
    val message = if (entry.status == DownloadStatus.FAILED) {
        entry.errorMessage?.takeIf { it.isNotBlank() } ?: "Download failed."
    } else {
        "Download cancelled."
    }
    Panel(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title.ifBlank { "Untitled" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.status == DownloadStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Delete, contentDescription = "Remove ${entry.title} from downloads")
            }
        }
    }
}
