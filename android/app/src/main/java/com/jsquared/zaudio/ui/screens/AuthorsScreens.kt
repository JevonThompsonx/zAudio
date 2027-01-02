package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.rememberKept
import androidx.compose.runtime.saveable.rememberSaveable
import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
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
import com.jsquared.zaudio.data.api.AbsAuthor
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.api.imageUrl
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.MediaListRow
import com.jsquared.zaudio.ui.components.Panel
import kotlinx.coroutines.CancellationException

private const val AUTHOR_BOOK_PAGE = 200

/**
 * Library filter for one author. ABS expects the author id base64-encoded. The URL-safe, unpadded
 * alphabet keeps '+', '/' and '=' out of the query string.
 */
private fun authorFilter(authorId: String): String {
    val encoded = Base64.encodeToString(
        authorId.toByteArray(Charsets.UTF_8),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
    )
    return "authors.$encoded"
}

/** Authors tab: every author in the active library, with a picture, book count and sort choice. */
@Composable
fun AuthorsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenAuthor: (String, String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var authors by container.screens.rememberKept("authors/$libraryId") { emptyList<AbsAuthor>() }
    var sort by rememberSaveable { mutableStateOf(AuthorSort.NAME) }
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
            authors = api.getAuthors(libraryId).authors
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load authors."
        } finally {
            loading = false
        }
    }

    val shown = remember(authors, sort) {
        when (sort) {
            AuthorSort.NAME -> sortAuthorsByName(authors)
            AuthorSort.COUNT -> sortAuthorsByCount(authors)
        }
    }

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = "Authors", onBack = onBack) {
            IconButton(onClick = { reloadKey += 1 }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload authors")
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                libraryId == null -> EmptyState(
                    icon = Icons.Rounded.Person,
                    title = "No library selected",
                    message = "Pick a library to see its authors.",
                )
                loading && authors.isEmpty() -> LoadingView()
                authors.isEmpty() && error != null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(message = error ?: "Could not load authors.", onRetry = { reloadKey += 1 })
                }
                authors.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.Person,
                    title = "No authors yet",
                    message = "Authors in this library show up here.",
                )
                else -> LazyColumn(
                    modifier = Modifier.browseWidth().fillMaxHeight(),
                    contentPadding = browseContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "sort") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AuthorSort.entries.forEach { option ->
                                FilterChip(
                                    selected = sort == option,
                                    onClick = { sort = option },
                                    label = { Text(option.label) },
                                )
                            }
                        }
                    }
                    error?.let { message ->
                        item(key = "error") {
                            ErrorBanner(message = message, onRetry = { reloadKey += 1 })
                        }
                    }
                    items(shown, key = { it.id ?: it.name.orEmpty() }) { author ->
                        MediaListRow(
                            title = author.name?.takeIf { it.isNotBlank() } ?: "Unknown author",
                            subtitle = author.lastFirst?.takeIf { it.isNotBlank() } ?: "Author",
                            meta = authorBookCountLabel(author.numBooks),
                            coverUrl = baseUrl?.let { author.imageUrl(it) },
                            authHeaders = authHeaders,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenAuthor(author.id.orEmpty(), author.name.orEmpty()) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * One author: picture, bio, the series and the books in the active library.
 * [onOpenSeries] is null when the app has no series screen to open; then the series are only listed.
 */
@Composable
fun AuthorDetailScreen(
    container: AppContainer,
    authorId: String,
    authorName: String,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenSeries: ((String, String) -> Unit)? = null,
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
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var author by container.screens.rememberKept<AbsAuthor?>("author/$authorId") { null }
    var books by container.screens.rememberKept("author-books/$authorId") { emptyList<AbsLibraryItem>() }
    var totalBooks by container.screens.rememberKept<Int?>("author-total/$authorId") { null }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(authorId, libraryId, reloadKey) {
        loading = true
        error = null
        try {
            val detail = api.getAuthor(authorId, include = "items,series", libraryId = libraryId)
            author = detail
            if (detail.libraryItems.isNotEmpty()) {
                books = detail.libraryItems
                totalBooks = detail.libraryItems.size
            } else if (libraryId != null) {
                val response = api.getLibraryItems(
                    libraryId = libraryId,
                    limit = AUTHOR_BOOK_PAGE,
                    page = 0,
                    sort = "media.metadata.title",
                    desc = false,
                    filter = authorFilter(authorId),
                )
                books = response.results
                totalBooks = response.total
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load this author."
        } finally {
            loading = false
        }
    }

    val current = author
    val bio = htmlToPlainText(current?.description)
    val shownBooks = remember(books, me) {
        withUserProgress(books, me?.mediaProgress.orEmpty())
            .sortedBy { it.displayTitle.orEmpty().lowercase() }
    }
    val name = current?.name?.takeIf { it.isNotBlank() } ?: authorName

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = name, onBack = onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                current == null && loading -> LoadingView()
                current == null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(message = error ?: "Could not load this author.", onRetry = { reloadKey += 1 })
                }
                else -> LazyColumn(
                    modifier = Modifier.browseWidth().fillMaxHeight(),
                    contentPadding = browseContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "header") {
                        Panel(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CoverImage(
                                    coverUrl = baseUrl?.let { current.imageUrl(it) },
                                    authHeaders = authHeaders,
                                    contentDescription = "Picture of $name",
                                    iconSize = 40.dp,
                                    modifier = Modifier.size(96.dp),
                                )
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.headlineSmall,
                                    modifier = Modifier.padding(start = 16.dp),
                                )
                            }
                            if (bio.isNotEmpty()) {
                                Text(
                                    text = bio,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 6,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                    }
                    error?.let { message ->
                        item(key = "error") {
                            ErrorBanner(message = message, onRetry = { reloadKey += 1 })
                        }
                    }
                    if (current.series.isNotEmpty()) {
                        item(key = "series-title") {
                            Text(text = "Series", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                        }
                        items(current.series, key = { it.id ?: it.name.orEmpty() }) { series ->
                            val seriesName = series.name?.takeIf { it.isNotBlank() } ?: "Series"
                            val seriesId = series.id
                            if (onOpenSeries != null && seriesId != null) {
                                Panel(modifier = Modifier.fillMaxWidth(), onClick = { onOpenSeries(seriesId, seriesName) }) {
                                    Text(text = seriesName, style = MaterialTheme.typography.titleSmall)
                                }
                            } else {
                                Panel(modifier = Modifier.fillMaxWidth()) {
                                    Text(text = seriesName, style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                    item(key = "books-title") {
                        Text(text = "Books", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                    }
                    when {
                        libraryId == null -> item(key = "no-library") {
                            EmptyState(
                                icon = Icons.Rounded.Person,
                                title = "No library selected",
                                message = "Pick a library to see this author's books.",
                            )
                        }
                        shownBooks.isEmpty() && !loading -> item(key = "no-books") {
                            EmptyState(
                                icon = Icons.Rounded.Person,
                                title = "No books here",
                                message = "This author has no books in the active library.",
                            )
                        }
                    }
                    items(shownBooks, key = { it.id ?: it.hashCode().toString() }) { book ->
                        BrowseBookRow(
                            item = book,
                            baseUrl = baseUrl,
                            authHeaders = authHeaders,
                            localCoverPath = book.id?.let { container.downloadManager.getLocalCoverPath(it) },
                            isDownloaded = book.id != null && book.id in completedIds,
                            onOpen = { book.id?.let(onOpenItem) },
                        )
                    }
                    val total = totalBooks
                    if (total != null && total > books.size) {
                        item(key = "truncated") {
                            Text(
                                text = "Showing ${books.size} of $total books.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
