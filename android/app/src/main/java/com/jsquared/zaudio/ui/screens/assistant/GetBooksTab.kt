package com.jsquared.zaudio.ui.screens.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.assistant.FoundBook
import com.jsquared.zaudio.ui.components.ErrorBanner

@Composable
fun GetBooksTab(
    state: AssistantState,
    onOpenServers: () -> Unit,
) {
    val ui by state.getBooks.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(ui.query) }
    val hasZmedia = state.zmedia() != null

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!hasZmedia) {
            item(key = "no-zmedia") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("zMedia is not set up.", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Set up zMedia to search for books and ask for them.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onOpenServers) { Text("Set up zMedia") }
                }
            }
        } else {
            item(key = "search") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Search for a book") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { state.searchBooks(text) }),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { state.searchBooks(text) }, enabled = text.trim().isNotEmpty() && !ui.loading) {
                            Text("Search")
                        }
                        OutlinedButton(onClick = { state.loadAsked() }, enabled = !ui.askedLoading) {
                            Text("Refresh asked")
                        }
                    }
                }
            }
        }

        if (ui.loading) {
            item(key = "loading") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp))
                    Text("Searching…")
                }
            }
        }

        if (ui.error != null) {
            item(key = "error") {
                ErrorBanner(
                    message = ui.error ?: "Something went wrong.",
                    onRetry = {
                        if (ui.query.isNotBlank()) state.searchBooks(ui.query) else state.loadAsked()
                    },
                )
            }
        }

        if (ui.results.isNotEmpty()) {
            item(key = "results-header") {
                Text("Results", style = MaterialTheme.typography.titleMedium)
            }
            items(ui.results, key = { "result-${it.key}" }) { book ->
                ResultRow(
                    book = book,
                    requesting = ui.requesting.contains(book.key),
                    requested = ui.requested.contains(book.key),
                    onRequest = { state.requestBook(book) },
                )
            }
        } else if (!ui.loading && ui.query.isNotBlank() && ui.error == null && hasZmedia) {
            item(key = "no-results") {
                Text("No results.")
            }
        }

        if (ui.askedLoading) {
            item(key = "asked-loading") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp))
                    Text("Loading asked books…")
                }
            }
        }

        if (ui.asked.isNotEmpty()) {
            item(key = "asked-header") {
                Text("Asked for", style = MaterialTheme.typography.titleMedium)
            }
            items(ui.asked.size, key = { "asked-$it-${ui.asked[it].title}" }) { index ->
                val asked = ui.asked[index]
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(asked.title, style = MaterialTheme.typography.bodyLarge)
                    val detail = listOf(asked.state, asked.message).filter { it.isNotBlank() }.joinToString(" · ")
                    if (detail.isNotEmpty()) {
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item(key = "bottom-space") { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun ResultRow(
    book: FoundBook,
    requesting: Boolean,
    requested: Boolean,
    onRequest: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.bodyLarge)
            val by = book.by
            if (by.isNotBlank()) {
                Text(by, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (book.have) {
                Text("Already in your library", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        when {
            requested -> Text("Asked for", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            requesting -> CircularProgressIndicator(modifier = Modifier.height(20.dp))
            book.have -> {}
            else -> Button(onClick = onRequest) { Text("Ask for it") }
        }
    }
}
