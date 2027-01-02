package com.jsquared.zaudio.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.BuildConfig
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.SectionHeader
import kotlinx.coroutines.launch

internal const val ZAUDIO_SOURCE_URL = "https://github.com/JevonThompsonx/zAudio"
internal const val STORII_URL = "https://github.com/likhithpraveenk/storii"
internal const val AUDIOBOOKSHELF_URL = "https://github.com/advplyr/audiobookshelf"

/**
 * About screen: version, license, source code, thanks, server compatibility and privacy.
 */
@Composable
fun AboutScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    fun openLink(url: String) {
        val opened = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.isSuccess
        if (!opened) scope.launch { snackbar.showSnackbar("No browser can open this link.") }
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
                    text = "About",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Panel(tone = PanelTone.CARE) {
                    Text(
                        text = "zAudio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }

                Panel {
                    Text(
                        text = "License",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "zAudio is free software, licensed under the GNU General Public License v3.0 (GPL-3.0). " +
                            "You may run, study, share and change it under the terms of that license.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SectionHeader(title = "Source")
                Panel(tone = PanelTone.QUIET) {
                    GroupedRow(
                        title = "Source code",
                        subtitle = ZAUDIO_SOURCE_URL,
                        onClick = { openLink(ZAUDIO_SOURCE_URL) },
                    )
                }

                SectionHeader(title = "Thanks")
                Panel(tone = PanelTone.QUIET) {
                    Text(
                        text = "zAudio began as a fork of Storii by likhithpraveenk.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    GroupedRow(
                        title = "Storii",
                        subtitle = STORII_URL,
                        onClick = { openLink(STORII_URL) },
                    )
                    Text(
                        text = "zAudio talks to Audiobookshelf, made by advplyr.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    GroupedRow(
                        title = "Audiobookshelf",
                        subtitle = AUDIOBOOKSHELF_URL,
                        onClick = { openLink(AUDIOBOOKSHELF_URL) },
                    )
                }

                Panel {
                    Text(
                        text = "Compatibility",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "zAudio is a client for Audiobookshelf servers. Some features depend on the " +
                            "version of the Audiobookshelf server you connect to.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Panel {
                    Text(
                        text = "Privacy",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "zAudio has no analytics and no trackers. Your data stays on this device and on " +
                            "the Audiobookshelf server you sign in to.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
