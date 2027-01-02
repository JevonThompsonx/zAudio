@file:OptIn(ExperimentalMaterial3Api::class)

package com.jsquared.zaudio.ui.screens

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.pointer.pointerInput
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.History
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
import androidx.compose.material3.Button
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.assistant.RecapRunner
import com.jsquared.zaudio.assistant.canRecap
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsDirectCalls
import com.jsquared.zaudio.data.api.ServerBookmark
import com.jsquared.zaudio.data.store.PlaybackHistoryRecord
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
import com.jsquared.zaudio.ui.screens.player.BookmarkBook
import com.jsquared.zaudio.ui.screens.player.BookmarksSheet
import com.jsquared.zaudio.ui.screens.player.EqualizerSheet
import com.jsquared.zaudio.ui.screens.player.HistorySheet
import com.jsquared.zaudio.ui.screens.player.RecapDialog
import com.jsquared.zaudio.ui.screens.player.SeekScope
import com.jsquared.zaudio.ui.screens.player.SeekSpan
import com.jsquared.zaudio.ui.screens.player.elapsedIn
import com.jsquared.zaudio.ui.screens.player.jumpsFor
import com.jsquared.zaudio.ui.screens.player.positionAtFraction
import com.jsquared.zaudio.ui.screens.player.remainingIn
import com.jsquared.zaudio.ui.screens.player.seekSpan
import com.jsquared.zaudio.ui.screens.player.spanFraction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)
private const val SPEED_MIN = 0.5f
private const val SPEED_MAX = 3.0f
private const val SPEED_STEPS = 49 // 0.05 increments between 0.5x and 3.0x
private val SLEEP_OPTIONS_MINUTES = listOf(15, 30, 45, 60)

private enum class PlayerPanel { NONE, SPEED, SLEEP, CHAPTERS, QUEUE, EQUALIZER, BOOKMARKS, HISTORY }

/**
 * Full-screen player. Shown over the app; [onDismiss] hides it without stopping playback.
 */
