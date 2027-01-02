package com.jsquared.zaudio.ui.screens.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.data.store.PlaybackHistoryRecord
import com.jsquared.zaudio.playback.formatDurationMs
import java.text.DateFormat
import java.util.Date

/**
 * The places this book was jumped from. Tapping one goes back there. [jumps] is null while the
 * history is still being read.
 */
@Composable
fun HistorySheet(
    jumps: List<PlaybackHistoryRecord>?,
    onGoBack: (positionMs: Long) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "History",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        when {
            jumps == null -> CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp))
            jumps.isEmpty() -> Text(
                text = "No jumps yet. Each time you skip or seek, the place you left is kept here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> jumps.forEach { jump ->
                JumpRow(jump = jump, onClick = { onGoBack(jump.positionMs) })
            }
        }
    }
}

@Composable
private fun JumpRow(jump: PlaybackHistoryRecord, onClick: () -> Unit) {
    val time = formatDurationMs(jump.positionMs)
    val whenText = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(jump.atMs))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Go back to $time, left on $whenText" }
            .padding(vertical = 6.dp),
    ) {
        Text(
            text = "Left at $time",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = whenText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
