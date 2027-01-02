package com.jsquared.zaudio.playback

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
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

    private val presets: List<List<Int>> =
        listOf(
            listOf(0, 0, 0, 0, 0, 0, 0, 0),
            listOf(-2, -2, -1, 1, 3, 3, 2, 2),
        )

    private val _state = MutableStateFlow(EqualizerState())
    val state: StateFlow<EqualizerState> = _state.asStateFlow()

    fun attach(audioSessionId: Int) {
        this.audioSessionId = audioSessionId
        releaseEffects()
        try {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            loudnessEnhancer = LoudnessEnhancer(audioSessionId)
            val bandCount = eq.numberOfBands.toInt().coerceAtLeast(0)
            while (bandLevels.size < bandCount) bandLevels.add(0)
            applyToEffects()
        } catch (e: Throwable) {
            equalizer = null
            loudnessEnhancer = null
        }
        updateState()
    }

    fun restore(state: EqualizerState) {
        enabled = state.enabled
        presetIndex = state.presetIndex
        boost = state.boost
        bandLevels.clear()
        bandLevels.addAll(state.bandLevels)
        applyToEffects()
        updateState()
    }

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        equalizer?.setEnabled(enabled)
        updateState()
    }

    fun setBandLevel(band: Int, levelMb: Float) {
        val clamped = levelMb.coerceIn(-1500f, 1500f)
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
            preset.forEachIndexed { band, level ->
                if (band < bandLevels.size) bandLevels[band] = level
                setBandLevelOnEqualizer(band, level.toFloat())
            }
        } else {
            val eq = equalizer
            if (eq != null) {
                try {
                    val presetCount = eq.numberOfPresets.toInt()
                    if (index in 0 until presetCount) {
                        eq.usePreset(index.toShort())
                    }
                } catch (e: Throwable) {
                    // Some devices do not expose preset selection.
                }
            }
        }
        updateState()
    }

    fun setBoostMb(mb: Float) {
        boost = mb
        try {
            loudnessEnhancer?.setTargetGain(mb.toInt())
        } catch (e: Throwable) {
            // Unsupported on some audio sessions.
        }
        updateState()
    }

    fun release() {
        releaseEffects()
        enabled = false
        presetIndex = -1
        boost = 0.0f
        bandLevels.clear()
        updateState()
    }

    private fun releaseEffects() {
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
    }

    private fun applyToEffects() {
        val eq = equalizer ?: return
        try {
            eq.setEnabled(enabled)
            bandLevels.forEachIndexed { band, level ->
                runCatching { eq.setBandLevel(band.toShort(), level.toShort()) }
            }
            if (presetIndex >= 0 && presetIndex >= presets.size) {
                val presetCount = eq.numberOfPresets.toInt()
                if (presetIndex in 0 until presetCount) {
                    runCatching { eq.usePreset(presetIndex.toShort()) }
                }
            }
            loudnessEnhancer?.setTargetGain(boost.toInt())
            loudnessEnhancer?.enabled = boost != 0.0f
        } catch (e: Throwable) {
            // The session can disappear while applying saved state.
        }
    }

    private fun setBandLevelOnEqualizer(band: Int, levelMb: Float) {
        val effect = equalizer ?: return
        try {
            effect.setBandLevel(band.toShort(), levelMb.toInt().toShort())
        } catch (e: Throwable) {
            // This device does not support that band.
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
