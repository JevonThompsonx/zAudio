package com.jsquared.zaudio.ui.screens.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsDirectCalls
import com.jsquared.zaudio.data.api.ServerBookmark
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.QuietButton
import com.jsquared.zaudio.ui.components.SectionHeader
import com.jsquared.zaudio.ui.screens.player.BookmarkBook
import com.jsquared.zaudio.ui.screens.player.NameDialog

/** A bookmark book for one item, using the account that is signed in now. */
internal fun itemBookmarkBook(container: AppContainer, itemId: String): BookmarkBook = BookmarkBook(
    itemId,
    AbsDirectCalls(
        baseUrl = { container.authRepository.activeBaseUrl() },
        headers = { container.authRepository.authHeaders() },
        http = AbsApiClient.sharedClient(container.authRepository.activeAccount()?.trustAllCerts ?: false),
        onUnauthorized = { container.authRepository.refreshActiveToken() },
    ),
)

/**
 * The bookmarks of a book: list, play from one, rename, remove. [onAddHere] is null when this
 * book is not the one in the player, so there is no place to bookmark.
 */
@Composable
internal fun BookmarksSection(
    state: BookmarkBook.State,
    onAddHere: (() -> Unit)?,
    onPlayAt: (ServerBookmark) -> Unit,
    onRename: (ServerBookmark, String) -> Unit,
    onRemove: (ServerBookmark) -> Unit,
    onRetry: () -> Unit,
) {
    var renaming by remember { mutableStateOf<ServerBookmark?>(null) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel(modifier = Modifier.fillMaxWidth()) {
            SectionHeader(title = "Bookmarks")
            if (onAddHere != null) {
                QuietButton(
                    label = "Add bookmark at current position",
                    icon = Icons.Rounded.BookmarkAdd,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onAddHere,
                )
            }
            state.message?.let { message -> ErrorBanner(message = message, onRetry = onRetry) }
            when {
                !state.loaded && state.loading -> Text(
                    text = "Loading bookmarks\u2026",
                    style = MaterialTheme.typography.bodyMedium,
                )
                state.loaded && state.marks.isEmpty() -> Text(
                    text = "No bookmarks yet.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        state.marks.forEach { mark ->
            val time = formatDurationMs((mark.timeSec * 1000.0).toLong())
            GroupedRow(
                title = mark.title.ifBlank { "Bookmark" },
                subtitle = time,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onPlayAt(mark) },
                trailing = {
                    Row {
                        IconButton(onClick = { renaming = mark }, enabled = !state.busy) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename bookmark at $time")
                        }
                        IconButton(onClick = { onRemove(mark) }, enabled = !state.busy) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Remove bookmark at $time")
                        }
                    }
                },
            )
        }
    }

    renaming?.let { mark ->
        NameDialog(
            title = "Rename bookmark",
            message = "Bookmark at ${formatDurationMs((mark.timeSec * 1000.0).toLong())}",
            initial = mark.title,
            confirmLabel = "Save",
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                onRename(mark, name)
            },
        )
    }
}
