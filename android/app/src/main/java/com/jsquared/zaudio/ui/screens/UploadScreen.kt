package com.jsquared.zaudio.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.AbsLibrary
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import com.jsquared.zaudio.ui.components.AppTextField
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.PrimaryButton
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file the owner picked: what the picker gave, and the name it has on the server. */
internal data class PickedFile(val uri: Uri, val name: String)

/** A title from a file name: the extension goes, underscores become spaces. */
internal fun guessTitle(fileName: String): String {
    val base = fileName.substringBeforeLast('.').replace('_', ' ').trim()
    return base.ifEmpty { fileName }
}

/** A guess may replace the title only while the owner has not typed one of their own. */
internal fun nextTitle(typed: String, previousGuess: String?, newGuess: String): String =
    if (typed.isBlank() || typed == previousGuess) newGuess else typed

/** Upload is possible with a library, a folder, at least one file and a title. Not while busy. */
internal fun canStartUpload(
    hasLibrary: Boolean,
    hasFolder: Boolean,
    fileCount: Int,
    title: String,
    busy: Boolean,
): Boolean = !busy && hasLibrary && hasFolder && fileCount > 0 && title.isNotBlank()

/** The words for a failed upload. */
internal fun uploadProblem(error: Throwable): String {
    if (error is ApiException && error.code == 413) {
        return "The server refused the file because it is too large."
    }
    if (error is ApiException) return error.message
    if (error is IllegalArgumentException) return error.message ?: "The upload was not started."
    return "The upload failed. Try again."
}

/** A file name that is safe to write on the phone and send to the server. */
internal fun safeFileName(name: String): String {
    val cleaned = name.replace(Regex("""[/\\:*?"<>|\u0000-\u001F]"""), "_").trim()
    return cleaned.ifEmpty { "file" }
}

private fun displayName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment ?: "file"

private fun copyToFolder(context: Context, picked: PickedFile, folder: File): File {
    val target = File(folder, safeFileName(picked.name))
    val input = context.contentResolver.openInputStream(picked.uri)
        ?: throw IllegalStateException("Could not open ${picked.name}.")
    input.use { source -> target.outputStream().use { source.copyTo(it) } }
    return target
}