@Composable
fun NowPlayingSheet(
    container: AppContainer,
    onDismiss: () -> Unit,
    /** Set when the AI server or the phone can make a recap. Without it, no recap button is shown. */
    recapRunner: RecapRunner? = null,
) {
    val player = container.playerController
    val ui by player.uiState.collectAsStateWithLifecycle()
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val sideways = LocalWindowInfo.current.containerSize.let { it.width > it.height }

    var panel by remember { mutableStateOf(PlayerPanel.NONE) }
    var chapterSlider by rememberSaveable { mutableStateOf(false) }
    var recapAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var jumps by remember { mutableStateOf<List<PlaybackHistoryRecord>?>(null) }
    var historyError by remember { mutableStateOf<String?>(null) }
    val itemId = ui.itemId
    val bookBook = remember(itemId) { itemId?.let { BookmarkBook(it, directCalls(container)) } }
    val equalizer by player.equalizerState().collectAsStateWithLifecycle()

    val background =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) glass.backdropBase else MaterialTheme.colorScheme.surface
    val currentChapter: ChapterInfo? = ui.chapters.getOrNull(ui.currentChapterIndex)

    BackHandler(onBack = onDismiss)

    // The player lies over the other screens, so it takes every touch: none may reach what is under it.
    Surface(
        modifier = Modifier.fillMaxSize().pointerInput(Unit) {},
        color = background,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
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
                    val about: @Composable ColumnScope.() -> Unit = {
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
                                // Small enough that the title or the play button under it fits.
                                .widthIn(max = if (sideways) 140.dp else 260.dp)
                                .fillMaxWidth()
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

                        ui.errorMessage?.let { message ->
                            Spacer(modifier = Modifier.height(12.dp))
                            // footgun-ok: endless-retry - one tap on Retry, no loop
                            PlaybackError(message = message, onRetry = { player.retry() })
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
                                text = chapterLine(ui.currentChapterIndex, currentChapter.title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    val place: @Composable ColumnScope.() -> Unit = {
                        Spacer(modifier = Modifier.height(24.dp))
                        val inChapter = chapterSlider && ui.currentChapterIndex in ui.chapters.indices
                        val span = seekSpan(
                            scope = if (inChapter) SeekScope.CHAPTER else SeekScope.BOOK,
                            durationMs = ui.durationMs,
                            chapters = ui.chapters,
                            chapterIndex = ui.currentChapterIndex,
                        )
                        SeekBlock(
                            positionMs = ui.positionMs,
                            span = span,
                            speed = ui.speed,
                            onSeek = { positionMs -> player.seekTo(positionMs) },
                        )
                        if (ui.chapters.isNotEmpty()) {
                            TextButton(
                                onClick = { chapterSlider = !chapterSlider },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(if (inChapter) "Slider: this chapter" else "Slider: whole book")
                            }
                        }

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
                    }
                    val buttons: @Composable ColumnScope.() -> Unit = {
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
                    }
                    val tools: @Composable ColumnScope.() -> Unit = {
                        Spacer(modifier = Modifier.height(24.dp))
                        Panel(tone = PanelTone.QUIET) {
                            Column {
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
                                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                                        label = "Queue",
                                        description = "Queue",
                                        onClick = { panel = PlayerPanel.QUEUE },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                ) {
                                    ActionButton(
                                        icon = Icons.Filled.BookmarkAdd,
                                        label = "Bookmarks",
                                        description = "Bookmarks",
                                        enabled = bookBook != null,
                                        onClick = {
                                            panel = PlayerPanel.BOOKMARKS
                                            bookBook?.let { book -> scope.launch { book.refresh() } }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    ActionButton(
                                        icon = Icons.Filled.Equalizer,
                                        label = "Equalizer",
                                        description = "Equalizer",
                                        onClick = { panel = PlayerPanel.EQUALIZER },
                                        modifier = Modifier.weight(1f),
                                    )
                                    ActionButton(
                                        icon = Icons.Filled.History,
                                        label = "History",
                                        description = "History: places you jumped from",
                                        enabled = itemId != null,
                                        onClick = {
                                            jumps = null
                                            historyError = null
                                            panel = PlayerPanel.HISTORY
                                            scope.launch {
                                                try {
                                                    jumps = withContext(Dispatchers.IO) {
                                                        jumpsFor(container.cacheStore.getPlaybackEvents(), itemId ?: "", null)
                                                    }
                                                } catch (error: CancellationException) {
                                                    throw error
                                                } catch (error: Exception) {
                                                    historyError = "Could not read the history: ${error.message ?: "unknown error"}"
                                                    jumps = emptyList()
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (recapRunner != null && canRecap(recapRunner.reader)) {
                                        ActionButton(
                                            icon = Icons.Filled.AutoAwesome,
                                            label = "Recap",
                                            description = "What just happened?",
                                            enabled = itemId != null,
                                            onClick = { recapAt = ui.positionMs },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                    if (sideways) {
                        // Two halves, with the play button first: it must not need scrolling.
                        Row(modifier = Modifier.weight(1f).padding(horizontal = 24.dp)) {
                            Column(
                                modifier = Modifier.weight(2f).verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                content = about,
                            )
                            Spacer(modifier = Modifier.size(24.dp))
                            Column(
                                modifier = Modifier.weight(3f).verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                buttons()
                                place()
                                tools()
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            about()
                            place()
                            buttons()
                            tools()
                        }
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
                onClear = { confirmClear = true },
            )
        }
        PlayerPanel.EQUALIZER -> ModalBottomSheet(onDismissRequest = { panel = PlayerPanel.NONE }) {
            EqualizerSheet(
                state = equalizer,
                audioSessionId = ui.audioSessionId,
                onEnabledChange = { enabled -> player.setEqualizerEnabled(enabled) },
                onPreset = { index -> player.setEqualizerPreset(index) },
                onBand = { band, levelMb -> player.setEqualizerBand(band, levelMb) },
            )
        }
        PlayerPanel.BOOKMARKS -> ModalBottomSheet(onDismissRequest = { panel = PlayerPanel.NONE }) {
            bookBook?.let { book ->
                BookmarksPanel(
                    book = book,
                    chapterTitle = currentChapter?.title,
                    positionMs = ui.positionMs,
                    onSeek = { mark ->
                        player.seekTo((mark.timeSec * 1000).toLong())
                        panel = PlayerPanel.NONE
                    },
                )
            }
        }
        PlayerPanel.HISTORY -> ModalBottomSheet(onDismissRequest = { panel = PlayerPanel.NONE }) {
            HistorySheet(
                jumps = jumps,
                onGoBack = { positionMs ->
                    player.seekTo(positionMs)
                    panel = PlayerPanel.NONE
                },
            )
            historyError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the queue?") },
            text = { Text("The queue is emptied. The book that plays now stops.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        player.clearQueue()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }

    val recapPosition = recapAt
    if (recapRunner != null && recapPosition != null && itemId != null) {
        RecapDialog(
            runner = recapRunner,
            itemId = itemId,
            episodeId = ui.episodeId,
            positionMs = recapPosition,
            onDismiss = { recapAt = null },
        )
    }
}

@Composable
private fun SeekBlock(
    positionMs: Long,
    span: SeekSpan,
    speed: Float,
    onSeek: (Long) -> Unit,
) {
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val displayed = scrubFraction?.let { positionAtFraction(span, it) } ?: positionMs
    val numeric = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")

    Slider(
        value = spanFraction(span, displayed),
        onValueChange = { scrubFraction = it },
        onValueChangeFinished = {
            scrubFraction?.let { onSeek(positionAtFraction(span, it)) }
            scrubFraction = null
        },
        enabled = span.known,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = formatDurationMs(elapsedIn(span, displayed)),
            style = numeric,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = if (span.known) "-${formatDurationMs(remainingIn(span, displayed, speed))}" else "--:--",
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
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex.coerceAtLeast(0))
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            itemsIndexed(chapters, key = { index, chapter -> "$index-${chapter.id}" }) { index, chapter ->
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
                        .semantics { selected = active }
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
private fun BookmarksPanel(
    book: BookmarkBook,
    chapterTitle: String?,
    positionMs: Long,
    onSeek: (ServerBookmark) -> Unit,
) {
    val state by book.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    BookmarksSheet(
        state = state,
        chapterTitle = chapterTitle,
        positionMs = positionMs,
        onAdd = { name -> scope.launch { book.add(name, positionMs / 1000.0) } },
        onSeek = onSeek,
        onRename = { mark, name -> scope.launch { book.rename(mark, name) } },
        onRemove = { mark -> scope.launch { book.remove(mark) } },
        onReload = { scope.launch { book.refresh() } },
    )
}

@Composable
private fun PlaybackError(message: String, onRetry: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Playback problem",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Retry")
            }
        }
    }
}

/** The server calls for bookmarks, made with the account that is signed in now. */
private fun directCalls(container: AppContainer): AbsDirectCalls = AbsDirectCalls(
    baseUrl = { container.authRepository.activeBaseUrl() },
    headers = { container.authRepository.authHeaders() },
    http = AbsApiClient.sharedClient(container.authRepository.activeAccount()?.trustAllCerts ?: false),
    onUnauthorized = { container.authRepository.refreshActiveToken() },
)

private fun formatSpeed(speed: Float): String {
    val text = String.format(java.util.Locale.US, "%.2f", speed)
    return text.removeSuffix("0")
}

/** "Chapter 3: The Storm", or only the title when it already is a number, such as "Chapter 3". */
internal fun chapterLine(index: Int, title: String): String {
    val number = "Chapter ${index + 1}"
    return if (title.isBlank() || title.startsWith("chapter", ignoreCase = true)) title.ifBlank { number } else "$number: $title"
}
