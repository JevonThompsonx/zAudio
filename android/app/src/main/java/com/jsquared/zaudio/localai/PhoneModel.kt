package com.jsquared.zaudio.localai

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File

/** One model in the catalogue and how it is on this phone. */
data class PhoneModelInfo(
    val id: String,
    val name: String,
    val credit: String,
    val purpose: String,
    val bytes: Long,
    val downloadedBytes: Long,
    val installed: Boolean,
    val downloading: Boolean,
    val tooBig: Boolean,
    val error: String? = null,
) {
    val progress: Float get() = if (bytes > 0) (downloadedBytes.toFloat() / bytes).coerceIn(0f, 1f) else 0f
}

/** Everything a screen needs to show the optional model on this phone. */
data class PhoneModelState(
    val supported: Boolean,
    val unsupportedReason: String? = null,
    val models: List<PhoneModelInfo> = emptyList(),
    val chosenId: String? = null,
    val error: String? = null,
)

/** Models packaged for this phone's processor, and how much memory it has. */
internal data class PhoneSupport(
    val models: List<LocalModel>,
    val memoryGb: Double,
)

/**
 * The text model that runs entirely on this phone. Nothing sent to [answer]
 * leaves the device, and the app works without it.
 */
class PhoneModel private constructor(
    private val deps: Deps,
) : ComponentCallbacks2 {
    constructor(context: Context) : this(Deps.forContext(context)) {
        context.applicationContext.registerComponentCallbacks(this)
    }

    internal constructor(
        scope: CoroutineScope,
        store: ModelStore,
        downloads: ModelDownloads,
        engine: IdleEngine<TextEngine>,
        support: PhoneSupport,
        prefs: SharedPreferences,
    ) : this(Deps(scope, store, downloads, engine, support, prefs))

    private val downloads get() = deps.downloads
    private val engine get() = deps.engine
    private val models get() = deps.support.models

    private val _state =
        MutableStateFlow(
            snapshot(
                status = emptyMap(),
                chosenId = deps.prefs.getString(KEY_CHOSEN_MODEL, null)?.takeIf { id -> models.any { it.id == id } },
                error = null,
            ),
        )
    val state: StateFlow<PhoneModelState> = _state.asStateFlow()

    init {
        var lastStatusError: String? = null
        deps.scope.launch {
            downloads.status.collect { status ->
                val statusError =
                    status.values
                        .filterIsInstance<ModelStatus.NotInstalled>()
                        .mapNotNull { it.error }
                        .lastOrNull()
                _state.update { current ->
                    snapshot(
                        status = status,
                        chosenId = current.chosenId?.takeIf { id -> models.any { it.id == id } },
                        error = if (statusError != null && statusError != lastStatusError) statusError else current.error,
                    )
                }
                lastStatusError = statusError
            }
        }
    }

    fun download(id: String) {
        val model = find(id) ?: return fail("There is no such model on this phone.")
        _state.update { it.copy(error = null) }
        downloads.start(model)
    }

    /** Keeps the partial file so the download can be resumed later. */
    fun cancelDownload(id: String) {
        val model = find(id) ?: return fail("There is no such model on this phone.")
        _state.update { it.copy(error = null) }
        downloads.pause(model)
    }

    fun remove(id: String) {
        val model = find(id) ?: return fail("There is no such model on this phone.")
        if (_state.value.chosenId == id) choose(null)
        downloads.delete(model)
    }

    fun choose(id: String?) {
        val chosen = id?.let { find(it)?.id }
        if (id != null && chosen == null) return fail("There is no such model on this phone.")
        val editor = deps.prefs.edit().putString(KEY_CHOSEN_MODEL, chosen)
        editor.apply()
        _state.update { it.copy(chosenId = chosen, error = null) }
    }

    /** Throws a plain-word error when no model is ready; cancellation stops the native work. */
    suspend fun answer(
        system: String,
        user: String,
    ): String {
        val chosen = _state.value.chosenId
        val model =
            if (chosen != null) {
                models.firstOrNull { it.id == chosen }
                    ?: return fail("Choose a model that is on this phone.")
            } else {
                models.firstOrNull { downloads.isInstalled(it) }
            }
                ?: return fail("Download a model on this phone before asking it.")
        if (!downloads.isInstalled(model)) {
            return fail("Download ${model.credit.substringBefore(" · ")} before asking it.")
        }
        if (user.length > PhoneTextLimits.room(model.contextTokens, system)) {
            return fail("This is too long for the model on the phone.")
        }
        return generate(model, system, user)
    }

    /**
     * Null when no model here can do it, so that another one may be asked. With [writes] only a model
     * counts whose own sentences can be trusted.
     */
    suspend fun ask(
        system: String,
        user: String,
        writes: Boolean,
    ): String? {
        val able = models.filter { (it.writes || !writes) && downloads.isInstalled(it) }
        val model = able.firstOrNull { it.id == _state.value.chosenId } ?: able.firstOrNull() ?: return null
        if (user.length > PhoneTextLimits.room(model.contextTokens, system)) return null
        return generate(model, system, user)
    }

    private suspend fun generate(
        model: LocalModel,
        system: String,
        user: String,
    ): String {
        val text =
            try {
                withTimeout(LIMIT_MS) {
                    engine.use(model) { it.generate(system, user) }
                }
            } catch (_: TimeoutCancellationException) {
                return fail("The model on the phone took too long.")
            } catch (e: CancellationException) {
                throw e
            } catch (expected: Throwable) {
                // Also a missing native library, which is not an Exception.
                return fail("The model did not work on this phone: ${expected.message ?: expected.javaClass.simpleName}")
            }
        _state.update { it.copy(error = null) }
        return text.trim()
    }

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            deps.scope.launch { engine.release() }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Android calls onTrimMemory instead")
    override fun onLowMemory() = Unit

    private fun find(id: String): LocalModel? = models.firstOrNull { it.id == id }

    private fun fail(message: String): Nothing {
        _state.update { it.copy(error = message) }
        throw IllegalStateException(message)
    }

    private fun snapshot(
        status: Map<String, ModelStatus>,
        chosenId: String?,
        error: String?,
    ): PhoneModelState =
        PhoneModelState(
            supported = models.isNotEmpty(),
            unsupportedReason =
                if (models.isEmpty()) {
                    "This phone's processor does not support the model that runs on the device."
                } else {
                    null
                },
            models =
                models.map { model ->
                    val state = status[model.id]
                    val downloaded = downloads.isInstalled(model)
                    PhoneModelInfo(
                        id = model.id,
                        name = model.credit.substringBefore(" · "),
                        credit = model.credit,
                        purpose = if (model.writes) "Writes its own sentences; slower" else "Sorts wishes; fast",
                        bytes = model.totalBytes,
                        downloadedBytes =
                            when (state) {
                                is ModelStatus.Downloading -> state.bytes
                                is ModelStatus.NotInstalled -> state.partialBytes
                                ModelStatus.Installed -> model.totalBytes
                                else -> storeDownloadedBytes(model)
                            },
                        installed = downloaded,
                        downloading = state is ModelStatus.Downloading,
                        tooBig = deps.support.memoryGb < model.minRamGb - 1,
                        error = (state as? ModelStatus.NotInstalled)?.error,
                    )
                },
            chosenId = chosenId,
            error = error,
        )

    private fun storeDownloadedBytes(model: LocalModel): Long = deps.store.downloadedBytes(model)

    private class Deps(
        val scope: CoroutineScope,
        val store: ModelStore,
        val downloads: ModelDownloads,
        val engine: IdleEngine<TextEngine>,
        val support: PhoneSupport,
        val prefs: SharedPreferences,
    ) {
        companion object {
            fun forContext(context: Context): Deps {
                val app = context.applicationContext
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
                // Not part of a backup: the files are large and can be downloaded again.
                val store = ModelStore(File(app.noBackupFilesDir, "models"))
                val cache = File(app.cacheDir, "models")
                val engine =
                    IdleEngine<TextEngine>(scope, IDLE_MS) { model ->
                        cache.mkdirs()
                        LiteRtTextEngine(
                            File(store.directory(model), model.files.first().name),
                            model.contextTokens,
                            cache,
                        )
                    }
                val downloads = ModelDownloads(store, scope, beforeDelete = { engine.release() })
                val memoryGb =
                    app.getSystemService(ActivityManager::class.java).let { manager ->
                        ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem / 1_000_000_000.0
                    }
                val models =
                    LocalModels.forAbis(
                        Build.SUPPORTED_ABIS,
                        app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
                    )
                val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                return Deps(scope, store, downloads, engine, PhoneSupport(models, memoryGb), prefs)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "zaudio_phone_model"
        private const val KEY_CHOSEN_MODEL = "chosen_model"
        private const val LIMIT_MS = 120_000L
        private const val IDLE_MS = 90_000L
    }
}
