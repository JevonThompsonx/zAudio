package com.jsquared.zaudio.ui.screens.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.data.api.ServerBookmark
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.ui.components.AppTextField

/**
 * The bookmarks of the book that plays. Tapping one seeks there. Add, rename and remove go to the
 * server, and the list shows the result. [onAdd] gets the name; [onRename] gets the mark and name.
 */
@Composable
fun BookmarksSheet(
    state: BookmarkBook.State,
    chapterTitle: String?,
    positionMs: Long,
    onAdd: (name: String) -> Unit,
    onSeek: (ServerBookmark) -> Unit,
    onRename: (ServerBookmark, name: String) -> Unit,
    onRemove: (ServerBookmark) -> Unit,
    onReload: () -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ServerBookmark?>(null) }
    Column(
        modifier = Modifier.padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Bookmarks",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        state.message?.let { message ->
            Column(modifier = Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(
                    onClick = onReload,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Try again")
                }
            }
        }
        if (state.loading && !state.loaded) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.size(12.dp))
                Text(
                    text = "Loading bookmarks...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (state.loaded && state.marks.isEmpty()) {
            Text(
                text = "No bookmarks yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        Row(modifier = Modifier.padding(horizontal = 24.dp)) {
            OutlinedButton(
                onClick = { adding = true },
                enabled = !state.busy,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Add bookmark here")
            }
        }
        state.marks.forEach { mark ->
            BookmarkRow(
                mark = mark,
                enabled = !state.busy,
                onSeek = { onSeek(mark) },
                onRename = { renaming = mark },
                onRemove = { onRemove(mark) },
            )
        }
    }

    if (adding) {
        val fallback = defaultBookmarkName(chapterTitle, positionMs)
        NameDialog(
            title = "Add bookmark",
            message = "At ${formatDurationMs(positionMs)}",
            initial = fallback,
            confirmLabel = "Save",
            onDismiss = { adding = false },
            onConfirm = { typed ->
                adding = false
                onAdd(bookmarkNameOrDefault(typed, fallback))
            },
        )
    }
    renaming?.let { mark ->
        NameDialog(
            title = "Rename bookmark",
            message = "At ${formatDurationMs((mark.timeSec * 1000).toLong())}",
            initial = mark.title,
            confirmLabel = "Rename",
            onDismiss = { renaming = null },
            onConfirm = { typed ->
                renaming = null
                onRename(mark, bookmarkNameOrDefault(typed, mark.title))
            },
        )
    }
}

@Composable
private fun BookmarkRow(
    mark: ServerBookmark,
    enabled: Boolean,
    onSeek: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    val time = formatDurationMs((mark.timeSec * 1000).toLong())
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onSeek)
                .semantics(mergeDescendants = true) { contentDescription = "Go to ${mark.title}, at $time" }
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = mark.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = time,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(
            onClick = onRename,
            enabled = enabled,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Filled.Edit, contentDescription = "Rename bookmark ${mark.title}")
        }
        IconButton(
            onClick = onRemove,
            enabled = enabled,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Filled.Delete, contentDescription = "Remove bookmark ${mark.title}")
        }
    }
}

/** A dialog with one name field. Save sends what was typed; empty text is left to the caller. */
@Composable
fun NameDialog(
    title: String,
    message: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Name",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}
