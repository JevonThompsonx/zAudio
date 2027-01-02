package com.jsquared.zaudio.playback

class ListenTracker(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private var startedAtMs: Long? = null
    private var unsyncedMs: Long = 0L
    var speed: Float = 1.0f
        private set

    val isRunning: Boolean get() = startedAtMs != null

    fun start(atMs: Long = nowMs()) {
        if (startedAtMs == null) startedAtMs = atMs
    }

    fun resume(atMs: Long = nowMs()) {
        if (startedAtMs != null) {
            unsyncedMs += (atMs - startedAtMs!!).coerceAtLeast(0L)
        }
        startedAtMs = atMs
    }

    fun pause(atMs: Long = nowMs()) {
        val started = startedAtMs ?: return
        unsyncedMs += (atMs - started).coerceAtLeast(0L)
        startedAtMs = null
    }

    fun setSpeed(speed: Float) {
        this.speed = if (speed > 0f) speed else 1f
    }

    fun snapshotAndReset(keepRunning: Boolean, atMs: Long = nowMs()): Long {
        val live = startedAtMs?.let { (atMs - it).coerceAtLeast(0L) } ?: 0L
        val total = unsyncedMs + live
        unsyncedMs = 0L
        startedAtMs = if (keepRunning) atMs else null
        return total
    }

    fun rollback(listenedMs: Long) {
        if (listenedMs > 0L) unsyncedMs += listenedMs
    }

    fun reset() {
        startedAtMs = null
        unsyncedMs = 0L
    }
}
