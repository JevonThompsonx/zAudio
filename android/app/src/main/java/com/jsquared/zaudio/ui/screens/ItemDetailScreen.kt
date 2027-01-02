package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.api.AbsUser
import com.jsquared.zaudio.data.api.coverUrl
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.api.durationSeconds
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.playback.ChapterInfo
import com.jsquared.zaudio.playback.PlayerController
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.MediaListRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// ---------------------------------------------------------------------------
// Shared browse helpers (internal: used by the other browse screens in this package)
// ---------------------------------------------------------------------------

/** Widest content column on tablets and desktops. */
internal val BrowseMaxWidth: Dp = 840.dp

/** Keeps content below the status bar and off the side edges. Bottom is handled by [browseContentPadding]. */
@Composable
internal fun Modifier.browseScreenInsets(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))

/** Centers content and caps its width. */
internal fun Modifier.browseWidth(): Modifier = fillMaxWidth().widthIn(max = BrowseMaxWidth)

/** List padding that clears the navigation bar and the mini player. */
@Composable
internal fun browseContentPadding(): PaddingValues {
    val density = LocalDensity.current
    val navBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    return PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = navBottom + 96.dp)
}

@Composable
internal fun BrowseTopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
        )
        actions()
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return if (unit == 0) "$bytes B" else "${"%.1f".format(value)} ${units[unit]}"
}

internal fun coverUrlFor(item: AbsLibraryItem, baseUrl: String?): String? =
    baseUrl?.let { item.coverUrl(it) }

internal fun downloadPercent(entry: DownloadEntry): Int? {
    if (entry.totalBytes <= 0L) return null
    return ((entry.downloadedBytes * 100L) / entry.totalBytes).toInt().coerceIn(0, 100)
}

private val HTML_BLOCK_REGEX = Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>")
private val HTML_BREAK_REGEX = Regex("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr)\\s*>")
private val HTML_TAG_REGEX = Regex("(?s)<[^>]*>")
private val HTML_ENTITY_REGEX = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
private val HTML_BLANK_LINES_REGEX = Regex("\n{3,}")
private val NAMED_ENTITIES = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
    "mdash" to "\u2014", "ndash" to "\u2013", "hellip" to "\u2026",
    "lsquo" to "\u2018", "rsquo" to "\u2019", "ldquo" to "\u201C", "rdquo" to "\u201D",
)

/**
 * Turns server HTML into plain text. Never renders HTML, so remote images and links are never fetched.
 * Script and style blocks are dropped with their contents; every other tag is removed.
 */
internal fun htmlToPlainText(html: String?): String {
    if (html.isNullOrBlank()) return ""
    val noBlocks = html.replace(HTML_BLOCK_REGEX, " ")
    val withBreaks = noBlocks.replace(HTML_BREAK_REGEX, "\n")
    val stripped = withBreaks.replace(HTML_TAG_REGEX, "")
    val decoded = HTML_ENTITY_REGEX.replace(stripped) { match ->
        val body = match.groupValues[1]
        when {
            body.startsWith("#x") -> body.drop(2).toIntOrNull(16)?.let(::codePointString) ?: match.value
            body.startsWith("#") -> body.drop(1).toIntOrNull()?.let(::codePointString) ?: match.value
            else -> NAMED_ENTITIES[body] ?: match.value
        }
    }
    return decoded
        .lines()
        .map { it.trim() }
        .joinToString("\n")
        .replace(HTML_BLANK_LINES_REGEX, "\n\n")
        .trim()
}

private fun codePointString(codePoint: Int): String =
    if (Character.isValidCodePoint(codePoint)) String(Character.toChars(codePoint)) else ""

/**
 * Download button for a book or episode. Compact mode is a single icon button for list rows.
 * Deletion is never immediate: [onDeleteRequest] lets the screen ask first.
 */
