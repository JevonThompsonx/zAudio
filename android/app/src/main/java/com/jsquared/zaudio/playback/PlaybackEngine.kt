package com.jsquared.zaudio.playback

import kotlinx.coroutines.flow.StateFlow

data class EngineState(
    val connected: Boolean = false,
    val playing: Boolean = false,
    val playWhenReady: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val mediaIndex: Int = 0,
    val mediaId: String? = null,
    val itemId: String? = null,
    val episodeId: String? = null,
    val sessionId: String? = null,
    val audioSessionId: Int = 0,
    val errorMessage: String? = null,
)

interface PlaybackEngine {
    val state: StateFlow<EngineState>

    fun connect()

    fun prepare(
        playback: PlaybackStartInfo,
        startIndex: Int,
        startPositionMs: Long,
        autoplay: Boolean,
    )

    fun play()

    fun pause()

    fun stop()

    fun seekTo(mediaIndex: Int, positionMs: Long)

    fun seekBack()

    fun seekForward()

    fun setSpeed(speed: Float)

    fun setVolume(volume: Float)

    fun refresh()

    fun release()
}
