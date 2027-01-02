package com.jsquared.zaudio.ui.screens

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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsPlaylist
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.Panel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Playlists: create, open and delete playlists in the active library. */
@Composable
fun PlaylistsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenPlaylist: (String, String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val scope = rememberCoroutineScope()
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var playlists by remember { mutableStateOf<List<AbsPlaylist>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<AbsPlaylist?>(null) }

    LaunchedEffect(libraryId, reloadKey) {
        if (libraryId == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        loadError = null
        try {
            playlists = api.getPlaylists(libraryId).results
                .sortedBy { it.name.orEmpty().lowercase() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Could not load playlists."
        } finally {
            loading = false
        }
    }

    // One server change at a time. Reloads the list afterwards.
    fun runChange(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            try {
                block()
                reloadKey += 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
            } finally {
                busy = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = "Playlists", onBack = onBack) {
            if (libraryId != null) {
                IconButton(onClick = { showCreate = true }, enabled = !busy) {
                    Icon(Icons.Rounded.Add, contentDescription = "Create playlist")
                }
            }
            IconButton(onClick = { reloadKey += 1 }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload playlists")
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                libraryId == null -> EmptyState(
                    icon = Icons.Rounded.PlaylistPlay,
                    title = "No library selected",
                    message = "Pick a library to see its playlists.",
                )
                loading && playlists.isEmpty() -> LoadingView()
                playlists.isEmpty() && loadError != null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(message = loadError ?: "Could not load playlists.", onRetry = { reloadKey += 1 })
                }
                playlists.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.PlaylistPlay,
                    title = "No playlists yet",
                    message = "Playlists you create for this library show up here.",
                    actionLabel = "Create playlist",
                    onAction = { showCreate = true },
                )
                else -> LazyColumn(
                    modifier = Modifier.browseWidth().fillMaxHeight(),
                    contentPadding = browseContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    (actionError ?: loadError)?.let { message ->
                        item(key = "error") {
                            ErrorBanner(
                                message = message,
                                onRetry = { reloadKey += 1 },
                                onDismiss = { actionError = null },
                            )
                        }
                    }
                    items(playlists, key = { it.id ?: it.name.orEmpty() }) { playlist ->
                        NamedListRow(
                            name = playlist.name?.takeIf { it.isNotBlank() } ?: "Untitled playlist",
                            subtitle = "Playlist",
                            deleteLabel = "Delete playlist ${playlist.name.orEmpty()}",
                            enabled = !busy,
                            onOpen = { onOpenPlaylist(playlist.id.orEmpty(), playlist.name.orEmpty()) },
                            onDelete = { pendingDelete = playlist },
                        )
                    }
                }
            }
        }
    }

    if (showCreate && libraryId != null) {
        CreateNameDialog(
            title = "New playlist",
            nameLabel = "Playlist name",
            withDescription = false,
            busy = busy,
            onDismiss = { showCreate = false },
            onCreate = { name, _ ->
                runChange {
                    api.createPlaylist(libraryId, name, null)
                    showCreate = false
                }
            },
        )
    }

    pendingDelete?.let { target ->
        ConfirmDeleteDialog(
            title = "Delete playlist?",
            message = "\u201C${target.name.orEmpty()}\u201D is removed from the server. The books in it are not deleted.",
            busy = busy,
            onConfirm = {
                val id = target.id
                if (id != null) runChange { api.deletePlaylist(id) }
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

/**
 * One playlist: its name.
 * The item list is not in the client model yet (AbsPlaylist has no items field), so the screen says so.
 */
@Composable
fun PlaylistDetailScreen(
    container: AppContainer,
    playlistId: String,
    playlistName: String,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }

    var reloadKey by remember { mutableIntStateOf(0) }
    var playlist by remember { mutableStateOf<AbsPlaylist?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(playlistId, reloadKey) {
        loading = true
        error = null
        try {
            playlist = api.getPlaylistDetail(playlistId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load this playlist."
        } finally {
            loading = false
        }
    }

    val current = playlist
    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = current?.name?.takeIf { it.isNotBlank() } ?: playlistName, onBack = onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                current == null && loading -> LoadingView()
                current == null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(message = error ?: "Could not load this playlist.", onRetry = { reloadKey += 1 })
                }
                else -> LazyColumn(
                    modifier = Modifier.browseWidth().fillMaxHeight(),
                    contentPadding = browseContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "header") {
                        Panel(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = current.name?.takeIf { it.isNotBlank() } ?: playlistName,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    }
                    item(key = "items") {
                        EmptyState(
                            icon = Icons.Rounded.PlaylistPlay,
                            title = "Books not listed yet",
                            message = "This version of zAudio cannot list the books in a playlist yet.",
                        )
                    }
                }
            }
        }
    }
}
