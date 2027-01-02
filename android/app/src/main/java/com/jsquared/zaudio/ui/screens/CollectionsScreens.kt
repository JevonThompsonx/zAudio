package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.ui.rememberKept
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsCollection
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.EmptyState
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.MediaListRow
import com.jsquared.zaudio.ui.components.Panel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Name (and optional description) form for creating or editing a collection or playlist.
 * [onCreate] gets the trimmed description, which is empty when the field is blank.
 */
@Composable
internal fun CreateNameDialog(
    title: String,
    nameLabel: String,
    withDescription: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String) -> Unit,
    initialName: String = "",
    initialDescription: String = "",
    confirmLabel: String = "Create",
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }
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
                onClick = { onCreate(name.trim(), description.trim()) },
                enabled = name.isNotBlank() && !busy,
            ) { Text(confirmLabel) }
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

/** Tappable row for a named server list. The delete icon is only there when [onDelete] is given. */
@Composable
internal fun NamedListRow(
    name: String,
    subtitle: String,
    deleteLabel: String,
    enabled: Boolean,
    onOpen: () -> Unit,
    onDelete: (() -> Unit)?,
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
            if (onDelete != null) {
                IconButton(onClick = onDelete, enabled = enabled) {
                    Icon(Icons.Rounded.Delete, contentDescription = deleteLabel)
                }
            }
        }
    }
}

/** Move up, move down and remove for one entry of an editable list. Every button has a name for TalkBack. */
@Composable
internal fun ReorderControls(
    entryName: String,
    position: Int,
    count: Int,
    enabled: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMoveUp, enabled = enabled && position > 0) {
            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move $entryName up")
        }
        IconButton(onClick = onMoveDown, enabled = enabled && position < count - 1) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move $entryName down")
        }
        IconButton(onClick = onRemove, enabled = enabled) {
            Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = "Remove $entryName")
        }
    }
}

/** A book in a list, with progress and download state, and optional controls at its end. */
@Composable
internal fun BookEntryRow(
    item: AbsLibraryItem,
    baseUrl: String?,
    authHeaders: Map<String, String>,
    localCoverPath: String?,
    isDownloaded: Boolean,
    onOpen: () -> Unit,
    trailing: (@Composable () -> Unit)?,
) {
    val progress = item.userMediaProgress
    MediaListRow(
        title = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
        subtitle = item.displayAuthor?.takeIf { it.isNotBlank() } ?: "",
        modifier = Modifier.fillMaxWidth(),
        coverUrl = coverUrlFor(item, baseUrl),
        localCoverPath = localCoverPath,
        authHeaders = authHeaders,
        progress = progress?.progress?.toFloat()?.takeIf { it > 0f && it < 1f },
        isFinished = progress?.isFinished == true,
        isDownloaded = isDownloaded,
        trailing = trailing,
        onClick = onOpen,
    )
}

/**
 * Collections in the active library: open and delete them. A collection is made from a book (the server
 * refuses an empty one), so creating happens in the add-to-list sheet. Delete needs update rights.
 */
