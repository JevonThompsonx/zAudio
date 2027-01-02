package com.jsquared.zaudio.playback

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Snapshot of the equalizer and loudness enhancer state.
 */
data class EqualizerState(
    val enabled: Boolean = false,
    val presetIndex: Int = -1,
    val boost: Float = 0.0f,
    val bandLevels: List<Int> = emptyList(),
)

class EqualizerController {
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var enabled: Boolean = false
    private var presetIndex: Int = -1
    private var boost: Float = 0.0f
    private var audioSessionId: Int = -1
    private val bandLevels: MutableList<Int> = mutableListOf()

    // Band levels in dB for the known presets, used by setPreset.
    private val presets: List<List<Int>> =
        listOf(
            listOf(0, 0, 0, 0, 0, 0, 0, 0),
            listOf(-2, -2, -1, 1, 3, 3, 2, 2),
        )

    private val _state = MutableStateFlow(EqualizerState())
    val state: StateFlow<EqualizerState> = _state.asStateFlow()

    /**
     * Attaches the audiofx effects. Some emulators and devices refuse
     * audiofx; the failure is swallowed and the controller keeps working
     * with the software-only state.
     */
    fun attach(audioSessionId: Int) {
        this.audioSessionId = audioSessionId
        release()
        try {
            equalizer = Equalizer(0, audioSessionId)
            loudnessEnhancer = LoudnessEnhancer(audioSessionId)
        } catch (e: Throwable) {
            equalizer = null
            loudnessEnhancer = null
        }
        updateState()
    }

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        equalizer?.setEnabled(enabled)
        updateState()
    }

    fun setBandLevel(band: Int, levelMb: Float) {
        val clamped = levelMb.coerceAtLeast(-40f).coerceAtMost(40f)
        if (band in bandLevels.indices) {
            bandLevels[band] = clamped.toInt()
        }
        setBandLevelOnEqualizer(band, clamped)
        updateState()
    }

    fun setPreset(index: Int) {
        presetIndex = index
        val preset = presets.getOrNull(index)
        if (preset != null) {
            for ((band, level) in preset.withIndex()) {
                setBandLevelOnEqualizer(band, level.toFloat())
            }
        } else {
            val eq = equalizer
            if (eq != null) {
                try {
                    val presetCount = eq.numberOfPresets
                    if (index in 0 until presetCount.toInt()) {
                        eq.usePreset(index.toShort())
                    }
                } catch (e: Throwable) {
                    // Device presets are not accessible.
                }
            }
        }
        updateState()
    }

    fun setBoostMb(mb: Float) {
        boost = mb
        loudnessEnhancer?.setTargetGain(mb.toInt())
        updateState()
    }

    fun release() {
        try {
            equalizer?.release()
        } catch (e: Throwable) {
            // Already released.
        }
        try {
            loudnessEnhancer?.release()
        } catch (e: Throwable) {
            // Already released.
        }
        equalizer = null
        loudnessEnhancer = null
        bandLevels.clear()
        enabled = false
        presetIndex = -1
        boost = 0.0f
        updateState()
    }

    private fun setBandLevelOnEqualizer(band: Int, levelMb: Float) {
        val effect = equalizer ?: return
        try {
            effect.setBandLevel(band.toShort(), levelMb.toInt().toShort())
        } catch (e: Throwable) {
            // Some devices have no band control.
        }
    }

    private fun updateState() {
        _state.update {
            EqualizerState(
                enabled = enabled,
                presetIndex = presetIndex,
                boost = boost,
                bandLevels = bandLevels.toList(),
            )
        }
    }
}
