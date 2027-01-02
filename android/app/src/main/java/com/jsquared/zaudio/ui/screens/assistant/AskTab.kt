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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.assistant.AiTier
import com.jsquared.zaudio.assistant.BookInfo
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.ErrorBanner

@Composable
fun AskTab(
    state: AssistantState,
    authHeaders: Map<String, String>,
    onOpenItem: (String) -> Unit,
) {
    val ui by state.ask.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(ui.input) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "input") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("What are you in the mood for?") },
                    placeholder = { Text("A short fantasy I have not started") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { state.ask(text) }),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { state.ask(text) }, enabled = text.trim().isNotEmpty() && !ui.loading) {
                        Text("Ask")
                    }
                    OutlinedButton(
                        onClick = { state.askModel(text) },
                        enabled = text.trim().isNotEmpty() && !ui.loading,
                    ) {
                        Text("Ask the model")
                    }
                    if (ui.loading) {
                        OutlinedButton(onClick = { state.stopAsking() }) {
                            Text("Stop")
                        }
                    }
                }
            }
        }

        if (ui.loading) {
            item(key = "loading") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Thinking…")
                }
            }
        }

        if (ui.error != null) {
            item(key = "error") {
                val answer = ui.answer
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ErrorBanner(message = ui.error ?: "Something went wrong.")
                    if (answer != null && answer.books.isNotEmpty()) {
                        Text("Showing the rules result instead.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        val answer = ui.answer
        if (answer != null) {
            item(key = "meta") {
                val source = when (answer.tier) {
                    AiTier.PHONE -> "Read by a model on this phone"
                    AiTier.SERVER -> "Read by a model on your server"
                    null -> "Read by simple rules"
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(counted(answer.books.size, "book"), style = MaterialTheme.typography.titleSmall)
                    Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (answer.closest) {
                        Text(
                            "No exact match. These come closest.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (answer.books.isEmpty()) {
                item(key = "empty") {
                    Text("Nothing fits. Try fewer words.")
                }
            } else {
                items(answer.books, key = { "book-${it.id}" }) { book ->
                    BookRow(
                        book = book,
                        coverUrl = state.library.coverUrl(book.id),
                        authHeaders = authHeaders,
                        onOpenItem = onOpenItem,
                    )
                }
            }
        } else if (!ui.loading && ui.error == null) {
            item(key = "hint") {
                Text(
                    "Try something like “short fantasy I have not started” or “something by the same author”.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item(key = "bottom-space") { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun BookRow(
    book: BookInfo,
    coverUrl: String,
    authHeaders: Map<String, String>,
    onOpenItem: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = { onOpenItem(book.id) })
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(
            coverUrl = coverUrl,
            authHeaders = authHeaders,
            contentDescription = "Cover for ${book.title}",
            modifier = Modifier.size(56.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium)
            val author = book.author
            if (author.isNotEmpty()) {
                Text(author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
