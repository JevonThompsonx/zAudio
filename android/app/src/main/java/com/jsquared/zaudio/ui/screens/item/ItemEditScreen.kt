package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.ui.counted
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.data.api.AbsMetadataProviders
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.LoadingView
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import com.jsquared.zaudio.ui.screens.BrowseTopBar
import com.jsquared.zaudio.ui.screens.browseContentPadding
import com.jsquared.zaudio.ui.screens.browseScreenInsets
import com.jsquared.zaudio.ui.screens.browseWidth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Edit the details of a book or podcast. Only changed fields are sent, and the list of changes is
 * shown first. Removing the item from the library asks first and keeps the files unless told otherwise.
 */
@Composable
fun ItemEditScreen(
    container: AppContainer,
    itemId: String,
    onBack: () -> Unit,
    onRemoved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val api: AbsApiClient = remember(container) { container.apiClient() }
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val baseUrl = remember(authState) { container.authRepository.activeBaseUrl() }
    val authHeaders = remember(authState) { container.authRepository.authHeaders() }
    val user by container.user.collectAsStateWithLifecycle()
    val canUpdate = remember(user) { container.canUpdate() }
    val canDelete = remember(user) { container.canDelete() }

    var reloadKey by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf<AbsLibraryItem?>(null) }
    var original by remember { mutableStateOf<EditDraft?>(null) }
    var draft by remember { mutableStateOf(EditDraft()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var failedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var coverVersion by remember { mutableIntStateOf(0) }
    var pendingCover by remember { mutableStateOf<String?>(null) }
    var providers by remember { mutableStateOf<AbsMetadataProviders?>(null) }

    var askReview by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }
    var askRescan by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf(false) }
    var coverChange by remember { mutableStateOf<CoverChange?>(null) }
    var deleteFiles by remember { mutableStateOf(false) }

    LaunchedEffect(itemId, reloadKey) {
        loading = true
        loadError = null
        try {
            val item = api.getItem(itemId)
            loaded = item
            val form = draftFromItem(item)
            original = form
            draft = form
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Could not load this item."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(reloadKey) {
        if (providers == null) {
            try {
                providers = api.getMetadataProviders()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Could not load the metadata sources: ${e.message ?: "unknown error"}"
            }
        }
    }

    val item = loaded
    val isPodcast = item?.isPodcast == true
    val saved = original
    val changes = if (saved != null) editChanges(saved, draft, isPodcast) else emptyList()
    val dirty = changes.isNotEmpty() || pendingCover != null
    val problems = draftProblems(draft, isPodcast)

    BackHandler(enabled = dirty) { askLeave = true }

    // Runs one server change at a time. A failed change keeps the form and offers a retry.
    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            actionError = null
            failedAction = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "That did not work. Try again."
                failedAction = { runAction(block) }
            } finally {
                busy = false
            }
        }
    }

    suspend fun reloadItem() {
        val fresh = api.getItem(itemId)
        loaded = fresh
        val form = draftFromItem(fresh)
        original = form
        draft = form
    }

    fun save() {
        val current = item ?: return
        val before = original ?: return
        val body = editBody(before, draft, isPodcast, authorIds = authorIdsOf(current))
        val cover = pendingCover
        runAction {
            if (body != null) api.updateMediaMetadata(itemId, body.toString())
            if (cover != null) {
                api.uploadCoverFromUrl(itemId, cover)
                pendingCover = null
                coverVersion += 1
            }
            reloadItem()
            message = "Saved. The server has the new details."
        }
    }

    fun rescan() {
        runAction {
            api.scanItem(itemId)
            reloadItem()
            coverVersion += 1
            message = "Rescan finished. Details were reloaded from the files."
        }
    }

    Box(modifier = Modifier.fillMaxSize().browseScreenInsets()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BrowseTopBar(
                title = "Edit details",
                onBack = { if (dirty) askLeave = true else onBack() },
            )
            when {
                loading && item == null -> LoadingView(modifier = Modifier.weight(1f))
                item == null -> Column(modifier = Modifier.padding(16.dp)) {
                    ErrorBanner(message = loadError ?: "Could not load this item.", onRetry = { reloadKey += 1 })
                }
                else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        modifier = Modifier.browseWidth(),
                        contentPadding = browseContentPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!canUpdate) {
                            item(key = "no-rights") {
                                Panel(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Your account may not change details. You can look, but nothing can be saved.",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                        actionError?.let { text ->
                            item(key = "error") {
                                ErrorBanner(
                                    message = text,
                                    onRetry = failedAction,
                                    onDismiss = { actionError = null; failedAction = null },
                                )
                            }
                        }
                        message?.let { text ->
                            item(key = "message") {
                                Text(text = text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        item(key = "cover") {
                            CoverEditPanel(
                                item = item,
                                title = draft.title.ifBlank { item.displayTitle.orEmpty() },
                                author = draft.authors.split(",").firstOrNull()?.trim().orEmpty().ifEmpty { draft.author },
                                isPodcast = isPodcast,
                                baseUrl = baseUrl,
                                authHeaders = authHeaders,
                                coverVersion = coverVersion,
                                providers = providers?.providers,
                                canUpdate = canUpdate,
                                busy = busy,
                                onUseAddress = { url -> coverChange = replaceCover { api.uploadCoverFromUrl(itemId, url) } },
                                onUsePhoto = { uri ->
                                    coverChange = replaceCover {
                                        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                                        uploadPhoto(context, api, itemId, uri, mime)
                                    }
                                },
                                onUseSearchResult = { url -> coverChange = replaceCover { api.uploadCoverFromUrl(itemId, url) } },
                                onSearchCovers = { provider, title, author ->
                                    api.searchCovers(provider, itemId, title, author, isPodcast = isPodcast)
                                },
                                onRemoveCover = {
                                    coverChange = CoverChange(
                                        question = "Remove the cover?",
                                        effect = "The picture is removed from the server.",
                                        done = "Cover removed.",
                                    ) { api.removeCover(itemId) }
                                },
                            )
                        }

                        item(key = "fields") {
                            EditFieldsPanel(
                                draft = draft,
                                isPodcast = isPodcast,
                                enabled = canUpdate && !busy,
                                onChange = { draft = it },
                            )
                        }

                        if (!isPodcast) {
                            item(key = "match") {
                                MatchPanel(
                                    draft = draft,
                                    providers = providers?.providers?.books.orEmpty(),
                                    enabled = canUpdate && !busy,
                                    onSearch = { provider, title, author ->
                                        api.searchBooks(provider, itemId, title, author.ifBlank { null })
                                    },
                                    onApply = { form, cover ->
                                        draft = form
                                        pendingCover = cover
                                        message = "Fields taken from the match. Review the changes, then save."
                                    },
                                )
                            }
                        }

                        item(key = "save") {
                            Panel(modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    problems.forEach { text ->
                                        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                    }
                                    PrimaryButton(
                                        label = if (dirty) "Review ${counted(changes.size + (if (pendingCover != null) 1 else 0), "change")}" else "No changes yet",
                                        icon = Icons.Rounded.Save,
                                        enabled = canUpdate && !busy && dirty && problems.isEmpty(),
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { askReview = true },
                                    )
                                }
                            }
                        }

                        item(key = "maintenance") {
                            Panel(modifier = Modifier.fillMaxWidth()) {
                                SectionHeader(title = "Library")
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (canUpdate) {
                                        QuietButton(
                                            label = "Rescan from files",
                                            icon = Icons.Rounded.Sync,
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = { if (dirty) askRescan = true else rescan() },
                                        )
                                    }
                                    if (canDelete) {
                                        QuietButton(
                                            label = "Remove from library",
                                            icon = Icons.Rounded.DeleteForever,
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = { deleteFiles = false; askRemove = true },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (askReview) {
        AlertDialog(
            onDismissRequest = { askReview = false },
            title = { Text("Save these changes?") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    changes.forEach { change ->
                        Text(
                            text = "${change.label}: ${change.before} \u2192 ${change.after}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (pendingCover != null) {
                        Text(text = "Cover: a picture from the match", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askReview = false
                    save()
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { askReview = false }) { Text("Keep editing") } },
        )
    }

    coverChange?.let { change ->
        AlertDialog(
            onDismissRequest = { coverChange = null },
            title = { Text(change.question) },
            text = { Text(change.effect) },
            confirmButton = {
                TextButton(onClick = {
                    coverChange = null
                    runAction {
                        change.send()
                        coverVersion += 1
                        message = change.done
                    }
                }) { Text("Change") }
            },
            dismissButton = { TextButton(onClick = { coverChange = null }) { Text("Cancel") } },
        )
    }

    if (askLeave) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            title = { Text("Leave without saving?") },
            text = { Text("Your changes to this item are lost.") },
            confirmButton = {
                TextButton(onClick = {
                    askLeave = false
                    onBack()
                }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text("Stay") } },
        )
    }

    if (askRescan) {
        AlertDialog(
            onDismissRequest = { askRescan = false },
            title = { Text("Rescan and drop your edits?") },
            text = { Text("The files are read again. Your unsaved changes on this screen are dropped.") },
            confirmButton = {
                TextButton(onClick = {
                    askRescan = false
                    rescan()
                }) { Text("Rescan") }
            },
            dismissButton = { TextButton(onClick = { askRescan = false }) { Text("Cancel") } },
        )
    }

    if (askRemove) {
        val title = loaded?.displayTitle?.takeIf { it.isNotBlank() } ?: "this item"
        AlertDialog(
            onDismissRequest = { askRemove = false },
            title = { Text("Remove from library?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (deleteFiles) {
                            "\u201C$title\u201D leaves the library and its files are deleted from the server too. This cannot be undone."
                        } else {
                            "\u201C$title\u201D leaves the library. Its files stay on the server."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().toggleable(
                            value = deleteFiles,
                            role = Role.Checkbox,
                            onValueChange = { deleteFiles = it },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = deleteFiles, onCheckedChange = null)
                        Text(text = "Also delete the files on the server", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askRemove = false
                    runAction {
                        api.deleteItem(itemId, hard = deleteFiles)
                        onRemoved()
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { askRemove = false }) { Text("Cancel") } },
        )
    }
}

/** A cover change that waits for the person's yes. */
private class CoverChange(val question: String, val effect: String, val done: String, val send: suspend () -> Unit)

private fun replaceCover(send: suspend () -> Unit) = CoverChange(
    question = "Use this cover?",
    effect = "It replaces the present picture on the server.",
    done = "Cover changed.",
    send = send,
)

/** A text field for one form value. Errors are shown by the caller, not inside the field. */
@Composable
internal fun FormField(
    value: String,
    label: String,
    enabled: Boolean,
    singleLine: Boolean = true,
    onChange: (String) -> Unit,
) {
    AppTextField(
        value = value,
        onValueChange = onChange,
        label = label,
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A checkbox row with one big touch target. The whole line toggles. */
@Composable
internal fun FormToggle(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun EditFieldsPanel(
    draft: EditDraft,
    isPodcast: Boolean,
    enabled: Boolean,
    onChange: (EditDraft) -> Unit,
) {
    Panel(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(title = "Details")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isPodcast) {
                FormField(draft.title, "Title", enabled) { onChange(draft.copy(title = it)) }
                FormField(draft.author, "Author", enabled) { onChange(draft.copy(author = it)) }
                FormField(draft.description, "Description", enabled, singleLine = false) { onChange(draft.copy(description = it)) }
                FormField(draft.releaseDate, "Release date", enabled) { onChange(draft.copy(releaseDate = it)) }
                FormField(draft.genres, "Genres, separated by commas", enabled) { onChange(draft.copy(genres = it)) }
                FormField(draft.tags, "Tags, separated by commas", enabled) { onChange(draft.copy(tags = it)) }
                FormField(draft.language, "Language", enabled) { onChange(draft.copy(language = it)) }
                FormField(draft.feedUrl, "Feed address", enabled) { onChange(draft.copy(feedUrl = it)) }
                FormField(draft.imageUrl, "Image address", enabled) { onChange(draft.copy(imageUrl = it)) }
                FormField(draft.itunesPageUrl, "Apple Podcasts page address", enabled) { onChange(draft.copy(itunesPageUrl = it)) }
                FormField(draft.itunesId, "Apple Podcasts ID", enabled) { onChange(draft.copy(itunesId = it)) }
                FormField(draft.itunesArtistId, "Apple artist ID", enabled) { onChange(draft.copy(itunesArtistId = it)) }
                FormField(draft.podcastType, "Type, for example episodic or serial", enabled) { onChange(draft.copy(podcastType = it)) }
                FormField(draft.maxEpisodesToKeep, "Episodes to keep (0 for no limit)", enabled) { onChange(draft.copy(maxEpisodesToKeep = it)) }
                FormField(draft.maxNewEpisodesToDownload, "New episodes to download (0 for no limit)", enabled) {
                    onChange(draft.copy(maxNewEpisodesToDownload = it))
                }
                FormToggle("Explicit", draft.explicit, enabled) { onChange(draft.copy(explicit = it)) }
                FormToggle("Download new episodes automatically", draft.autoDownloadEpisodes, enabled) {
                    onChange(draft.copy(autoDownloadEpisodes = it))
                }
            } else {
                FormField(draft.title, "Title", enabled) { onChange(draft.copy(title = it)) }
                FormField(draft.subtitle, "Subtitle", enabled) { onChange(draft.copy(subtitle = it)) }
                FormField(draft.authors, "Authors, separated by commas", enabled) { onChange(draft.copy(authors = it)) }
                FormField(draft.narrators, "Narrators, separated by commas", enabled) { onChange(draft.copy(narrators = it)) }
                SeriesEditor(draft.series, enabled) { onChange(draft.copy(series = it)) }
                FormField(draft.genres, "Genres, separated by commas", enabled) { onChange(draft.copy(genres = it)) }
                FormField(draft.tags, "Tags, separated by commas", enabled) { onChange(draft.copy(tags = it)) }
                FormField(draft.year, "Year", enabled) { onChange(draft.copy(year = it)) }
                FormField(draft.publisher, "Publisher", enabled) { onChange(draft.copy(publisher = it)) }
                FormField(draft.language, "Language", enabled) { onChange(draft.copy(language = it)) }
                FormField(draft.isbn, "ISBN", enabled) { onChange(draft.copy(isbn = it)) }
                FormField(draft.asin, "ASIN", enabled) { onChange(draft.copy(asin = it)) }
                FormField(draft.description, "Description", enabled, singleLine = false) { onChange(draft.copy(description = it)) }
                FormToggle("Explicit", draft.explicit, enabled) { onChange(draft.copy(explicit = it)) }
                FormToggle("Abridged", draft.abridged, enabled) { onChange(draft.copy(abridged = it)) }
            }
        }
    }
}

/** Series with their numbers. Each row is one series; an empty name is removed when saved. */
@Composable
private fun SeriesEditor(series: List<SeriesField>, enabled: Boolean, onChange: (List<SeriesField>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        series.forEachIndexed { index, field ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextField(
                    value = field.name,
                    onValueChange = { name ->
                        onChange(series.toMutableList().also { it[index] = field.copy(name = name) })
                    },
                    label = "Series",
                    modifier = Modifier.weight(1f),
                )
                AppTextField(
                    value = field.sequence,
                    onValueChange = { number ->
                        onChange(series.toMutableList().also { it[index] = field.copy(sequence = number) })
                    },
                    label = "Number",
                    modifier = Modifier.width(96.dp),
                )
                IconButton(
                    onClick = { onChange(series.toMutableList().also { it.removeAt(index) }) },
                    enabled = enabled,
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove series ${field.name.ifBlank { "" }}".trim())
                }
            }
        }
        QuietButton(
            label = "Add series",
            icon = Icons.Rounded.Add,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onChange(series + SeriesField("", "")) },
        )
    }
}

private suspend fun uploadPhoto(
    context: android.content.Context,
    api: AbsApiClient,
    itemId: String,
    uri: android.net.Uri,
    mime: String,
) {
    val file = java.io.File(context.cacheDir, "cover-upload")
    try {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("The picture could not be opened.")
            input.use { source -> file.outputStream().use { target -> source.copyTo(target) } }
        }
        api.uploadCoverFile(itemId, file, mimeType = mime)
    } finally {
        file.delete()
    }
}
