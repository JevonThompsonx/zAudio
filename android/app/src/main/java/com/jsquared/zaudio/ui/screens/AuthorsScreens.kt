package com.jsquared.zaudio.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsAuthor
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.download.DownloadStatus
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

/** Authors tab: every author in the active library, sorted by name. */
@Composable
fun AuthorsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenAuthor: (String, String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var authors by remember { mutableStateOf<List<AbsAuthor>>(emptyList()) }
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
            authors = api.getAuthors(libraryId).authors.sortedBy { it.name.orEmpty().lowercase() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load authors."
        } finally {
            loading = false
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
                    error?.let { message ->
                        item(key = "error") {
                            ErrorBanner(message = message, onRetry = { reloadKey += 1 })
                        }
                    }
                    items(authors, key = { it.id ?: it.name.orEmpty() }) { author ->
                        MediaListRow(
                            title = author.name?.takeIf { it.isNotBlank() } ?: "Unknown author",
                            subtitle = author.lastFirst?.takeIf { it.isNotBlank() } ?: "Author",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenAuthor(author.id.orEmpty(), author.name.orEmpty()) },
                        )
                    }
                }
            }
        }
    }
}

/** One author: bio plus the books in the active library that list this author. */
@Composable
fun AuthorDetailScreen(
    container: AppContainer,
    authorId: String,
    authorName: String,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()
    val completedIds = remember(downloads) {
        downloads.values
            .filter { it.status == DownloadStatus.COMPLETED && it.episodeId == null }
            .map { it.itemId }
            .toSet()
    }
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var author by remember { mutableStateOf<AbsAuthor?>(null) }
    var books by remember { mutableStateOf<List<AbsLibraryItem>>(emptyList()) }
    var totalBooks by remember { mutableStateOf<Int?>(null) }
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

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = current?.name?.takeIf { it.isNotBlank() } ?: authorName, onBack = onBack)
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
                            Text(
                                text = current?.name?.takeIf { it.isNotBlank() } ?: authorName,
                                style = MaterialTheme.typography.headlineSmall,
                            )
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
                    when {
                        libraryId == null -> item(key = "no-library") {
                            EmptyState(
                                icon = Icons.Rounded.Person,
                                title = "No library selected",
                                message = "Pick a library to see this author's books.",
                            )
                        }
                        books.isEmpty() && !loading -> item(key = "no-books") {
                            EmptyState(
                                icon = Icons.Rounded.Person,
                                title = "No books here",
                                message = "This author has no books in the active library.",
                            )
                        }
                    }
                    items(books, key = { it.id ?: it.hashCode().toString() }) { book ->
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
