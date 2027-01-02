package com.jsquared.zaudio.ui.screens.assistant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.assistant.Pick
import com.jsquared.zaudio.assistant.PickReason
import com.jsquared.zaudio.assistant.ReadState
import com.jsquared.zaudio.ui.components.CoverImage
import com.jsquared.zaudio.ui.components.ErrorBanner
import kotlin.random.Random

@Composable
fun WhatNextTab(
    state: AssistantState,
    authHeaders: Map<String, String>,
    onOpenItem: (String) -> Unit,
) {
    val ui by state.whatNext.collectAsStateWithLifecycle()

    when {
        ui.loading && ui.picks.isEmpty() -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Text("Loading suggestions…", modifier = Modifier.padding(top = 12.dp))
            }
        }

        ui.error != null && ui.picks.isEmpty() -> {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                ErrorBanner(message = ui.error ?: "Something went wrong.", onRetry = { state.loadWhatNext() })
            }
        }

        ui.picks.isEmpty() -> {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Finish a book and suggestions appear here.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }

        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "surprise") {
                    Button(
                        onClick = {
                            val notStarted = ui.books.filter { it.state == ReadState.NOT_STARTED }
                            if (notStarted.isNotEmpty()) {
                                onOpenItem(notStarted[Random.nextInt(notStarted.size)].id)
                            }
                        },
                        enabled = ui.books.any { it.state == ReadState.NOT_STARTED },
                    ) {
                        Text("Surprise me")
                    }
                }
                if (ui.error != null) {
                    item(key = "error") {
                        ErrorBanner(message = ui.error ?: "Something went wrong.", onRetry = { state.loadWhatNext() })
                    }
                }
                items(ui.picks, key = { it.book.id }) { pick ->
                    PickRow(
                        pick = pick,
                        coverUrl = state.library.coverUrl(pick.book.id),
                        authHeaders = authHeaders,
                        onOpenItem = onOpenItem,
                    )
                }
            }
        }
    }
}

@Composable
private fun PickRow(
    pick: Pick,
    coverUrl: String,
    authHeaders: Map<String, String>,
    onOpenItem: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = { onOpenItem(pick.book.id) })
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(
            coverUrl = coverUrl,
            authHeaders = authHeaders,
            contentDescription = "Cover for ${pick.book.title}",
            modifier = Modifier.size(64.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(pick.book.title, style = MaterialTheme.typography.titleMedium)
            val author = pick.book.author
            if (author.isNotEmpty()) {
                Text(author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                reasonText(pick),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun reasonText(pick: Pick): String = when (pick.reason) {
    PickReason.NEXT_IN_SERIES -> "Next in ${pick.detail}"
    PickReason.SAME_AUTHOR -> "You finished ${pick.detail} before"
    PickReason.SAME_GENRE -> "You often finish ${pick.detail}"
}
