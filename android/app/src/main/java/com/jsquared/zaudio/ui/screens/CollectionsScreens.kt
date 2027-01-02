package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsCollection
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.Panel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Name (and optional description) form shared by the collection and playlist create dialogs. */
@Composable
internal fun CreateNameDialog(
    title: String,
    nameLabel: String,
    withDescription: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String?) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = nameLabel,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (withDescription) {
                    AppTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = "Description (optional)",
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name.trim(), description.trim().ifEmpty { null }) },
                enabled = name.isNotBlank() && !busy,
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}

/** Confirmation before a server-side delete. Nothing is removed until the user taps Delete. */
@Composable
internal fun ConfirmDeleteDialog(
    title: String,
    message: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}

/** Tappable row for a named server list, with a delete icon. */
@Composable
internal fun NamedListRow(
    name: String,
    subtitle: String,
    deleteLabel: String,
    enabled: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Panel(modifier = Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(Icons.Rounded.Delete, contentDescription = deleteLabel)
            }
        }
    }
}

/** Collections: create, open and delete collections in the active library. */
@Composable
fun CollectionsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenCollection: (String, String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val scope = rememberCoroutineScope()
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var collections by remember { mutableStateOf<List<AbsCollection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<AbsCollection?>(null) }

    LaunchedEffect(libraryId, reloadKey) {
        if (libraryId == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        loadError = null
        try {
            collections = api.getCollections(libraryId).results
                .sortedBy { it.name.orEmpty().lowercase() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Could not load collections."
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
        BrowseTopBar(title = "Collections", onBack = onBack) {
            if (libraryId != null) {
                IconButton(onClick = { showCreate = true }, enabled = !busy) {
                    Icon(Icons.Rounded.Add, contentDescription = "Create collection")
                }
            }
            IconButton(onClick = { reloadKey += 1 }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload collections")
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                libraryId == null -> EmptyState(
                    icon = Icons.Rounded.Collections,
                    title = "No library selected",
                    message = "Pick a library to see its collections.",
                )
                loading && collections.isEmpty() -> LoadingView()
                collections.isEmpty() && loadError != null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(message = loadError ?: "Could not load collections.", onRetry = { reloadKey += 1 })
                }
                collections.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.Collections,
                    title = "No collections yet",
                    message = "Collections you create for this library show up here.",
                    actionLabel = "Create collection",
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
                    items(collections, key = { it.id ?: it.name.orEmpty() }) { collection ->
                        NamedListRow(
                            name = collection.name?.takeIf { it.isNotBlank() } ?: "Untitled collection",
                            subtitle = collection.description?.takeIf { it.isNotBlank() } ?: "Collection",
                            deleteLabel = "Delete collection ${collection.name.orEmpty()}",
                            enabled = !busy,
                            onOpen = { onOpenCollection(collection.id.orEmpty(), collection.name.orEmpty()) },
                            onDelete = { pendingDelete = collection },
                        )
                    }
                }
            }
        }
    }

    if (showCreate && libraryId != null) {
        CreateNameDialog(
            title = "New collection",
            nameLabel = "Collection name",
            withDescription = true,
            busy = busy,
            onDismiss = { showCreate = false },
            onCreate = { name, description ->
                runChange {
                    api.createCollection(libraryId, name, description)
                    showCreate = false
                }
            },
        )
    }

    pendingDelete?.let { target ->
        ConfirmDeleteDialog(
            title = "Delete collection?",
            message = "\u201C${target.name.orEmpty()}\u201D is removed from the server. The books in it are not deleted.",
            busy = busy,
            onConfirm = {
                val id = target.id
                if (id != null) runChange { api.deleteCollection(id) }
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

/**
 * One collection: its name and description.
 * The item list is not in the client model yet (AbsCollection has no books field), so the screen says so.
 */
@Composable
fun CollectionDetailScreen(
    container: AppContainer,
    collectionId: String,
    collectionName: String,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }

    var reloadKey by remember { mutableIntStateOf(0) }
    var collection by remember { mutableStateOf<AbsCollection?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(collectionId, reloadKey) {
        loading = true
        error = null
        try {
            collection = api.getCollectionDetail(collectionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load this collection."
        } finally {
            loading = false
        }
    }

    val current = collection
    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = current?.name?.takeIf { it.isNotBlank() } ?: collectionName, onBack = onBack)
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                current == null && loading -> LoadingView()
                current == null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(message = error ?: "Could not load this collection.", onRetry = { reloadKey += 1 })
                }
                else -> LazyColumn(
                    modifier = Modifier.browseWidth().fillMaxHeight(),
                    contentPadding = browseContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "header") {
                        Panel(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = current.name?.takeIf { it.isNotBlank() } ?: collectionName,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            current.description?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text = htmlToPlainText(it),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                    }
                    item(key = "items") {
                        EmptyState(
                            icon = Icons.Rounded.Collections,
                            title = "Books not listed yet",
                            message = "This version of zAudio cannot list the books in a collection yet.",
                        )
                    }
                }
            }
        }
    }
}
