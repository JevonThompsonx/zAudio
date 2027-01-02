package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.rememberKept
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsPodcastEpisode
import com.jsquared.zaudio.data.api.RecentEpisodesResponse
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/** Newest episodes of the active podcast library, newest first, with paging. */
private data class EpisodesUi(
    val episodes: List<AbsPodcastEpisode> = emptyList(),
    val nextPage: Int = 0,
    val hasMore: Boolean = true,
    val loaded: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
)

private data class EpisodeTrigger(val wanted: Boolean, val page: Int)

/**
 * Latest episodes of the active podcast library. Play starts the episode; a tap on the text
 * opens its podcast. Pages load while the list nears its end.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LatestEpisodesScreen(
    container: AppContainer,
    onOpenItem: (String) -> Unit,
    onBack: () -> Unit,
) {
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val libraries by container.libraries.collectAsStateWithLifecycle()
    val account = (authState as? AuthState.SignedIn)?.account
    val libraryId = account?.activeLibraryId ?: libraries.firstOrNull()?.id
    val libraryIsPodcasts = libraries.firstOrNull { it.id == libraryId }?.mediaType == "podcast"
    val baseUrl = account?.baseUrl.orEmpty()

    var reloadKey by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var list by container.screens.rememberKept("latest/$libraryId") { EpisodesUi() }
    var handledReload by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    LaunchedEffect(libraryId, reloadKey) {
        val id = libraryId ?: return@LaunchedEffect
        // Coming back from a podcast: the episodes are still here.
        if (list.loaded && handledReload == reloadKey) return@LaunchedEffect
        handledReload = reloadKey
        val result = withContext(Dispatchers.IO) {
            callCatching { container.apiClient().getRecentEpisodes(id, page = 0, limit = EPISODE_PAGE_SIZE) }
        }
        list = result.fold(
            onSuccess = { response -> EpisodesUi().withPage(response, page = 0) },
            onFailure = { error -> EpisodesUi(error = friendlyError(error, "Could not load the latest episodes")) },
        )
        refreshing = false
    }

    // Next pages: a collector, so scrolling away never cancels a page already on its way.
    LaunchedEffect(libraryId, reloadKey) {
        val id = libraryId ?: return@LaunchedEffect
        snapshotFlow {
            val ui = list
            EpisodeTrigger(
                wanted = isNearEnd(listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index, listState.layoutInfo.totalItemsCount) &&
                    ui.loaded && ui.hasMore && !ui.loadingMore && ui.error == null,
                page = ui.nextPage,
            )
        }
            .distinctUntilChanged()
            .collect { trigger ->
                if (!trigger.wanted) return@collect
                val page = trigger.page
                list = list.copy(loadingMore = true)
                val result = withContext(Dispatchers.IO) {
                    callCatching { container.apiClient().getRecentEpisodes(id, page = page, limit = EPISODE_PAGE_SIZE) }
                }
                list = result.fold(
                    onSuccess = { response -> list.withPage(response, page = page) },
                    onFailure = { error ->
                        list.copy(loadingMore = false, error = friendlyError(error, "Could not load more episodes"))
                    },
                )
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Latest episodes") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { reloadKey++ }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh latest episodes")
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
            when {
                libraryId == null || !libraries.any { it.id == libraryId } ->
                    LoadingView(modifier = Modifier.fillMaxSize(), message = "Loading libraries")

                !libraryIsPodcasts -> EmptyState(
                    icon = Icons.Rounded.Podcasts,
                    title = "No podcast library",
                    message = "Latest episodes are for a podcast library. Choose one on the Home tab.",
                )

                list.error != null && list.episodes.isEmpty() -> ErrorBanner(
                    message = list.error.orEmpty(),
                    modifier = Modifier.padding(16.dp),
                    onRetry = { reloadKey++ },
                )

                !list.loaded -> LoadingView(modifier = Modifier.fillMaxSize(), message = "Loading episodes")

                list.episodes.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.Podcasts,
                    title = "No episodes yet",
                    message = "New episodes from your podcasts will show up here.",
                    actionLabel = "Refresh",
                    onAction = { reloadKey++ },
                )

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list.episodes, key = { "${it.libraryItemId.orEmpty()}:${it.id.orEmpty()}" }) { episode ->
                        EpisodeRow(
                            episode = episode,
                            onOpenPodcast = { episode.libraryItemId?.let(onOpenItem) },
                            onPlay = {
                                val itemId = episode.libraryItemId
                                val episodeId = episode.id
                                if (itemId != null && episodeId != null) {
                                    container.playerController.playItem(itemId, episodeId)
                                }
                            },
                        )
                    }
                    if (list.loadingMore) {
                        item(key = "footer-loading") {
                            LoadingView(modifier = Modifier.fillMaxWidth(), message = "Loading more episodes")
                        }
                    }
                    val failure = list.error
                    if (failure != null && list.episodes.isNotEmpty()) {
                        item(key = "footer-error") {
                            ErrorBanner(
                                message = failure,
                                modifier = Modifier.padding(vertical = 8.dp),
                                onRetry = { list = list.copy(error = null) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun EpisodesUi.withPage(response: RecentEpisodesResponse, page: Int): EpisodesUi =
    copy(
        episodes = mergeEpisodePage(episodes, response.episodes),
        nextPage = page + 1,
        hasMore = episodePageHasMore(response.episodes.size),
        loaded = true,
        loadingMore = false,
        error = null,
    )

@Composable
private fun EpisodeRow(
    episode: AbsPodcastEpisode,
    onOpenPodcast: () -> Unit,
    onPlay: () -> Unit,
) {
    val title = episode.title?.takeIf { it.isNotBlank() } ?: "Episode"
    val show = episode.podcast?.metadata?.title?.takeIf { it.isNotBlank() }
    val length = episode.duration?.takeIf { it > 0.0 }?.let { formatDurationMs((it * 1000).toLong()) }
    val details = listOfNotNull(show, length).joinToString(" · ")
    val spoken = listOfNotNull(title, show, length).joinToString(", ")
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenPodcast, role = Role.Button)
                .padding(vertical = 8.dp)
                .semantics(mergeDescendants = true) { contentDescription = spoken },
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (details.isNotBlank()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FilledTonalIconButton(
            onClick = onPlay,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play $title")
        }
    }
}
