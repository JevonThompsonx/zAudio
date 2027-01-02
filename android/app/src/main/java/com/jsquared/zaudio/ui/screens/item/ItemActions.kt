package com.jsquared.zaudio.ui.screens.item

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.playback.PlayerController
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal const val PLAYER_READY_TIMEOUT_MS = 20_000L

/**
 * Starts playback. With [seekMs], seeks once the player has loaded this item. Call from a coroutine.
 */
internal suspend fun playFrom(
    player: PlayerController,
    itemId: String,
    episodeId: String?,
    seekMs: Long?,
) {
    val now = player.uiState.value
    if (seekMs != null && now.itemId == itemId && now.episodeId == episodeId) {
        player.seekTo(seekMs)
        return
    }
    player.playItem(itemId, episodeId)
    if (seekMs == null) return
    val ready = withTimeoutOrNull(PLAYER_READY_TIMEOUT_MS) {
        player.uiState.first { it.itemId == itemId && it.episodeId == episodeId && it.durationMs > 0L }
    }
    if (ready != null) player.seekTo(seekMs)
}

/** Play, resume or pause for one book, with its place and its finished or reset actions. */
@Composable
internal fun BookPlayPanel(
    step: PlayStep,
    placeLine: String?,
    finished: Boolean,
    hasProgress: Boolean,
    enabled: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onToggleFinished: () -> Unit,
    onResetRequest: () -> Unit,
) {
    Panel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (step) {
                PlayStep.PAUSE -> PrimaryButton(
                    label = "Pause",
                    icon = Icons.Rounded.Pause,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onPause,
                )
                PlayStep.RESUME -> PrimaryButton(
                    label = "Resume",
                    icon = Icons.Rounded.PlayArrow,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onPlay,
                )
                PlayStep.PLAY -> PrimaryButton(
                    label = "Play",
                    icon = Icons.Rounded.PlayArrow,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onPlay,
                )
            }
            (if (finished && step == PlayStep.PLAY) "Finished" else placeLine)?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuietButton(
                    label = if (finished) "Mark not finished" else "Mark finished",
                    icon = if (finished) Icons.Rounded.Undo else Icons.Rounded.CheckCircle,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleFinished,
                )
                QuietButton(
                    label = "Reset progress",
                    icon = Icons.Rounded.Replay,
                    enabled = enabled && (hasProgress || finished),
                    modifier = Modifier.weight(1f),
                    onClick = onResetRequest,
                )
            }
        }
    }
}

/** Shows what a progress patch does in plain words, for the confirmation question. */
internal fun resetQuestionText(title: String): String =
    "Reset progress of \u201C$title\u201D? The place goes back to the start and the finished mark is removed. " +
        "Your server copy changes. Your files are not touched."
