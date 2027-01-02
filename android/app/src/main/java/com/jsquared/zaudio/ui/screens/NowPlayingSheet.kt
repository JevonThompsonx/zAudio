@file:OptIn(ExperimentalMaterial3Api::class)

package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.playback.ChapterInfo
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.playback.speedAdjustedRemainingMs
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.theme.AppUiStyle
import com.jsquared.zaudio.ui.theme.LocalAppUiStyle
import com.jsquared.zaudio.ui.theme.LocalLiquidGlassPalette
import kotlinx.coroutines.launch

private val SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)
private const val SPEED_MIN = 0.5f
private const val SPEED_MAX = 3.0f
private const val SPEED_STEPS = 49 // 0.05 increments between 0.5x and 3.0x
private val SLEEP_OPTIONS_MINUTES = listOf(15, 30, 45, 60)

private enum class PlayerPanel { NONE, SPEED, SLEEP, CHAPTERS, QUEUE }

/**
 * Full-screen player. Shown over the app; [onDismiss] hides it without stopping playback.
 */
@Composable
fun NowPlayingSheet(container: AppContainer, onDismiss: () -> Unit) {
    val player = container.playerController
    val ui by player.uiState.collectAsStateWithLifecycle()
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var panel by remember { mutableStateOf(PlayerPanel.NONE) }
    var showBookmark by remember { mutableStateOf(false) }

    val background =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) glass.backdropBase else MaterialTheme.colorScheme.surface
    val currentChapter: ChapterInfo? = ui.chapters.getOrNull(ui.currentChapterIndex)

    Box(modifier = Modifier.fillMaxSize().background(background)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Close player",
                    )
                }
                Text(
                    text = "Now playing",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.size(48.dp))
            }

            if (ui.itemId == null) {
                EmptyState(
                    icon = Icons.Filled.MusicNote,
                    title = "Nothing playing",
                    message = "Pick a book to start listening.",
                    modifier = Modifier.weight(1f),
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val localCover = remember(ui.itemId) {
                        ui.itemId?.let { container.downloadManager.getLocalCoverPath(it) }
                    }
                    CoverImage(
                        coverUrl = ui.coverUrl,
                        localCoverPath = localCover,
                        authHeaders = container.authRepository.authHeaders(),
                        contentDescription = "Cover of ${ui.title}",
                        shape = MaterialTheme.shapes.large,
                        iconSize = 96.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp)
                            .aspectRatio(1f)
                            .shadow(elevation = 24.dp, shape = MaterialTheme.shapes.large),
                    )

                    if (ui.isOffline) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(text = "Offline", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = ui.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (ui.author.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = ui.author,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (currentChapter != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Chapter ${ui.currentChapterIndex + 1}: ${currentChapter.title}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                    SeekBlock(
                        positionMs = ui.positionMs,
                        durationMs = ui.durationMs,
                        speed = ui.speed,
                        onSeek = { positionMs -> player.seekTo(positionMs) },
                    )

                    if (ui.chapters.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextButton(
                                onClick = { player.previousChapter() },
                                enabled = ui.currentChapterIndex > 0,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SkipPrevious,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Previous chapter")
                            }
                            TextButton(
                                onClick = { player.nextChapter() },
                                enabled = ui.currentChapterIndex in 0 until ui.chapters.lastIndex,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text("Next chapter")
                                Spacer(modifier = Modifier.size(4.dp))
                                Icon(
                                    imageVector = Icons.Filled.SkipNext,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SkipButton(
                            icon = Icons.Filled.FastRewind,
                            seconds = settings.skipBackSeconds,
                            description = "Skip back ${settings.skipBackSeconds} seconds",
                            onClick = { player.skipBack() },
                        )
                        PlayToggleButton(
                            isPlaying = ui.isPlaying,
                            isBuffering = ui.isBuffering,
                            onToggle = { player.playPause() },
                        )
                        SkipButton(
                            icon = Icons.Filled.FastForward,
                            seconds = settings.skipForwardSeconds,
                            description = "Skip forward ${settings.skipForwardSeconds} seconds",
                            onClick = { player.skipForward() },
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                    Panel(tone = PanelTone.QUIET) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            ActionButton(
                                icon = Icons.Filled.Speed,
                                label = "Speed",
                                description = "Playback speed, currently ${formatSpeed(ui.speed)} times",
                                onClick = { panel = PlayerPanel.SPEED },
                                modifier = Modifier.weight(1f),
                            )
                            ActionButton(
                                icon = Icons.Filled.Bedtime,
                                label = "Sleep",
                                description = "Sleep timer",
                                onClick = { panel = PlayerPanel.SLEEP },
                                modifier = Modifier.weight(1f),
                            )
                            ActionButton(
                                icon = Icons.AutoMirrored.Filled.List,
                                label = "Chapters",
                                description = "Chapters",
                                enabled = ui.chapters.isNotEmpty(),
                                onClick = { panel = PlayerPanel.CHAPTERS },
                                modifier = Modifier.weight(1f),
                            )
                            ActionButton(
                                icon = Icons.Filled.BookmarkAdd,
                                label = "Bookmark",
                                description = "Add bookmark at current position",
                                enabled = ui.itemId != null,
                                onClick = { showBookmark = true },
                                modifier = Modifier.weight(1f),
                            )
                            ActionButton(
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                label = "Queue",
                                description = "Queue",
                                onClick = { panel = PlayerPanel.QUEUE },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        )
    }

    when (panel) {
        PlayerPanel.NONE -> Unit
        PlayerPanel.SPEED -> ModalBottomSheet(onDismissRequest = { panel = PlayerPanel.NONE }) {
            SpeedSheet(
                current = ui.speed,
                onSelect = { speed -> player.setSpeed(speed) },
            )
        }
        PlayerPanel.SLEEP -> ModalBottomSheet(onDismissRequest = { panel = PlayerPanel.NONE }) {
            SleepSheet(
                timer = ui.sleepTimer,
                fadeOut = settings.sleepFadeOut,
                onFadeOutChange = { enabled ->
                    container.settingsStore.update { it.copy(sleepFadeOut = enabled) }
                },
                onStartMinutes = { minutes ->
                    player.startSleepTimerMinutes(minutes, settings.sleepFadeOut)
                },
                onStartEndOfChapter = {
                    player.startSleepTimerEndOfChapter(settings.sleepFadeOut)
                },
                onAddMinutes = { minutes -> player.addSleepTimerMinutes(minutes) },
                onCancel = { player.cancelSleepTimer() },
            )
        }
        PlayerPanel.CHAPTERS -> ModalBottomSheet(onDismissRequest = { panel = PlayerPanel.NONE }) {
            ChaptersSheet(
                chapters = ui.chapters,
                currentIndex = ui.currentChapterIndex,
                onJump = { index ->
                    player.seekToChapter(index)
                    panel = PlayerPanel.NONE
                },
            )
        }
        PlayerPanel.QUEUE -> ModalBottomSheet(onDismissRequest = { panel = PlayerPanel.NONE }) {
            QueueSheet(
                entries = ui.queue,
                currentIndex = ui.queueIndex,
                onPlay = { index -> player.playQueueIndex(index) },
                onRemove = { index -> player.removeFromQueue(index) },
                onMove = { from, to -> player.moveQueueEntry(from, to) },
                onClear = { player.clearQueue() },
            )
        }
    }

    if (showBookmark) {
        BookmarkDialog(
            positionMs = ui.positionMs,
            onDismiss = { showBookmark = false },
            onSave = { name ->
                val itemId = ui.itemId
                val timeSec = ui.positionMs / 1000L
                if (itemId != null) {
                    scope.launch {
                        try {
                            container.apiClient().createBookmark(itemId, timeSec, name)
                            showBookmark = false
                            snackbar.showSnackbar("Bookmark added")
                        } catch (error: Exception) {
                            snackbar.showSnackbar(error.message ?: "Could not add bookmark")
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun SeekBlock(
    positionMs: Long,
    durationMs: Long,
    speed: Float,
    onSeek: (Long) -> Unit,
) {
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val displayed = scrubFraction?.let { (it * durationMs).toLong() } ?: positionMs
    val fraction = if (durationMs > 0L) (displayed.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val remaining = speedAdjustedRemainingMs(displayed, durationMs, speed)
    val numeric = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")

    Slider(
        value = fraction,
        onValueChange = { scrubFraction = it },
        onValueChangeFinished = {
            scrubFraction?.let { onSeek((it * durationMs).toLong()) }
            scrubFraction = null
        },
        enabled = durationMs > 0L,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = formatDurationMs(displayed),
            style = numeric,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = if (durationMs > 0L) "-${formatDurationMs(remaining)}" else "--:--",
            style = numeric,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SkipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    seconds: Int,
    description: String,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .defaultMinSize(minWidth = 72.dp, minHeight = 72.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "${seconds}s",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayToggleButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onToggle: () -> Unit,
) {
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val containerColor =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) glass.primaryGlassEnd else MaterialTheme.colorScheme.primary
    val contentColor =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) glass.onPrimaryGlass else MaterialTheme.colorScheme.onPrimary
    Surface(
        onClick = onToggle,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = 8.dp,
        modifier = Modifier
            .size(96.dp)
            .semantics { contentDescription = if (isPlaying) "Pause" else "Play" },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            if (isBuffering) {
                CircularProgressIndicator(color = contentColor, modifier = Modifier.size(36.dp))
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                )
            }
        }
    }
}

@Composable
private fun ActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .defaultMinSize(minHeight = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(vertical = 4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SpeedSheet(current: Float, onSelect: (Float) -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Playback speed",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "${formatSpeed(current)}x",
            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
        )
        SPEED_PRESETS.chunked(4).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { preset ->
                    FilterChip(
                        selected = kotlin.math.abs(preset - current) < 0.005f,
                        onClick = { onSelect(preset) },
                        label = { Text("${formatSpeed(preset)}x") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    )
                }
            }
        }
        Slider(
            value = current.coerceIn(SPEED_MIN, SPEED_MAX),
            onValueChange = { raw -> onSelect(Math.round(raw * 20f) / 20f) },
            valueRange = SPEED_MIN..SPEED_MAX,
            steps = SPEED_STEPS,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SleepSheet(
    timer: com.jsquared.zaudio.playback.SleepTimerState,
    fadeOut: Boolean,
    onFadeOutChange: (Boolean) -> Unit,
    onStartMinutes: (Int) -> Unit,
    onStartEndOfChapter: () -> Unit,
    onAddMinutes: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Sleep timer",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        val status = when {
            timer.active && timer.endOfChapter -> "Stops at the end of this chapter"
            timer.active -> "Stops in ${formatDurationMs(timer.remainingMs)}"
            else -> "No timer running"
        }
        Text(
            text = status,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SLEEP_OPTIONS_MINUTES.forEach { minutes ->
            TimerOption(label = "$minutes minutes", enabled = true, onClick = { onStartMinutes(minutes) })
        }
        TimerOption(label = "End of chapter", enabled = true, onClick = onStartEndOfChapter)
        TimerOption(
            label = "Add 5 minutes",
            enabled = timer.active && !timer.endOfChapter,
            onClick = { onAddMinutes(5) },
        )
        TimerOption(label = "Cancel timer", enabled = timer.active, onClick = onCancel)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Switch) { onFadeOutChange(!fadeOut) }
                .semantics(mergeDescendants = true) { contentDescription = "Fade out volume before pause" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Fade out before pause",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = fadeOut, onCheckedChange = null)
        }
    }
}

@Composable
private fun TimerOption(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
    ) {
        Text(text = label, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ChaptersSheet(
    chapters: List<ChapterInfo>,
    currentIndex: Int,
    onJump: (Int) -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        Text(
            text = "Chapters",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            itemsIndexed(chapters) { index, chapter ->
                val active = index == currentIndex
                ListItem(
                    headlineContent = {
                        Text(
                            text = chapter.title,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = { Text(formatDurationMs(chapter.startMs)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .clickable(role = Role.Button) { onJump(index) },
                )
            }
        }
    }
}

@Composable
private fun QueueSheet(
    entries: List<com.jsquared.zaudio.playback.QueueEntry>,
    currentIndex: Int,
    onPlay: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onClear: () -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Queue",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClear, enabled = entries.isNotEmpty()) {
                Text("Clear")
            }
        }
        if (entries.isEmpty()) {
            Text(
                text = "The queue is empty.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                itemsIndexed(entries, key = { index, entry -> "$index-${entry.itemId}-${entry.episodeId}" }) { index, entry ->
                    val active = index == currentIndex
                    ListItem(
                        headlineContent = {
                            Text(
                                text = entry.title,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Text(
                                text = listOfNotNull(
                                    entry.author.takeIf { it.isNotBlank() },
                                    if (active) "Now playing" else entry.durationMs.takeIf { it > 0L }?.let(::formatDurationMs),
                                ).joinToString(" · "),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onMove(index, index - 1) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowUp,
                                        contentDescription = "Move ${entry.title} up",
                                    )
                                }
                                IconButton(
                                    onClick = { onMove(index, index + 1) },
                                    enabled = index < entries.lastIndex,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "Move ${entry.title} down",
                                    )
                                }
                                IconButton(
                                    onClick = { onRemove(index) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "Remove ${entry.title} from queue",
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable(role = Role.Button) { onPlay(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarkDialog(
    positionMs: Long,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val position = formatDurationMs(positionMs)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add bookmark") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "At $position",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Bookmark name",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim().ifBlank { "Bookmark at $position" }) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

private fun formatSpeed(speed: Float): String {
    val text = String.format(java.util.Locale.US, "%.2f", speed)
    return text.removeSuffix("0")
}
