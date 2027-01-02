@file:OptIn(ExperimentalMaterial3Api::class)

package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsCollection
import com.jsquared.zaudio.data.api.AbsPlaylist
import com.jsquared.zaudio.data.api.AbsPlaylistItem
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.Panel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The two kinds of list an item can be added to. */
internal enum class ListKind(val label: String) {
    COLLECTION("collection"),
    PLAYLIST("playlist"),
}

/** Collections hold books only, so an episode can only go to a playlist. */
internal fun listKindsFor(episodeId: String?): List<ListKind> =
    if (episodeId.isNullOrBlank()) listOf(ListKind.COLLECTION, ListKind.PLAYLIST) else listOf(ListKind.PLAYLIST)

/** Text shown after a successful add, such as: Added to "Rainy days". */
internal fun addedMessage(kind: ListKind, listName: String?): String {
    val name = listName?.takeIf { it.isNotBlank() } ?: "your ${kind.label}"
    return "Added to \u201C$name\u201D."
}

/**
 * Bottom sheet: add a book or podcast episode to a collection or playlist of the active library,
 * or make a new one that already holds it. Shows what happened, or the error.
 */
@Composable
fun AddToListSheet(
    container: AppContainer,
    itemId: String,
    episodeId: String? = null,
    onDismiss: () -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val scope = rememberCoroutineScope()
    val me by container.user.collectAsStateWithLifecycle()
    // A playlist is the person's own. A collection is shared, so changing one needs the update right.
    val canEdit = me != null
    val libraryId = container.activeLibraryId()
    val kinds = remember(episodeId, me) {
        listKindsFor(episodeId).filter { it == ListKind.PLAYLIST || container.canUpdate() }
    }

    var reloadKey by remember { mutableIntStateOf(0) }
    var collections by remember { mutableStateOf<List<AbsCollection>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<AbsPlaylist>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf<ListKind?>(null) }

    LaunchedEffect(libraryId, kinds, canEdit, reloadKey) {
        if (libraryId == null || !canEdit) return@LaunchedEffect
        loading = true
        loadError = null
        try {
            collections = if (ListKind.COLLECTION in kinds) {
                api.getCollections(libraryId).results.sortedBy { it.name.orEmpty().lowercase() }
            } else {
                emptyList()
            }
            playlists = if (ListKind.PLAYLIST in kinds) {
                api.getPlaylists(libraryId).results.sortedBy { it.name.orEmpty().lowercase() }
            } else {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Could not load your lists."
        } finally {
            loading = false
        }
    }

    // One change at a time. The sheet stays open so the person sees the result.
    fun act(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            done = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
            } finally {
                busy = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = "Add to list", style = MaterialTheme.typography.titleLarge)
            done?.let { message ->
                Panel(modifier = Modifier.fillMaxWidth()) {
                    Text(text = message, style = MaterialTheme.typography.bodyMedium)
                }
            }
            actionError?.let { message ->
                ErrorBanner(message = message, onDismiss = { actionError = null })
            }
            when {
                libraryId == null -> Text(
                    text = "Pick a library first.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                !canEdit -> Text(
                    text = "Your lists need a connection to the server.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                loading -> LoadingView()
                else -> {
                    loadError?.let { message ->
                        ErrorBanner(message = message, onRetry = { reloadKey += 1 })
                    }
                    if (ListKind.COLLECTION in kinds) {
                        Text(text = "Collections", style = MaterialTheme.typography.titleMedium)
                        collections.forEach { collection ->
                            val name = collection.name?.takeIf { it.isNotBlank() } ?: "Untitled collection"
                            NamedListRow(
                                name = name,
                                subtitle = collectionItemCountLabel(collection.books.size),
                                deleteLabel = "",
                                enabled = !busy,
                                onOpen = {
                                    act {
                                        val id = collection.id ?: error("This collection has no id.")
                                        val updated = api.addBookToCollection(id, itemId)
                                        collections = collections.map { if (it.id == id) updated else it }
                                        done = addedMessage(ListKind.COLLECTION, updated.name ?: name)
                                    }
                                },
                                onDelete = null,
                            )
                        }
                        TextButton(
                            onClick = { creating = ListKind.COLLECTION },
                            enabled = !busy,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Text(text = "New collection", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    if (ListKind.PLAYLIST in kinds) {
                        Text(text = "Playlists", style = MaterialTheme.typography.titleMedium)
                        playlists.forEach { playlist ->
                            val name = playlist.name?.takeIf { it.isNotBlank() } ?: "Untitled playlist"
                            NamedListRow(
                                name = name,
                                subtitle = playlistItemCountLabel(playlist.items.size),
                                deleteLabel = "",
                                enabled = !busy,
                                onOpen = {
                                    act {
                                        val id = playlist.id ?: error("This playlist has no id.")
                                        val updated = api.addItemToPlaylist(id, itemId, episodeId)
                                        playlists = playlists.map { if (it.id == id) updated else it }
                                        done = addedMessage(ListKind.PLAYLIST, updated.name ?: name)
                                    }
                                },
                                onDelete = null,
                            )
                        }
                        TextButton(
                            onClick = { creating = ListKind.PLAYLIST },
                            enabled = !busy,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Text(text = "New playlist", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Done") }
            }
        }
    }

    creating?.let { kind ->
        val library = libraryId
        CreateNameDialog(
            title = if (kind == ListKind.COLLECTION) "New collection" else "New playlist",
            nameLabel = if (kind == ListKind.COLLECTION) "Collection name" else "Playlist name",
            withDescription = kind == ListKind.COLLECTION,
            busy = busy,
            onDismiss = { creating = null },
            onCreate = { name, description ->
                if (library != null) {
                    act {
                        when (kind) {
                            ListKind.COLLECTION -> {
                                val created = api.createCollection(
                                    libraryId = library,
                                    name = name,
                                    description = description.ifEmpty { null },
                                    bookIds = listOf(itemId),
                                )
                                done = addedMessage(kind, created.name ?: name)
                            }
                            ListKind.PLAYLIST -> {
                                val created = api.createPlaylist(
                                    libraryId = library,
                                    name = name,
                                    description = null,
                                    items = listOf(AbsPlaylistItem(libraryItemId = itemId, episodeId = episodeId)),
                                )
                                done = addedMessage(kind, created.name ?: name)
                            }
                        }
                        creating = null
                    }
                }
            },
        )
    }
}
