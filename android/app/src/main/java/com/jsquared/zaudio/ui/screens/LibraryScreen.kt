package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.coverUrl
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.api.durationSeconds
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.MediaGridCard
import com.jsquared.zaudio.ui.components.MediaListRow
import com.jsquared.zaudio.data.api.LibraryItemsResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PAGE_SIZE = 50
private const val PREFETCH_DISTANCE = 12

/** Sort keys understood by the Audiobookshelf items endpoint. */
private enum class LibrarySort(val label: String, val apiKey: String, val desc: Boolean) {
    TITLE("Title", "media.metadata.title", false),
    AUTHOR("Author", "media.metadata.authorName", false),
    RECENTLY_ADDED("Recently added", "addedAt", true),
    LENGTH("Length", "media.duration", true),
}

private enum class LibraryFilter(val label: String, val progressValue: String?) {
    ALL("All", null),
    IN_PROGRESS("In progress", "in-progress"),
    NOT_STARTED("Not started", "not-started"),
    FINISHED("Finished", "finished"),
    ;

    /** Audiobookshelf filter syntax: `progress.<base64 value>`. */
    fun apiValue(): String? =
        progressValue?.let { "progress." + java.util.Base64.getEncoder().encodeToString(it.toByteArray()) }
}

/** True when the server has more items after the page that starts at [offset]. */
private fun hasMorePages(loadedCount: Int, page: LibraryItemsResponse): Boolean {
    if (page.results.isEmpty()) return false
    val total = page.total
    if (total != null) return loadedCount < total
    val limit = page.limit ?: PAGE_SIZE
    return page.results.size >= limit
}

private sealed interface LibraryPageState {
    data object Loading : LibraryPageState

    data class Error(val message: String) : LibraryPageState

    data object Ready : LibraryPageState
}