@Composable
internal fun DownloadControl(
    entry: DownloadEntry?,
    subject: String,
    compact: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val status = entry?.status
    val active = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING || status == DownloadStatus.WAITING
    val percent = entry?.let(::downloadPercent)

    if (compact) {
        when {
            active -> IconButton(onClick = onCancel, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Close, contentDescription = "Cancel download of $subject")
            }
            status == DownloadStatus.COMPLETED -> IconButton(onClick = onDeleteRequest, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete download of $subject")
            }
            status == DownloadStatus.FAILED -> IconButton(onClick = onDownload, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Retry download of $subject")
            }
            else -> IconButton(onClick = onDownload, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Download, contentDescription = "Download $subject")
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            active -> {
                val label = when (status) {
                    DownloadStatus.WAITING -> entry?.waitingReason ?: "Waiting"
                    DownloadStatus.QUEUED -> "Queued"
                    else -> if (percent == null) "Downloading\u2026" else "Downloading $percent%"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    QuietButton(label = "Cancel", onClick = onCancel, enabled = enabled, icon = Icons.Rounded.Close)
                }
                if (percent == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                }
                if (entry != null && entry.totalBytes > 0L) {
                    Text(
                        text = "${formatBytes(entry.downloadedBytes)} of ${formatBytes(entry.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            status == DownloadStatus.COMPLETED -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Downloaded \u00B7 ${formatBytes(entry?.downloadedBytes ?: 0L)}",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    QuietButton(label = "Delete download", onClick = onDeleteRequest, enabled = enabled, icon = Icons.Rounded.Delete)
                }
            }
            status == DownloadStatus.FAILED -> {
                Text(
                    text = entry?.errorMessage ?: "Download failed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                QuietButton(label = "Retry download", onClick = onDownload, enabled = enabled, icon = Icons.Rounded.Refresh)
            }
            else -> QuietButton(
                label = "Download",
                onClick = onDownload,
                enabled = enabled,
                icon = Icons.Rounded.Download,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Starts playback. With [seekMs], seeks once the player has loaded this item. */
private suspend fun playFrom(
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

/** Plays a book and jumps to a chapter by index in the player's chapter list. */
private suspend fun playChapter(player: PlayerController, itemId: String, index: Int) {
    val now = player.uiState.value
    if (now.itemId == itemId && now.chapters.isNotEmpty()) {
        player.seekToChapter(index)
        return
    }
    player.playItem(itemId, null)
    val ready = withTimeoutOrNull(PLAYER_READY_TIMEOUT_MS) {
        player.uiState.first { it.itemId == itemId && it.chapters.isNotEmpty() }
    }
    if (ready != null) player.seekToChapter(index)
}

private const val PLAYER_READY_TIMEOUT_MS = 20_000L

// ---------------------------------------------------------------------------
// Item detail
// ---------------------------------------------------------------------------

@Composable
fun ItemDetailScreen(
    container: AppContainer,
    itemId: String,
    onBack: () -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val api: AbsApiClient = remember(container) { container.apiClient() }
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()
    val player by container.playerController.uiState.collectAsStateWithLifecycle()
    val localCoverPath = remember(downloads, itemId) { container.downloadManager.getLocalCoverPath(itemId) }

    var reloadKey by remember { mutableIntStateOf(0) }
    var loadedItem by remember { mutableStateOf<AbsLibraryItem?>(null) }
    var me by remember { mutableStateOf<AbsUser?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var descriptionExpanded by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DownloadEntry?>(null) }

    LaunchedEffect(itemId, reloadKey) {
        loading = true
        loadError = null
        try {
            loadedItem = api.getItem(itemId)
            me = api.getMe()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Could not load this item."
        } finally {
            loading = false
        }
    }

    // Runs one server change at a time, then reloads the user so progress and bookmarks match the server.
    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            try {
                block()
                me = api.getMe()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
            } finally {
                busy = false
            }
        }
    }

    val loaded = loadedItem
    Box(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BrowseTopBar(title = loaded?.displayTitle ?: "Item", onBack = onBack)
            when {
                loaded == null && loading -> LoadingView(modifier = Modifier.weight(1f))
                loaded == null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(
                        message = loadError ?: "Could not load this item.",
                        onRetry = { reloadKey += 1 },
                    )
                }
                else -> {
                    val progress = me?.mediaProgress?.firstOrNull {
                        it.libraryItemId == itemId && it.episodeId == null
                    } ?: loaded.userMediaProgress
                    val finished = progress?.isFinished == true
                    val resumeSec = (progress?.currentTime ?: 0.0).toLong()
                    val durationSec = loaded.durationSeconds
                    val bookEntry = downloads.values.firstOrNull { it.itemId == itemId && it.episodeId == null }
                    val bookmarks = me?.bookmarks.orEmpty()
                        .filter { it.libraryItemId == itemId }
                        .sortedBy { it.time ?: 0.0 }
                    val isPodcast = loaded.isPodcast
                    val episodes: List<AbsPodcastEpisode> = loaded.media?.episodes.orEmpty()
                    val chapters: List<ChapterInfo> =
                        if (!isPodcast && player.itemId == itemId) player.chapters else emptyList()

                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        LazyColumn(
                            modifier = Modifier.browseWidth(),
                            contentPadding = browseContentPadding(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item(key = "hero") {
                                ItemHero(
                                    item = loaded,
                                    baseUrl = baseUrl,
                                    authHeaders = authHeaders,
                                    localCoverPath = localCoverPath,
                                    onOpenAuthor = onOpenAuthor,
                                    onOpenSeries = onOpenSeries,
                                )
                            }

                            if (!isPodcast) {
                                item(key = "actions") {
                                    Panel(modifier = Modifier.fillMaxWidth()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            PrimaryButton(
                                                label = if (resumeSec > 0L && !finished) "Resume" else "Play",
                                                icon = Icons.Rounded.PlayArrow,
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                                onClick = {
                                                    scope.launch { playFrom(container.playerController, itemId, null, null) }
                                                    onOpenPlayer()
                                                },
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                QuietButton(
                                                    label = if (finished) "Mark unfinished" else "Mark finished",
                                                    icon = Icons.Rounded.CheckCircle,
                                                    enabled = !busy,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        runAction {
                                                            api.updateProgress(
                                                                itemId = itemId,
                                                                episodeId = null,
                                                                currentTime = durationSec,
                                                                duration = durationSec,
                                                                isFinished = !finished,
                                                            )
                                                        }
                                                    },
                                                )
                                                QuietButton(
                                                    label = "Reset progress",
                                                    icon = Icons.Rounded.Replay,
                                                    enabled = !busy && (resumeSec > 0L || finished),
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        runAction {
                                                            api.updateProgress(
                                                                itemId = itemId,
                                                                episodeId = null,
                                                                currentTime = 0L,
                                                                duration = durationSec,
                                                                isFinished = false,
                                                            )
                                                        }
                                                    },
                                                )
                                            }
                                            DownloadControl(
                                                entry = bookEntry,
                                                subject = loaded.displayTitle ?: "this book",
                                                compact = false,
                                                enabled = !busy,
                                                onDownload = { container.enqueueItemDownload(loaded) },
                                                onCancel = { bookEntry?.let { container.downloadManager.cancelDownload(it.id) } },
                                                onDeleteRequest = { pendingDelete = bookEntry },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            actionError?.let { message ->
                                                ErrorBanner(message = message, onDismiss = { actionError = null })
                                            }
                                        }
                                    }
                                }
                            }

                            val description = htmlToPlainText(loaded.media?.metadata?.description)
                            if (description.isNotEmpty()) {
                                item(key = "about") {
                                    Panel(modifier = Modifier.fillMaxWidth()) {
                                        SectionHeader(title = "About")
                                        Text(
                                            text = description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = if (descriptionExpanded) Int.MAX_VALUE else 6,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        QuietButton(
                                            label = if (descriptionExpanded) "Show less" else "Show more",
                                            onClick = { descriptionExpanded = !descriptionExpanded },
                                            modifier = Modifier.align(Alignment.End),
                                        )
                                    }
                                }
                            }

                            if (!isPodcast) {
                                item(key = "chapters") {
                                    Panel(modifier = Modifier.fillMaxWidth()) {
                                        SectionHeader(title = "Chapters")
                                        if (chapters.isEmpty()) {
                                            Text(
                                                text = "Chapters appear here after this book starts playing.",
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        }
                                    }
                                }
                                itemsIndexed(
                                    chapters,
                                    key = { index, chapter -> "ch-$index-${chapter.startMs}" },
                                ) { index, chapter ->
                                    GroupedRow(
                                        title = chapter.title.ifBlank { "Chapter ${index + 1}" },
                                        subtitle = formatDurationMs(chapter.startMs),
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            scope.launch { playChapter(container.playerController, itemId, index) }
                                            onOpenPlayer()
                                        },
                                    )
                                }
                            }

                            if (isPodcast) {
                                item(key = "episodes-header") {
                                    SectionHeader(title = "Episodes")
                                }
                                items(episodes, key = { ep -> ep.id ?: "index-${ep.index}" }) { episode ->
                                    val epProgress = me?.mediaProgress?.firstOrNull {
                                        it.libraryItemId == itemId && it.episodeId == episode.id
                                    }
                                    val epEntry = downloads.values.firstOrNull {
                                        it.itemId == itemId && it.episodeId == episode.id
                                    }
                                    EpisodeRow(
                                        episode = episode,
                                        progress = epProgress,
                                        entry = epEntry,
                                        enabled = !busy,
                                        onPlay = {
                                            scope.launch { playFrom(container.playerController, itemId, episode.id, null) }
                                            onOpenPlayer()
                                        },
                                        onDownload = { container.enqueueItemDownload(loaded, episode.id) },
                                        onCancel = { epEntry?.let { container.downloadManager.cancelDownload(it.id) } },
                                        onDeleteRequest = { pendingDelete = epEntry },
                                    )
                                }
                            }

                            item(key = "bookmarks-header") {
                                Panel(modifier = Modifier.fillMaxWidth()) {
                                    SectionHeader(title = "Bookmarks")
                                    QuietButton(
                                        label = "Add bookmark at current position",
                                        icon = Icons.Rounded.BookmarkAdd,
                                        enabled = !busy,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            val seconds = (player.positionMs.takeIf { player.itemId == itemId } ?: 0L) / 1000L
                                            runAction {
                                                api.createBookmark(
                                                    itemId = itemId,
                                                    time = seconds,
                                                    title = "Bookmark at ${formatDurationMs(seconds * 1000L)}",
                                                )
                                            }
                                        },
                                    )
                                    if (bookmarks.isEmpty()) {
                                        Text(
                                            text = "No bookmarks yet.",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }
                            items(bookmarks, key = { bm -> "bm-${bm.time ?: 0L}" }) { bookmark ->
                                val seconds = bookmark.time?.toLong() ?: 0L
                                GroupedRow(
                                    title = bookmark.title?.takeIf { it.isNotBlank() } ?: "Bookmark",
                                    subtitle = formatDurationMs(seconds * 1000L),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        scope.launch { playFrom(container.playerController, itemId, null, seconds * 1000L) }
                                        onOpenPlayer()
                                    },
                                    trailing = {
                                        IconButton(
                                            onClick = { runAction { api.deleteBookmark(itemId, seconds) } },
                                            enabled = !busy,
                                        ) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Delete bookmark at ${formatDurationMs(seconds * 1000L)}",
                                            )
                                        }
                                    },
                                )
                            }
                        }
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
private fun ItemHero(
    item: AbsLibraryItem,
    baseUrl: String?,
    authHeaders: Map<String, String>,
    localCoverPath: String?,
    onOpenAuthor: (String, String) -> Unit,
    onOpenSeries: (String, String) -> Unit,
) {
    val media = item.media
    val metadata = media?.metadata
    val title = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled"
    val authors = metadata?.authors.orEmpty().filter { !it.id.isNullOrBlank() && !it.name.isNullOrBlank() }
    val fallbackAuthor = metadata?.author?.takeIf { it.isNotBlank() && authors.isEmpty() }
    val series = metadata?.series?.firstOrNull() ?: item.collapsedSeries?.let { com.jsquared.zaudio.data.api.AbsSeriesRef(id = it.id, name = it.name, sequence = item.seriesSequence) }
    val narrator = metadata?.narratorName?.takeIf { it.isNotBlank() } ?: metadata?.narrators?.joinToString(", ")?.takeIf { it.isNotBlank() }
    val metaLine = listOfNotNull(
        item.durationSeconds.takeIf { it > 0L }?.let { formatDurationMs(it * 1000L) },
        metadata?.publishedYear?.takeIf { it.isNotBlank() },
        narrator?.let { "Narrated by $it" },
    ).joinToString(" \u00B7 ")

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 600.dp
        val coverSize = if (wide) 220.dp else 168.dp

        val cover: @Composable () -> Unit = {
            CoverImage(
                coverUrl = coverUrlFor(item, baseUrl),
                localCoverPath = localCoverPath,
                authHeaders = authHeaders,
                contentDescription = "Cover of $title",
                modifier = Modifier.size(coverSize),
            )
        }
        val info: @Composable ColumnScope.() -> Unit = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = if (wide) TextAlign.Start else TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { heading() },
            )
            metadata?.subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = if (wide) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (authors.isNotEmpty() || fallbackAuthor != null || series != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, if (wide) Alignment.Start else Alignment.CenterHorizontally),
                ) {
                    authors.forEach { author ->
                        AssistChip(
                            onClick = { onOpenAuthor(author.id.orEmpty(), author.name.orEmpty()) },
                            label = { Text(author.name.orEmpty()) },
                        )
                    }
                    fallbackAuthor?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            series?.takeIf { !it.id.isNullOrBlank() && !it.name.isNullOrBlank() }?.let { s ->
                AssistChip(
                    onClick = { onOpenSeries(s.id.orEmpty(), s.name.orEmpty()) },
                    label = {
                        Text(
                            text = listOfNotNull(s.name, (s.sequence ?: item.seriesSequence)?.takeIf { it.isNotBlank() }?.let { "#$it" })
                                .joinToString(" "),
                        )
                    },
                )
            }
            if (metaLine.isNotEmpty()) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = if (wide) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (wide) {
            Row(verticalAlignment = Alignment.Top) {
                cover()
                Spacer(modifier = Modifier.width(20.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), content = info)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                cover()
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = info,
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: AbsPodcastEpisode,
    progress: AbsMediaProgress?,
    entry: DownloadEntry?,
    enabled: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    val title = episode.title?.takeIf { it.isNotBlank() } ?: "Episode"
    val label = episode.episode?.takeIf { it.isNotBlank() }?.let { "Episode $it \u00B7 $title" } ?: title
    val meta = listOfNotNull(
        episode.pubDate?.takeIf { it.isNotBlank() },
        episode.duration?.takeIf { it > 0.0 }?.let { formatDurationMs((it * 1000.0).toLong()) },
        if (progress?.isFinished == true) "Finished" else null,
    ).joinToString(" \u00B7 ")
    val fraction = (progress?.progress ?: 0.0).toFloat()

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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (fraction > 0f && fraction < 1f && progress?.isFinished != true) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
            IconButton(onClick = onPlay, enabled = enabled) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play episode $title")
            }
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
    }
}

/** Book row for any library-item list: cover, title, author, progress and download state. */
@Composable
internal fun BrowseBookRow(
    item: AbsLibraryItem,
    baseUrl: String?,
    authHeaders: Map<String, String>,
    localCoverPath: String?,
    isDownloaded: Boolean,
    onOpen: () -> Unit,
) {
    val progress = item.userMediaProgress
    MediaListRow(
        title = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
        subtitle = item.displayAuthor?.takeIf { it.isNotBlank() } ?: "",
        modifier = Modifier.fillMaxWidth(),
        meta = item.seriesSequence?.takeIf { it.isNotBlank() }?.let { "Book $it" },
        coverUrl = coverUrlFor(item, baseUrl),
        localCoverPath = localCoverPath,
        authHeaders = authHeaders,
        progress = progress?.progress?.toFloat()?.takeIf { it > 0f && it < 1f },
        isFinished = progress?.isFinished == true,
        isDownloaded = isDownloaded,
        onClick = onOpen,
    )
}
