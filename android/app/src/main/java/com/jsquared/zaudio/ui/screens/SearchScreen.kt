package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.RecordVoiceOver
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

/** Wait after the last key press before the search is sent. */
const val SEARCH_WAIT_MS = 350L

private sealed interface SearchLoadState {
    data object Idle : SearchLoadState

    data object Loading : SearchLoadState

    data class Error(val message: String) : SearchLoadState

    data class Results(val result: SearchUiResult) : SearchLoadState
}

/**
 * Live search across the active library. Waits [SEARCH_WAIT_MS] after typing; each new search
 * cancels the one before it. Every row opens something: books and podcasts open their page,
 * episodes play, series and authors open their page, and narrators, tags and genres open the
 * library with that filter. Those three rows are only shown when [onOpenFilter] is given.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onBack: () -> Unit,
    onOpenFilter: ((String, String) -> Unit)? = null,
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
            state = SearchLoadState.Error("No library is selected.")
            return@LaunchedEffect
        }
        delay(SEARCH_WAIT_MS)
        state = SearchLoadState.Loading
        val result = withContext(Dispatchers.IO) {
            callCatching { container.apiClient().searchLibrary(id, term) }
        }
        state = result.fold(
            onSuccess = { SearchLoadState.Results(mapSearchResponse(it)) },
            onFailure = { SearchLoadState.Error(friendlyError(it, "Search failed")) },
        )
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
                        label = "Books, podcasts, people, tags",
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
                    message = "Find books, podcasts, episodes, series, authors and more as you type.",
                )

                SearchLoadState.Loading -> LoadingView(message = "Searching")

                is SearchLoadState.Error -> ErrorBanner(
                    message = current.message,
                    modifier = Modifier.padding(16.dp),
                    onRetry = { retryKey++ },
                )

                is SearchLoadState.Results -> SearchResults(
                    result = current.result,
                    onOpenItem = onOpenItem,
                    onOpenSeries = onOpenSeries,
                    onOpenAuthor = onOpenAuthor,
                    onOpenFilter = onOpenFilter,
                    onPlayEpisode = { itemId, episodeId -> container.playerController.playItem(itemId, episodeId) },
                )
            }
        }
    }
}

@Composable
private fun SearchResults(
    result: SearchUiResult,
    onOpenItem: (String) -> Unit,
    onOpenSeries: (String, String) -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onOpenFilter: ((String, String) -> Unit)?,
    onPlayEpisode: (String, String) -> Unit,
) {
    if (result.isEmpty()) {
        EmptyState(
            icon = Icons.Filled.Search,
            title = "No matches",
            message = "Try another title, author, series or tag.",
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        section("Authors", result.authors) { row ->
            GroupedRow(
                title = row.title,
                subtitle = row.subtitle.ifBlank { null },
                leading = { Icon(Icons.Filled.Person, contentDescription = null) },
                onClick = { onOpenAuthor(row.filterValue.orEmpty(), row.title) },
            )
        }

        section("Series", result.series) { row ->
            GroupedRow(
                title = row.title,
                subtitle = row.subtitle.ifBlank { null },
                leading = { Icon(Icons.Rounded.Book, contentDescription = null) },
                onClick = { onOpenSeries(row.filterValue.orEmpty(), row.title) },
            )
        }

        section("Books", result.books) { row ->
            GroupedRow(
                title = row.title,
                subtitle = row.subtitle.ifBlank { null },
                leading = { Icon(Icons.Rounded.Book, contentDescription = null) },
                onClick = { row.libraryItemId?.let(onOpenItem) },
            )
        }

        section("Podcasts", result.podcasts) { row ->
            GroupedRow(
                title = row.title,
                subtitle = row.subtitle.ifBlank { null },
                leading = { Icon(Icons.Rounded.Podcasts, contentDescription = null) },
                onClick = { row.libraryItemId?.let(onOpenItem) },
            )
        }

        section("Episodes", result.episodes) { row ->
            GroupedRow(
                title = row.title,
                subtitle = row.subtitle.ifBlank { null },
                leading = { Icon(Icons.Rounded.Podcasts, contentDescription = null) },
                onClick = {
                    val itemId = row.libraryItemId
                    val episodeId = row.episodeId
                    if (itemId != null && episodeId != null) onPlayEpisode(itemId, episodeId)
                },
            )
        }

        if (onOpenFilter != null) {
            section("Narrators", result.narrators) { row ->
                FilterRow(row, Icons.Rounded.RecordVoiceOver, onOpenFilter)
            }
            section("Tags", result.tags) { row ->
                FilterRow(row, Icons.Rounded.Label, onOpenFilter)
            }
            section("Genres", result.genres) { row ->
                FilterRow(row, Icons.Rounded.Category, onOpenFilter)
            }
        }
    }
}

/** A section with a header, shown only when it has rows. */
private fun androidx.compose.foundation.lazy.LazyListScope.section(
    title: String,
    rows: List<SearchRow>,
    row: @Composable (SearchRow) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "header-$title") { SectionHeader(title = title) }
    items(rows, key = { it.id }) { current -> row(current) }
}

@Composable
private fun FilterRow(
    row: SearchRow,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onOpenFilter: (String, String) -> Unit,
) {
    val group = row.filterGroup ?: return
    val value = row.filterValue ?: return
    GroupedRow(
        title = row.title,
        subtitle = row.subtitle.ifBlank { null },
        leading = { Icon(icon, contentDescription = null) },
        onClick = { onOpenFilter(group, value) },
    )
}
