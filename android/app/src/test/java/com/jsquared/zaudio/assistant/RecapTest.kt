package com.jsquared.zaudio.assistant

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class RecapTest {
    private val playlist =
        "#EXTM3U\n" +
        "#EXTINF:6,\nout-0.ts\n" +
        "#EXTINF:6,\nout-1.ts\n" +
        "#EXTINF:6,\nout-2.ts\n" +
        "#EXTINF:6,\nout-3.ts\n" +
        "#EXTINF:2.5,\nout-4.ts\n" +
        "#EXT-X-ENDLIST\n"

    @Test
    fun `segments before`() {
        assertEquals(listOf("out-1.ts", "out-2.ts", "out-3.ts"), segmentsBefore(playlist, 19.seconds, 8.seconds))
        assertEquals(listOf("out-0.ts"), segmentsBefore(playlist, 6.seconds, 60.seconds))
        assertEquals(emptyList<String>(), segmentsBefore(playlist, 0.seconds, 60.seconds))
        assertEquals(listOf("out-3.ts", "out-4.ts"), segmentsBefore(playlist, 26.seconds, 3.seconds))
    }

    private class FakeSource(
        val playlist: String = "#EXTINF:6,\nout-0.ts\n",
        val closeFails: Boolean = false,
        val piece: suspend () -> ByteArray = { byteArrayOf(0x47, 1, 2) },
    ) : RecapSource {
        val asked = mutableListOf<String>()
        var closed = 0
        override suspend fun open(itemId: String, episodeId: String?) =
            RecapSession("s", listOf(RecapTrack("/hls/s/output.m3u8")))
        override suspend fun playlist(url: String) = playlist
        override suspend fun piece(url: String): ByteArray {
            asked += url
            return piece()
        }
        override suspend fun close(sessionId: String) {
            closed++
            if (closeFails) throw IllegalStateException("close")
        }
    }

    @Test
    fun `a cancelled wait for a missing piece stops at once and closes`() = runTest {
        val source = FakeSource(piece = { throw PieceNotReady() })
        val job = launch { RecapAudio(source).fetch("item", 4.seconds) }
        advanceTimeBy(50)
        job.cancelAndJoin()
        assertEquals(1, source.asked.size)
        assertEquals(1, source.closed)
    }

    @Test
    fun `a piece that comes late is waited for`() = runTest {
        var tries = 0
        val source = FakeSource(piece = { if (++tries < 3) throw PieceNotReady() else byteArrayOf(7) })
        assertArrayEquals(byteArrayOf(7), RecapAudio(source).fetch("item", 4.seconds))
    }

    @Test
    fun `a finished book still gives its last pieces`() = runTest {
        val source = FakeSource()
        assertEquals(3, RecapAudio(source).fetch("item", 6.seconds).size)
        assertEquals(listOf("/hls/s/out-0.ts"), source.asked)
    }

    @Test
    fun `a failed close keeps the audio, or the error that came before it`() = runTest {
        assertEquals(3, RecapAudio(FakeSource(closeFails = true)).fetch("item", 4.seconds).size)
        val source = FakeSource(closeFails = true, piece = { throw AiException("refused") })
        val error = assertThrowsSuspend(AiException::class.java) {
            RecapAudio(source).fetch("item", 4.seconds)
        }
        assertEquals("refused", error.message)
        assertEquals(1, source.closed)
    }

    @Test
    fun `a list that points somewhere else is refused`() = runTest {
        for (name in listOf("https://evil.example/a.ts", "//evil.example/a.ts", "../../me")) {
            val source = FakeSource(playlist = "#EXTINF:6,\n$name\n")
            assertThrowsSuspend(AiException::class.java) { RecapAudio(source).fetch("item", 4.seconds) }
            assertEquals(emptyList<String>(), source.asked)
        }
    }

    @Test
    fun `the runner ends with the words, and a retry sends no audio again`() = runTest {
        var busy = true
        val server = FakeAiServer("Ann ran.") { if (busy) throw AiException("Busy.") else "Ann ran away." }
        val source = FakeSource()
        val runner = RecapRunner(AiReader(AiPlace.AUTO, null, server), RecapAudio(source), this)
        runner.start("item", null, 4.seconds)
        assertEquals(RecapStage.AUDIO, runner.state.value.stage)
        advanceUntilIdle()
        assertEquals(RecapState(heard = "Ann ran.", error = "Busy."), runner.state.value)
        busy = false
        runner.retry()
        advanceUntilIdle()
        assertEquals("Ann ran away.", runner.state.value.summary)
        assertEquals(null, runner.state.value.stage)
        assertEquals(1, source.asked.size)
        assertEquals(1, server.calls.count { it == "transcribe" })
    }

    @Test
    fun `stopping the runner leaves nothing running`() = runTest {
        val source = FakeSource(piece = { throw PieceNotReady() })
        val runner = RecapRunner(AiReader(AiPlace.AUTO, null, FakeAiServer("x")), RecapAudio(source), this)
        runner.start("item", null, 4.seconds)
        advanceTimeBy(50)
        runner.cancel()
        advanceUntilIdle()
        assertEquals(RecapState(), runner.state.value)
        assertEquals(1, source.closed)
    }
}
