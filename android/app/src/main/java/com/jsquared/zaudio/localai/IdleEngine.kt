package com.jsquared.zaudio.localai

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps one loaded model between uses and lets it go after [idleMs].
 *
 * Loading takes seconds and holds hundreds of megabytes, so it is neither
 * repeated for every note nor kept for a phone that is doing something else.
 * All calls are serialized: the native engines are not thread-safe, and
 * closing one while it is working crashes the process.
 */
class IdleEngine<E : AutoCloseable>(
    private val scope: CoroutineScope,
    private val idleMs: Long = 90_000L,
    private val load: (LocalModel) -> E,
) {
    private val lock = Mutex()
    private var engine: E? = null
    private var loadedId: String? = null
    private var idle: Job? = null

    suspend fun <T> use(
        model: LocalModel,
        block: suspend (E) -> T,
    ): T =
        lock.withLock {
            idle?.cancel()
            try {
                val ready =
                    withContext(Dispatchers.IO) {
                        if (loadedId != model.id) closeLocked()
                        engine ?: load(model).also {
                            engine = it
                            loadedId = model.id
                        }
                    }
                block(ready)
            } finally {
                idle =
                    scope.launch {
                        delay(idleMs)
                        release()
                    }
            }
        }

    /** Frees the model once no call is using it. */
    suspend fun release() =
        lock.withLock {
            withContext(NonCancellable + Dispatchers.IO) { closeLocked() }
        }

    private fun closeLocked() {
        runCatching { engine?.close() }
        engine = null
        loadedId = null
    }
}
