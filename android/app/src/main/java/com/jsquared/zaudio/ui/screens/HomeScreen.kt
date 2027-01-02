package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.rememberKept
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsAuthor
import com.jsquared.zaudio.data.api.AbsLibrary
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.ProgressPatchRequest
import com.jsquared.zaudio.data.api.coverUrl
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.api.imageUrl
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.MediaGridCard
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import com.jsquared.zaudio.ui.components.SeriesStackedCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CARD_WIDTH_DP = 150
private const val CONTINUE_SHELF = "continue-listening"

private sealed interface HomeState {
    data object Loading : HomeState

    data class Failed(val message: String) : HomeState

    /** [notice] is set when the shelves are saved ones, or when the last refresh failed. */
    data class Ready(
        val shelves: List<HomeShelf>,
        val notice: String? = null,
        val fromCache: Boolean = false,
    ) : HomeState
}

/**
 * Home tab: library picker, search, pull-to-refresh, personalized shelves and the downloads
 * shelf. Without a connection it shows the last saved shelves and the downloads, with a note.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenAuthor: ((String, String) -> Unit)? = null,
    onOpenLatestEpisodes: (() -> Unit)? = null,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val libraries by container.libraries.collectAsStateWithLifecycle()
    val user by container.user.collectAsStateWithLifecycle()
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()

    val account = (authState as? AuthState.SignedIn)?.account
    val libraryId = account?.activeLibraryId ?: libraries.firstOrNull()?.id
    val baseUrl = account?.baseUrl.orEmpty()
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val isPodcastLibrary = libraries.firstOrNull { it.id == libraryId }?.mediaType == "podcast"

    val completedDownloads = remember(downloads) {
        downloads.values
            .filter { it.status == DownloadStatus.COMPLETED }
            .sortedByDescending { it.createdAtMs }
    }
    val downloadedItemIds = remember(completedDownloads) { completedDownloads.mapTo(HashSet()) { it.itemId } }

    var state by container.screens.rememberKept<HomeState>("home/$libraryId") { HomeState.Loading }
    var reloadKey by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(libraryId, reloadKey) {
        // Started without a connection: the list of libraries is still missing.
        if (reloadKey > 0 && container.libraries.value.isEmpty()) container.refreshLibraries()
        val id = libraryId
        if (id == null) {
            refreshing = false
            return@LaunchedEffect
        }
        if (state is HomeState.Failed) state = HomeState.Loading
        state = loadHomeState(container, account?.id, id)
        container.refreshUser()
        refreshing = false
    }

    fun removeFromContinueListening(item: AbsLibraryItem) {
        val itemId = item.id ?: return
        val episodeId = item.recentEpisode?.id
        val ready = state as? HomeState.Ready ?: return
        val progressId = progressIdFor(container.user.value?.mediaProgress.orEmpty(), itemId, episodeId)
        state = ready.copy(shelves = removeFromShelf(ready.shelves, CONTINUE_SHELF, itemId, episodeId))
        scope.launch {
            val removed = withContext(Dispatchers.IO) {
                callCatching {
                    val id = progressId ?: error("This item has no saved progress.")
                    container.apiClient().removeFromContinueListening(id)
                }
            }
            removed
                .onFailure { error ->
                    reloadKey++
                    snackbarHostState.showSnackbar(friendlyError(error, "Could not remove this item"))
                }
                .onSuccess {
                    withContext(Dispatchers.IO) { container.refreshUser() }
                    reloadKey++
                    val action = snackbarHostState.showSnackbar(
                        message = "Removed from Continue listening",
                        actionLabel = "Undo",
                        withDismissAction = true,
                    )
                    if (action == SnackbarResult.ActionPerformed) {
                        val restored = withContext(Dispatchers.IO) {
                            callCatching {
                                container.apiClient().patchProgress(
                                    libraryItemId = itemId,
                                    request = ProgressPatchRequest(hideFromContinueListening = false),
                                    episodeId = episodeId,
                                )
                                container.refreshUser()
                            }
                        }
                        restored.onFailure { error ->
                            snackbarHostState.showSnackbar(friendlyError(error, "Could not undo"))
                        }
                        reloadKey++
                    }
                }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    LibrarySwitcher(
                        libraries = libraries,
                        selectedId = libraryId,
                        onSelect = { container.selectLibrary(it) },
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "Search library")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                reloadKey++
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val current = state
            val progress = user?.mediaProgress.orEmpty()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (isPodcastLibrary && onOpenLatestEpisodes != null) {
                    item(key = "latest-episodes") {
                        Row(Modifier.padding(horizontal = 16.dp)) {
                            QuietButton(label = "Latest episodes", onClick = onOpenLatestEpisodes)
                        }
                    }
                }

                if (completedDownloads.isNotEmpty()) {
                    item(key = "shelf-downloaded") {
                        ShelfColumn(title = "Downloaded") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(completedDownloads, key = { it.id }) { entry ->
                                    DownloadedCard(
                                        entry = entry,
                                        progress = progress.firstOrNull {
                                            it.libraryItemId == entry.itemId && it.episodeId == entry.episodeId
                                        },
                                        onClick = { container.playerController.playItem(entry.itemId, entry.episodeId) },
                                    )
                                }
                            }
                        }
                    }
                }

                when (current) {
                    HomeState.Loading -> item(key = "loading") {
                        LoadingView(modifier = Modifier.fillMaxWidth(), message = "Loading your shelves")
                    }

                    is HomeState.Failed -> item(key = "failed") {
                        ErrorBanner(
                            message = current.message,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            onRetry = { reloadKey++ },
                        )
                    }

                    is HomeState.Ready -> {
                        val visible = current.shelves.filter { shelf ->
                            shelf.items.isNotEmpty() || shelf.series.isNotEmpty() ||
                                (shelf.authors.isNotEmpty() && onOpenAuthor != null)
                        }
                        current.notice?.let { notice ->
                            item(key = "notice") {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (current.fromCache) {
                                        Text(
                                            text = OFFLINE_NOTE,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    ErrorBanner(message = notice, onRetry = { reloadKey++ })
                                }
                            }
                        }
                        if (visible.isEmpty() && completedDownloads.isEmpty()) {
                            item(key = "empty") {
                                EmptyState(
                                    icon = Icons.Rounded.Headphones,
                                    title = "Nothing on your shelves yet",
                                    message = "Books and episodes you start will show up here.",
                                    actionLabel = "Open library",
                                    onAction = onOpenLibrary,
                                )
                            }
                        }
                        items(visible, key = { it.id }) { shelf ->
                            ShelfSection(
                                shelf = shelf,
                                baseUrl = baseUrl,
                                authHeaders = authHeaders,
                                progress = progress,
                                downloadedItemIds = downloadedItemIds,
                                onOpenItem = onOpenItem,
                                onOpenSeries = onOpenSeries,
                                onOpenAuthor = onOpenAuthor,
                                onPlay = { itemId, episodeId -> container.playerController.playItem(itemId, episodeId) },
                                onRemove = { item -> removeFromContinueListening(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Loads the shelves from the server, or from the last saved copy when that fails. */
