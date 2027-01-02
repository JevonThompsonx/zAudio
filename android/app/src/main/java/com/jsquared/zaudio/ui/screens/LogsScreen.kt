package com.jsquared.zaudio.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import kotlinx.coroutines.launch

/** The text to copy or share. Null when there is nothing logged yet. */
internal fun shareableLog(text: String): String? = text.takeIf { it.isNotBlank() }

/**
 * Recent in-app diagnostics lines. Every line is already redacted by [Diagnostics], so copying
 * and sharing the text does not send tokens or keys.
 */
@Composable
fun LogsScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var logText by remember { mutableStateOf(Diagnostics.readRecent()) }
    val scrollState = rememberScrollState()

    // Newest lines are at the end; keep the view pinned there after each refresh.
    LaunchedEffect(logText) { scrollState.scrollTo(scrollState.maxValue) }

    fun show(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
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
                    text = "Diagnostics logs",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { logText = Diagnostics.readRecent() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh logs")
                }
                IconButton(
                    onClick = {
                        val text = shareableLog(logText)
                        if (text == null) {
                            show("No log lines yet.")
                        } else if (copyToClipboard(context, text)) {
                            show("Log copied.")
                        } else {
                            show("The log could not be copied. Try again.")
                        }
                    },
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy log")
                }
                IconButton(
                    onClick = {
                        val text = shareableLog(logText)
                        if (text == null) {
                            show("No log lines yet.")
                        } else {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "zAudio log")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            val opened = runCatching {
                                context.startActivity(Intent.createChooser(intent, "Share zAudio log"))
                            }.isSuccess
                            if (!opened) show("No app can share the log.")
                        }
                    },
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "Share log")
                }
            }

            SelectionContainer(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = shareableLog(logText) ?: "No log lines yet.",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        )
    }
}

private fun copyToClipboard(context: Context, text: String): Boolean = runCatching {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return@runCatching false
    clipboard.setPrimaryClip(ClipData.newPlainText("zAudio log", text))
    true
}.getOrDefault(false)
