package com.jsquared.zaudio.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.ui.theme.AppUiStyle
import com.jsquared.zaudio.ui.theme.LocalAppUiStyle
import com.jsquared.zaudio.ui.theme.LocalLiquidGlassPalette
import com.jsquared.zaudio.ui.theme.ProgressInProgress

/**
 * Docked mini player shown above the bottom nav bar. Progress is 0f..1f.
 */
@Composable
fun MiniPlayerBar(
    title: String,
    subtitle: String,
    coverUrl: String?,
    modifier: Modifier = Modifier,
    authHeaders: Map<String, String> = emptyMap(),
    isPlaying: Boolean = false,
    isBuffering: Boolean = false,
    progress: Float = 0f,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onClick: () -> Unit,
    /** The length the back button skips; shown in its name. */
    skipBackSeconds: Int = 10,
) {
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val shape = MaterialTheme.shapes.extraLarge

    val containerColor =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) {
            glass.glassFillChrome
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val border =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) {
            BorderStroke(1.dp, glass.glassHighlightBottom)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = shape,
        color = containerColor,
        tonalElevation = if (uiStyle == AppUiStyle.MATERIAL) 2.dp else 0.dp,
        shadowElevation = if (uiStyle == AppUiStyle.MATERIAL) 2.dp else 0.dp,
        border = border,
    ) {
        Column {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(2.dp)
                        .clip(MaterialTheme.shapes.small),
                color = ProgressInProgress,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                strokeCap = StrokeCap.Round,
                drawStopIndicator = {},
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable(onClick = onClick, role = Role.Button)
                            .semantics(mergeDescendants = true) {
                                contentDescription = "Open the player: $title, $subtitle, ${percentText(progress)} played"
                            },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                CoverImage(
                    coverUrl = coverUrl,
                    authHeaders = authHeaders,
                    contentDescription = null,
                    shape = MaterialTheme.shapes.medium,
                    iconSize = 20.dp,
                    modifier = Modifier.size(52.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                }
                IconButton(
                    onClick = onSkipBack,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = "Skip back $skipBackSeconds seconds",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(48.dp),
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp).semantics { contentDescription = "Loading" },
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun percentText(progress: Float): String {
    return "${(progress.coerceIn(0f, 1f) * 100).toInt()} percent"
}
