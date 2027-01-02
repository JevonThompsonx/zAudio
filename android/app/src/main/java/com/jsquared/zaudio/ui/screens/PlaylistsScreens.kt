package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.rememberKept
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsPlaylist
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.MediaListRow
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
    val me by container.user.collectAsStateWithLifecycle()
    val canEdit = me != null
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var playlists by container.screens.rememberKept("playlists/$libraryId") { emptyList<AbsPlaylist>() }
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
            if (libraryId != null && canEdit) {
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
                    message = if (canEdit) {
                        "Playlists you create for this library show up here."
                    } else {
                        "Playlists made on the server show up here."
                    },
                    actionLabel = if (canEdit) "Create playlist" else null,
                    onAction = if (canEdit) ({ showCreate = true }) else null,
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
                            subtitle = playlistItemCountLabel(playlist.items.size),
                            deleteLabel = "Delete playlist ${playlist.name.orEmpty()}",
                            enabled = !busy,
                            onOpen = { onOpenPlaylist(playlist.id.orEmpty(), playlist.name.orEmpty()) },
                            onDelete = if (canEdit) ({ pendingDelete = playlist }) else null,
                        )
                    }
                }
            }
        }
    }

    if (showCreate && libraryId != null && canEdit) {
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
 * One playlist: its name, description and items in order. Items can be books or podcast episodes.
 * "Play all" makes the playlist the queue and starts the first item.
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
    val scope = rememberCoroutineScope()
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()
    val me by container.user.collectAsStateWithLifecycle()
    val canEdit = me != null
    val completedIds = remember(downloads) {
        downloads.values
            .filter { it.status == DownloadStatus.COMPLETED && it.episodeId == null }
            .map { it.itemId }
            .toSet()
    }

    var reloadKey by remember { mutableIntStateOf(0) }
    var playlist by container.screens.rememberKept<AbsPlaylist?>("playlist/$playlistId") { null }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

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

    // One change at a time. The server answers with the whole playlist, so the screen takes that answer.
    fun change(block: suspend () -> AbsPlaylist) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            try {
                playlist = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
            } finally {
                busy = false
            }
        }
    }

    // The server deletes a playlist when its last item goes, so the screen leaves it then.
    fun removeEntry(itemId: String, episodeId: String?) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            try {
                val updated = api.removeItemFromPlaylist(playlistId, itemId, episodeId)
                if (updated.items.isEmpty()) onBack() else playlist = updated
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
            } finally {
                busy = false
            }
        }
    }

    val current = playlist
    val title = current?.name?.takeIf { it.isNotBlank() } ?: playlistName
    val items = current?.items.orEmpty()
    val progress = me?.mediaProgress.orEmpty()

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = title, onBack = onBack) {
            if (current != null && canEdit) {
                IconButton(onClick = { showEdit = true }, enabled = !busy) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit playlist")
                }
                IconButton(onClick = { confirmDelete = true }, enabled = !busy) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete playlist")
                }
            }
        }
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
                                text = title,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            current.description?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text = htmlToPlainText(it),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                            Text(
                                text = playlistItemCountLabel(items.size),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            if (items.isNotEmpty()) {
                                Button(
                                    onClick = { container.playerController.playAll(playlistQueueEntries(items, baseUrl)) },
                                    modifier = Modifier.padding(top = 10.dp).heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Text(text = "Play all", modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    }
                    (actionError ?: error)?.let { message ->
                        item(key = "error") {
                            ErrorBanner(
                                message = message,
                                onRetry = { reloadKey += 1 },
                                onDismiss = { actionError = null },
                            )
                        }
                    }
                    if (items.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Rounded.PlaylistPlay,
                                title = "Nothing in this playlist",
                                message = "Add books or episodes from their detail page.",
                            )
                        }
                    }
                    itemsIndexed(items, key = { index, entry -> "${entry.libraryItemId.orEmpty()}/${entry.episodeId.orEmpty()}/$index" }) { index, entry ->
                        val itemId = entry.libraryItemId
                        val entryProgress = playlistEntryProgress(entry, progress)
                        MediaListRow(
                            title = playlistEntryTitle(entry),
                            subtitle = playlistEntrySubtitle(entry),
                            modifier = Modifier.fillMaxWidth(),
                            coverUrl = entry.libraryItem?.let { coverUrlFor(it, baseUrl) },
                            localCoverPath = itemId?.let { container.downloadManager.getLocalCoverPath(it) },
                            authHeaders = authHeaders,
                            progress = entryProgress?.progress?.toFloat()?.takeIf { it > 0f && it < 1f },
                            isFinished = entryProgress?.isFinished == true,
                            isDownloaded = itemId != null && itemId in completedIds && entry.episodeId == null,
                            trailing = {
                                if (canEdit) {
                                    ReorderControls(
                                        entryName = playlistEntryTitle(entry),
                                        position = index,
                                        count = items.size,
                                        enabled = !busy,
                                        onMoveUp = {
                                            val to = moveIndex(items.size, index, -1)
                                            if (to != null) {
                                                change {
                                                    api.updatePlaylist(playlistId, items = moveItem(playlistItemsPayload(current), index, to))
                                                }
                                            }
                                        },
                                        onMoveDown = {
                                            val to = moveIndex(items.size, index, 1)
                                            if (to != null) {
                                                change {
                                                    api.updatePlaylist(playlistId, items = moveItem(playlistItemsPayload(current), index, to))
                                                }
                                            }
                                        },
                                        onRemove = {
                                            if (itemId != null) removeEntry(itemId, entry.episodeId)
                                        },
                                    )
                                }
                            },
                            onClick = { itemId?.let(onOpenItem) },
                        )
                    }
                }
            }
        }
    }

    if (showEdit && current != null && canEdit) {
        CreateNameDialog(
            title = "Edit playlist",
            nameLabel = "Playlist name",
            withDescription = true,
            busy = busy,
            initialName = current.name.orEmpty(),
            initialDescription = current.description.orEmpty(),
            confirmLabel = "Save",
            onDismiss = { showEdit = false },
            onCreate = { name, description ->
                showEdit = false
                change { api.updatePlaylist(playlistId, name = name, description = description) }
            },
        )
    }

    if (confirmDelete && canEdit) {
        ConfirmDeleteDialog(
            title = "Delete playlist?",
            message = "\u201C$title\u201D is removed from the server. The books in it are not deleted.",
            busy = busy,
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    busy = true
                    actionError = null
                    try {
                        api.deletePlaylist(playlistId)
                        onBack()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        actionError = e.message ?: "Could not delete this playlist."
                    } finally {
                        busy = false
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}
