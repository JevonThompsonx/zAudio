package com.jsquared.zaudio.ui.screens

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.jsquared.zaudio.ui.rememberKept
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.LibraryItemsResponse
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** A list kept longer than this is loaded again when it is opened. */
private const val LIBRARY_KEPT_MS = 30 * 60 * 1000L

/** What the list shows. A new query gets a new [ListUi], so old pages can never mix in. */
private data class LibraryQuery(
    val libraryId: String?,
    val sort: LibrarySort,
    val desc: Boolean,
    val filter: FilterChoice,
)

/** Whether a page should load now, and which one. Compared by value so each change is seen once. */
private data class PageTrigger(val wanted: Boolean, val page: Int)

private data class ListUi(
    val pages: LibraryPages = LibraryPages(),
    val loaded: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val loadedAtMs: Long = 0L,
)

/**
 * Library tab: paged grid or list, sort in both directions, filter by progress, genre, author,
 * series, narrator, tag, language or publisher. Sort, filter and grid/list are remembered.
 * [initialFilterGroup] and [initialFilterValue] open the library with one filter, for a search
 * row or a tag; that filter is not remembered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onBack: (() -> Unit)? = null,
    initialFilterGroup: String? = null,
    initialFilterValue: String? = null,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val libraries by container.libraries.collectAsStateWithLifecycle()
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()
    val user by container.user.collectAsStateWithLifecycle()

    val account = (authState as? AuthState.SignedIn)?.account
    val libraryId = account?.activeLibraryId ?: libraries.firstOrNull()?.id
    val baseUrl = account?.baseUrl.orEmpty()
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloadedItemIds = remember(downloads) {
        downloads.values.filter { it.status == DownloadStatus.COMPLETED }.mapTo(HashSet()) { it.itemId }
    }

    val sort = librarySortFromName(settings.librarySort)
    val desc = sort.effectiveDesc(settings.librarySortDesc)
    val routeFilter = if (initialFilterGroup != null || initialFilterValue != null) {
        filterChoiceFrom(initialFilterGroup, initialFilterValue)
    } else {
        null
    }
    var transientFilter by remember(initialFilterGroup, initialFilterValue) { mutableStateOf(routeFilter) }
    val savedFilter = filterChoiceFrom(settings.libraryFilterGroup, settings.libraryFilterValue)
    val filter = transientFilter ?: savedFilter

    val query = LibraryQuery(libraryId, sort, desc, filter)
    var reloadKey by remember { mutableIntStateOf(0) }
    var list by container.screens.rememberKept("library/$query") { ListUi() }
    var handledReload by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var filterSheetOpen by remember { mutableStateOf(false) }
    var filterGroups by remember(libraryId) { mutableStateOf<List<FilterGroup>>(emptyList()) }
    var filterError by remember(libraryId) { mutableStateOf<String?>(null) }
    var filterReloadKey by remember { mutableIntStateOf(0) }

    val gridView = settings.gridView
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()

    // Filter choices: progress is built in; the rest comes from the server's filter data.
    val allGroups = listOf(progressFilterGroup()) + filterGroups
    val filterLabel = allGroups
        .flatMap { it.options }
        .firstOrNull { it.group == filter.group && it.value == filter.value }
        ?.label
        ?: filter.value

    LaunchedEffect(libraryId, filterReloadKey) {
        val id = libraryId ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            callCatching { container.apiClient().getLibraryFilterData(id) }
        }
        result
            .onSuccess { json ->
                filterGroups = parseFilterData(json as? JsonObject)
                filterError = null
            }
            .onFailure { error ->
                filterError = friendlyError(error, "Could not load the filters")
            }
    }

    // First page of the current query. Runs again when the query or reloadKey changes.
    LaunchedEffect(query, reloadKey) {
        val id = query.libraryId ?: return@LaunchedEffect
        // Coming back from a book: the pages are still here, and so is the place in the list.
        val fresh = System.currentTimeMillis() - list.loadedAtMs < LIBRARY_KEPT_MS
        if (list.loaded && fresh && handledReload == reloadKey) return@LaunchedEffect
        handledReload = reloadKey
        // Not scrollToItem: it waits for a list that is only drawn once this has loaded.
        gridState.requestScrollToItem(0)
        listState.requestScrollToItem(0)
        val result = withContext(Dispatchers.IO) {
            callCatching { fetchPage(container, id, query, page = 0) }
        }
        list = result.fold(
            onSuccess = { response ->
                ListUi(LibraryPages().withPage(response, 0), loaded = true, loadedAtMs = System.currentTimeMillis())
            },
            onFailure = { error ->
                ListUi(error = friendlyError(error, "Could not load the library"))
            },
        )
        refreshing = false
    }

    val nearEnd by remember(gridView) {
        derivedStateOf {
            if (gridView) {
                isNearEnd(gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index, gridState.layoutInfo.totalItemsCount)
            } else {
                isNearEnd(listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index, listState.layoutInfo.totalItemsCount)
            }
        }
    }

    // Next pages load while the list is near its end. The loader is a collector, not a keyed effect,
    // so scrolling away never cancels a page that is already on its way.
    LaunchedEffect(query, reloadKey) {
        val id = query.libraryId ?: return@LaunchedEffect
        snapshotFlow {
            val ui = list
            PageTrigger(
                wanted = shouldLoadNextPage(
                    nearEnd = nearEnd,
                    loaded = ui.loaded,
                    pages = ui.pages,
                    loadingMore = ui.loadingMore,
                    failed = ui.error != null,
                ),
                page = ui.pages.nextPage,
            )
        }
            .distinctUntilChanged()
            .collect { trigger ->
                if (!trigger.wanted) return@collect
                val page = trigger.page
                list = list.copy(loadingMore = true)
                val result = withContext(Dispatchers.IO) {
                    callCatching { fetchPage(container, id, query, page = page) }
                }
                list = result.fold(
                    onSuccess = { response -> list.copy(pages = list.pages.withPage(response, page), loadingMore = false) },
                    onFailure = { error ->
                        list.copy(loadingMore = false, error = friendlyError(error, "Could not load more items"))
                    },
                )
            }
    }

    val mediaProgress = user?.mediaProgress.orEmpty()
    val shownItems = remember(list.pages.items, mediaProgress) { withProgress(list.pages.items, mediaProgress) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                title = {
                    if (onBack != null) {
                        Text(filterLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        LibrarySwitcher(
                            libraries = libraries,
                            selectedId = libraryId,
                            onSelect = { container.selectLibrary(it) },
                        )
                    }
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
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    leadingIcon = checkFor(option == sort),
                                    onClick = {
                                        sortMenuOpen = false
                                        container.settingsStore.update {
                                            it.copy(librarySort = option.name, librarySortDesc = null)
                                        }
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Ascending") },
                                leadingIcon = checkFor(!desc),
                                onClick = {
                                    sortMenuOpen = false
                                    container.settingsStore.update { it.copy(librarySortDesc = false) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Descending") },
                                leadingIcon = checkFor(desc),
                                onClick = {
                                    sortMenuOpen = false
                                    container.settingsStore.update { it.copy(librarySortDesc = true) }
                                },
                            )
                        }
                    }
                }
                item(key = "filter") {
                    FilterChip(
                        selected = !filter.isAll,
                        onClick = { filterSheetOpen = true },
                        label = { Text(if (filter.isAll) "Filter: All" else "Filter: $filterLabel") },
                        leadingIcon = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
                    )
                }
            }

            if (list.loaded) {
                Text(
                    text = libraryCountLabel(shownItems.size, list.pages.total),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    refreshing = true
                    reloadKey++
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    list.error != null && list.pages.items.isEmpty() -> ErrorBanner(
                        message = list.error.orEmpty(),
                        modifier = Modifier.padding(16.dp),
                        onRetry = { reloadKey++ },
                    )

                    !list.loaded -> LoadingView(modifier = Modifier.fillMaxSize(), message = "Loading library")

                    shownItems.isEmpty() -> EmptyState(
                        icon = Icons.Filled.Search,
                        title = "No items",
                        message = if (filter.isAll) {
                            "This library has no items yet."
                        } else {
                            "Nothing matches this filter."
                        },
                    )

                    gridView -> LibraryGrid(
                        shown = shownItems,
                        state = gridState,
                        baseUrl = baseUrl,
                        authHeaders = authHeaders,
                        downloadedItemIds = downloadedItemIds,
                        footer = list.footer(onRetry = { list = list.copy(error = null) }),
                        onOpenItem = onOpenItem,
                    )

                    else -> LibraryList(
                        shown = shownItems,
                        state = listState,
                        baseUrl = baseUrl,
                        authHeaders = authHeaders,
                        downloadedItemIds = downloadedItemIds,
                        footer = list.footer(onRetry = { list = list.copy(error = null) }),
                        onOpenItem = onOpenItem,
                    )
                }
            }
        }
    }

    if (filterSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { filterSheetOpen = false },
            sheetState = sheetState,
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                item(key = "sheet-title") {
                    Text(
                        text = "Filter library",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                filterError?.let { message ->
                    item(key = "sheet-error") {
                        ErrorBanner(
                            message = message,
                            onRetry = { filterReloadKey++ },
                        )
                    }
                }
                allGroups.forEach { group ->
                    item(key = "group-${group.group}") {
                        Text(
                            text = group.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(group.options, key = { "${group.group}:${it.group}:${it.value}" }) { option ->
                        val selected = option.group == filter.group && option.value == filter.value ||
                            (option.group == "all" && filter.isAll)
                        FilterOptionRow(
                            label = option.label,
                            selected = selected,
                            onSelect = {
                                filterSheetOpen = false
                                // A list opened from a search row keeps its filter to itself.
                                if (onBack != null) {
                                    transientFilter = FilterChoice(option.group, option.value)
                                    return@FilterOptionRow
                                }
                                container.settingsStore.update {
                                    it.copy(
                                        libraryFilterGroup = option.group,
                                        libraryFilterValue = option.value,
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

/** Footer of the list: a spinner while the next page loads, or a retry when it failed. */
private fun ListUi.footer(onRetry: () -> Unit): (@Composable () -> Unit)? {
    val message = error
    return when {
        message != null && pages.items.isNotEmpty() -> {
            {
                ErrorBanner(message = message, modifier = Modifier.padding(16.dp), onRetry = onRetry)
            }
        }
        loadingMore -> {
            { LoadingMoreRow() }
        }
        else -> null
    }
}