private suspend fun loadHomeState(container: AppContainer, accountId: String?, libraryId: String): HomeState =
    withContext(Dispatchers.IO) {
        val cacheKey = accountId?.let { shelfCacheKey(it, libraryId) }
        callCatching { container.apiClient().getPersonalized(libraryId) }.fold(
            onSuccess = { raw ->
                if (cacheKey != null) container.cacheStore.saveJson(cacheKey, encodeShelvesForCache(raw))
                HomeState.Ready(raw.mapNotNull(::homeShelfFrom))
            },
            onFailure = { error ->
                val message = friendlyError(error, "Could not load the home shelves")
                val saved = cacheKey
                    ?.let { decodeShelvesFromCache(container.cacheStore.loadJson(it)) }
                    .orEmpty()
                    .mapNotNull(::homeShelfFrom)
                if (saved.isEmpty()) {
                    HomeState.Failed(message)
                } else {
                    HomeState.Ready(saved, notice = message, fromCache = isOfflineFailure(error))
                }
            },
        )
    }

@Composable
private fun ShelfSection(
    shelf: HomeShelf,
    baseUrl: String,
    authHeaders: Map<String, String>,
    progress: List<AbsMediaProgress>,
    downloadedItemIds: Set<String>,
    onOpenItem: (String) -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenAuthor: ((String, String) -> Unit)?,
    onPlay: (String, String?) -> Unit,
    onRemove: (AbsLibraryItem) -> Unit,
) {
    val itemsWithProgress = remember(shelf.items, progress) { withProgress(shelf.items, progress) }
    ShelfColumn(title = shelf.label) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shelf.series, key = { "series:${it.id.orEmpty()}" }) { series ->
                SeriesStackedCard(
                    name = series.name.orEmpty(),
                    bookCount = series.numBooks ?: series.books.size,
                    coverUrls = series.books.take(3).map { it.coverUrl(baseUrl) },
                    authHeaders = authHeaders,
                    modifier = Modifier.width(CARD_WIDTH_DP.dp),
                    onClick = { onOpenSeries(series.id.orEmpty(), series.name.orEmpty()) },
                )
            }
            items(itemsWithProgress, key = { itemKey(shelf.id, it) }) { item ->
                val episode = item.recentEpisode
                val isEpisode = shelf.type == "episode" || episode != null
                val title = item.displayTitle.orEmpty()
                val targetId = item.id
                val playable = targetId != null && showsPlayButton(shelf.id, shelf.type)
                val removable = shelf.id == CONTINUE_SHELF
                MediaGridCard(
                    title = title,
                    subtitle = item.displayAuthor.orEmpty(),
                    coverUrl = item.coverUrl(baseUrl),
                    authHeaders = authHeaders,
                    progress = item.userMediaProgress?.progress?.toFloat(),
                    isFinished = item.userMediaProgress?.isFinished == true,
                    isDownloaded = targetId != null && targetId in downloadedItemIds,
                    isPodcast = item.isPodcast || isEpisode,
                    episodeTitle = episode?.title?.takeIf { it.isNotBlank() },
                    playLabel = if (playable) "Play ${episode?.title ?: title}" else null,
                    onPlay = if (playable && targetId != null) ({ onPlay(targetId, episode?.id) }) else null,
                    removeLabel = if (removable) "Remove $title from Continue listening" else null,
                    onRemove = if (removable) ({ onRemove(item) }) else null,
                    modifier = Modifier.width(CARD_WIDTH_DP.dp),
                    onClick = { targetId?.let(onOpenItem) },
                )
            }
            if (onOpenAuthor != null) {
                items(shelf.authors, key = { "author:${it.id.orEmpty()}" }) { author ->
                    AuthorShelfCard(
                        author = author,
                        baseUrl = baseUrl,
                        authHeaders = authHeaders,
                        modifier = Modifier.width(CARD_WIDTH_DP.dp),
                        onClick = { onOpenAuthor(author.id.orEmpty(), author.name.orEmpty()) },
                    )
                }
            }
        }
    }
}

