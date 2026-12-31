package com.jsquared.zaudio.localai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

sealed interface ModelStatus {
    data class NotInstalled(
        val partialBytes: Long = 0,
        val error: String? = null,
    ) : ModelStatus

    data class Downloading(
        val bytes: Long,
    ) : ModelStatus

    data object Installed : ModelStatus
}

/**
 * Downloads that outlive the settings screen: they run in [scope] (the app's),
 * one at a time, and every screen reads the same [status].
 */
class ModelDownloads(
    private val store: ModelStore,
    private val scope: CoroutineScope,
    private val models: List<LocalModel> = LocalModels.all,
    /** Called before files are removed, so an engine can let go of them. */
    private val beforeDelete: suspend (LocalModel) -> Unit = {},
) {
    private val _status = MutableStateFlow<Map<String, ModelStatus>>(emptyMap())
    val status: StateFlow<Map<String, ModelStatus>> = _status.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val turns = ConcurrentHashMap<String, Any>()
    private val deleting: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val oneAtATime = Mutex()

    init {
        scope.launch(Dispatchers.IO) { models.forEach { refresh(it) } }
    }

    /** False from the moment a delete is asked for, not once it has finished. */
    fun isInstalled(model: LocalModel): Boolean = model.id !in deleting && store.isInstalled(model)

    fun start(
        model: LocalModel,
        onInstalled: suspend () -> Unit = {},
    ) {
        if (model.id in deleting) return
        if (jobs[model.id]?.isActive == true) return
        val turn = Any()
        turns[model.id] = turn

        // A paused download may take a while to let go of its connection; by
        // then the row can belong to the next one.
        fun show(value: ModelStatus) {
            if (turns[model.id] === turn) set(model, value)
        }
        show(ModelStatus.Downloading(0))
        jobs[model.id] =
            scope.launch(Dispatchers.IO) {
                try {
                    oneAtATime.withLock {
                        var lastShown = 0L
                        store.download(model) { bytes ->
                            if (bytes - lastShown >= PROGRESS_STEP || bytes == model.totalBytes) {
                                lastShown = bytes
                                show(ModelStatus.Downloading(bytes))
                            }
                        }
                    }
                    show(ModelStatus.Installed)
                    onInstalled()
                } catch (e: CancellationException) {
                    if (turns[model.id] === turn) refresh(model)
                    throw e
                } catch (expected: Exception) {
                    show(ModelStatus.NotInstalled(store.downloadedBytes(model), "Download failed: ${expected.message}"))
                }
            }
    }

    /** Stops a download and keeps the partial file for a later resume. */
    fun pause(model: LocalModel) {
        turns.remove(model.id)
        jobs.remove(model.id)?.cancel()
        refresh(model)
    }

    fun delete(model: LocalModel) {
        turns.remove(model.id)
        val running = jobs.remove(model.id)
        deleting += model.id
        scope.launch(Dispatchers.IO) {
            try {
                running?.cancel()
                running?.join()
                // Not behind [oneAtATime]: another model's download may hold that for a long time.
                beforeDelete(model)
                store.delete(model)
            } finally {
                // Still marked as deleting while the status is written, so a
                // new download cannot be shown as started before this refresh.
                refresh(model)
                deleting -= model.id
            }
        }
    }

    private fun refresh(model: LocalModel) {
        set(
            model,
            if (store.isInstalled(model)) {
                ModelStatus.Installed
            } else {
                ModelStatus.NotInstalled(store.downloadedBytes(model))
            },
        )
    }

    private fun set(
        model: LocalModel,
        value: ModelStatus,
    ) {
        _status.update { it + (model.id to value) }
    }

    private companion object {
        const val PROGRESS_STEP = 1_000_000L
    }
}
