package com.jsquared.zaudio.playback

import android.content.ComponentName
import android.content.Context
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaController.Builder
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlayerController(
    private val bridge: PlaybackBridge,
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var controller: MediaController? = null

    private val queue: MutableList<QueueTrack> = mutableListOf()
    private var queueIndex: Int = 0
    private var currentTracks: List<QueueTrack> = emptyList()

    private var sessionId: String? = null

    // Listening-time accumulator: only advances while playback is active.
    private var timeListenedMs: Long = 0L
    private var lastPositionMs: Long = 0L

    private var positionJob: Job? = null
    private var syncJob: Job? = null

    private val sleepTimerController = SleepTimerController(context)
    private val equalizerController = EqualizerController()

    init {
        sleepTimerController.onTick(
            onPause = { pausePlayback() },
            onVolume = { volume -> setPlayerVolume(volume) },
        )
    }

    @OptIn(UnstableApi::class)
    fun connect() {
        val token = PlaybackService.sessionToken
            ?: SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val controllerFuture = Builder(context, token)
            .setListener(object : MediaController.Listener {})
            .setApplicationLooper(Looper.getMainLooper())
            .buildAsync()
        controllerFuture.addListener(
            {
                runCatching { controllerFuture.get() }
                    .onSuccess { connected -> onControllerConnected(connected) }
                    .onFailure { error ->
                        _uiState.update { it.copy(errorMessage = error.message ?: "Failed to connect player") }
                    }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun playItem(itemId: String, episodeId: String?) {
        scope.launch {
            val result = bridge.preparePlayback(itemId, episodeId)
            result
                .onSuccess { info ->
                    sessionId = info.sessionId
                    currentTracks = info.tracks
                    queue.clear()
                    queue.addAll(info.tracks)
                    _uiState.update {
                        it.copy(
                            itemId = info.itemId,
                            episodeId = info.episodeId,
                            title = info.title,
                            author = info.author,
                            coverUrl = info.coverUrl,
                            queue = info.tracks,
                            queueIndex = 0,
                            chapters = info.chapters,
                            positionMs = info.initialPositionMs,
                            durationMs = info.durationMs,
                            isOffline = info.isOffline,
                            currentChapterIndex = findChapterIndex(info.chapters, info.initialPositionMs),
                            errorMessage = null,
                        )
                    }
                    val currentController = controller
                    if (currentController != null) {
                        currentController.setMediaItems(buildMediaItems(info))
                        if (info.initialPositionMs > 0L) {
                            currentController.seekTo(info.initialPositionMs)
                        }
                        currentController.play()
                    }
                    startPositionTicker()
                    syncNow()
                }
                .onFailure { error ->
                    _uiState.update { it.copy(errorMessage = error.message) }
                }
        }
    }

    fun playPause() {
        val currentController = controller ?: return
        if (currentController.isPlaying) {
            currentController.pause()
        } else {
            currentController.play()
        }
    }

    fun pause() {
        val currentController = controller ?: return
        currentController.pause()
        syncNow()
    }

    fun stop() {
        syncNow()
        val currentController = controller
        currentController?.stop()
        positionJob?.cancel()
        positionJob = null
        stopPeriodicSync()
        _uiState.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
            )
        }
    }

    fun seekTo(positionMs: Long) {
        val currentController = controller ?: return
        currentController.seekTo(globalToTrackPosition(positionMs))
        _uiState.update {
            it.copy(
                positionMs = positionMs,
                currentChapterIndex = findChapterIndex(it.chapters, positionMs),
            )
        }
        syncNow()
    }

    fun skipBack() {
        // The service configured the seek increments from the bridge
        // defaults, so the player skips by those amounts.
        controller?.seekBack()
        syncNow()
    }

    fun skipForward() {
        controller?.seekForward()
        syncNow()
    }

    fun seekToChapter(index: Int) {
        val chapters = _uiState.value.chapters
        if (index !in chapters.indices) return
        val target = chapters[index]
        val globalPosition = target.startMs
        val currentController = controller ?: return
        currentController.seekTo(globalToTrackPosition(globalPosition))
        syncNow()
    }

    fun nextChapter() {
        val chapters = _uiState.value.chapters
        if (chapters.isEmpty()) return
        val currentIndex = _uiState.value.currentChapterIndex
        if (currentIndex < 0) return
        seekToChapter((currentIndex + 1).coerceAtMost(chapters.lastIndex))
    }

    fun previousChapter() {
        val chapters = _uiState.value.chapters
        if (chapters.isEmpty()) return
        val currentIndex = _uiState.value.currentChapterIndex
        if (currentIndex <= 0) return
        seekToChapter(currentIndex - 1)
    }

    fun setSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
        _uiState.update { it.copy(speed = speed) }
    }

    fun startSleepTimerMinutes(minutes: Int, fadeOut: Boolean) {
        sleepTimerController.startMinutes(minutes, fadeOut)
        _uiState.update { it.copy(sleepTimer = sleepTimerController.state.value) }
    }

    fun startSleepTimerEndOfChapter(fadeOut: Boolean) {
        sleepTimerController.chapters = _uiState.value.chapters
        sleepTimerController.startEndOfChapter(fadeOut)
        _uiState.update { it.copy(sleepTimer = sleepTimerController.state.value) }
    }

    fun addSleepTimerMinutes(minutes: Int) {
        sleepTimerController.addMinutes(minutes)
        _uiState.update { it.copy(sleepTimer = sleepTimerController.state.value) }
    }

    fun cancelSleepTimer() {
        sleepTimerController.cancel()
        setPlayerVolume(1.0f)
        _uiState.update { it.copy(sleepTimer = sleepTimerController.state.value) }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        equalizerController.setEnabled(enabled)
    }

    fun playQueueIndex(index: Int) {
        if (index !in queue.indices) return
        val startOffset = tracksBefore(queue, index) + queue[index].startOffsetMs
        queueIndex = index
        val currentController = controller ?: return
        currentController.setMediaItems(buildMediaItemsFor(queue.drop(index)))
        currentController.seekTo(queue[index].startOffsetMs)
        _uiState.update { it.copy(queueIndex = index, positionMs = startOffset) }
        syncNow()
    }

    fun addToQueue(track: QueueTrack) {
        if (queue.any { it.itemId == track.itemId }) return
        queue.add(track)
        _uiState.update { it.copy(queue = queue.toList()) }
    }

    fun removeFromQueue(index: Int) {
        if (index !in queue.indices) return
        queue.removeAt(index)
        _uiState.update { it.copy(queue = queue.toList()) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun release() {
        positionJob?.cancel()
        positionJob = null
        stopPeriodicSync()
        controller?.release()
        controller = null
        sleepTimerController.cancel()
        equalizerController.release()
        scope.cancel()
    }

    private fun onControllerConnected(connected: MediaController) {
        controller = connected
        val audioSessionId = connected.audioSessionId
        equalizerController.attach(audioSessionId)
        connected.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _uiState.update { it.copy(isPlaying = isPlaying) }
                    if (isPlaying) {
                        startPeriodicSync()
                    } else {
                        stopPeriodicSync()
                    }
                }
            },
        )
        _uiState.update {
            it.copy(
                isConnected = true,
                isPlaying = connected.isPlaying,
                positionMs = trackPositionToGlobal(connected.currentPosition),
            )
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val current = _uiState.value
                if (!current.isPlaying) {
                    // While paused there are no ticks: wait for the next
                    // playing state.
                    val resumed = suspend { _uiState.first { it.isPlaying } }
                    continue
                }
                delay(250)
                val position = readPositionMs()
                if (position > lastPositionMs) {
                    timeListenedMs += position - lastPositionMs
                }
                lastPositionMs = position
                _uiState.update { it.copy(positionMs = position) }
                val updated = _uiState.value
                val newChapterIndex = findChapterIndex(updated.chapters, updated.positionMs)
                if (newChapterIndex != updated.currentChapterIndex) {
                    _uiState.update { it.copy(currentChapterIndex = newChapterIndex) }
                }
                _uiState.update { it.copy(sleepTimer = sleepTimerController.state.value) }
            }
        }
    }

    private fun readPositionMs(): Long {
        val currentController = controller ?: return _uiState.value.positionMs
        return trackPositionToGlobal(currentController.currentPosition)
    }

    private fun trackPositionToGlobal(positionMs: Long): Long {
        val trackIndex = _uiState.value.queueIndex
        val track = currentTracks.getOrNull(trackIndex) ?: return positionMs
        var start = track.startOffsetMs
        for (index in 0 until trackIndex) {
            start += currentTracks[index].durationMs
        }
        return start + positionMs
    }

    private fun globalToTrackPosition(globalMs: Long): Long {
        val trackIndex = _uiState.value.queueIndex
        val track = currentTracks.getOrNull(trackIndex) ?: return globalMs
        var start = track.startOffsetMs
        for (index in 0 until trackIndex) {
            start += currentTracks[index].durationMs
        }
        return (globalMs - start).coerceAtLeast(0L)
    }

    private fun tracksBefore(tracks: List<QueueTrack>, index: Int): Long {
        var total = 0L
        for (position in 0 until index) {
            total += tracks[position].durationMs
        }
        return total
    }

    private fun syncNow() {
        val state = _uiState.value
        val id = state.sessionId ?: return
        val positionMs = readPositionMs()
        val durationSec = (state.durationMs / 1000.0)
        val currentTimeSec = (positionMs / 1000.0)
        val listenedSec = (timeListenedMs / 1000.0)
        scope.launch {
            bridge.syncSession(id, currentTimeSec, listenedSec, durationSec)
        }
    }

    private fun startPeriodicSync() {
        if (_uiState.value.isPlaying) {
            syncJob?.cancel()
            syncJob = scope.launch {
                while (isActive) {
                    delay(30_000)
                    syncNow()
                }
            }
        }
    }

    private fun stopPeriodicSync() {
        syncJob?.cancel()
        syncJob = null
    }

    private fun setPlayerVolume(volume: Float) {
        controller?.setVolume(volume)
    }

    private fun pausePlayback() {
        val currentController = controller ?: return
        if (currentController.isPlaying) {
            currentController.pause()
        }
    }

    private fun buildMediaMetadata(info: PlaybackStartInfo): MediaMetadata {
        val metadata = MediaMetadata.Builder()
            .setTitle(info.title)
            .setArtist(info.author)
        if (info.durationMs > 0L) {
            metadata.setDurationMs(info.durationMs)
        }
        return metadata.build()
    }

    private fun buildMediaItem(track: QueueTrack, metadata: MediaMetadata?): MediaItem {
        val uri = track.localPath ?: track.streamUrl
        val builder = MediaItem.Builder()
            .setMediaId(track.itemId)
            .setUri(uri)
            .setMimeType(track.mimeType)
        if (metadata != null) {
            builder.setMediaMetadata(metadata)
        }
        return builder.build()
    }

    private fun buildMediaItems(info: PlaybackStartInfo): List<MediaItem> {
        val metadata = buildMediaMetadata(info)
        return info.tracks.map { track -> buildMediaItem(track, metadata) }
    }

    private fun buildMediaItemsFor(tracks: List<QueueTrack>): List<MediaItem> {
        return tracks.map { track -> buildMediaItem(track, null) }
    }
}
