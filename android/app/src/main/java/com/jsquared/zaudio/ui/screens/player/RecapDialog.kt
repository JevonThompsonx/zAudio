package com.jsquared.zaudio.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.assistant.RecapRunner
import com.jsquared.zaudio.assistant.RecapState
import kotlin.time.Duration.Companion.milliseconds

/**
 * "What just happened?": the last minutes before [positionMs], told in a few sentences. It starts
 * when shown and stops when closed. The AI that made the words is named under the summary.
 */
@Composable
fun RecapDialog(
    runner: RecapRunner,
    itemId: String,
    episodeId: String?,
    positionMs: Long,
    onDismiss: () -> Unit,
) {
    val state by runner.state.collectAsStateWithLifecycle()
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(itemId, episodeId, positionMs) {
        runner.start(itemId, episodeId, positionMs.milliseconds)
        started = true
    }
    DisposableEffect(runner) {
        onDispose { runner.cancel() }
    }

    val running = state.stage != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What just happened?") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RecapBody(state = state, started = started)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Close")
            }
        },
        dismissButton = {
            if (running) {
                TextButton(onClick = { runner.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Stop")
                }
            } else if (started && (state.error != null || state.summary == null)) {
                // footgun-ok: endless-retry - one tap on Retry, no loop
                TextButton(onClick = { runner.retry() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Retry")
                }
            }
        },
    )
}

@Composable
private fun RecapBody(state: RecapState, started: Boolean) {
    val stageWords = recapStageWords(state.stage)
    if (!started && stageWords == null) {
        Text(
            text = "Starting...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    if (stageWords != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.size(12.dp))
            Text(
                text = stageWords,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val summary = state.summary
    if (summary != null) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                recapMadeBy(state.tier)?.let { who ->
                    Text(
                        text = who,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    val error = state.error
    if (error != null) {
        Text(
            text = error,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (stageWords == null && summary == null && error == null && started) {
        Text(
            text = if (state.heard.isEmpty()) "Nothing was heard in the last minutes." else "No summary was made.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (state.heard.isNotEmpty()) {
        Text(
            text = "What was heard",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = state.heard,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
