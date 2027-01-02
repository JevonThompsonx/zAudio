package com.jsquared.zaudio.ui.components

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.ui.theme.DownloadedBadge
import com.jsquared.zaudio.ui.theme.DownloadedBadgeOn
import com.jsquared.zaudio.ui.theme.ProgressFinished
import com.jsquared.zaudio.ui.theme.ProgressInProgress

/** Spoken progress: "Finished", "42 percent listened" or "Not started". */
internal fun progressLabelFor(progress: Float?, isFinished: Boolean): String =
    when {
        isFinished -> "Finished"
        progress != null && progress > 0f -> "${(progress * 100).toInt().coerceIn(0, 100)} percent listened"
        else -> "Not started"
    }

/**
 * Grid card for a library item (book/podcast/episode). Progress is 0f..1f or null.
 */
@Composable
fun MediaGridCard(
    title: String,
    subtitle: String,
    coverUrl: String?,
    modifier: Modifier = Modifier,
    localCoverPath: String? = null,
    authHeaders: Map<String, String> = emptyMap(),
    progress: Float? = null,
    isFinished: Boolean = false,
    isDownloaded: Boolean = false,
    isPodcast: Boolean = false,
    episodeTitle: String? = null,
    playLabel: String? = null,
    onPlay: (() -> Unit)? = null,
    removeLabel: String? = null,
    onRemove: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    val progressLabel = progressLabelFor(progress, isFinished)
    // One TalkBack stop for the card: title, episode, author, progress.
    val talkBack = listOfNotNull(
        title.takeIf { it.isNotBlank() },
        episodeTitle?.takeIf { it.isNotBlank() },
        subtitle.takeIf { it.isNotBlank() },
        progressLabel,
        "Downloaded".takeIf { isDownloaded },
    ).joinToString(", ")
    // Play and remove are separate buttons next to the card, so each one keeps its own TalkBack stop.
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    // Round corners at the bottom would cut the first letter of the author.
                    .clip(shape.copy(bottomStart = CornerSize(4.dp), bottomEnd = CornerSize(4.dp)))
                    .clickable(onClick = onClick, role = Role.Button)
                    .semantics(mergeDescendants = true) { contentDescription = talkBack },
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(shape),
            ) {
                CoverImage(
                    coverUrl = coverUrl,
                    localCoverPath = localCoverPath,
                    authHeaders = authHeaders,
                    contentDescription = null,
                    shape = shape,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isDownloaded) {
                    DownloadedPill(
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                    )
                }

                val badgeIcon =
                    when {
                        isFinished -> Icons.Rounded.CheckCircle
                        isPodcast -> Icons.Rounded.Podcasts
                        else -> null
                    }
                if (badgeIcon != null) {
                    Surface(
                        modifier =
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint =
                                if (isFinished) {
                                    ProgressFinished
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            modifier = Modifier.padding(4.dp).size(16.dp),
                        )
                    }
                }

                if (progress != null && progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(4.dp),
                        color = if (isFinished) ProgressFinished else ProgressInProgress,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
                        strokeCap = StrokeCap.Butt,
                        drawStopIndicator = {},
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                // The book page shows the whole title.
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (!episodeTitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = episodeTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isFinished) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = ProgressFinished,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Finished",
                        style = MaterialTheme.typography.labelSmall,
                        color = ProgressFinished,
                    )
                }
            }
        }

        if ((onPlay != null && playLabel != null) || (onRemove != null && removeLabel != null)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (onPlay != null && playLabel != null) {
                    FilledTonalIconButton(onClick = onPlay) {
                        Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = playLabel)
                    }
                }
                if (onRemove != null && removeLabel != null) {
                    IconButton(onClick = onRemove) {
                        Icon(imageVector = Icons.Rounded.Close, contentDescription = removeLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadedPill(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = DownloadedBadge,
        contentColor = DownloadedBadgeOn,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.DownloadDone,
                contentDescription = "Downloaded",
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * Compact row for list contexts (continue listening, search results, collections).
 */
@Composable
fun MediaListRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    coverUrl: String? = null,
    localCoverPath: String? = null,
    authHeaders: Map<String, String> = emptyMap(),
    progress: Float? = null,
    isFinished: Boolean = false,
    isDownloaded: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick, role = Role.Button)
                .padding(horizontal = 4.dp, vertical = 8.dp)
                .semantics {
                    contentDescription = listOfNotNull(
                        title.takeIf { it.isNotBlank() },
                        subtitle.takeIf { it.isNotBlank() },
                        progressLabelFor(progress, isFinished),
                        "Downloaded".takeIf { isDownloaded },
                    ).joinToString(", ")
                },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(64.dp)) {
            CoverImage(
                coverUrl = coverUrl,
                localCoverPath = localCoverPath,
                authHeaders = authHeaders,
                contentDescription = null,
                shape = MaterialTheme.shapes.medium,
                iconSize = 24.dp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isDownloaded) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "Downloaded",
                        tint = DownloadedBadge,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (isFinished) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Finished",
                        tint = ProgressFinished,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!meta.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (progress != null && progress > 0f) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = if (isFinished) ProgressFinished else ProgressInProgress,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

@Immutable
data class SeriesCoverStack(val coverUrls: List<String?>)

/**
 * Series card showing a layered/stacked cover treatment.
 */
@Composable
fun SeriesStackedCard(
    name: String,
    bookCount: Int,
    coverUrls: List<String?>,
    modifier: Modifier = Modifier,
    authHeaders: Map<String, String> = emptyMap(),
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                // Round corners at the bottom would cut the first letter of the author.
                .clip(shape.copy(bottomStart = CornerSize(4.dp), bottomEnd = CornerSize(4.dp)))
                .clickable(onClick = onClick, role = Role.Button)
                .semantics { contentDescription = "$name, $bookCount books" },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
        ) {
            val layers = coverUrls.take(3).ifEmpty { listOf(null) }
            layers.forEachIndexed { index, url ->
                val inset = ((layers.size - 1 - index) * 10).dp
                val lift = (index * 6).dp
                Box(
                    modifier =
                        Modifier
                            .padding(start = inset, end = inset, top = lift, bottom = ((layers.size - 1 - index) * 6).dp)
                            .fillMaxWidth(),
                ) {
                    CoverImage(
                        coverUrl = url,
                        authHeaders = authHeaders,
                        contentDescription = null,
                        shape = shape,
                        iconSize = if (index == layers.lastIndex) 30.dp else 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (layers.size > 1) {
                // Subtle front-surface scrim to separate text context.
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(28.dp)
                            .background(
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.08f),
                            ),
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Headphones,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "$bookCount books",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
