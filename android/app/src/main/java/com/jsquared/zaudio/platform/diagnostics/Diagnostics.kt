package com.jsquared.zaudio.platform.diagnostics

import android.content.Context
import android.os.Build
import androidx.core.content.FileProvider
import com.jsquared.zaudio.BuildConfig
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Diagnostics {
    private const val MAX_BYTES = 2L * 1024L * 1024L
    private const val MAX_ROTATED = 2
    private const val DIR_NAME = "diagnostics"
    private const val FILE_NAME = "zaudio.log"

    private val lock = Any()
    private val buffer = DiagnosticsBuffer(maxLines = 1000)
    @Volatile private var appContext: Context? = null
    private val timeFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
            .withZone(ZoneId.systemDefault())

    fun install(context: Context) {
        appContext = context.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            log("Crash", "Uncaught on ${thread.name}: ${throwable.stackTraceToString()}")
            prev?.uncaughtException(thread, throwable)
        }
        log("Diagnostics", "installed version=${BuildConfig.VERSION_NAME} sdk=${Build.VERSION.SDK_INT}")
    }

    fun log(tag: String, message: String) {
        val ts = timeFmt.format(Instant.now())
        val line = "$ts [$tag] ${DiagnosticsBuffer.redact(message)}"
        buffer.append(line)
        val ctx = appContext ?: return
        runCatching { writeLine(ctx, line) }
    }

    fun readRecent(maxChars: Int = 20_000): String {
        val text = buffer.snapshot().joinToString("\n")
        if (text.length <= maxChars) return text
        return text.takeLast(maxChars)
    }

    fun shareFile(context: Context): android.net.Uri? {
        val file = currentFile(context)
        if (!file.exists()) return null
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
    }

    fun currentLogFile(context: Context): File = currentFile(context)

    private fun writeLine(context: Context, line: String) {
        synchronized(lock) {
            val dir = File(context.cacheDir, DIR_NAME).apply { mkdirs() }
            val file = File(dir, FILE_NAME)
            rotateIfNeeded(file)
            file.appendText(line + "\n")
        }
    }

    private fun rotateIfNeeded(file: File) {
        if (!file.exists() || file.length() < MAX_BYTES) return
        for (i in MAX_ROTATED downTo 1) {
            val src = if (i == 1) file else File(file.parentFile, "$FILE_NAME.$i")
            val dst = File(file.parentFile, "$FILE_NAME.${i + 1}")
            if (dst.exists()) dst.delete()
            if (src.exists()) src.renameTo(dst)
        }
    }

    private fun currentFile(context: Context): File =
        File(File(context.cacheDir, DIR_NAME), FILE_NAME)
}