private suspend fun fetchPage(
    container: AppContainer,
    libraryId: String,
    query: LibraryQuery,
    page: Int,
): LibraryItemsResponse =
    container.apiClient().getLibraryItems(
        libraryId = libraryId,
        limit = LIBRARY_PAGE_SIZE,
        page = page,
        sort = query.sort.apiKey,
        desc = query.desc,
        filter = FilterOption(query.filter.group, query.filter.value, label = "").apiFilter(),
    )

private fun checkFor(checked: Boolean): (@Composable () -> Unit)? =
    if (checked) {
        { Icon(Icons.Filled.Check, contentDescription = null) }
    } else {
        null
    }

@Composable
private fun FilterOptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text = label, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun LibraryGrid(
    shown: List<AbsLibraryItem>,
    state: LazyGridState,
    baseUrl: String,
    authHeaders: Map<String, String>,
    downloadedItemIds: Set<String>,
    footer: (@Composable () -> Unit)?,
    onOpenItem: (String) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(shown, key = { it.id ?: it.hashCode().toString() }) { item ->
            val id = item.id
            MediaGridCard(
                title = item.displayTitle.orEmpty(),
                subtitle = item.displayAuthor.orEmpty(),
                coverUrl = item.coverUrl(baseUrl),
                authHeaders = authHeaders,
                progress = item.userMediaProgress?.progress?.toFloat(),
                isFinished = item.userMediaProgress?.isFinished == true,
                isDownloaded = id != null && id in downloadedItemIds,
                isPodcast = item.isPodcast,
                onClick = { id?.let(onOpenItem) },
            )
        }
        footer?.let { content ->
            item(span = { GridItemSpan(maxLineSpan) }) { content() }
        }
    }
}

@Composable
private fun LibraryList(
    shown: List<AbsLibraryItem>,
    state: androidx.compose.foundation.lazy.LazyListState,
    baseUrl: String,
    authHeaders: Map<String, String>,
    downloadedItemIds: Set<String>,
    footer: (@Composable () -> Unit)?,
    onOpenItem: (String) -> Unit,
) {
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(shown, key = { it.id ?: it.hashCode().toString() }) { item ->
            val id = item.id
            MediaListRow(
                title = item.displayTitle.orEmpty(),
                subtitle = item.displayAuthor.orEmpty(),
                meta = formatDurationMs(item.durationSeconds * 1000L),
                coverUrl = item.coverUrl(baseUrl),
                authHeaders = authHeaders,
                progress = item.userMediaProgress?.progress?.toFloat(),
                isFinished = item.userMediaProgress?.isFinished == true,
                isDownloaded = id != null && id in downloadedItemIds,
                onClick = { id?.let(onOpenItem) },
            )
        }
        footer?.let { content -> item { content() } }
    }
}

@Composable
private fun LoadingMoreRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.padding(4.dp).size(24.dp))
    }
}
