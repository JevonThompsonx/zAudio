package com.jsquared.zaudio.localai

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IdleEngineTest {
    private val log = mutableListOf<String>()

    private inner class Fake(
        val id: String,
    ) : AutoCloseable {
        init {
            log += "load $id"
        }

        override fun close() {
            log += "close $id"
        }
    }

    private val a = LocalModels.qwenSmall
    private val b = LocalModels.gemmaE2b

    @Test
    fun `one load serves several uses, another model replaces it`() =
        runTest {
            val engine = IdleEngine(backgroundScope) { Fake(it.id) }
            engine.use(a) { }
            engine.use(a) { }
            engine.use(b) { }
            engine.release()
            assertEquals(listOf("load ${a.id}", "close ${a.id}", "load ${b.id}", "close ${b.id}"), log)
        }

    @Test
    fun `a failed load is not remembered`() =
        runTest {
            var fail = true
            val engine = IdleEngine(backgroundScope) { if (fail) error("no memory") else Fake(it.id) }
            assertTrue(runCatching { engine.use(a) { } }.isFailure)
            fail = false
            engine.use(a) { }
            assertEquals(listOf("load ${a.id}"), log)
        }

    @Test
    fun `it is never closed while working`() =
        runTest {
            val engine = IdleEngine(backgroundScope) { Fake(it.id) }
            val work =
                launch {
                    engine.use(a) {
                        delay(1_000)
                        log += "done"
                    }
                }
            testScheduler.runCurrent()
            engine.release()
            work.join()
            assertEquals("close ${a.id}", log.last())
            assertTrue(log.indexOf("done") < log.lastIndex)
        }

    @Test
    fun `it unloads after a quiet while`() {
        val scope = TestScope(StandardTestDispatcher())
        scope.runTest {
            val engine = IdleEngine(this, idleMs = 1_000) { Fake(it.id) }
            engine.use(a) { }
            advanceUntilIdle()
            // The unload finishes on the real I/O dispatcher.
            engine.release()
            assertEquals(listOf("load ${a.id}", "close ${a.id}"), log)
        }
    }
}
