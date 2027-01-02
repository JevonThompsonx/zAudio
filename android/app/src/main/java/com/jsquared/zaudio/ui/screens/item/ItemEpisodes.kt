package com.jsquared.zaudio.ui.screens.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.screens.DownloadControl
import com.jsquared.zaudio.ui.screens.htmlToPlainText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Filter and sort buttons above the episode list. Each opens a menu; nothing changes until a line is picked. */
@Composable
internal fun EpisodeControls(
    filter: EpisodeFilter,
    sort: EpisodeSort,
    onFilter: (EpisodeFilter) -> Unit,
    onSort: (EpisodeSort) -> Unit,
) {
    var filterOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) {
            QuietButton(
                label = filter.label,
                icon = Icons.Rounded.FilterList,
                onClick = { filterOpen = true },
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = filterOpen, onDismissRequest = { filterOpen = false }) {
                EpisodeFilter.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            filterOpen = false
                            onFilter(option)
                        },
                    )
                }
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            QuietButton(
                label = sort.label,
                icon = Icons.Rounded.Sort,
                onClick = { sortOpen = true },
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                EpisodeSort.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            sortOpen = false
                            onSort(option)
                        },
                    )
                }
            }
        }
    }
}

/** A readable date for an episode, in the phone's time zone and language. */
internal fun formatEpisodeDate(ms: Long): String =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(ms))

/** One episode: play or pause, download, and a menu for the rest. */
@Composable
internal fun EpisodeRow(
    episode: AbsPodcastEpisode,
    dateMs: Long?,
    progress: AbsMediaProgress?,
    entry: DownloadEntry?,
    isPlaying: Boolean,
    enabled: Boolean,
    canDownload: Boolean,
    onPlayOrPause: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDeleteRequest: () -> Unit,
    onToggleFinished: () -> Unit,
    onShowDescription: () -> Unit,
    onQueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToList: (() -> Unit)?,
) {
    val title = episode.title?.takeIf { it.isNotBlank() } ?: "Episode"
    val label = episode.episode?.takeIf { it.isNotBlank() }?.let { "Episode $it \u00B7 $title" } ?: title
    val finished = progress?.isFinished == true
    val durationSec = episode.duration?.takeIf { it > 0.0 }
    val played = progress?.progress?.takeIf { it > 0.0 && !finished }?.let { "${(it * 100).toInt()}% played" }
    val meta = listOfNotNull(
        dateMs?.let { formatEpisodeDate(it) },
        durationSec?.let { formatDurationMs((it * 1000.0).toLong()) },
        if (finished) "Finished" else played,
    ).joinToString(" \u00B7 ")
    val fraction = partialFraction(progress)

    Panel(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (fraction != null) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
            IconButton(onClick = onPlayOrPause, enabled = enabled) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause episode $title" else "Play episode $title",
                )
            }
            if (canDownload) {
                DownloadControl(
                    entry = entry,
                    subject = "episode $title",
                    compact = true,
                    enabled = enabled,
                    onDownload = onDownload,
                    onCancel = onCancel,
                    onDeleteRequest = onDeleteRequest,
                )
            }
            ItemActionsMenu(
                contentDescription = "More actions for episode $title",
                actions = buildList {
                    add(
                        ItemMenuAction(
                            label = if (finished) "Mark not finished" else "Mark finished",
                            icon = if (finished) Icons.Rounded.Undo else Icons.Rounded.CheckCircle,
                            onClick = onToggleFinished,
                        ),
                    )
                    add(ItemMenuAction("Show description", Icons.Rounded.Description, onShowDescription))
                    add(ItemMenuAction("Add to queue", Icons.Rounded.QueueMusic, onQueue))
                    add(ItemMenuAction("Play next", Icons.Rounded.PlaylistPlay, onPlayNext))
                    onAddToList?.let { add(ItemMenuAction("Add to collection or playlist", Icons.Rounded.PlaylistAdd, it)) }
                },
            )
        }
    }
}

/** The episode's description as plain text, scrollable. Closing it changes nothing. */
@Composable
internal fun EpisodeDescriptionDialog(
    title: String,
    description: String?,
    onDismiss: () -> Unit,
) {
    val text = htmlToPlainText(description).ifBlank { "This episode has no description." }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(text = text, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
