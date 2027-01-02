package com.jsquared.zaudio.ui.screens.assistant

import com.jsquared.zaudio.ui.counted
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.assistant.BookInfo
import com.jsquared.zaudio.assistant.Issue
import com.jsquared.zaudio.assistant.Missing
import com.jsquared.zaudio.assistant.Rename
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.ErrorBanner

@Composable
fun TidyTab(
    state: AssistantState,
    authHeaders: Map<String, String>,
    onOpenItem: (String) -> Unit,
) {
    val ui by state.tidy.collectAsStateWithLifecycle()
    val renameIssues = remember(ui.issues) { ui.issues.filter { it.betterTitle != null } }
    var selectedIds by rememberSaveable(ui.issues) { mutableStateOf(renameIssues.map { it.book.id }.toSet()) }
    var confirm by remember { mutableStateOf(false) }

    val selectedRenames = renameIssues
        .filter { selectedIds.contains(it.book.id) }
        .map { issue -> Rename(issue.book.id, issue.book.title, issue.betterTitle ?: issue.book.title) }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Change ${counted(selectedRenames.size, "title")}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This changes the title on your server. You can undo it right after.")
                    selectedRenames.take(8).forEach { rename ->
                        Text("• ${rename.from} → ${rename.to}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (selectedRenames.size > 8) {
                        Text("…and ${selectedRenames.size - 8} more.")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirm = false
                        state.renameSelected(selectedRenames)
                    },
                ) { Text("Change titles") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Cancel") }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ui.loading && ui.books.isEmpty()) {
            item(key = "loading") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Text("Looking through your library…")
                }
            }
        }

        if (ui.error != null) {
            item(key = "error") {
                ErrorBanner(message = ui.error ?: "Something went wrong.", onRetry = { state.loadTidy() })
            }
        }

        if (!state.canEdit) {
            item(key = "read-only") {
                Text(
                    "You can look, but this account cannot change books on the server.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (ui.busy) {
            item(key = "busy") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Text("Working…")
                }
            }
        }

        val renamed = ui.renamed
        if (renamed != null && !renamed.undone) {
            item(key = "renamed") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Changed ${renamed.done.size} of ${counted(renamed.total, "title")}.")
                    if (renamed.done.isNotEmpty() && state.canEdit) {
                        OutlinedButton(onClick = { state.undoRename() }, enabled = !ui.busy) {
                            Text("Undo")
                        }
                    }
                }
            }
        }

        if (!ui.loading && ui.issues.isEmpty() && ui.duplicates.isEmpty()) {
            item(key = "empty") {
                Text("Every book has its details.")
            }
        }

        if (renameIssues.isNotEmpty()) {
            item(key = "titles-header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Titles that could be cleaner", style = MaterialTheme.typography.titleMedium)
                    if (state.canEdit) {
                        Button(
                            onClick = { confirm = true },
                            enabled = !ui.busy && selectedRenames.isNotEmpty(),
                        ) {
                            Text("Change ${counted(selectedRenames.size, "title")}")
                        }
                    }
                }
            }
            items(renameIssues, key = { "rename-${it.book.id}" }) { issue ->
                val book = issue.book
                val better = issue.betterTitle ?: return@items
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.canEdit) {
                        Checkbox(
                            checked = selectedIds.contains(book.id),
                            onCheckedChange = { checked ->
                                selectedIds = if (checked) selectedIds + book.id else selectedIds - book.id
                            },
                            enabled = !ui.busy,
                        )
                    }
                    CoverImage(
                        coverUrl = state.library.coverUrl(book.id),
                        authHeaders = authHeaders,
                        contentDescription = "Cover for ${book.title}",
                        modifier = Modifier.size(56.dp),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(role = Role.Button, onClick = { onOpenItem(book.id) })
                            .padding(start = 12.dp),
                    ) {
                        Text(better, style = MaterialTheme.typography.titleSmall)
                        Text("Was: ${book.title}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        val missingIssues = ui.issues.filter { it.missing.isNotEmpty() }
        if (missingIssues.isNotEmpty()) {
            item(key = "missing-header") {
                Text("Books with something missing", style = MaterialTheme.typography.titleMedium)
            }
            items(missingIssues, key = { "missing-${it.book.id}" }) { issue ->
                MissingRow(
                    issue = issue,
                    coverUrl = state.library.coverUrl(issue.book.id),
                    authHeaders = authHeaders,
                    canEdit = state.canEdit,
                    busy = ui.busy,
                    suggestion = ui.suggestions[issue.book.id],
                    suggesting = ui.suggesting.contains(issue.book.id),
                    onOpenItem = onOpenItem,
                    onSuggest = { state.suggestGenres(issue.book) },
                    onApply = { genres -> state.applyGenres(issue.book, genres) },
                )
            }
        }

        if (ui.duplicates.isNotEmpty()) {
            item(key = "dups-header") {
                Text("Possible duplicates", style = MaterialTheme.typography.titleMedium)
            }
            items(ui.duplicates.size, key = { "dup-$it" }) { index ->
                val group = ui.duplicates[index]
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Same title and author",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    group.forEach { book ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button, onClick = { onOpenItem(book.id) })
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CoverImage(
                                coverUrl = state.library.coverUrl(book.id),
                                authHeaders = authHeaders,
                                contentDescription = "Cover for ${book.title}",
                                modifier = Modifier.size(44.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(book.title, style = MaterialTheme.typography.bodyLarge)
                                Text(book.author.ifEmpty { "Unknown author" }, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        item(key = "bottom-space") { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun MissingRow(
    issue: Issue,
    coverUrl: String,
    authHeaders: Map<String, String>,
    canEdit: Boolean,
    busy: Boolean,
    suggestion: List<String>?,
    suggesting: Boolean,
    onOpenItem: (String) -> Unit,
    onSuggest: () -> Unit,
    onApply: (List<String>) -> Unit,
) {
    val book = issue.book
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverImage(
                coverUrl = coverUrl,
                authHeaders = authHeaders,
                contentDescription = "Cover for ${book.title}",
                modifier = Modifier.size(56.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = { onOpenItem(book.id) })
                    .padding(start = 12.dp),
            ) {
                Text(book.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "Missing: ${issue.missing.joinToString { missingLabel(it) }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (issue.missing.contains(Missing.GENRES) && canEdit) {
            Column(modifier = Modifier.padding(start = 68.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (suggestion == null) {
                    OutlinedButton(onClick = onSuggest, enabled = !busy && !suggesting) {
                        Text(if (suggesting) "Suggesting…" else "Suggest genres")
                    }
                } else {
                    Text("Suggestion: ${suggestion.joinToString()}", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onApply(suggestion) }, enabled = !busy) { Text("Apply") }
                        OutlinedButton(onClick = onSuggest, enabled = !busy && !suggesting) { Text("Try again") }
                    }
                }
            }
        }
    }
}

private fun missingLabel(missing: Missing): String = when (missing) {
    Missing.AUTHOR -> "author"
    Missing.COVER -> "cover"
    Missing.DESCRIPTION -> "description"
    Missing.GENRES -> "genres"
}
