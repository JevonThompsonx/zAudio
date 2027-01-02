package com.jsquared.zaudio.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.playback.EqualizerState
import kotlin.math.abs
import kotlin.math.roundToInt

private val PRESET_NAMES = listOf("Flat", "Voice")
private const val BAND_MIN_MB = -1500f
private const val BAND_MAX_MB = 1500f

/**
 * The equalizer of the phone, for the sound of the book. Levels are in millibels; the sheet shows
 * decibels. When the phone gives no equalizer, the sheet says so and changes nothing.
 */
@Composable
fun EqualizerSheet(
    state: EqualizerState,
    audioSessionId: Int,
    onEnabledChange: (Boolean) -> Unit,
    onPreset: (Int) -> Unit,
    onBand: (band: Int, levelMb: Float) -> Unit,
) {
    val notice = equalizerNotice(audioSessionId, state.bandLevels.size)
    val canChange = notice == null
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = state.enabled,
                    enabled = canChange,
                    role = Role.Switch,
                    onValueChange = onEnabledChange,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Equalizer",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = state.enabled, onCheckedChange = null, enabled = canChange)
        }
        if (notice != null) {
            Text(
                text = notice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            PresetsAndBands(state, onPreset, onBand)
        }
    }
}

@Composable
private fun PresetsAndBands(
    state: EqualizerState,
    onPreset: (Int) -> Unit,
    onBand: (band: Int, levelMb: Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Presets",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PRESET_NAMES.forEachIndexed { index, name ->
                FilterChip(
                    selected = state.presetIndex == index,
                    onClick = { onPreset(index) },
                    label = { Text(name) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Text(
            text = "Bands",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.bandLevels.forEachIndexed { index, level ->
            val label = "Band ${index + 1}"
            val db = formatDecibels(level)
            Column {
                Text(
                    text = "$label  $db",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = level.toFloat().coerceIn(BAND_MIN_MB, BAND_MAX_MB),
                    onValueChange = { onBand(index, it) },
                    valueRange = BAND_MIN_MB..BAND_MAX_MB,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "$label, $db" },
                )
            }
        }
    }
}

/** Formats a band level in millibels as decibels, for example "+3 dB" or "-1.5 dB". */
fun formatDecibels(levelMb: Int): String {
    val tenths = (levelMb / 100f * 10f).roundToInt()
    if (tenths == 0) return "0 dB"
    val sign = if (tenths > 0) "+" else "-"
    val magnitude = abs(tenths)
    return if (magnitude % 10 == 0) "$sign${magnitude / 10} dB" else "$sign${magnitude / 10}.${magnitude % 10} dB"
}
