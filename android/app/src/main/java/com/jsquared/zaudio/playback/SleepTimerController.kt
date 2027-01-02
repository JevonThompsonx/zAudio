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
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TICK_MS = 1_000L
private const val FADE_DURATION_MS = 10_000L
private const val MIN_VOLUME = 0.3f
private const val SHAKE_THRESHOLD = 25f
private const val SHAKE_DEBOUNCE_MS = 500L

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

    var chapters: List<ChapterInfo> = emptyList()
    var durationMs: Long = 0L
    var playbackActive: Boolean = true
    var shakeEnabled: Boolean = false
    var onShakeAdd: (() -> Unit)? = null

    private var job: Job? = null
    private var totalMs: Long = 0L
    private var targetEndMs: Long? = null
    private var positionMs: Long = 0L
    private var fadeOut: Boolean = false
    private var originalVolume: Float = 1.0f
    private var lastShakeAtMs: Long = 0L
    private var onPauseCallback: (() -> Unit)? = null
    private var onVolumeCallback: ((Float) -> Unit)? = null

    private var sensor: Sensor? = null
    private var accelerometerListener: SensorEventListener? = null

    fun onTick(onPause: () -> Unit, onVolume: (Float) -> Unit) {
        onPauseCallback = onPause
        onVolumeCallback = onVolume
    }

    fun updatePosition(positionMs: Long) {
        this.positionMs = positionMs.coerceAtLeast(0L)
        val current = _state.value
        if (!current.active || !current.endOfChapter) return
        val remaining = chapterRemainingMs()
        if (remaining != null) {
            _state.update { it.copy(remainingMs = remaining) }
        }
    }

    fun startMinutes(minutes: Int, fadeOut: Boolean) {
        val total = minutes * 60_000L
        if (total <= 0L) {
            cancel()
            return
        }
        totalMs = total
        targetEndMs = null
        this.fadeOut = fadeOut
        originalVolume = 1.0f
        _state.value = SleepTimerState(
            active = true,
            endOfChapter = false,
            remainingMs = total,
            totalDurationMs = total,
            fadeOutEnabled = fadeOut,
        )
        startTicker()
        ensureAccelerometer()
    }

    fun startEndOfChapter(fadeOut: Boolean) {
        val target = chapters.firstOrNull { it.endMs > positionMs } ?: chapters.lastOrNull()
        val targetEnd = target?.endMs ?: durationMs.takeIf { it > positionMs }
        if (targetEnd == null || targetEnd <= positionMs) return

        targetEndMs = targetEnd
        val remaining = targetEnd - positionMs
        totalMs = remaining
        this.fadeOut = fadeOut
        originalVolume = 1.0f
        _state.value = SleepTimerState(
            active = true,
            endOfChapter = true,
            remainingMs = remaining,
            totalDurationMs = remaining,
            fadeOutEnabled = fadeOut,
        )
        startTicker()
        ensureAccelerometer()
    }

    fun addMinutes(minutes: Int) {
        val current = _state.value
        if (!current.active || current.endOfChapter) return
        val added = minutes * 60_000L
        totalMs += added
        _state.update {
            it.copy(
                remainingMs = it.remainingMs + added,
                totalDurationMs = it.totalDurationMs + added,
            )
        }
    }

    fun cancel() {
        restoreVolume()
        stop()
    }

    private fun stop() {
        job?.cancel()
        job = null
        releaseAccelerometer()
        targetEndMs = null
        _state.value = SleepTimerState()
    }

    private fun startTicker() {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                advance()
            }
        }
    }

    private fun advance() {
        val current = _state.value
        if (!current.active) return

        if (current.endOfChapter) {
            val remaining = chapterRemainingMs() ?: 0L
            if (remaining <= 0L) {
                fire()
                return
            }
            if (fadeOut && remaining <= FADE_DURATION_MS) {
                onVolumeCallback?.invoke(fadeVolume(remaining, originalVolume))
            }
            _state.update { it.copy(remainingMs = remaining) }
            return
        }

        if (!playbackActive) return
        val next = current.remainingMs - TICK_MS
        if (next <= 0L) {
            fire()
            return
        }
        if (fadeOut && next <= FADE_DURATION_MS) {
            onVolumeCallback?.invoke(fadeVolume(next, originalVolume))
        }
        _state.update { it.copy(remainingMs = next) }
    }

    private fun chapterRemainingMs(): Long? {
        val end = targetEndMs ?: return null
        return (end - positionMs).coerceAtLeast(0L)
    }

    private fun fire() {
        onPauseCallback?.invoke()
        restoreVolume()
        stop()
    }

    private fun restoreVolume() {
        if (_state.value.active) onVolumeCallback?.invoke(originalVolume)
    }

    private fun ensureAccelerometer() {
        if (!shakeEnabled) return
        val manager = context?.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        if (sensor == null) sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null || accelerometerListener != null) return
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!shakeEnabled || !_state.value.active) return
                val x = event.values.getOrElse(0) { 0f }
                val y = event.values.getOrElse(1) { 0f }
                val z = event.values.getOrElse(2) { 0f }
                val magnitude = Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
                val now = System.currentTimeMillis()
                if (magnitude < SHAKE_THRESHOLD || now - lastShakeAtMs < SHAKE_DEBOUNCE_MS) return
                lastShakeAtMs = now
                onShakeAdd?.invoke()
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        accelerometerListener = listener
        sensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
    }

    private fun releaseAccelerometer() {
        val manager = context?.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometerListener?.let { manager?.unregisterListener(it) }
        accelerometerListener = null
    }
}
