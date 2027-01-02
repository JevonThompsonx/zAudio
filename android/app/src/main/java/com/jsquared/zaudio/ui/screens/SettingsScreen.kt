package com.jsquared.zaudio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.store.AppSettings
import com.jsquared.zaudio.data.store.ThemeMode
import com.jsquared.zaudio.data.store.UiStyle
import com.jsquared.zaudio.ui.components.GroupedRow
import com.jsquared.zaudio.ui.components.Panel
import com.jsquared.zaudio.ui.components.PanelTone
import com.jsquared.zaudio.ui.components.SectionHeader
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val SKIP_BACK_OPTIONS = listOf(5, 10, 15, 30, 60)
private val SKIP_FORWARD_OPTIONS = listOf(10, 15, 30, 45, 60)

/**
 * App settings. Every change goes through [com.jsquared.zaudio.data.store.SettingsStore.update].
 */
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var confirmClearCache by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    fun update(transform: (AppSettings) -> AppSettings) = container.settingsStore.update(transform)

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
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionHeader(title = "Appearance")
                Panel(tone = PanelTone.QUIET) {
                    ChoiceRow(
                        label = "Theme mode",
                        options = listOf(
                            ThemeMode.SYSTEM to "System",
                            ThemeMode.LIGHT to "Light",
                            ThemeMode.DARK to "Dark",
                        ),
                        selected = settings.themeMode,
                        onSelect = { mode -> update { it.copy(themeMode = mode) } },
                    )
                    ChoiceRow(
                        label = "UI style",
                        options = listOf(
                            UiStyle.MATERIAL to "Material",
                            UiStyle.LIQUID_GLASS to "Liquid Glass",
                        ),
                        selected = settings.uiStyle,
                        onSelect = { style -> update { it.copy(uiStyle = style) } },
                    )
                    SwitchRow(
                        title = "Pure black (OLED)",
                        subtitle = "Black backgrounds in dark theme",
                        checked = settings.pureBlack,
                        onChange = { on -> update { it.copy(pureBlack = on) } },
                    )
                    SwitchRow(
                        title = "Dynamic color (Material You)",
                        subtitle = "Use colors from your wallpaper",
                        checked = settings.dynamicColor,
                        onChange = { on -> update { it.copy(dynamicColor = on) } },
                    )
                    SliderRow(
                        label = "Font size",
                        value = settings.fontScale,
                        range = 0.8f..1.5f,
                        steps = 13,
                        readout = "${(settings.fontScale * 100f).roundToInt()}%",
                        onCommit = { scale -> update { it.copy(fontScale = scale) } },
                    )
                }

                SectionHeader(title = "Player")
                Panel(tone = PanelTone.QUIET) {
                    ChoiceRow(
                        label = "Skip back",
                        options = SKIP_BACK_OPTIONS.map { seconds -> seconds to "${seconds}s" },
                        selected = settings.skipBackSeconds,
                        onSelect = { seconds -> update { it.copy(skipBackSeconds = seconds) } },
                    )
                    ChoiceRow(
                        label = "Skip forward",
                        options = SKIP_FORWARD_OPTIONS.map { seconds -> seconds to "${seconds}s" },
                        selected = settings.skipForwardSeconds,
                        onSelect = { seconds -> update { it.copy(skipForwardSeconds = seconds) } },
                    )
                    SliderRow(
                        label = "Default speed",
                        value = settings.defaultSpeed,
                        range = 0.5f..3.0f,
                        steps = 49,
                        readout = "${formatSpeed(settings.defaultSpeed)}x",
                        onCommit = { speed -> update { it.copy(defaultSpeed = speed) } },
                    )
                    SwitchRow(
                        title = "Sleep fade-out",
                        subtitle = "Lower the volume before the sleep timer pauses",
                        checked = settings.sleepFadeOut,
                        onChange = { on -> update { it.copy(sleepFadeOut = on) } },
                    )
                    SwitchRow(
                        title = "Shake to reset sleep timer",
                        subtitle = "Shake the phone to extend the timer",
                        checked = settings.shakeToReset,
                        onChange = { on -> update { it.copy(shakeToReset = on) } },
                    )
                    SwitchRow(
                        title = "Equalizer",
                        subtitle = "Apply the equalizer to playback",
                        checked = settings.equalizerEnabled,
                        onChange = { on ->
                            update { it.copy(equalizerEnabled = on) }
                            container.playerController.setEqualizerEnabled(on)
                        },
                    )
                }

                SectionHeader(title = "Downloads")
                Panel(tone = PanelTone.QUIET) {
                    SwitchRow(
                        title = "Wi-Fi or unmetered only",
                        subtitle = "Pause downloads on mobile data",
                        checked = settings.wifiOnlyDownloads,
                        onChange = { on -> update { it.copy(wifiOnlyDownloads = on) } },
                    )
                    SwitchRow(
                        title = "Auto-delete finished",
                        subtitle = "Remove a download when you have heard it to the end",
                        checked = settings.autoDeleteFinished,
                        onChange = { on -> update { it.copy(autoDeleteFinished = on) } },
                    )
                    GroupedRow(
                        title = "Where downloads are kept",
                        subtitle = "This app's own storage on this phone",
                    )
                }

                SectionHeader(title = "Library")
                Panel(tone = PanelTone.QUIET) {
                    SwitchRow(
                        title = "Grid view by default",
                        subtitle = "Off shows library items as lists",
                        checked = settings.gridView,
                        onChange = { on -> update { it.copy(gridView = on) } },
                    )
                }

                SectionHeader(title = "Storage & account")
                Panel(tone = PanelTone.QUIET) {
                    GroupedRow(
                        title = "Clear cache",
                        subtitle = "Removes cached server data. Unsynced listening sessions are kept.",
                        onClick = { confirmClearCache = true },
                    )
                    val signedIn = authState is AuthState.SignedIn
                    val signOutSubtitle = (authState as? AuthState.SignedIn)?.let { "Signed in as ${it.account.username}" }
                        ?: "Not signed in"
                    GroupedRow(
                        title = "Sign out",
                        subtitle = signOutSubtitle,
                        onClick = if (signedIn) ({ confirmSignOut = true }) else null,
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        )
    }

    if (confirmClearCache) {
        AlertDialog(
            onDismissRequest = { confirmClearCache = false },
            title = { Text("Clear cache?") },
            text = { Text("Cached server data will be removed. Unsynced listening sessions are kept.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearCache = false
                        container.cacheStore.clearCache()
                        scope.launch { snackbar.showSnackbar("Cache cleared") }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearCache = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("This removes the active account from this phone.") },
            icon = { Icon(Icons.Filled.Logout, contentDescription = null) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmSignOut = false
                        val activeId = container.authRepository.activeAccount()?.id
                        if (activeId != null) {
                            container.authRepository.removeAccount(activeId)
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Sign out") }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun <T> ChoiceRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, text) ->
                FilterChip(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    label = {
                        Text(text = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    GroupedRow(
        title = title,
        subtitle = subtitle,
        onClick = { onChange(!checked) },
        trailing = {
            // The row handles the tap and the semantics; the switch is visual only.
            Switch(checked = checked, onCheckedChange = null)
        },
    )
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    readout: String,
    onCommit: (Float) -> Unit,
) {
    // Dragging keeps a local draft; the store is written once the finger lifts.
    var draft by remember(value) { mutableStateOf(value) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = readout,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = draft.coerceIn(range.start, range.endInclusive),
            onValueChange = { raw -> draft = Math.round(raw * 20f) / 20f },
            onValueChangeFinished = { onCommit(draft) },
            valueRange = range,
            steps = steps,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun formatSpeed(speed: Float): String {
    val text = String.format(java.util.Locale.US, "%.2f", speed)
    return text.removeSuffix("0")
}