@Composable
fun CollectionsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenCollection: (String, String) -> Unit,
) {
    val api = remember(container) { container.apiClient() }
    val scope = rememberCoroutineScope()
    val me by container.user.collectAsStateWithLifecycle()
    val canEdit = me != null && container.canUpdate()
    val libraryId = container.activeLibraryId()

    var reloadKey by remember { mutableIntStateOf(0) }
    var collections by container.screens.rememberKept("collections/$libraryId") { emptyList<AbsCollection>() }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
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
                    // The server only makes a collection that holds at least one book.
                    message = "Open a book and choose Add to list, then New collection.",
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
                            subtitle = collection.description?.takeIf { it.isNotBlank() }
                                ?: collectionItemCountLabel(collection.books.size),
                            deleteLabel = "Delete collection ${collection.name.orEmpty()}",
                            enabled = !busy,
                            onOpen = { onOpenCollection(collection.id.orEmpty(), collection.name.orEmpty()) },
                            onDelete = if (canEdit) ({ pendingDelete = collection }) else null,
                        )
                    }
                }
            }
        }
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
 * One collection: its name, description and books in the order the collection keeps them.
 * Rename, description, remove and reorder need update rights; delete is confirmed first.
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
    val scope = rememberCoroutineScope()
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val downloads by container.downloadManager.downloads.collectAsStateWithLifecycle()
    val me by container.user.collectAsStateWithLifecycle()
    val canEdit = me != null && container.canUpdate()
    val completedIds = remember(downloads) {
        downloads.values
            .filter { it.status == DownloadStatus.COMPLETED && it.episodeId == null }
            .map { it.itemId }
            .toSet()
    }

    var reloadKey by remember { mutableIntStateOf(0) }
    var collection by container.screens.rememberKept<AbsCollection?>("collection/$collectionId") { null }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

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

    // One change at a time. The server answers with the whole collection, so the screen takes that answer.
    fun change(block: suspend () -> AbsCollection) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            try {
                collection = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
            } finally {
                busy = false
            }
        }
    }

    val current = collection
    val books = remember(current, me) {
        withUserProgress(current?.books.orEmpty(), me?.mediaProgress.orEmpty())
    }
    val title = current?.name?.takeIf { it.isNotBlank() } ?: collectionName

    Column(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        BrowseTopBar(title = title, onBack = onBack) {
            if (current != null && canEdit) {
                IconButton(onClick = { showEdit = true }, enabled = !busy) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit collection")
                }
                IconButton(onClick = { confirmDelete = true }, enabled = !busy) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete collection")
                }
            }
        }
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
                                text = collectionItemCountLabel(books.size),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 8.dp),
                            )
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
                    if (books.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Rounded.Collections,
                                title = "No books in this collection",
                                message = "Add books from their detail page.",
                            )
                        }
                    }
                    itemsIndexed(books, key = { index, book -> book.id ?: "row-$index" }) { index, book ->
                        BookEntryRow(
                            item = book,
                            baseUrl = baseUrl,
                            authHeaders = authHeaders,
                            localCoverPath = book.id?.let { container.downloadManager.getLocalCoverPath(it) },
                            isDownloaded = book.id != null && book.id in completedIds,
                            onOpen = { book.id?.let(onOpenItem) },
                            trailing = {
                                if (canEdit) {
                                    ReorderControls(
                                        entryName = book.displayTitle?.takeIf { it.isNotBlank() } ?: "book",
                                        position = index,
                                        count = books.size,
                                        enabled = !busy,
                                        onMoveUp = {
                                            val to = moveIndex(books.size, index, -1)
                                            if (to != null) {
                                                val ids = books.mapNotNull { it.id }
                                                change { api.updateCollection(collectionId, bookIds = moveItem(ids, index, to)) }
                                            }
                                        },
                                        onMoveDown = {
                                            val to = moveIndex(books.size, index, 1)
                                            if (to != null) {
                                                val ids = books.mapNotNull { it.id }
                                                change { api.updateCollection(collectionId, bookIds = moveItem(ids, index, to)) }
                                            }
                                        },
                                        onRemove = {
                                            val bookId = book.id
                                            if (bookId != null) change { api.removeBookFromCollection(collectionId, bookId) }
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showEdit && current != null && canEdit) {
        CreateNameDialog(
            title = "Edit collection",
            nameLabel = "Collection name",
            withDescription = true,
            busy = busy,
            initialName = current.name.orEmpty(),
            initialDescription = current.description.orEmpty(),
            confirmLabel = "Save",
            onDismiss = { showEdit = false },
            onCreate = { name, description ->
                showEdit = false
                change { api.updateCollection(collectionId, name = name, description = description) }
            },
        )
    }

    if (confirmDelete && canEdit) {
        ConfirmDeleteDialog(
            title = "Delete collection?",
            message = "\u201C$title\u201D is removed from the server. The books in it are not deleted.",
            busy = busy,
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    busy = true
                    actionError = null
                    try {
                        api.deleteCollection(collectionId)
                        onBack()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        actionError = e.message ?: "Could not delete this collection."
                    } finally {
                        busy = false
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}