/**
 * Library tab: paged grid or list, filter and sort chips, search and download badges.
 * Grid or list choice persists in settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
    onOpenSearch: () -> Unit,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val libraries by container.libraries.collectAsStateWithLifecycle()
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()

    val account = (authState as? AuthState.SignedIn)?.account
    val libraryId = account?.activeLibraryId ?: libraries.firstOrNull()?.id
    val baseUrl = account?.baseUrl.orEmpty()
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloadedItemIds = remember(downloads) {
        downloads.values.filter { it.status == DownloadStatus.COMPLETED }.map { it.itemId }.toSet()
    }

    var sort by remember(libraryId) { mutableStateOf(LibrarySort.TITLE) }
    var filter by remember(libraryId) { mutableStateOf(LibraryFilter.ALL) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var libraryItems by remember(libraryId, sort, filter) { mutableStateOf<List<AbsLibraryItem>>(emptyList()) }
    var hasMore by remember(libraryId, sort, filter) { mutableStateOf(true) }
    var pageState by remember(libraryId, sort, filter) { mutableStateOf<LibraryPageState>(LibraryPageState.Loading) }
    var loadingMore by remember(libraryId, sort, filter) { mutableStateOf(false) }
    var reloadKey by remember(libraryId, sort, filter) { mutableStateOf(0) }

    val gridView = settings.gridView
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    suspend fun fetchPage(itemOffset: Int): Result<LibraryItemsResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val pageNumber = itemOffset / PAGE_SIZE
            container.apiClient().getLibraryItems(
                libraryId = checkNotNull(libraryId) { "No library selected" },
                limit = PAGE_SIZE,
                page = pageNumber,
                sort = sort.apiKey,
                desc = sort.desc,
                filter = filter.apiValue(),
            )
        }
    }

    // First page. Reloads when the library, sort, filter, or reloadKey changes.
    LaunchedEffect(libraryId, sort, filter, reloadKey) {
        if (libraryId == null) return@LaunchedEffect
        pageState = LibraryPageState.Loading
        fetchPage(0)
            .onSuccess { page ->
                libraryItems = page.results
                hasMore = hasMorePages(loadedCount = page.results.size, page = page)
                pageState = LibraryPageState.Ready
            }
            .onFailure { pageState = LibraryPageState.Error(it.message ?: "Could not load the library") }
    }

    fun loadMore() {
        if (loadingMore || !hasMore || pageState !is LibraryPageState.Ready) return
        loadingMore = true
        val offset = libraryItems.size
        scope.launch {
            fetchPage(offset)
                .onSuccess { page ->
                    val known = libraryItems.mapTo(HashSet()) { it.id }
                    val merged = libraryItems + page.results.filter { it.id !in known }
                    libraryItems = merged
                    hasMore = hasMorePages(loadedCount = merged.size, page = page)
                }
                .onFailure { pageState = LibraryPageState.Error(it.message ?: "Could not load more items") }
            loadingMore = false
        }
    }

    // Prefetch the next page when the user nears the end of the visible list.
    val nearEnd by remember {
        derivedStateOf {
            val lastVisible =
                if (gridView) {
                    gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                } else {
                    listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                }
            val totalCount =
                if (gridView) {
                    gridState.layoutInfo.totalItemsCount
                } else {
                    listState.layoutInfo.totalItemsCount
                }
            totalCount > 0 && lastVisible >= totalCount - PREFETCH_DISTANCE
        }
    }
    LaunchedEffect(nearEnd, libraryItems.size) {
        if (nearEnd) loadMore()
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
                    IconButton(onClick = { container.settingsStore.update { it.copy(gridView = !it.gridView) } }) {
                        Icon(
                            imageVector = if (gridView) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                            contentDescription = if (gridView) "Show as list" else "Show as grid",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "sort") {
                    Box {
                        FilterChip(
                            selected = false,
                            onClick = { sortMenuOpen = true },
                            label = { Text("Sort: ${sort.label}") },
                            leadingIcon = { Icon(Icons.Rounded.Sort, contentDescription = null) },
                        )
                        DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                            LibrarySort.entries.forEach { option ->
                                val checkIcon: (@Composable () -> Unit)? = if (option == sort) {
                                    { Icon(Icons.Filled.Check, contentDescription = null) }
                                } else {
                                    null
                                }
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    leadingIcon = checkIcon,
                                    onClick = {
                                        sortMenuOpen = false
                                        sort = option
                                    },
                                )
                            }
                        }
                    }
                }
                items(LibraryFilter.entries, key = { it.name }) { option ->
                    FilterChip(
                        selected = option == filter,
                        onClick = { filter = option },
                        label = { Text(option.label) },
                    )
                }
            }

            when (val state = pageState) {
                LibraryPageState.Loading -> LoadingView(modifier = Modifier.fillMaxSize(), message = "Loading library")
                is LibraryPageState.Error -> ErrorBanner(
                    message = state.message,
                    modifier = Modifier.padding(16.dp),
                    onRetry = { reloadKey++ },
                )
                LibraryPageState.Ready -> if (libraryItems.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.Search,
                        title = "No items",
                        message = if (filter == LibraryFilter.ALL) {
                            "This library has no items yet."
                        } else {
                            "Nothing matches this filter."
                        },
                    )
                } else if (gridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 150.dp),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(libraryItems, key = { it.id.orEmpty() }) { item ->
                            MediaGridCard(
                                title = item.displayTitle.orEmpty(),
                                subtitle = item.displayAuthor.orEmpty(),
                                coverUrl = item.coverUrl(baseUrl),
                                authHeaders = authHeaders,
                                progress = item.userMediaProgress?.progress?.toFloat(),
                                isFinished = item.userMediaProgress?.isFinished == true,
                                isDownloaded = item.id?.let { it in downloadedItemIds } == true,
                                isPodcast = item.isPodcast,
                                onClick = { item.id?.let(onOpenItem) },
                            )
                        }
                        if (loadingMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) { LoadingMoreRow() }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(libraryItems, key = { it.id.orEmpty() }) { item ->
                            MediaListRow(
                                title = item.displayTitle.orEmpty(),
                                subtitle = item.displayAuthor.orEmpty(),
                                meta = formatDurationMs(item.durationSeconds * 1000L),
                                coverUrl = item.coverUrl(baseUrl),
                                authHeaders = authHeaders,
                                progress = item.userMediaProgress?.progress?.toFloat(),
                                isFinished = item.userMediaProgress?.isFinished == true,
                                isDownloaded = item.id?.let { it in downloadedItemIds } == true,
                                onClick = { item.id?.let(onOpenItem) },
                            )
                        }
                        if (loadingMore) {
                            item { LoadingMoreRow() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingMoreRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.padding(4.dp))
    }
}