/**
 * Upload a book: audio files, an optional cover, title, author, series, and a library folder.
 * Progress is real, the upload can be cancelled, and the files are copied only while it runs.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun UploadScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val libraries by container.libraries.collectAsStateWithLifecycle()
    val user by container.user.collectAsStateWithLifecycle()
    val mayUpload = user != null && container.canUpload()
    val isAdmin = container.isAdmin()

    var libraryId by rememberSaveable { mutableStateOf<String?>(null) }
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var guess by rememberSaveable { mutableStateOf<String?>(null) }
    var author by rememberSaveable { mutableStateOf("") }
    var series by rememberSaveable { mutableStateOf("") }
    var files by remember { mutableStateOf<List<PickedFile>>(emptyList()) }
    var cover by remember { mutableStateOf<PickedFile?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var uploadJob by remember { mutableStateOf<Job?>(null) }
    val progress = remember { MutableStateFlow<Float?>(null) }
    val fraction by progress.collectAsStateWithLifecycle()

    val library: AbsLibrary? = libraries.firstOrNull { it.id == libraryId } ?: libraries.firstOrNull()
    val folder = library?.folders?.firstOrNull { it.id == folderId } ?: library?.folders?.firstOrNull()
    val busy = uploadJob?.isActive == true
    val ready = canStartUpload(
        hasLibrary = library != null,
        hasFolder = folder != null,
        fileCount = files.size,
        title = title,
        busy = busy,
    )

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                uris.map { PickedFile(it, displayName(context, it)) }
            }
            files = picked
            val first = picked.first().name
            val newGuess = guessTitle(first)
            title = nextTitle(typed = title, previousGuess = guess, newGuess = newGuess)
            guess = newGuess
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            cover = withContext(Dispatchers.IO) { PickedFile(uri, displayName(context, uri)) }
        }
    }

    fun upload() {
        val chosenLibrary = library ?: return
        val chosenFolder = folder ?: return
        val allFiles = files + listOfNotNull(cover)
        errorMessage = null
        notice = null
        progress.value = 0f
        uploadJob = scope.launch {
            val staging = File(context.cacheDir, "upload-${UUID.randomUUID()}")
            try {
                val copies = withContext(Dispatchers.IO) {
                    staging.mkdirs()
                    allFiles.mapIndexed { index, picked ->
                        copyToFolder(context, picked, File(staging, "$index").apply { mkdirs() })
                    }
                }
                container.apiClient().uploadBook(
                    libraryId = chosenLibrary.id.orEmpty(),
                    folderId = chosenFolder.id.orEmpty(),
                    title = title.trim(),
                    author = author.trim(),
                    series = series.trim(),
                    files = copies,
                    onProgress = { sent, total ->
                        if (total > 0L) progress.update { sent.toFloat() / total.toFloat() }
                    },
                )
                if (isAdmin) {
                    // Only an admin may scan. A server that watches its folders finds the files by itself.
                    try {
                        container.apiClient().scanLibrary(chosenLibrary.id.orEmpty())
                    } catch (scanFailure: CancellationException) {
                        throw scanFailure
                    } catch (scanFailure: Exception) {
                        // The files arrived; a later scan lists them.
                        Diagnostics.log("Upload", "The library scan after the upload failed: ${scanFailure.message}")
                    }
                }
                files = emptyList()
                cover = null
                guess = null
                notice = "Upload finished."
            } catch (failure: CancellationException) {
                notice = "Upload cancelled."
                throw failure
            } catch (failure: Exception) {
                errorMessage = "Upload failed: ${uploadProblem(failure)}"
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { staging.deleteRecursively() }
                progress.value = null
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = "Upload a book",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (!mayUpload) {
                Panel(tone = PanelTone.STOP, modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Your account may not upload books on this server.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                return@Column
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (libraries.isEmpty()) {
                    Text(
                        text = "No library is loaded yet. Go back and try again.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SectionHeader(title = "Library")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    libraries.forEach { option ->
                        FilterChip(
                            selected = option.id == library?.id,
                            onClick = {
                                libraryId = option.id
                                folderId = null
                            },
                            enabled = !busy,
                            label = { Text(option.name.orEmpty()) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }

                SectionHeader(title = "Folder")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    library?.folders.orEmpty().forEach { option ->
                        FilterChip(
                            selected = option.id == folder?.id,
                            onClick = { folderId = option.id },
                            enabled = !busy,
                            label = { Text(option.fullPath ?: option.id.orEmpty()) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }

                SectionHeader(title = "Files")
                Panel(tone = PanelTone.QUIET) {
                    QuietButton(
                        label = if (files.isEmpty()) "Choose audio files" else "Choose other audio files",
                        onClick = { audioPicker.launch(arrayOf("audio/*")) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (files.isEmpty()) {
                        Text(
                            text = "No audio file chosen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    files.forEach { picked ->
                        Text(
                            text = picked.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QuietButton(
                            label = if (cover == null) "Choose cover image" else "Choose other cover",
                            onClick = { coverPicker.launch("image/*") },
                            enabled = !busy,
                        )
                        cover?.let { picked ->
                            Text(
                                text = picked.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            )
                            IconButton(
                                onClick = { cover = null },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "Remove cover image")
                            }
                        }
                    }
                }

                SectionHeader(title = "Book")
                Panel {
                    AppTextField(
                        value = title,
                        onValueChange = {
                            title = it
                            guess = null
                        },
                        label = "Title",
                        modifier = Modifier.fillMaxWidth(),
                        isError = title.isBlank() && files.isNotEmpty(),
                    )
                    AppTextField(
                        value = author,
                        onValueChange = { author = it },
                        label = "Author (optional)",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AppTextField(
                        value = series,
                        onValueChange = { series = it },
                        label = "Series (optional)",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                fraction?.let { value ->
                    Text(
                        text = "Uploading ${(value * 100f).toInt().coerceIn(0, 100)}%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    LinearProgressIndicator(progress = { value }, modifier = Modifier.fillMaxWidth())
                    QuietButton(
                        label = "Cancel upload",
                        onClick = { uploadJob?.cancel() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                PrimaryButton(
                    label = "Upload",
                    onClick = { upload() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = ready,
                )

                notice?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                errorMessage?.let { message ->
                    ErrorBanner(
                        message = message,
                        onRetry = { upload() },
                        onDismiss = { errorMessage = null },
                    )
                }
            }
        }
    }
}
