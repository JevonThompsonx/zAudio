package com.jsquared.zaudio.playback

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControllerTest {
    private val log = CopyOnWriteArrayList<String>()
    private var now = 1_000_000L
    private val clock: () -> Long = { now }

    @After
    fun resetHandoff() {
        PlaybackService.adoptedPlaybackStartInfo = null
    }

    @Test
    fun playItemPutsTheItemFirstAndKeepsTheQueue() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A", "B", "C", "D")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        controller.addToQueue(entry("B"))
        controller.addToQueue(entry("C"))

        controller.playItem("D", null)
        runCurrent()

        assertEquals(listOf("D", "A", "B", "C"), controller.uiState.value.queue.map { it.itemId })
        assertEquals(0, controller.uiState.value.queueIndex)
        assertEquals("D", controller.uiState.value.itemId)
    }

    @Test
    fun playAllMakesTheListTheQueueAndStartsTheFirst() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A", "B", "C", "D")) }
        val controller = controllerFor(bridge, FakeEngine(log))
        runCurrent()
        controller.playItem("A", null)
        runCurrent()

        controller.playAll(listOf(entry("C"), entry("B"), entry("D")))
        runCurrent()

        assertEquals(listOf("C", "B", "D"), controller.uiState.value.queue.map { it.itemId })
        assertEquals(0, controller.uiState.value.queueIndex)
        assertEquals("C", controller.uiState.value.itemId)
    }

    @Test
    fun playAfterRestoreKeepsQueuePositionAndSpeed() = runTest {
        val bridge = FakeBridge(log).apply {
            infos.putAll(books("A", "B"))
            infos.getValue("A").let { infos["A"] = it.copy(initialPositionMs = 15_000L) }
            snapshot = snapshotOf(itemId = "A", queue = listOf(entry("A"), entry("B")), positionMs = 12_000L, speed = 1.5f)
        }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        assertEquals(listOf("A", "B"), controller.uiState.value.queue.map { it.itemId })

        controller.playPause()
        runCurrent()

        assertEquals(listOf("A", "B"), controller.uiState.value.queue.map { it.itemId })
        assertEquals(1.5f, controller.uiState.value.speed, 0f)
        // 15 s is the second file's 5 s.
        assertEquals(1, engine.prepared.last().startIndex)
        assertEquals(5_000L, engine.prepared.last().startPositionMs)
        assertEquals(1.5f, engine.speeds.last(), 0f)
    }

    @Test
    fun oldAudioIsPausedBeforeTheNewItemLoads() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A", "B")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        engine.update { it.copy(playing = true, playWhenReady = true) }
        runCurrent()
        log.clear()

        controller.playItem("B", null)
        runCurrent()

        assertTrue(log.indexOf("pause") in 0 until log.indexOf("prepare:B"))
    }

    @Test
    fun closeBookReportsThePlaceAndEmptiesThePlayer() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A", "B")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        controller.addToQueue(entry("B"))
        runCurrent()

        controller.closeBook()

        assertNull(controller.uiState.value.itemId)
        assertTrue(controller.uiState.value.queue.isEmpty())
        assertFalse(controller.uiState.value.isPlaying)
    }

    @Test
    fun chosenSpeedSurvivesTheNextItem() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A", "B")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        assertEquals(1.0f, controller.uiState.value.speed, 0f)
        controller.playItem("A", null)
        runCurrent()
        controller.setSpeed(1.75f)

        controller.playItem("B", null)
        runCurrent()

        assertEquals(1.75f, controller.uiState.value.speed, 0f)
        assertEquals(1.75f, engine.speeds.last(), 0f)
    }

    @Test
    fun endOfItemMarksItFinishedAndStartsTheNext() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A", "B")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        controller.addToQueue(entry("B"))
        runCurrent()
        engine.update { it.copy(playing = true, playWhenReady = true) }
        runCurrent()

        engine.update { it.copy(playing = false, playWhenReady = false, ended = true, mediaIndex = 2, positionMs = 10_000L) }
        runCurrent()

        assertTrue(bridge.events.any { it.itemId == "A" && it.markFinished })
        assertEquals("B", controller.uiState.value.itemId)
        assertTrue(bridge.prepares.contains("B"))
    }

    @Test
    fun playingAgainAfterTheLastItemEndedStartsTheBookFromTheBeginning() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        engine.update { it.copy(playing = true, playWhenReady = true) }
        runCurrent()

        engine.update { it.copy(playing = false, playWhenReady = false, ended = true, mediaIndex = 2, positionMs = 10_000L) }
        runCurrent()
        assertTrue(bridge.events.any { it.itemId == "A" && it.markFinished })

        controller.playPause()
        runCurrent()

        assertEquals(0L, engine.prepared.last().startPositionMs)
        assertEquals(0, engine.prepared.last().startIndex)
    }

    @Test
    fun playPauseWhileBufferingPausesInsteadOfPlaying() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        engine.update { it.copy(playing = false, playWhenReady = true, buffering = true) }
        runCurrent()
        val pausesBefore = engine.pauses
        val playsBefore = engine.plays

        controller.playPause()
        runCurrent()

        assertEquals(pausesBefore + 1, engine.pauses)
        assertEquals(playsBefore, engine.plays)
    }

    @Test
    fun snapshotsAreWrittenOnlyWhilePlayingOrOnChanges() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine, clock = { testScheduler.currentTime })
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        controller.pause()
        runCurrent()
        val pausedCount = bridge.snapshots.size

        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(pausedCount, bridge.snapshots.size)

        engine.update { it.copy(playing = true, playWhenReady = true) }
        runCurrent()
        advanceTimeBy(6_000L)
        runCurrent()
        assertTrue(bridge.snapshots.size > pausedCount)
    }

    @Test
    fun itemStartedOutsideTheAppIsAdoptedAndSaved() = runTest {
        val bridge = FakeBridge(log)
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        PlaybackService.adoptedPlaybackStartInfo = books("X").getValue("X")

        engine.update { it.copy(itemId = "X", sessionId = "s-X", playing = true, playWhenReady = true) }
        runCurrent()

        assertEquals("X", controller.uiState.value.itemId)
        assertEquals(listOf("X"), controller.uiState.value.queue.map { it.itemId })
        assertEquals("X", bridge.snapshot?.entry?.itemId)
        assertNull(PlaybackService.adoptedPlaybackStartInfo)
    }

    @Test
    fun offlineEventsDoNotShowAnError() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")); offline = true }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        engine.update { it.copy(playing = true, playWhenReady = true) }
        runCurrent()

        controller.pause()
        runCurrent()

        assertNull(controller.uiState.value.errorMessage)
        assertTrue(bridge.events.isNotEmpty())
    }

    @Test
    fun failingToSaveProgressShowsAnError() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")); failSaves = true }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        engine.update { it.copy(playing = true, playWhenReady = true) }
        runCurrent()

        controller.pause()
        runCurrent()

        assertEquals("disk full", controller.uiState.value.errorMessage)
    }

    @Test
    fun seekInAThreeFileBookLandsInTheRightFileAndShowsTheBookPosition() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()

        controller.seekTo(15_000L)
        runCurrent()
        assertEquals(1 to 5_000L, engine.seeks.last())
        assertEquals(15_000L, controller.uiState.value.positionMs)

        controller.seekTo(25_000L)
        runCurrent()
        assertEquals(2 to 5_000L, engine.seeks.last())
        assertEquals(25_000L, controller.uiState.value.positionMs)
    }

    @Test
    fun listenedTimeLeavesOutBufferingPausesAndSeeks() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()

        engine.update { it.copy(playing = true, playWhenReady = true) }
        runCurrent()
        now += 5_000L
        engine.update { it.copy(playing = false, playWhenReady = true, buffering = true) }
        runCurrent()
        now += 10_000L
        engine.update { it.copy(playing = true, playWhenReady = true, buffering = false) }
        runCurrent()
        now += 2_000L
        controller.pause()
        runCurrent()
        now += 20_000L
        controller.seekTo(5_000L)
        runCurrent()
        now += 3_000L
        controller.playPause()
        runCurrent()
        now += 1_000L
        controller.pause()
        runCurrent()

        assertEquals(8_000L, bridge.events.sumOf { it.listenedMs })
    }

    @Test
    fun skippingPastTheEndOrStartStaysInsideTheBook() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        controller.seekTo(25_000L)
        runCurrent()

        controller.skipForward()
        runCurrent()
        assertEquals(30_000L, controller.uiState.value.positionMs)
        assertEquals(2 to 10_000L, engine.seeks.last())

        controller.seekTo(5_000L)
        runCurrent()
        controller.skipBack()
        runCurrent()
        assertEquals(0L, controller.uiState.value.positionMs)
        assertEquals(0 to 0L, engine.seeks.last())
    }

    @Test
    fun secondPlayItemWinsOverASlowFirstOne() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A", "B")) }
        val gate = CompletableDeferred<Unit>()
        bridge.gates["A"] = gate
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()

        controller.playItem("A", null)
        runCurrent()
        controller.playItem("B", null)
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf("B"), engine.prepared.map { it.itemId })
        assertEquals("B", controller.uiState.value.itemId)
    }

    @Test
    fun sleepTimerAtTheEndOfTheChapterPauses() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
            val engine = FakeEngine(log)
            val controller = PlayerController(bridge, engine, scope, clock)
            controller.playItem("A", null)
            waitUntil { controller.uiState.value.itemId == "A" && controller.uiState.value.durationMs > 0L }
            controller.seekTo(14_000L)
            val pausesBeforeTimer = engine.pauses
            controller.startSleepTimerEndOfChapter(fadeOut = false)
            assertTrue(controller.uiState.value.sleepTimer.active)

            engine.update { it.copy(playing = true, playWhenReady = true, mediaIndex = 1, positionMs = 5_000L) }
            // playItem already paused once before the timer; wait for the timer's own pause.
            waitUntil { engine.pauses > pausesBeforeTimer && !controller.uiState.value.sleepTimer.active }

            assertFalse(controller.uiState.value.sleepTimer.active)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun seekRecordsTheHistoryPlaceWeJumpedFrom() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()

        controller.seekTo(15_000L)
        runCurrent()
        controller.seekTo(25_000L)
        runCurrent()

        val jumps = bridge.history.filter { it.kind == PlayerController.HISTORY_SEEK }.map { it.positionMs }
        assertEquals(listOf(0L, 15_000L), jumps)
    }

    @Test
    fun retryLoadsTheFailedBookAgainAtTheSamePlace() = runTest {
        val bridge = FakeBridge(log).apply { infos.putAll(books("A")) }
        val engine = FakeEngine(log)
        val controller = controllerFor(bridge, engine)
        runCurrent()
        controller.playItem("A", null)
        runCurrent()
        controller.seekTo(15_000L)
        runCurrent()
        engine.update { it.copy(connected = true, mediaIndex = 1, positionMs = 5_000L, errorMessage = "Stream stopped") }
        runCurrent()
        assertEquals("Stream stopped", controller.uiState.value.errorMessage)
        val preparesBefore = engine.prepared.size

        controller.retry()
        runCurrent()

        assertEquals(preparesBefore + 1, engine.prepared.size)
        val again = engine.prepared.last()
        assertEquals("A", again.itemId)
        // Book position 15 s is file 2 at 5 s in a three-file book.
        assertEquals(1, again.startIndex)
        assertEquals(5_000L, again.startPositionMs)
        assertTrue(again.autoplay)
        assertNull(controller.uiState.value.errorMessage)
    }

    @Test
    fun equalizerPresetChoiceIsKeptInTheController() = runTest {
        val bridge = FakeBridge(log)
        val controller = controllerFor(bridge, FakeEngine(log))
        runCurrent()

        controller.setEqualizerPreset(1)
        runCurrent()

        assertEquals(1, controller.equalizerState().value.presetIndex)
    }

    private fun TestScope.controllerFor(
        bridge: FakeBridge,
        engine: FakeEngine,
        clock: () -> Long = this@PlayerControllerTest.clock,
    ): PlayerController = PlayerController(bridge, engine, backgroundScope, clock)

    private suspend fun waitUntil(condition: () -> Boolean) {
        withContext(Dispatchers.Default) {
            repeat(300) {
                if (condition()) return@withContext
                kotlinx.coroutines.delay(20)
            }
        }
        assertTrue("condition not reached in time", condition())
    }

    private fun entry(itemId: String) = QueueEntry(itemId = itemId, title = "Title $itemId", author = "Author")

    private fun books(vararg ids: String): Map<String, PlaybackStartInfo> = ids.associateWith { info(it) }

    private fun info(itemId: String, initialPositionMs: Long = 0L) = PlaybackStartInfo(
        sessionId = "s-$itemId",
        itemId = itemId,
        episodeId = null,
        title = "Title $itemId",
        author = "Author",
        coverUrl = null,
        tracks = (0 until 3).map { index ->
            QueueTrack(
                itemId = itemId,
                title = "Title $itemId",
                author = "Author",
                streamUrl = "https://example.invalid/$itemId/$index.mp3",
                startOffsetMs = index * 10_000L,
                durationMs = 10_000L,
            )
        },
        chapters = listOf(ChapterInfo(0, "One", 0L, 15_000L), ChapterInfo(1, "Two", 15_000L, 30_000L)),
        initialPositionMs = initialPositionMs,
        durationMs = 30_000L,
        isOffline = false,
    )

    private fun snapshotOf(
        itemId: String,
        queue: List<QueueEntry>,
        positionMs: Long,
        speed: Float,
    ) = PlaybackSnapshot(
        entry = queue.first { it.itemId == itemId },
        sessionId = "s-$itemId",
        tracks = info(itemId).tracks,
        chapters = info(itemId).chapters,
        positionMs = positionMs,
        durationMs = 30_000L,
        speed = speed,
        queue = queue,
        queueIndex = 0,
    )

    private class FakeEngine(private val log: MutableList<String>) : PlaybackEngine {
        data class Prepared(val itemId: String, val startIndex: Int, val startPositionMs: Long, val autoplay: Boolean)

        private val stateFlow = MutableStateFlow(EngineState(connected = true))
        override val state: StateFlow<EngineState> = stateFlow
        val prepared = CopyOnWriteArrayList<Prepared>()
        val seeks = CopyOnWriteArrayList<Pair<Int, Long>>()
        val speeds = CopyOnWriteArrayList<Float>()

        @Volatile
        var pauses = 0

        @Volatile
        var plays = 0

        override fun connect() = Unit

        override fun prepare(playback: PlaybackStartInfo, startIndex: Int, startPositionMs: Long, autoplay: Boolean) {
            prepared += Prepared(playback.itemId, startIndex, startPositionMs, autoplay)
            log += "prepare:${playback.itemId}"
        }

        // Like Media3: a command changes the state the controller sees.
        override fun play() {
            plays += 1
            log += "play"
            stateFlow.update { it.copy(playing = true, playWhenReady = true) }
        }

        override fun pause() {
            pauses += 1
            log += "pause"
            stateFlow.update { it.copy(playing = false, playWhenReady = false) }
        }

        override fun stop() = Unit

        override fun seekTo(mediaIndex: Int, positionMs: Long) {
            seeks += mediaIndex to positionMs
        }

        override fun seekBack() = Unit

        override fun seekForward() = Unit

        override fun setSpeed(speed: Float) {
            speeds += speed
        }

        override fun setVolume(volume: Float) = Unit

        override fun refresh() = Unit

        override fun release() = Unit

        fun update(transform: (EngineState) -> EngineState) {
            stateFlow.update(transform)
        }
    }

    private class FakeBridge(private val log: MutableList<String>) : PlaybackBridge {
        val infos = mutableMapOf<String, PlaybackStartInfo>()
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val prepares = CopyOnWriteArrayList<String>()
        val events = CopyOnWriteArrayList<PlaybackEvent>()
        val history = CopyOnWriteArrayList<PlaybackHistoryEvent>()
        val snapshots = CopyOnWriteArrayList<PlaybackSnapshot>()

        @Volatile
        var snapshot: PlaybackSnapshot? = null

        @Volatile
        var offline = false

        @Volatile
        var failSaves = false

        var settings = PlaybackSettings()

        override suspend fun preparePlayback(itemId: String, episodeId: String?): Result<PlaybackStartInfo> {
            prepares += itemId
            log += "prepare:$itemId"
            gates[itemId]?.await()
            return Result.success(infos.getValue(itemId))
        }

        override suspend fun reportPlaybackEvent(event: PlaybackEvent): PlaybackEventResult {
            if (failSaves) throw IOException("disk full")
            events += event
            return PlaybackEventResult(sent = !offline, sessionId = event.sessionId)
        }

        override suspend fun saveSnapshot(snapshot: PlaybackSnapshot) {
            this.snapshot = snapshot
            snapshots += snapshot
        }

        override suspend fun loadSnapshot(): PlaybackSnapshot? = snapshot

        override suspend fun recordHistoryEvent(event: PlaybackHistoryEvent) {
            history += event
        }

        override suspend fun saveEqualizer(state: EqualizerState) = Unit

        override suspend fun loadEqualizer(): EqualizerState? = null

        override suspend fun flushPendingEvents(): Int = 0

        override fun playbackSettings(): PlaybackSettings = settings
    }
}
