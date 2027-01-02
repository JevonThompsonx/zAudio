package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.rememberKept
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsSeries
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.SeriesStackedCard
import kotlinx.coroutines.CancellationException

private const val SERIES_PAGE_SIZE = 100
private const val SERIES_MAX_PAGES = 200

/** Loads every series in the library, one page at a time, until the server's total is reached. */
internal suspend fun fetchAllSeries(api: AbsApiClient, libraryId: String): List<AbsSeries> {
    val all = mutableListOf<AbsSeries>()
    var page = 0
    while (page < SERIES_MAX_PAGES) {
        val response = api.getSeries(
            libraryId = libraryId,
            limit = SERIES_PAGE_SIZE,
            page = page,
            sort = "name",
            desc = false,
        )
        all += response.results
        val total = response.total
        if (response.results.isEmpty() || total == null || all.size >= total) break
        page++
    }
    return all
}

/** Series tab: a grid of stacked series covers. */
@Composable
fun SeriesScreen(
    container: AppContainer,
    onOpenSeries: (String, String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var series by container.screens.rememberKept("series/$libraryId") { emptyList<AbsSeries>() }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(libraryId, reloadKey) {
        if (libraryId == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            series = fetchAllSeries(api, libraryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load series."
        } finally {
            loading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = "Series", onBack = null) {
            IconButton(onClick = { reloadKey += 1 }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload series")
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                libraryId == null -> EmptyState(
                    icon = Icons.Rounded.AutoStories,
                    title = "No library selected",
                    message = "Pick a library to see its series.",
                )
                loading && series.isEmpty() -> LoadingView()
                series.isEmpty() && error == null -> EmptyState(
                    icon = Icons.Rounded.AutoStories,
                    title = "No series yet",
                    message = "Series in this library show up here.",
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    modifier = Modifier.browseWidth().fillMaxHeight(),
                    contentPadding = browseContentPadding(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    error?.let { message ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ErrorBanner(message = message, onRetry = { reloadKey += 1 })
                        }
                    }
                    items(series, key = { it.id ?: it.name.orEmpty() }) { entry ->
                        SeriesStackedCard(
                            name = entry.name?.takeIf { it.isNotBlank() } ?: "Series",
                            bookCount = entry.numBooks ?: entry.books.size,
                            coverUrls = entry.books.take(4).map { coverUrlFor(it, baseUrl) },
                            authHeaders = authHeaders,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenSeries(entry.id.orEmpty(), entry.name.orEmpty()) },
                        )
                    }
                }
            }
        }
    }
}

/** One series: its description, a play button and the books in series order with progress. */
@Composable
fun SeriesDetailScreen(
    container: AppContainer,
    seriesId: String,
    seriesName: String,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()
    val me by container.user.collectAsStateWithLifecycle()
    val completedIds = remember(downloads) {
        downloads.values
            .filter { it.status == DownloadStatus.COMPLETED && it.episodeId == null }
            .map { it.itemId }
            .toSet()
    }

    var reloadKey by remember { mutableIntStateOf(0) }
    var detail by container.screens.rememberKept<AbsSeries?>("series-detail/$seriesId") { null }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(seriesId, reloadKey) {
        loading = true
        error = null
        try {
            val base = api.getSeriesDetail(seriesId)
            val libraryId = base.libraryId ?: container.activeLibraryId()
            val books = if (libraryId != null) {
                val all = mutableListOf<AbsLibraryItem>()
                var page = 0
                while (page < SERIES_MAX_PAGES) {
                    val resp = api.getSeriesItems(libraryId, seriesId, page = page, limit = SERIES_PAGE_SIZE)
                    all += resp.results
                    val total = resp.total
                    if (resp.results.isEmpty() || (total != null && all.size >= total) || resp.results.size < SERIES_PAGE_SIZE) break
                    page++
                }
                all
            } else {
                base.books
            }
            detail = base.copy(books = books)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load this series."
        } finally {
            loading = false
        }
    }

    val current = detail
    val books: List<AbsLibraryItem> = remember(current, me, seriesId) {
        val withSequence = withSeriesSequence(current?.books.orEmpty(), seriesId)
        sortSeriesBooks(withUserProgress(withSequence, me?.mediaProgress.orEmpty()), seriesId)
    }
    val playTarget = remember(books, seriesId) { firstUnfinishedSeriesBook(books, seriesId) }
    val allFinished = playTarget?.isBookFinished() == true
    val description = htmlToPlainText(current?.description)

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = current?.name?.takeIf { it.isNotBlank() } ?: seriesName, onBack = onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                current == null && loading -> LoadingView()
                current == null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(
                        message = error ?: "Could not load this series.",
                        onRetry = { reloadKey += 1 },
                    )
                }
                else -> LazyColumn(
                    modifier = Modifier.browseWidth().fillMaxHeight(),
                    contentPadding = browseContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "header") {
                        Panel(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "${books.size} ${if (books.size == 1) "book" else "books"}",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            if (description.isNotEmpty()) {
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 6,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            if (playTarget != null) {
                                Button(
                                    onClick = { container.playerController.playItem(playTarget.id.orEmpty(), null) },
                                    modifier = Modifier.padding(top = 10.dp).heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Text(
                                        text = if (allFinished) "Play from start" else "Play next",
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (books.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Rounded.AutoStories,
                                title = "No books in this series",
                                message = "Books added to the series appear here.",
                            )
                        }
                    }
                    listItems(books, key = { it.id ?: it.hashCode().toString() }) { book ->
                        BrowseBookRow(
                            item = book,
                            baseUrl = baseUrl,
                            authHeaders = authHeaders,
                            localCoverPath = book.id?.let { container.downloadManager.getLocalCoverPath(it) },
                            isDownloaded = book.id != null && book.id in completedIds,
                            onOpen = { book.id?.let(onOpenItem) },
                        )
                    }
                }
            }
        }
    }
}
