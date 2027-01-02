package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsJson
import com.jsquared.zaudio.data.api.AbsLibrary
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsSeries
import com.jsquared.zaudio.data.api.coverUrl
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.MediaGridCard
import com.jsquared.zaudio.ui.components.SectionHeader
import com.jsquared.zaudio.ui.components.SeriesStackedCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One personalized shelf, already decoded from the server payload. */
private data class HomeShelfData(
    val id: String,
    val label: String,
    val items: List<AbsLibraryItem>,
    val series: List<AbsSeries>,
)

private sealed interface HomeShelvesState {
    data object Loading : HomeShelvesState

    data class Error(val message: String) : HomeShelvesState

    data class Ready(val shelves: List<HomeShelfData>) : HomeShelvesState
}

private const val CARD_WIDTH_DP = 150

/**
 * Home tab: library switcher, search, pull-to-refresh, personalized shelves and the
 * downloaded shelf (which works offline).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val libraries by container.libraries.collectAsStateWithLifecycle()
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()

    val account = (authState as? AuthState.SignedIn)?.account
    val libraryId = account?.activeLibraryId ?: libraries.firstOrNull()?.id
    val baseUrl = account?.baseUrl.orEmpty()
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }

    val offline = remember(downloads) {
        downloads.values
            .filter { it.status == DownloadStatus.COMPLETED }
            .sortedByDescending { it.createdAtMs }
    }
    val downloadedItemIds = remember(downloads) {
        downloads.values.filter { it.status == DownloadStatus.COMPLETED }.map { it.itemId }.toSet()
    }

    var state by remember(libraryId) { mutableStateOf<HomeShelvesState>(HomeShelvesState.Loading) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(libraryId, reloadKey) {
        val id = libraryId ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            runCatching { loadShelves(container, id) }
        }
        result
            .onSuccess { state = HomeShelvesState.Ready(it) }
            .onFailure { error ->
                // Keep shelves on screen when a refresh fails; show the error only when there is nothing.
                if (state !is HomeShelvesState.Ready) {
                    state = HomeShelvesState.Error(error.message ?: "Could not load the home shelves")
                }
            }
        refreshing = false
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
                        Icon(Icons.Filled.Search, contentDescription = "Search")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                reloadKey++
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (offline.isNotEmpty()) {
                    item(key = "shelf-downloaded") {
                        ShelfColumn(title = "Downloaded") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(offline, key = { it.id }) { entry ->
                                    DownloadedCard(entry, container)
                                }
                            }
                        }
                    }
                }

                when (val current = state) {
                    HomeShelvesState.Loading -> item(key = "loading") {
                        LoadingView(message = "Loading your shelves")
                    }

                    is HomeShelvesState.Error -> item(key = "error") {
                        ErrorBanner(
                            message = current.message,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            onRetry = { reloadKey++ },
                        )
                    }

                    is HomeShelvesState.Ready -> {
                        if (current.shelves.isEmpty() && offline.isEmpty()) {
                            item(key = "empty") {
                                EmptyState(
                                    icon = Icons.Rounded.Headphones,
                                    title = "Nothing here yet",
                                    message = "Shelves appear once your server has listening activity.",
                                    actionLabel = "Browse library",
                                    onAction = onOpenLibrary,
                                )
                            }
                        }
                        items(current.shelves, key = { it.id }) { shelf ->
                            ShelfColumn(title = shelf.label) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(shelf.series, key = { it.id.orEmpty() }) { series ->
                                        SeriesStackedCard(
                                            name = series.name.orEmpty(),
                                            bookCount = series.numBooks ?: series.books.size,
                                            coverUrls = series.books.take(3).map { it.coverUrl(baseUrl) },
                                            authHeaders = authHeaders,
                                            modifier = Modifier.width(CARD_WIDTH_DP.dp),
                                            onClick = { onOpenSeries(series.id.orEmpty(), series.name.orEmpty()) },
                                        )
                                    }
                                    items(shelf.items, key = { it.id.orEmpty() }) { item ->
                                        MediaGridCard(
                                            title = item.displayTitle.orEmpty(),
                                            subtitle = item.displayAuthor.orEmpty(),
                                            coverUrl = item.coverUrl(baseUrl),
                                            authHeaders = authHeaders,
                                            progress = item.userMediaProgress?.progress?.toFloat(),
                                            isFinished = item.userMediaProgress?.isFinished == true,
                                            isDownloaded = item.id?.let { it in downloadedItemIds } == true,
                                            isPodcast = item.isPodcast,
                                            modifier = Modifier.width(CARD_WIDTH_DP.dp),
                                            onClick = { item.id?.let(onOpenItem) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Library picker for the top bars of Home and Library. */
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
    Box(modifier) {
        TextButton(
            onClick = { expanded = true },
            enabled = libraries.isNotEmpty(),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = "Choose library. Current: $label",
            )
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
private fun DownloadedCard(entry: DownloadEntry, container: AppContainer) {
    MediaGridCard(
        title = entry.title,
        subtitle = entry.author,
        coverUrl = entry.coverUrl,
        localCoverPath = entry.localCoverPath,
        isDownloaded = true,
        modifier = Modifier.width(CARD_WIDTH_DP.dp),
        // Offline, the detail page cannot load from the server, so play directly.
        onClick = { container.playerController.playItem(entry.itemId, entry.episodeId) },
    )
}

/** Decodes the personalized payload. Entries that fail to decode are skipped, not fatal. */
private suspend fun loadShelves(container: AppContainer, libraryId: String): List<HomeShelfData> {
    val raw = container.apiClient().getPersonalized(libraryId)
    return raw.mapNotNull { shelf ->
        val id = shelf.id ?: return@mapNotNull null
        val label = shelf.label ?: shelf.labelStringKey ?: return@mapNotNull null
        when (shelf.type) {
            "book", "podcast" -> {
                val items = shelf.entities.mapNotNull { element ->
                    runCatching {
                        AbsJson.decodeFromJsonElement(AbsLibraryItem.serializer(), element)
                    }.getOrNull()
                }
                if (items.isEmpty()) null else HomeShelfData(id, label, items, emptyList())
            }
            "series" -> {
                val series = shelf.entities.mapNotNull { element ->
                    runCatching { AbsJson.decodeFromJsonElement(AbsSeries.serializer(), element) }.getOrNull()
                }
                if (series.isEmpty()) null else HomeShelfData(id, label, emptyList(), series)
            }
            else -> null
        }
    }
}
