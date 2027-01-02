package com.jsquared.zaudio.playback

import android.content.Context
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
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

class PlayerController private constructor(
    private val bridge: PlaybackBridge,
    private val engine: PlaybackEngine,
    context: Context?,
    private val scope: CoroutineScope,
    private val ownsScope: Boolean,
    private val clock: () -> Long,
) {
    constructor(bridge: PlaybackBridge, context: Context) : this(
        bridge = bridge,
        engine = MediaControllerPlaybackEngine(context),
        context = context,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        ownsScope = true,
        clock = { System.currentTimeMillis() },
    )

    internal constructor(
        bridge: PlaybackBridge,
        engine: PlaybackEngine,
        scope: CoroutineScope,
        clock: () -> Long = { System.currentTimeMillis() },
    ) : this(bridge, engine, null, scope, false, clock)

    private val _uiState = MutableStateFlow(PlayerUiState(speed = bridge.playbackSettings().defaultSpeed))
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val queueModel = PlaybackQueue()
    private val sleepTimerController = SleepTimerController(context)
    private val equalizerController = EqualizerController()

    private var startInfo: PlaybackStartInfo? = null
    private var timeline: Timeline = Timeline.EMPTY
    private val listenTracker = ListenTracker(clock)

    private var loadJob: Job? = null
    private var tickerJob: Job? = null
    private var syncJob: Job? = null
    private var restoreJob: Job? = null
    private var playbackGeneration = 0
    private var lastEnginePlaying = false
    private var endedHandledKey: String? = null
    private var dismissedEngineError: String? = null
    private var pendingSeekMs: Long? = null
    private var lastSnapshotAtMs = 0L
    private var savedEqualizer: EqualizerState? = null
    private var sessionReleasedHook: (() -> Unit)? = null

    init {
        // The sleep timer ticks on its own thread; the engine and the listen clock belong to scope.
        sleepTimerController.onTick(
            onPause = { scope.launch { pausePlayback() } },
            onVolume = { volume -> scope.launch { engine.setVolume(volume) } },
        )
        sleepTimerController.onShakeAdd = { addSleepTimerMinutes(SHAKE_ADD_MINUTES) }
        sleepTimerController.shakeEnabled = bridge.playbackSettings().shakeToAdd

        engine.connect()
        sessionReleasedHook = {
            scope.launch { closeCurrent(PlaybackEventReason.CLOSE) }
        }
        PlaybackService.onSessionReleased = sessionReleasedHook
        scope.launch { engine.state.collect { onEngineState(it) } }
        scope.launch { sleepTimerController.state.collect { timer -> _uiState.update { it.copy(sleepTimer = timer) } } }
        startTicker()
        startPeriodicSync()
        restore()
        scope.launch {
            savedEqualizer = bridge.loadEqualizer()
            savedEqualizer?.let { equalizerController.restore(it) }
        }
    }

    fun connect() {
        engine.connect()
    }

    fun playItem(itemId: String, episodeId: String?, startPositionMs: Long? = null) {
        loadJob?.cancel()
        loadJob = scope.launch {
            val generation = ++playbackGeneration
            val current = _uiState.value
            if (current.itemId == itemId && current.episodeId == episodeId && startInfo != null) {
                startPositionMs?.let { seekTo(it) } ?: engine.play()
                return@launch
            }

            engine.pause()
            closeCurrent(PlaybackEventReason.SWITCH)
            pendingSeekMs = startPositionMs

            val placeholder = QueueEntry(
                itemId = itemId,
                episodeId = episodeId,
                title = current.title.takeIf { current.itemId == itemId }.orEmpty(),
                author = current.author.takeIf { current.itemId == itemId }.orEmpty(),
                coverUrl = current.coverUrl.takeIf { current.itemId == itemId },
            )
            if (queueModel.state.entries.none { it.itemId == itemId && it.episodeId == episodeId }) {
                queueModel.playFirst(placeholder)
            } else {
                val idx = queueModel.state.entries.indexOfFirst { it.itemId == itemId && it.episodeId == episodeId }
                queueModel.playIndex(idx)
            }
            publishQueue()
            _uiState.update {
                it.copy(
                    itemId = itemId,
                    episodeId = episodeId,
                    isBuffering = true,
                    errorMessage = null,
                    positionMs = startPositionMs ?: current.positionMs.takeIf { current.itemId == itemId } ?: 0L,
                )
            }

            val result = bridge.preparePlayback(itemId, episodeId)
            if (generation != playbackGeneration) return@launch
            result
                .onSuccess { info ->
                    if (generation != playbackGeneration) return@onSuccess
                    beginPlayback(info, startPositionMs)
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    _uiState.update {
                        it.copy(isBuffering = false, errorMessage = error.message ?: "Could not start playback")
                    }
                }
        }
    }

    fun playPause() {
        val state = _uiState.value
        if (state.itemId == null) return
        if (startInfo == null) {
            // Nothing is loaded: the saved or server position decides, unless the person sought before playing.
            playItem(state.itemId, state.episodeId, pendingSeekMs)
            return
        }
        if (state.playWhenReady) {
            pausePlayback()
        } else {
            listenTracker.start(clock())
            engine.play()
            scope.launch { syncNow(PlaybackEventReason.PLAY) }
        }
    }

    fun pause() = pausePlayback()

    /** Runs [action] once the saved book is restored. The widget uses it after the app was killed. */
    fun afterRestore(action: PlayerController.() -> Unit) {
        scope.launch {
            restoreJob?.join()
            action()
        }
    }

    fun stop() {
        scope.launch {
            closeCurrent(PlaybackEventReason.CLOSE)
            engine.stop()
            sleepTimerController.cancel()
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    positionMs = 0L,
                    sessionId = null,
                    sleepTimer = SleepTimerState(),
                )
            }
        }
    }

    /** Ends the book and empties the player, for an account change. Returns when its place is saved. */
    suspend fun closeBook() = withContext(scope.coroutineContext.minusKey(Job)) {
        restoreJob?.cancel()
        loadJob?.cancel()
        playbackGeneration++
        engine.pause()
        try {
            closeCurrent(PlaybackEventReason.CLOSE)
        } finally {
            startInfo = null
            engine.stop()
            sleepTimerController.cancel()
            queueModel.clear(keepCurrent = false)
            _uiState.update { PlayerUiState(isConnected = it.isConnected, speed = it.speed, audioSessionId = it.audioSessionId) }
        }
    }

    fun seekTo(positionMs: Long) {
        val info = startInfo
        if (info == null) {
            pendingSeekMs = positionMs
            _uiState.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
            return
        }
        // The history keeps the place we jump from, so that the person can jump back.
        val fromMs = _uiState.value.positionMs
        val target = timeline.seek(positionMs)
        engine.seekTo(target.mediaIndex, target.positionInTrackMs)
        if (listenTracker.isRunning) listenTracker.resume(clock())
        _uiState.update {
            it.copy(
                positionMs = target.globalPositionMs,
                currentChapterIndex = findChapterIndex(it.chapters, target.globalPositionMs),
            )
        }
        sleepTimerController.updatePosition(target.globalPositionMs)
        recordHistory(HISTORY_SEEK, fromMs)
        scope.launch {
            syncNow(PlaybackEventReason.SEEK, target.globalPositionMs)
            persistSnapshot()
        }
    }

    fun skipBack() {
        val seconds = bridge.playbackSettings().skipBackSeconds.coerceAtLeast(1)
        seekTo(_uiState.value.positionMs - seconds * 1000L)
    }

    fun skipForward() {
        val seconds = bridge.playbackSettings().skipForwardSeconds.coerceAtLeast(1)
        seekTo(_uiState.value.positionMs + seconds * 1000L)
    }

    fun seekToChapter(index: Int) {
        val chapter = _uiState.value.chapters.getOrNull(index) ?: return
        seekTo(chapter.startMs)
    }

    fun nextChapter() {
        val chapters = _uiState.value.chapters
        val index = _uiState.value.currentChapterIndex
        if (index < 0 || index >= chapters.lastIndex) return
        seekToChapter(index + 1)
    }

    fun previousChapter() {
        val index = _uiState.value.currentChapterIndex
        if (index <= 0) return
        seekToChapter(index - 1)
    }

    fun setSpeed(speed: Float) {
        val safeSpeed = if (speed > 0f) speed else 1f
        listenTracker.setSpeed(safeSpeed)
        engine.setSpeed(safeSpeed)
        _uiState.update { it.copy(speed = safeSpeed) }
        scope.launch { persistSnapshot() }
    }

    fun startSleepTimerMinutes(minutes: Int, fadeOut: Boolean) {
        sleepTimerController.shakeEnabled = bridge.playbackSettings().shakeToAdd
        sleepTimerController.startMinutes(minutes, fadeOut)
        recordHistory(HISTORY_SLEEP_START)
    }

    fun startSleepTimerEndOfChapter(fadeOut: Boolean) {
        val state = _uiState.value
        sleepTimerController.shakeEnabled = bridge.playbackSettings().shakeToAdd
        sleepTimerController.chapters = state.chapters
        sleepTimerController.durationMs = state.durationMs
        sleepTimerController.updatePosition(state.positionMs)
        sleepTimerController.startEndOfChapter(fadeOut)
        recordHistory(HISTORY_SLEEP_START)
    }

    fun addSleepTimerMinutes(minutes: Int) {
        sleepTimerController.addMinutes(minutes)
    }

    fun cancelSleepTimer() {
        sleepTimerController.cancel()
        recordHistory(HISTORY_SLEEP_END)
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        equalizerController.setEnabled(enabled)
        persistEqualizer()
    }

    fun setEqualizerBand(band: Int, levelMb: Float) {
        equalizerController.setBandLevel(band, levelMb)
        persistEqualizer()
    }

    fun setEqualizerPreset(index: Int) {
        equalizerController.setPreset(index)
        persistEqualizer()
    }

    fun equalizerState(): StateFlow<EqualizerState> = equalizerController.state

    fun playQueueIndex(index: Int) {
        val entry = queueModel.state.entries.getOrNull(index) ?: return
        queueModel.playIndex(index)
        publishQueue()
        loadQueueEntry(entry)
    }

    /** Makes [entries] the whole queue and starts the first one. */
    fun playAll(entries: List<QueueEntry>) {
        val first = entries.firstOrNull() ?: return
        queueModel.restore(entries.distinctBy { it.itemId to it.episodeId }, 0)
        publishQueue()
        loadQueueEntry(first)
    }

    fun addToQueue(entry: QueueEntry) {
        queueModel.add(entry)
        publishQueue()
    }

    fun playNextInQueue(entry: QueueEntry) {
        queueModel.playNext(entry)
        publishQueue()
    }

    fun moveQueueEntry(fromIndex: Int, toIndex: Int) {
        queueModel.move(fromIndex, toIndex)
        publishQueue()
    }

    fun removeFromQueue(index: Int) {
        val removedCurrent = index == queueModel.state.currentIndex
        val removed = queueModel.state.entries.getOrNull(index) ?: return
        queueModel.removeAt(index)
        publishQueue()
        if (removedCurrent) {
            scope.launch {
                closeCurrent(PlaybackEventReason.SWITCH)
                engine.stop()
                val current = queueModel.state.current
                if (current != null) {
                    _uiState.update {
                        it.copy(
                            itemId = current.itemId,
                            episodeId = current.episodeId,
                            title = current.title,
                            author = current.author,
                            coverUrl = current.coverUrl,
                            positionMs = 0L,
                            isPlaying = false,
                            isBuffering = false,
                            sessionId = null,
                            chapters = emptyList(),
                            currentChapterIndex = -1,
                        )
                    }
                } else {
                    clearNowPlaying()
                }
            }
        }
    }

    fun clearQueue(keepCurrent: Boolean = false) {
        queueModel.clear(keepCurrent)
        publishQueue()
        if (!keepCurrent) {
            scope.launch {
                closeCurrent(PlaybackEventReason.CLOSE)
                engine.stop()
                clearNowPlaying()
            }
        }
    }

    fun clearError() {
        dismissedEngineError = engine.state.value.errorMessage
        _uiState.update { it.copy(errorMessage = null) }
    }

    /**
     * Tries the failed playback again. Loads the item when nothing is loaded; otherwise loads the
     * loaded book again at the place where it stopped.
     */
    fun retry() {
        val state = _uiState.value
        val itemId = state.itemId ?: return
        _uiState.update { it.copy(errorMessage = null) }
        val info = startInfo
        if (info == null) {
            playItem(itemId, state.episodeId, pendingSeekMs)
        } else {
            beginPlayback(info, state.positionMs)
        }
    }

    fun release() {
        if (PlaybackService.onSessionReleased === sessionReleasedHook) PlaybackService.onSessionReleased = null
        tickerJob?.cancel()
        syncJob?.cancel()
        restoreJob?.cancel()
        loadJob?.cancel()
        sleepTimerController.cancel()
        equalizerController.release()
        engine.release()
        if (ownsScope) scope.cancel()
    }

    internal fun pollPosition() {
        engine.refresh()
        updatePositionFromEngine()
    }

    internal suspend fun syncNowForTest(reason: PlaybackEventReason = PlaybackEventReason.PERIODIC) {
        syncNow(reason)
    }

    private fun restore() {
        restoreJob = scope.launch {
            val snapshot = bridge.loadSnapshot() ?: return@launch
            val entries = snapshot.queue.ifEmpty { listOf(snapshot.entry) }
            queueModel.restore(entries, snapshot.queueIndex.coerceAtMost(entries.lastIndex))
            timeline = Timeline.fromTracks(snapshot.tracks)
            _uiState.update {
                it.copy(
                    itemId = snapshot.entry.itemId,
                    episodeId = snapshot.entry.episodeId,
                    sessionId = snapshot.sessionId,
                    title = snapshot.entry.title,
                    author = snapshot.entry.author,
                    coverUrl = snapshot.entry.coverUrl,
                    positionMs = snapshot.positionMs,
                    durationMs = snapshot.durationMs,
                    speed = snapshot.speed.takeIf { speed -> speed > 0f } ?: it.speed,
                    chapters = snapshot.chapters,
                    currentChapterIndex = findChapterIndex(snapshot.chapters, snapshot.positionMs),
                    queue = entries,
                    queueIndex = queueModel.state.currentIndex,
                    isOffline = snapshot.isOffline,
                    isPlaying = false,
                    isBuffering = false,
                )
            }
            sleepTimerController.chapters = snapshot.chapters
            sleepTimerController.durationMs = snapshot.durationMs
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                if (!_uiState.value.isPlaying) {
                    _uiState.first { it.isPlaying }
                    continue
                }
                delay(POSITION_TICK_MS)
                engine.refresh()
                updatePositionFromEngine()
                val now = clock()
                if (now - lastSnapshotAtMs >= SNAPSHOT_INTERVAL_MS && _uiState.value.isPlaying) {
                    lastSnapshotAtMs = now
                    persistSnapshot()
                }
            }
        }
    }

    private fun startPeriodicSync() {
        syncJob?.cancel()
        syncJob = scope.launch {
            while (isActive) {
                _uiState.first { it.isPlaying }
                delay(SYNC_INTERVAL_MS)
                if (_uiState.value.isPlaying && startInfo != null) {
                    syncNow(PlaybackEventReason.PERIODIC)
                }
            }
        }
    }

    private fun onEngineState(state: EngineState) {
        // A car, headset or lock screen may have started an item: take it over once it is ours to show.
        if (startInfo == null && state.itemId != null && loadJob?.isActive != true) {
            val info = PlaybackService.adoptedPlaybackStartInfo
            if (info != null && info.itemId == state.itemId &&
                (state.sessionId == null || info.sessionId == null || info.sessionId == state.sessionId)
            ) {
                adoptPlayback(info)
            }
        }
        if (state.audioSessionId != 0 && state.audioSessionId != _uiState.value.audioSessionId) {
            equalizerController.attach(state.audioSessionId)
            savedEqualizer?.let { equalizerController.restore(it) }
        }
        sleepTimerController.playbackActive = state.playing

        if (startInfo == null) {
            // Nothing of ours is loaded, or the old item is still in the engine while a new one loads.
            // Its position and play state must not reach the screen or the listen clock.
            _uiState.update { it.copy(isConnected = state.connected) }
            showEngineError(state)
            return
        }

        val wasPlaying = lastEnginePlaying
        lastEnginePlaying = state.playing
        if (state.playing && !wasPlaying) {
            listenTracker.start(clock())
            scope.launch { syncNow(PlaybackEventReason.PLAY) }
        } else if (!state.playing && wasPlaying && !state.ended) {
            listenTracker.pause(clock())
            scope.launch { syncNow(PlaybackEventReason.PAUSE) }
        }

        showEngineError(state)

        val position = timeline.globalPosition(state.mediaIndex, state.positionMs)
        val duration = _uiState.value.durationMs
        val clampedPosition = if (duration > 0L) position.coerceIn(0L, duration) else position.coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                isConnected = state.connected,
                isPlaying = state.playing,
                isBuffering = state.buffering,
                playWhenReady = state.playWhenReady,
                positionMs = clampedPosition,
                currentChapterIndex = findChapterIndex(it.chapters, clampedPosition),
                audioSessionId = state.audioSessionId,
            )
        }
        sleepTimerController.updatePosition(clampedPosition)
        if (state.ended) handleEnded()
    }

    private fun showEngineError(state: EngineState) {
        if (state.errorMessage != null && state.errorMessage != dismissedEngineError) {
            _uiState.update { it.copy(errorMessage = state.errorMessage, isBuffering = false) }
        }
    }

    private fun updatePositionFromEngine() {
        val state = engine.state.value
        if (startInfo == null) return
        val position = timeline.globalPosition(state.mediaIndex, state.positionMs)
        val duration = _uiState.value.durationMs
        val clamped = if (duration > 0L) position.coerceIn(0L, duration) else position
        _uiState.update {
            it.copy(
                positionMs = clamped,
                currentChapterIndex = findChapterIndex(it.chapters, clamped),
                isPlaying = state.playing,
                isBuffering = state.buffering,
                playWhenReady = state.playWhenReady,
            )
        }
        sleepTimerController.updatePosition(clamped)
    }

    private fun beginPlayback(
        info: PlaybackStartInfo,
        requestedPositionMs: Long?,
    ) {
        startInfo = info
        timeline = Timeline.fromTracks(info.tracks)
        placeCurrent(info.toQueueEntry())

        val initial = requestedPositionMs ?: pendingSeekMs ?: info.initialPositionMs
        pendingSeekMs = null
        val target = timeline.seek(initial)
        endedHandledKey = null
        listenTracker.reset()
        lastEnginePlaying = false

        _uiState.update {
            it.copy(
                isConnected = engine.state.value.connected,
                isPlaying = false,
                isBuffering = true,
                itemId = info.itemId,
                episodeId = info.episodeId,
                sessionId = info.sessionId,
                title = info.title,
                author = info.author,
                coverUrl = info.coverUrl,
                positionMs = target.globalPositionMs,
                durationMs = info.durationMs,
                speed = it.speed,
                chapters = info.chapters,
                currentChapterIndex = findChapterIndex(info.chapters, target.globalPositionMs),
                queue = queueModel.state.entries,
                queueIndex = queueModel.state.currentIndex,
                isOffline = info.isOffline,
                errorMessage = null,
            )
        }
        sleepTimerController.chapters = info.chapters
        sleepTimerController.durationMs = info.durationMs
        sleepTimerController.updatePosition(target.globalPositionMs)
        engine.prepare(info, target.mediaIndex, target.positionInTrackMs, autoplay = true)
        engine.setSpeed(_uiState.value.speed)
        recordHistory(HISTORY_START, target.globalPositionMs)
        scope.launch {
            persistSnapshot()
            syncNow(PlaybackEventReason.PLAY, target.globalPositionMs)
        }
    }

    private fun loadQueueEntry(entry: QueueEntry) {
        loadJob?.cancel()
        loadJob = scope.launch {
            engine.pause()
            val generation = ++playbackGeneration
            closeCurrent(PlaybackEventReason.SWITCH)
            _uiState.update {
                it.copy(
                    itemId = entry.itemId,
                    episodeId = entry.episodeId,
                    title = entry.title,
                    author = entry.author,
                    coverUrl = entry.coverUrl,
                    isBuffering = true,
                    errorMessage = null,
                )
            }
            val result = bridge.preparePlayback(entry.itemId, entry.episodeId)
            if (generation != playbackGeneration) return@launch
            result
                .onSuccess { info ->
                    if (generation == playbackGeneration) beginPlayback(info, null)
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    _uiState.update {
                        it.copy(isBuffering = false, errorMessage = error.message ?: "Could not start playback")
                    }
                }
        }
    }

    private fun handleEnded() {
        val info = startInfo ?: return
        val key = listOf(info.sessionId, info.itemId, info.episodeId, info.durationMs).joinToString(":")
        if (endedHandledKey == key) return
        endedHandledKey = key
        scope.launch {
            val nextIndex = queueModel.nextIndex()
            if (nextIndex != null) {
                closeCurrent(PlaybackEventReason.SWITCH, markFinished = true)
                queueModel.advance()
                publishQueue()
                queueModel.state.current?.let { loadQueueEntry(it) }
            } else {
                listenTracker.pause(clock())
                syncNow(PlaybackEventReason.END, close = true, markFinished = true)
                _uiState.update { it.copy(isPlaying = false, isBuffering = false, positionMs = it.durationMs) }
                startInfo = null
                persistSnapshot()
            }
        }
    }

    private fun pausePlayback() {
        listenTracker.pause(clock())
        engine.pause()
        scope.launch {
            syncNow(PlaybackEventReason.PAUSE)
            persistSnapshot()
        }
    }

    private suspend fun syncNow(
        reason: PlaybackEventReason,
        positionOverrideMs: Long? = null,
        close: Boolean = false,
        markFinished: Boolean = false,
    ) {
        val state = _uiState.value
        val itemId = state.itemId ?: return
        val position = positionOverrideMs ?: currentGlobalPosition()
        val keepRunning = state.isPlaying && !close
        val listened = listenTracker.snapshotAndReset(keepRunning, clock())
        val event = PlaybackEvent(
            eventId = UUID.randomUUID().toString(),
            sessionId = state.sessionId,
            itemId = itemId,
            episodeId = state.episodeId,
            positionMs = position,
            listenedMs = listened,
            durationMs = state.durationMs,
            reason = reason,
            close = close,
            markFinished = markFinished,
            occurredAtMs = clock(),
        )
        try {
            val result = bridge.reportPlaybackEvent(event)
            result.sessionId?.takeIf { it.isNotBlank() && it != state.sessionId }?.let { sessionId ->
                _uiState.update { it.copy(sessionId = sessionId) }
                startInfo = startInfo?.copy(sessionId = sessionId)
            }
        } catch (cancellation: CancellationException) {
            // The bridge saves the listened time before it sends, so it is not added back here.
            throw cancellation
        } catch (error: Exception) {
            listenTracker.rollback(listened)
            _uiState.update { it.copy(errorMessage = error.message ?: "Could not save playback progress") }
        }
    }

    private suspend fun closeCurrent(reason: PlaybackEventReason, markFinished: Boolean = false) {
        val info = startInfo ?: return
        val position = currentGlobalPosition()
        listenTracker.pause(clock())
        val listened = listenTracker.snapshotAndReset(false, clock())
        val event = PlaybackEvent(
            eventId = UUID.randomUUID().toString(),
            sessionId = info.sessionId,
            itemId = info.itemId,
            episodeId = info.episodeId,
            positionMs = position,
            listenedMs = listened,
            durationMs = info.durationMs,
            reason = reason,
            close = true,
            markFinished = markFinished,
            occurredAtMs = clock(),
        )
        try {
            bridge.reportPlaybackEvent(event)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // The bridge keeps the event until it is sent; a failed save cannot be retried from here.
        } finally {
            startInfo = null
        }
    }

    private fun currentGlobalPosition(): Long {
        val info = startInfo ?: return _uiState.value.positionMs
        return timeline.globalPosition(engine.state.value.mediaIndex, engine.state.value.positionMs)
            .coerceIn(0L, info.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
    }

    private fun publishQueue() {
        _uiState.update {
            it.copy(queue = queueModel.state.entries, queueIndex = queueModel.state.currentIndex.coerceAtLeast(0))
        }
        scope.launch { persistSnapshot() }
    }

    private suspend fun persistSnapshot() {
        val info = startInfo
        val state = _uiState.value
        val entry = queueModel.state.current ?: info?.toQueueEntry() ?: return
        val snapshot = PlaybackSnapshot(
            entry = entry,
            sessionId = state.sessionId,
            tracks = info?.tracks ?: emptyList(),
            chapters = state.chapters,
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            speed = state.speed,
            isOffline = state.isOffline,
            queue = queueModel.state.entries,
            queueIndex = queueModel.state.currentIndex,
            savedAtMs = clock(),
        )
        bridge.saveSnapshot(snapshot)
        lastSnapshotAtMs = clock()
    }

    private fun recordHistory(kind: String, positionMs: Long = _uiState.value.positionMs) {
        val state = _uiState.value
        val itemId = state.itemId ?: return
        val event = PlaybackHistoryEvent(
            id = UUID.randomUUID().toString(),
            itemId = itemId,
            episodeId = state.episodeId,
            kind = kind,
            positionMs = positionMs,
            listenedMs = 0L,
            atMs = clock(),
        )
        scope.launch { bridge.recordHistoryEvent(event) }
    }

    private fun persistEqualizer() {
        val state = equalizerController.state.value
        scope.launch { bridge.saveEqualizer(state) }
    }

    private fun adoptPlayback(info: PlaybackStartInfo) {
        PlaybackService.adoptedPlaybackStartInfo = null
        startInfo = info
        timeline = Timeline.fromTracks(info.tracks)
        endedHandledKey = null
        placeCurrent(info.toQueueEntry())
        _uiState.update {
            it.copy(
                itemId = info.itemId,
                episodeId = info.episodeId,
                sessionId = info.sessionId,
                title = info.title,
                author = info.author,
                coverUrl = info.coverUrl,
                durationMs = info.durationMs,
                chapters = info.chapters,
                currentChapterIndex = findChapterIndex(info.chapters, it.positionMs),
                speed = it.speed.takeIf { speed -> speed > 0f } ?: 1f,
                isOffline = info.isOffline,
            )
        }
        sleepTimerController.chapters = info.chapters
        sleepTimerController.durationMs = info.durationMs
        publishQueue()
    }

    /** Makes [entry] the current queue item, keeping the rest of the queue. */
    private fun placeCurrent(entry: QueueEntry) {
        val index = queueModel.state.entries.indexOfFirst { it.itemId == entry.itemId && it.episodeId == entry.episodeId }
        if (index >= 0) {
            queueModel.playIndex(index)
            queueModel.updateCurrent(entry)
        } else {
            queueModel.playFirst(entry)
        }
    }

    private fun clearNowPlaying() {
        timeline = Timeline.EMPTY
        startInfo = null
        endedHandledKey = null
        _uiState.update {
            PlayerUiState(
                isConnected = it.isConnected,
                speed = it.speed,
                sleepTimer = SleepTimerState(),
            )
        }
    }

    private fun PlaybackStartInfo.toQueueEntry(): QueueEntry = QueueEntry(
        itemId = itemId,
        episodeId = episodeId,
        title = title,
        author = author,
        coverUrl = coverUrl,
        durationMs = durationMs,
    )

    companion object {
        private const val POSITION_TICK_MS = 250L
        private const val SYNC_INTERVAL_MS = 15_000L
        private const val SNAPSHOT_INTERVAL_MS = 5_000L
        private const val SHAKE_ADD_MINUTES = 5
        const val HISTORY_START = "start"
        const val HISTORY_PAUSE = "pause"
        const val HISTORY_SEEK = "seek"
        const val HISTORY_SLEEP_START = "sleep_start"
        const val HISTORY_SLEEP_END = "sleep_end"
    }
}
