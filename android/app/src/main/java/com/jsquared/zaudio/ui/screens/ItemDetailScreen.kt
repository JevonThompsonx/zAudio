package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.rememberKept
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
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
import com.jsquared.zaudio.data.api.AbsAudioTrack
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.api.AbsUser
import com.jsquared.zaudio.data.api.ProgressPatchRequest
import com.jsquared.zaudio.data.api.coverUrl
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.api.durationSeconds
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.playback.ChapterInfo
import com.jsquared.zaudio.playback.QueueEntry
import com.jsquared.zaudio.playback.findChapterIndex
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
import com.jsquared.zaudio.ui.screens.item.BookPlayPanel
import com.jsquared.zaudio.ui.screens.item.BookmarksSection
import com.jsquared.zaudio.ui.screens.item.ChapterEmptyNote
import com.jsquared.zaudio.ui.screens.item.ChapterRow
import com.jsquared.zaudio.ui.screens.item.DownloadShown
import com.jsquared.zaudio.ui.screens.item.EpisodeControls
import com.jsquared.zaudio.ui.screens.item.EpisodeDescriptionDialog
import com.jsquared.zaudio.ui.screens.item.EpisodeFacts
import com.jsquared.zaudio.ui.screens.item.EpisodeFilter
import com.jsquared.zaudio.ui.screens.item.EpisodeRow
import com.jsquared.zaudio.ui.screens.item.EpisodeSort
import com.jsquared.zaudio.ui.screens.item.ItemActionsMenu
import com.jsquared.zaudio.ui.screens.item.ItemDownloads
import com.jsquared.zaudio.ui.screens.item.ItemMenuAction
import com.jsquared.zaudio.ui.screens.item.ItemPlace
import com.jsquared.zaudio.ui.screens.item.PlayStep
import com.jsquared.zaudio.ui.screens.item.arrangeEpisodes
import com.jsquared.zaudio.ui.screens.item.chapterInfos
import com.jsquared.zaudio.ui.screens.item.currentPlace
import com.jsquared.zaudio.ui.screens.item.downloadShown
import com.jsquared.zaudio.ui.screens.item.episodeDateMs
import com.jsquared.zaudio.ui.screens.item.itemBookmarkBook
import com.jsquared.zaudio.ui.screens.item.placeLine
import com.jsquared.zaudio.ui.screens.item.playFrom
import com.jsquared.zaudio.ui.screens.item.playStep
import com.jsquared.zaudio.ui.screens.item.resetQuestionText
import com.jsquared.zaudio.ui.screens.item.partialFraction
import com.jsquared.zaudio.ui.screens.player.bookmarkNameOrDefault
import com.jsquared.zaudio.ui.screens.player.defaultBookmarkName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    val shown = downloadShown(entry)
    val percent = entry?.let(::downloadPercent)

    if (compact) {
        when (shown) {
            DownloadShown.QUEUED, DownloadShown.RUNNING -> IconButton(onClick = onCancel, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Close, contentDescription = "Cancel download of $subject")
            }
            DownloadShown.DONE -> IconButton(onClick = onDeleteRequest, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete download of $subject")
            }
            DownloadShown.FAILED -> IconButton(onClick = onDownload, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Retry download of $subject")
            }
            DownloadShown.NONE -> IconButton(onClick = onDownload, enabled = enabled, modifier = modifier) {
                Icon(Icons.Rounded.Download, contentDescription = "Download $subject")
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (shown) {
            DownloadShown.QUEUED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry?.waitingReason ?: "Queued",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                QuietButton(label = "Cancel", onClick = onCancel, enabled = enabled, icon = Icons.Rounded.Close)
            }
            DownloadShown.RUNNING -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (percent == null) "Downloading\u2026" else "Downloading $percent%",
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
            DownloadShown.DONE -> Row(verticalAlignment = Alignment.CenterVertically) {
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
            DownloadShown.FAILED -> {
                Text(
                    text = entry?.errorMessage ?: "Download failed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                QuietButton(label = "Retry download", onClick = onDownload, enabled = enabled, icon = Icons.Rounded.Refresh)
            }
            DownloadShown.NONE -> QuietButton(
                label = "Download",
                onClick = onDownload,
                enabled = enabled,
                icon = Icons.Rounded.Download,
                modifier = Modifier.fillMaxWidth(),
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

// ---------------------------------------------------------------------------
// Item detail
// ---------------------------------------------------------------------------

/** A question the person must answer before a change is made. */
private sealed interface ItemQuestion {
    data object ResetBook : ItemQuestion
    data class RemoveDownload(val entry: DownloadEntry) : ItemQuestion
}

@Composable
fun ItemDetailScreen(
    container: AppContainer,
    itemId: String,
    onBack: () -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onOpenPlayer: () -> Unit,
    /** Opens the edit screen. Null hides the edit line, so nothing shows that does nothing. */
    onOpenEdit: ((String) -> Unit)? = null,
    /** Opens the collection or playlist chooser. Null hides that line. */
    onAddToList: ((String, String?) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val api: AbsApiClient = remember(container) { container.apiClient() }
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloads by ItemDownloads.entries(container).collectAsStateWithLifecycle()
    val player by container.playerController.uiState.collectAsStateWithLifecycle()
    val user by container.user.collectAsStateWithLifecycle()
    val canDownload = remember(user) { container.canDownload() }
    val canEdit = remember(user) { container.canUpdate() }
    val localCoverPath = remember(downloads, itemId) { ItemDownloads.coverPath(container, itemId) }
    val bookmarks = remember(itemId) { itemBookmarkBook(container, itemId) }
    val bookmarkState by bookmarks.state.collectAsStateWithLifecycle()

    var reloadKey by remember { mutableIntStateOf(0) }
    var loadedItem by container.screens.rememberKept<AbsLibraryItem?>("item/$itemId") { null }
    var me by remember { mutableStateOf<AbsUser?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var failedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var descriptionCut by remember { mutableStateOf(false) }
    var descriptionExpanded by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<ItemQuestion?>(null) }
    var describing by remember { mutableStateOf<AbsPodcastEpisode?>(null) }
    var episodeFilter by rememberSaveable { mutableStateOf(EpisodeFilter.ALL) }
    var episodeSort by rememberSaveable { mutableStateOf(EpisodeSort.NEWEST) }

    LaunchedEffect(itemId, reloadKey) {
        loading = true
        loadError = null
        try {
            loadedItem = api.getItem(itemId)
            me = container.refreshUser().getOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Could not load this item."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(bookmarks, reloadKey) {
        bookmarks.refresh()
    }

    // Runs one server change at a time, then reloads the user so progress and bookmarks match the server.
    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            failedAction = null
            try {
                block()
                me = container.refreshUser().getOrThrow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
                failedAction = { runAction(block) }
            } finally {
                busy = false
            }
        }
    }

    val loaded = loadedItem
    val isPodcast = loaded?.isPodcast == true
    val player0 = player
    val bookProgress = me?.mediaProgress?.firstOrNull { it.libraryItemId == itemId && it.episodeId == null }
        ?: loaded?.userMediaProgress
    val bookFinished = bookProgress?.isFinished == true
    val bookDurationMs = (loaded?.durationSeconds ?: 0L) * 1000L
    val bookLoadedHere = player0.itemId == itemId && player0.episodeId == null
    val bookPlace = currentPlace(
        isLoadedHere = bookLoadedHere,
        livePositionMs = player0.positionMs,
        liveDurationMs = player0.durationMs,
        progress = bookProgress,
        fallbackDurationMs = bookDurationMs,
    )
    val bookPlaying = bookLoadedHere && player0.isPlaying
    val bookEntry = downloads.values.firstOrNull { it.itemId == itemId && it.episodeId == null }

    fun playBook() {
        if (bookLoadedHere) {
            container.playerController.playPause()
        } else {
            scope.launch { playFrom(container.playerController, itemId, null, null) }
            onOpenPlayer()
        }
    }

    fun queueBook(next: Boolean) {
        val item = loadedItem ?: return
        val entry = QueueEntry(
            itemId = itemId,
            title = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
            author = item.displayAuthor.orEmpty(),
            coverUrl = coverUrlFor(item, baseUrl),
            durationMs = bookDurationMs,
        )
        if (next) container.playerController.playNextInQueue(entry) else container.playerController.addToQueue(entry)
        notice = if (next) "Will play next." else "Added to the queue."
    }

    Box(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BrowseTopBar(
                title = loaded?.displayTitle ?: "Item",
                onBack = onBack,
                actions = {
                    if (loaded != null) {
                        val menu = buildList {
                            if (!isPodcast) {
                                add(ItemMenuAction("Add to queue", Icons.Rounded.QueueMusic) { queueBook(next = false) })
                                add(ItemMenuAction("Play next", Icons.Rounded.PlaylistPlay) { queueBook(next = true) })
                            }
                            onAddToList?.let { open ->
                                add(ItemMenuAction("Add to collection or playlist", Icons.Rounded.PlaylistAdd) { open(itemId, null) })
                            }
                            if (canEdit && onOpenEdit != null) {
                                add(ItemMenuAction("Edit details", Icons.Rounded.Edit) { onOpenEdit(itemId) })
                            }
                        }
                        ItemActionsMenu(contentDescription = "More actions for this item", actions = menu)
                    }
                },
            )
            when {
                loaded == null && loading -> LoadingView(modifier = Modifier.weight(1f))
                loaded == null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(
                        message = loadError ?: "Could not load this item.",
                        onRetry = { reloadKey += 1 },
                    )
                    bookEntry?.takeIf { it.status == DownloadStatus.COMPLETED }?.let { entry ->
                        Panel(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Text(text = entry.title, style = MaterialTheme.typography.titleLarge)
                            Text(text = entry.author, style = MaterialTheme.typography.bodyMedium)
                            QuietButton(
                                label = if (bookPlaying) "Pause" else "Play the download",
                                onClick = { playBook() },
                                icon = if (bookPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
                else -> {
                    val chapters = chapterInfos(loaded.media?.chapters.orEmpty())
                    val chapterNow = findChapterIndex(chapters, bookPlace.placeMs)
                    val episodes: List<AbsPodcastEpisode> = loaded.media?.episodes.orEmpty()
                    val episodeRows = episodes.map { episode ->
                        val progress = me?.mediaProgress?.firstOrNull {
                            it.libraryItemId == itemId && it.episodeId == episode.id
                        }
                        EpisodeFacts(
                            episode = episode,
                            finished = progress?.isFinished == true,
                            started = (progress?.currentTime ?: 0.0) > 0.0,
                            downloaded = downloads.values.any {
                                it.itemId == itemId && it.episodeId == episode.id && it.status == DownloadStatus.COMPLETED
                            },
                            dateMs = episodeDateMs(episode),
                        )
                    }
                    val visibleEpisodes = arrangeEpisodes(episodeRows, episodeFilter, episodeSort)
                    val bookmarkAddHere: (() -> Unit)? = if (bookLoadedHere) {
                        {
                            val positionMs = player0.positionMs
                            val chapterTitle = player0.chapters.getOrNull(player0.currentChapterIndex)?.title
                            val name = defaultBookmarkName(chapterTitle, positionMs)
                            scope.launch { bookmarks.add(name, positionMs / 1000.0) }
                        }
                    } else {
                        null
                    }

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
                                item(key = "play") {
                                    BookPlayPanel(
                                        step = playStep(bookPlaying, bookPlace.placeMs > 0L, bookFinished),
                                        placeLine = placeLine(bookPlace, player0.speed),
                                        finished = bookFinished,
                                        hasProgress = (bookProgress?.currentTime ?: 0.0) > 0.0,
                                        enabled = !busy,
                                        onPlay = { playBook() },
                                        onPause = { container.playerController.playPause() },
                                        onToggleFinished = {
                                            runAction {
                                                api.patchProgress(
                                                    itemId,
                                                    ProgressPatchRequest(isFinished = !bookFinished),
                                                )
                                            }
                                        },
                                        onResetRequest = { question = ItemQuestion.ResetBook },
                                    )
                                }
                                if (canDownload) {
                                    item(key = "download") {
                                        Panel(modifier = Modifier.fillMaxWidth()) {
                                            DownloadControl(
                                                entry = bookEntry,
                                                subject = loaded.displayTitle ?: "this book",
                                                compact = false,
                                                enabled = !busy,
                                                onDownload = { ItemDownloads.enqueue(container, loaded, null) },
                                                onCancel = { bookEntry?.let { ItemDownloads.cancel(container, it.id) } },
                                                onDeleteRequest = { bookEntry?.let { question = ItemQuestion.RemoveDownload(it) } },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }

                            actionError?.let { message ->
                                item(key = "action-error") {
                                    ErrorBanner(
                                        message = message,
                                        onRetry = failedAction,
                                        onDismiss = { actionError = null; failedAction = null },
                                    )
                                }
                            }
                            notice?.let { message ->
                                item(key = "notice") {
                                    Text(text = message, style = MaterialTheme.typography.bodyMedium)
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
                                            onTextLayout = { if (!descriptionExpanded) descriptionCut = it.hasVisualOverflow },
                                        )
                                        if (descriptionCut || descriptionExpanded) QuietButton(
                                            label = if (descriptionExpanded) "Show less" else "Show more",
                                            onClick = { descriptionExpanded = !descriptionExpanded },
                                            modifier = Modifier.align(Alignment.End),
                                        )
                                    }
                                }
                            }

                            item(key = "files") {
                                Panel(modifier = Modifier.fillMaxWidth()) {
                                    SectionHeader(title = "Files")
                                    Text(
                                        text = fileSummary(loaded, isPodcast, episodes.size),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }

                            if (!isPodcast) {
                                item(key = "chapters-header") {
                                    SectionHeader(title = "Chapters")
                                }
                                if (chapters.isEmpty()) {
                                    item(key = "chapters-empty") { ChapterEmptyNote() }
                                }
                                itemsIndexed(
                                    chapters,
                                    key = { index, chapter -> "ch-$index-${chapter.startMs}" },
                                ) { index, chapter ->
                                    ChapterRow(
                                        index = index,
                                        chapter = chapter,
                                        isNow = index == chapterNow,
                                        onPlay = {
                                            scope.launch { playFrom(container.playerController, itemId, null, chapter.startMs) }
                                            onOpenPlayer()
                                        },
                                    )
                                }
                            } else {
                                item(key = "episodes-header") {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SectionHeader(title = "Episodes")
                                        EpisodeControls(
                                            filter = episodeFilter,
                                            sort = episodeSort,
                                            onFilter = { episodeFilter = it },
                                            onSort = { episodeSort = it },
                                        )
                                    }
                                }
                                if (visibleEpisodes.isEmpty()) {
                                    item(key = "episodes-none") {
                                        Text(
                                            text = if (episodes.isEmpty()) "This podcast has no episodes yet." else "No episodes match this filter.",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                                items(visibleEpisodes, key = { row -> row.episode.id ?: "index-${row.episode.index}" }) { row ->
                                    val episode = row.episode
                                    val epId = episode.id
                                    val epTitle = episode.title?.takeIf { it.isNotBlank() } ?: "Episode"
                                    val epProgress = me?.mediaProgress?.firstOrNull {
                                        it.libraryItemId == itemId && it.episodeId == epId
                                    }
                                    val epEntry = downloads.values.firstOrNull {
                                        it.itemId == itemId && it.episodeId == epId
                                    }
                                    val epLoaded = player0.itemId == itemId && player0.episodeId == epId
                                    EpisodeRow(
                                        episode = episode,
                                        dateMs = row.dateMs,
                                        progress = epProgress,
                                        entry = epEntry,
                                        isPlaying = epLoaded && player0.isPlaying,
                                        enabled = !busy,
                                        canDownload = canDownload,
                                        onPlayOrPause = {
                                            if (epLoaded) {
                                                container.playerController.playPause()
                                            } else {
                                                scope.launch { playFrom(container.playerController, itemId, epId, null) }
                                                onOpenPlayer()
                                            }
                                        },
                                        onDownload = { ItemDownloads.enqueue(container, loaded, epId) },
                                        onCancel = { epEntry?.let { ItemDownloads.cancel(container, it.id) } },
                                        onDeleteRequest = { epEntry?.let { question = ItemQuestion.RemoveDownload(it) } },
                                        onToggleFinished = {
                                            val finishedNow = epProgress?.isFinished == true
                                            runAction {
                                                api.patchProgress(
                                                    itemId,
                                                    ProgressPatchRequest(isFinished = !finishedNow),
                                                    episodeId = epId,
                                                )
                                            }
                                        },
                                        onShowDescription = { describing = episode },
                                        onQueue = {
                                            container.playerController.addToQueue(episodeQueueEntry(loaded, episode, baseUrl))
                                            notice = "Added to the queue."
                                        },
                                        onPlayNext = {
                                            container.playerController.playNextInQueue(episodeQueueEntry(loaded, episode, baseUrl))
                                            notice = "Will play next."
                                        },
                                        onAddToList = onAddToList?.let { open -> { if (epId != null) open(itemId, epId) } },
                                    )
                                }
                            }

                            if (!isPodcast) {
                                item(key = "bookmarks") {
                                    BookmarksSection(
                                        state = bookmarkState,
                                        onAddHere = bookmarkAddHere,
                                        onPlayAt = { mark ->
                                            scope.launch {
                                                playFrom(container.playerController, itemId, null, (mark.timeSec * 1000.0).toLong())
                                            }
                                            onOpenPlayer()
                                        },
                                        onRename = { mark, name ->
                                            scope.launch { bookmarks.rename(mark, bookmarkNameOrDefault(name, mark.title)) }
                                        },
                                        onRemove = { mark -> scope.launch { bookmarks.remove(mark) } },
                                        onRetry = { scope.launch { bookmarks.refresh() } },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Book reset, or a download removal: both need a yes first.
    when (val asked = question) {
        ItemQuestion.ResetBook -> AlertDialog(
            onDismissRequest = { question = null },
            title = { Text("Reset progress?") },
            text = { Text(resetQuestionText(loaded?.displayTitle ?: "this book")) },
            confirmButton = {
                TextButton(onClick = {
                    question = null
                    runAction {
                        api.patchProgress(
                            itemId,
                            ProgressPatchRequest(currentTime = 0.0, duration = bookDurationMs / 1000.0, isFinished = false),
                        )
                    }
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { question = null }) { Text("Cancel") } },
        )
        is ItemQuestion.RemoveDownload -> AlertDialog(
            onDismissRequest = { question = null },
            title = { Text("Delete download?") },
            text = {
                Text("\u201C${asked.entry.title}\u201D is removed from this phone. Your server copy is not changed.")
            },
            confirmButton = {
                TextButton(onClick = {
                    ItemDownloads.remove(container, asked.entry.id)
                    question = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { question = null }) { Text("Cancel") } },
        )
        null -> Unit
    }

    describing?.let { episode ->
        EpisodeDescriptionDialog(
            title = episode.title?.takeIf { it.isNotBlank() } ?: "Episode",
            description = episode.description,
            onDismiss = { describing = null },
        )
    }
}

/** The queue entry for one episode. */
private fun episodeQueueEntry(item: AbsLibraryItem, episode: AbsPodcastEpisode, baseUrl: String?): QueueEntry = QueueEntry(
    itemId = item.id.orEmpty(),
    episodeId = episode.id,
    title = episode.title?.takeIf { it.isNotBlank() } ?: "Episode",
    author = item.displayAuthor.orEmpty(),
    coverUrl = coverUrlFor(item, baseUrl),
    durationMs = (episode.duration ?: 0.0).times(1000.0).toLong(),
)

/** Size, count and codec in plain words. Unknown numbers are left out, never shown as zero. */
internal fun fileSummary(item: AbsLibraryItem, isPodcast: Boolean, episodeCount: Int): String {
    val media = item.media
    val size = item.size?.takeIf { it > 0L }
    if (isPodcast) {
        val count = media?.numEpisodes ?: episodeCount
        return listOfNotNull(
            "$count episodes",
            size?.let { formatBytes(it) },
        ).joinToString(" \u00B7 ")
    }
    val tracks: List<AbsAudioTrack> = media?.audioFiles.orEmpty()
    val count = tracks.size.takeIf { it > 0 } ?: media?.numAudioFiles
    val first = tracks.firstOrNull()
    val codec = listOfNotNull(
        first?.codec?.takeIf { it.isNotBlank() },
        first?.bitRate?.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
    ).joinToString(" \u00B7 ")
    return listOfNotNull(
        count?.let { "$it audio ${if (it == 1) "file" else "files"}" },
        size?.let { formatBytes(it) },
        codec.ifEmpty { null },
        media?.numChapters?.takeIf { it > 0 }?.let { "$it chapters" },
    ).joinToString(" \u00B7 ")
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
    val seriesList = metadata?.series.orEmpty().filter { !it.id.isNullOrBlank() && !it.name.isNullOrBlank() }
        .ifEmpty {
            item.collapsedSeries?.let { listOf(com.jsquared.zaudio.data.api.AbsSeriesRef(id = it.id, name = it.name, sequence = item.seriesSequence)) }.orEmpty()
        }
    val narrators = metadata?.narratorName?.takeIf { it.isNotBlank() }
        ?: metadata?.narrators?.filter { it.isNotBlank() }?.joinToString(", ")?.takeIf { it.isNotBlank() }
    val genres = metadata?.genres.orEmpty().filter { it.isNotBlank() }
    val metaLine = listOfNotNull(
        item.durationSeconds.takeIf { it > 0L }?.let { formatDurationMs(it * 1000L) },
        metadata?.publishedYear?.takeIf { it.isNotBlank() },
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
            if (authors.isNotEmpty() || fallbackAuthor != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, if (wide) Alignment.Start else Alignment.CenterHorizontally),
                ) {
                    authors.forEach { author ->
                        AssistChip(
                            onClick = { onOpenAuthor(author.id.orEmpty(), author.name.orEmpty()) },
                            label = { Text(author.name.orEmpty()) },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        )
                    }
                    fallbackAuthor?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            if (seriesList.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, if (wide) Alignment.Start else Alignment.CenterHorizontally),
                ) {
                    seriesList.forEach { s ->
                        AssistChip(
                            onClick = { onOpenSeries(s.id.orEmpty(), s.name.orEmpty()) },
                            label = {
                                Text(
                                    text = listOfNotNull(s.name, (s.sequence ?: item.seriesSequence)?.takeIf { it.isNotBlank() }?.let { "#$it" })
                                        .joinToString(" "),
                                )
                            },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        )
                    }
                }
            }
            if (metaLine.isNotEmpty()) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = if (wide) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            narrators?.let {
                Text(
                    text = "Narrated by $it",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = if (wide) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (genres.isNotEmpty()) {
                Text(
                    text = genres.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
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