private fun itemKey(shelfId: String, item: AbsLibraryItem): String {
    val episodeId = item.recentEpisode?.id
    return if (episodeId != null) "$shelfId:${item.id}:$episodeId" else "$shelfId:${item.id}"
}

/** Library picker for the top bar. It only opens when there is more than one library. */
@Composable
internal fun LibrarySwitcher(
    libraries: List<AbsLibrary>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = libraries.firstOrNull { it.id == selectedId }
    val label = selected?.name ?: "Libraries"
    val canPick = libraries.size > 1
    Box(modifier) {
        TextButton(
            onClick = { expanded = true },
            enabled = canPick,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (canPick) {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = "Choose library. Current: $label",
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            libraries.forEach { library ->
                val isSelected = library.id == selectedId
                val checkIcon: (@Composable () -> Unit)? = if (isSelected) {
                    { Icon(Icons.Filled.Check, contentDescription = null) }
                } else {
                    null
                }
                DropdownMenuItem(
                    text = { Text(library.name.orEmpty()) },
                    leadingIcon = checkIcon,
                    onClick = {
                        expanded = false
                        library.id?.let(onSelect)
                    },
                )
            }
        }
    }
}

@Composable
private fun ShelfColumn(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = title,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        content()
    }
}

@Composable
private fun DownloadedCard(entry: DownloadEntry, progress: AbsMediaProgress?, onClick: () -> Unit) {
    MediaGridCard(
        title = entry.title,
        subtitle = entry.author,
        coverUrl = entry.coverUrl,
        localCoverPath = entry.localCoverPath,
        progress = progress?.progress?.toFloat(),
        isFinished = progress?.isFinished == true,
        isDownloaded = true,
        modifier = Modifier.width(CARD_WIDTH_DP.dp),
        onClick = onClick,
    )
}

@Composable
private fun AuthorShelfCard(
    author: AbsAuthor,
    baseUrl: String,
    authHeaders: Map<String, String>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val name = author.name?.takeIf { it.isNotBlank() } ?: "Unknown author"
    val countText = author.numBooks?.let { "$it books" }
    val spoken = listOfNotNull(name, countText).joinToString(", ")
    Column(
        modifier = modifier
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                val imageUrl = author.imageUrl(baseUrl)
                if (imageUrl != null) {
                    CoverImage(
                        coverUrl = imageUrl,
                        authHeaders = authHeaders,
                        contentDescription = null,
                        modifier = Modifier.width(96.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(48.dp),
                    )
                }
            }
        }
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (countText != null) {
            Text(
                countText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
