package com.jsquared.zaudio.localai

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The small language model on this phone, for the Dart side. Nothing it is
 * asked leaves the phone, and nothing in the app needs it.
 */
class LocalAiChannel private constructor(
    context: Context,
) : MethodChannel.MethodCallHandler,
    EventChannel.StreamHandler,
    ComponentCallbacks2 {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Not part of a backup: the files are large and can be downloaded again.
    private val store = ModelStore(File(context.noBackupFilesDir, "models"))
    private val cache = File(context.cacheDir, "models")
    private val engine =
        IdleEngine<TextEngine>(scope) { model ->
            cache.mkdirs()
            LiteRtTextEngine(File(store.directory(model), model.files.first().name), model.contextTokens, cache)
        }
    private val downloads = ModelDownloads(store, scope, beforeDelete = { engine.release() })
    private val memoryGb =
        context.getSystemService(ActivityManager::class.java).let { manager ->
            ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem / 1_000_000_000.0
        }

    /** Only where the native library is packaged: arm64 in release, x86_64 in debug. */
    private val models =
        LocalModels.forAbis(
            Build.SUPPORTED_ABIS,
            context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        )

    private val answers = ConcurrentHashMap<Int, Job>()
    private var watching: Job? = null
    private var method: MethodChannel? = null
    private var events: EventChannel? = null

    private fun attach(messenger: BinaryMessenger) {
        method?.setMethodCallHandler(null)
        events?.setStreamHandler(null)
        method = MethodChannel(messenger, "com.jsquared.zaudio/local_ai").also { it.setMethodCallHandler(this) }
        events = EventChannel(messenger, "com.jsquared.zaudio/local_ai/models").also { it.setStreamHandler(this) }
    }

    override fun onListen(
        arguments: Any?,
        sink: EventChannel.EventSink,
    ) {
        watching?.cancel()
        watching =
            scope.launch {
                downloads.status.collect { status -> sink.success(models.map { describe(it, status[it.id]) }) }
            }
    }

    override fun onCancel(arguments: Any?) {
        watching?.cancel()
    }

    private fun describe(
        model: LocalModel,
        status: ModelStatus?,
    ): Map<String, Any?> =
        mapOf(
            "id" to model.id,
            "credit" to model.credit,
            "bytes" to model.totalBytes,
            "writes" to model.writes,
            // Phones report less memory than is printed on the box.
            "tooBig" to (memoryGb < model.minRamGb - 1),
            "state" to
                when (status) {
                    is ModelStatus.Downloading -> "downloading"
                    ModelStatus.Installed -> "installed"
                    else -> "missing"
                },
            "done" to
                when (status) {
                    is ModelStatus.Downloading -> status.bytes
                    is ModelStatus.NotInstalled -> status.partialBytes
                    else -> 0L
                },
            "error" to (status as? ModelStatus.NotInstalled)?.error,
        )

    override fun onMethodCall(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        when (call.method) {
            "generate" -> generate(call, result)

            "cancel" -> {
                answers[call.argument<Int>("call")]?.cancel()
                result.success(null)
            }

            "download", "pause", "delete" -> {
                val model = models.firstOrNull { it.id == call.argument<String>("id") }
                if (model == null) {
                    result.error("failed", "There is no such model.", null)
                    return
                }
                when (call.method) {
                    "download" -> downloads.start(model)
                    "pause" -> downloads.pause(model)
                    else -> downloads.delete(model)
                }
                result.success(null)
            }

            else -> result.notImplemented()
        }
    }

    /** Answers null when no model that fits the work is on the phone. */
    private fun generate(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val id = call.argument<Int>("call") ?: 0
        val system = call.argument<String>("system").orEmpty()
        val user = call.argument<String>("user").orEmpty()
        val most = call.argument<Int>("most") ?: PhoneTextLimits.OUTPUT_TOKENS
        val wanted = call.argument<String>("model")
        val writes = call.argument<Boolean>("writes") ?: false
        // The first is the smallest, and quick enough for sorting words.
        val model =
            models.firstOrNull {
                (wanted == null || it.id == wanted) && (!writes || it.writes) && downloads.isInstalled(it)
            }
        if (model == null) {
            result.success(null)
            return
        }
        if (user.length > PhoneTextLimits.room(model.contextTokens, system)) {
            result.error("failed", "This is too long for the model on the phone.", null)
            return
        }
        answers[id] =
            scope.launch {
                try {
                    val text = withTimeout(LIMIT_MS) { engine.use(model) { it.generate(system, user, most) } }
                    result.success(text.trim())
                } catch (_: TimeoutCancellationException) {
                    result.error("failed", "The model on the phone took too long.", null)
                } catch (_: CancellationException) {
                    result.error("cancelled", null, null)
                } catch (expected: Throwable) {
                    // Also a missing native library, which is not an Exception.
                    Log.w("LocalAiChannel", "the model failed: ${expected.javaClass.simpleName}")
                    result.error("failed", "The model did not work on this phone.", null)
                } finally {
                    answers.remove(id)
                }
            }
    }

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) scope.launch { engine.release() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Android calls onTrimMemory instead")
    override fun onLowMemory() = Unit

    companion object {
        private const val LIMIT_MS = 120_000L
        private var instance: LocalAiChannel? = null

        /** One for the whole process, so that a download outlives the screen. */
        fun attachTo(
            context: Context,
            messenger: BinaryMessenger,
        ) {
            val channel =
                instance ?: LocalAiChannel(context.applicationContext).also {
                    instance = it
                    context.applicationContext.registerComponentCallbacks(it)
                }
            channel.attach(messenger)
        }
    }
}
