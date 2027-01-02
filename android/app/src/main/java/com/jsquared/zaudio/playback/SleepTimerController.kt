package com.jsquared.zaudio.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TICK_MS = 1_000L
private const val FADE_DURATION_MS = 10_000L
private const val MIN_VOLUME = 0.3f
private const val SHAKE_THRESHOLD = 15f

/**
 * Volume curve used when the fade-out window opens: quartic from the
 * original volume down to [minVolume] as the remaining time shrinks to zero.
 */
fun fadeVolume(
    remainingMs: Long,
    originalVolume: Float,
    fadeDurationMs: Long = FADE_DURATION_MS,
    minVolume: Float = MIN_VOLUME,
): Float {
    if (fadeDurationMs <= 0L || remainingMs >= fadeDurationMs) return originalVolume
    val ratio = remainingMs.toDouble() / fadeDurationMs.toDouble()
    val curve = Math.pow(ratio, 4.0)
    val target = (minVolume + (originalVolume - minVolume) * curve).toFloat()
    return target.coerceIn(minVolume, originalVolume)
}

class SleepTimerController(
    private val context: Context? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var job: Job? = null
    private var totalMs: Long = 0L
    private var fadeOut: Boolean = false
    private var originalVolume: Float = 1.0f
    private var onPauseCallback: (() -> Unit)? = null
    private var onVolumeCallback: ((Float) -> Unit)? = null

    /** Chapter list; the end-of-chapter target is recomputed from it. */
    var chapters: List<ChapterInfo> = emptyList()

    private var positionMs: Long = 0L

    private var sensor: Sensor? = null
    private var accelerometerListener: SensorEventListener? = null

    /**
     * Registers the callbacks used on each timer tick: [onPause] is called
     * when the timer expires, [onVolume] receives the fade-out volume.
     */
    fun onTick(onPause: () -> Unit, onVolume: (Float) -> Unit) {
        onPauseCallback = onPause
        onVolumeCallback = onVolume
    }

    fun startMinutes(minutes: Int, fadeOut: Boolean) {
        val total = minutes * TICK_MS * 60L
        if (total <= 0L) {
            cancel()
            return
        }
        totalMs = total
        this.fadeOut = fadeOut
        originalVolume = 1.0f
        _state.update {
            SleepTimerState(
                active = true,
                endOfChapter = false,
                remainingMs = total,
                totalDurationMs = total,
                fadeOutEnabled = fadeOut,
            )
        }
        startTicker()
        ensureAccelerometer()
    }

    fun startEndOfChapter(fadeOut: Boolean) {
        if (chapters.isEmpty()) return
        val remaining = remainingUntilTargetChapter()
        if (remaining <= 0L) return
        totalMs = remaining
        this.fadeOut = fadeOut
        _state.update {
            SleepTimerState(
                active = true,
                endOfChapter = true,
                remainingMs = remaining,
                totalDurationMs = remaining,
                fadeOutEnabled = fadeOut,
            )
        }
        startTicker()
        ensureAccelerometer()
    }

    fun addMinutes(minutes: Int) {
        val current = _state.value
        if (!current.active || current.endOfChapter) return
        val added = minutes * TICK_MS * 60L
        _state.update { it.copy(remainingMs = it.remainingMs + added) }
    }

    fun cancel() {
        job?.cancel()
        job = null
        releaseAccelerometer()
        _state.update { SleepTimerState() }
    }

    /**
     * Recomputes the end-of-chapter target after the chapter list or the
     * current position changed.
     */
    fun onChapterChanged() {
        val current = _state.value
        if (!current.active || !current.endOfChapter) return
        val remaining = remainingUntilTargetChapter()
        _state.update { it.copy(remainingMs = remaining) }
    }

    private fun remainingUntilTargetChapter(): Long {
        if (chapters.isEmpty()) return 0L
        val index = findChapterIndex(chapters, positionMs)
        val targetIndex = if (index >= 0) index else 0
        val target = chapters[targetIndex]
        return (target.endMs - positionMs).coerceAtLeast(0L)
    }

    private fun startTicker() {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                advanceOneTick()
            }
        }
    }

    private fun advanceOneTick() {
        val current = _state.value
        if (!current.active) return
        if (current.endOfChapter) {
            val remaining = remainingUntilTargetChapter()
            if (remaining <= 0L) {
                onPauseCallback?.invoke()
                cancel()
                return
            }
            if (remaining != current.remainingMs) {
                _state.update { it.copy(remainingMs = remaining) }
            }
            if (current.fadeOutEnabled && remaining <= FADE_DURATION_MS) {
                onVolumeCallback?.invoke(fadeVolume(remaining, originalVolume))
            }
            return
        }
        val next = current.remainingMs - TICK_MS
        if (next <= 0L) {
            onPauseCallback?.invoke()
            cancel()
            return
        }
        if (current.fadeOutEnabled && next <= FADE_DURATION_MS) {
            onVolumeCallback?.invoke(fadeVolume(next, originalVolume))
        }
        _state.update { it.copy(remainingMs = next) }
    }

    private fun ensureAccelerometer() {
        val manager = context?.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        if (sensor == null) {
            sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        }
        if (sensor == null || accelerometerListener != null) return
        val listener =
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val values = event.values
                    if (values.size < 3) return
                    val magnitude =
                        (values[0] * values[0] + values[1] * values[1] + values[2] * values[2]).toFloat()
                    if (magnitude > SHAKE_THRESHOLD) reset()
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                    // Not used.
                }
            }
        accelerometerListener = listener
        sensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
    }

    private fun releaseAccelerometer() {
        val manager = context?.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometerListener?.let { listener ->
            manager?.unregisterListener(listener)
        }
        accelerometerListener = null
    }

    private fun reset() {
        val current = _state.value
        if (!current.active) return
        if (current.endOfChapter) {
            val remaining = remainingUntilTargetChapter()
            _state.update { it.copy(remainingMs = remaining) }
        } else {
            _state.update { it.copy(remainingMs = totalMs) }
        }
    }
}
