package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsSearchResponse
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.SectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SEARCH_DEBOUNCE_MS = 300L

private sealed interface SearchLoadState {
    data object Idle : SearchLoadState

    data object Loading : SearchLoadState

    data class Error(val message: String) : SearchLoadState

    data class Results(val response: AbsSearchResponse) : SearchLoadState
}

/**
 * Live search across the active library. Waits for a short pause in typing before each
 * request. Authors and series open their pages; book and podcast rows are display-only for now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onBack: () -> Unit,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val libraries by container.libraries.collectAsStateWithLifecycle()
    val libraryId = (authState as? AuthState.SignedIn)?.account?.activeLibraryId ?: libraries.firstOrNull()?.id

    var query by rememberSaveable { mutableStateOf("") }
    var state by remember { mutableStateOf<SearchLoadState>(SearchLoadState.Idle) }
    var retryKey by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    LaunchedEffect(query, libraryId, retryKey) {
        val term = query.trim()
        if (term.isEmpty()) {
            state = SearchLoadState.Idle
            return@LaunchedEffect
        }
        val id = libraryId ?: run {
            state = SearchLoadState.Error("No library selected")
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        state = SearchLoadState.Loading
        withContext(Dispatchers.IO) {
            runCatching { container.apiClient().search(id, term) }
        }
            .onSuccess { state = SearchLoadState.Results(it) }
            .onFailure { state = SearchLoadState.Error(it.message ?: "Search failed") }
    }

    val clearButton: (@Composable () -> Unit)? = if (query.isNotEmpty()) {
        {
            IconButton(onClick = { query = "" }) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search")
            }
        }
    } else {
        null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    AppTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = "Books, series, authors",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = clearButton,
                    )
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val current = state) {
                SearchLoadState.Idle -> EmptyState(
                    icon = Icons.Filled.Search,
                    title = "Search your library",
                    message = "Find books, podcasts, series and authors as you type.",
                )

                SearchLoadState.Loading -> LoadingView(message = "Searching")

                is SearchLoadState.Error -> ErrorBanner(
                    message = current.message,
                    modifier = Modifier.padding(16.dp),
                    onRetry = { retryKey++ },
                )

                is SearchLoadState.Results -> SearchResults(
                    response = current.response,
                    onOpenSeries = onOpenSeries,
                    onOpenAuthor = onOpenAuthor,
                )
            }
        }
    }
}

@Composable
private fun SearchResults(
    response: AbsSearchResponse,
    onOpenSeries: (String, String) -> Unit,
    onOpenAuthor: (String, String) -> Unit,
) {
    val hasAny = response.books.isNotEmpty() ||
        response.podcasts.isNotEmpty() ||
        response.series.isNotEmpty() ||
        response.authors.isNotEmpty()
    if (!hasAny) {
        EmptyState(
            icon = Icons.Filled.Search,
            title = "No matches",
            message = "Try another title, author or series.",
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (response.authors.isNotEmpty()) {
            item(key = "header-authors") { SectionHeader(title = "Authors") }
            items(response.authors, key = { "author-${it.id ?: it.name}" }) { author ->
                GroupedRow(
                    title = author.name.orEmpty(),
                    leading = { Icon(Icons.Filled.Person, contentDescription = null) },
                    onClick = { onOpenAuthor(author.id.orEmpty(), author.name.orEmpty()) },
                )
            }
        }

        if (response.series.isNotEmpty()) {
            item(key = "header-series") { SectionHeader(title = "Series") }
            items(response.series, key = { "series-${it.id ?: it.name}" }) { series ->
                GroupedRow(
                    title = series.name.orEmpty(),
                    subtitle = series.numBooks?.let { "$it books" },
                    leading = { Icon(Icons.Rounded.Book, contentDescription = null) },
                    onClick = { onOpenSeries(series.id.orEmpty(), series.name.orEmpty()) },
                )
            }
        }

        if (response.books.isNotEmpty()) {
            item(key = "header-books") { SectionHeader(title = "Books") }
            itemsIndexed(response.books, key = { index, book -> "book-$index-${book.title}" }) { _, book ->
                GroupedRow(
                    title = book.title.orEmpty(),
                    subtitle = book.author,
                    leading = { Icon(Icons.Rounded.Book, contentDescription = null) },
                )
            }
        }

        if (response.podcasts.isNotEmpty()) {
            item(key = "header-podcasts") { SectionHeader(title = "Podcasts") }
            itemsIndexed(response.podcasts, key = { index, podcast -> "podcast-$index-${podcast.title}" }) { _, podcast ->
                GroupedRow(
                    title = podcast.title.orEmpty(),
                    subtitle = podcast.author,
                    leading = { Icon(Icons.Rounded.Podcasts, contentDescription = null) },
                )
            }
        }
    }
}
