package com.jsquared.zaudio.localai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** The bytes of one download response. [resumed] is true for HTTP 206. */
class ModelResponse(
    val stream: InputStream,
    val resumed: Boolean,
    private val onClose: () -> Unit = {},
) : AutoCloseable {
    override fun close() {
        runCatching { stream.close() }
        onClose()
    }
}

/** The network seam, so download, resume and corruption are tested offline. */
fun interface ModelSource {
    fun open(
        url: String,
        offset: Long,
    ): ModelResponse
}

/** HTTPS downloads over HttpURLConnection, following the host's CDN redirect. */
class HttpModelSource : ModelSource {
    override fun open(
        url: String,
        offset: Long,
    ): ModelResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
            connection.disconnect()
            throw IOException("the download server answered HTTP $code")
        }
        return ModelResponse(
            stream = connection.inputStream,
            resumed = code == HttpURLConnection.HTTP_PARTIAL,
            onClose = connection::disconnect,
        )
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 30_000
        const val READ_TIMEOUT_MS = 60_000
    }
}

/**
 * Model files in the app's private storage.
 *
 * A file is only ever visible under its final name after its exact size and
 * SHA-256 matched, so "installed" can be answered by looking at sizes. Partial
 * downloads keep a `.part` suffix and are resumed.
 */
class ModelStore(
    private val root: File,
    private val source: ModelSource = HttpModelSource(),
    private val freeBytes: (File) -> Long = { it.usableSpace },
) {
    fun directory(model: LocalModel): File = File(root, model.id)

    fun isInstalled(model: LocalModel): Boolean =
        model.files.all { file ->
            File(directory(model), file.name).let { it.isFile && it.length() == file.bytes }
        }

    /** Bytes already on disk, finished or partial. */
    fun downloadedBytes(model: LocalModel): Long =
        model.files.sumOf { file ->
            val done = File(directory(model), file.name)
            if (done.isFile && done.length() == file.bytes) file.bytes else part(model, file).length()
        }

    fun delete(model: LocalModel) {
        directory(model).deleteRecursively()
    }

    /** Downloads or resumes every missing file; [onProgress] gets total bytes on disk. */
    suspend fun download(
        model: LocalModel,
        onProgress: (Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val directory = directory(model)
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("the model folder could not be created")
        }
        val missing = model.totalBytes - downloadedBytes(model)
        if (freeBytes(directory) < missing + SPACE_MARGIN) {
            throw IOException("not enough free space: ${formatSize(missing)} is needed")
        }
        var finished = 0L
        for (file in model.files) {
            val target = File(directory, file.name)
            if (!target.isFile || target.length() != file.bytes) {
                target.delete()
                fetch(model, file) { onProgress(finished + it) }
            }
            finished += file.bytes
            onProgress(finished)
        }
    }

    private suspend fun fetch(
        model: LocalModel,
        file: ModelFile,
        onBytes: (Long) -> Unit,
    ) {
        val part = part(model, file)
        if (part.length() > file.bytes) part.delete()
        if (part.length() < file.bytes) copy(file, part, onBytes)
        val problem =
            when {
                part.length() != file.bytes -> "the download stopped early; try again to continue it"
                !sha256(part).equals(file.sha256, ignoreCase = true) -> {
                    part.delete()
                    "the downloaded file was damaged and has been removed; try again"
                }
                !part.renameTo(File(directory(model), file.name)) -> "the model could not be saved"
                else -> null
            }
        if (problem != null) throw IOException(problem)
    }

    private suspend fun copy(
        file: ModelFile,
        part: File,
        onBytes: (Long) -> Unit,
    ) {
        val offset = part.length()
        source.open(file.url, offset).use { response ->
            // A server that ignores Range sends the whole file again.
            var written = if (response.resumed) offset else 0L
            FileOutputStream(part, response.resumed).use { output ->
                response.stream.forEachBlock { buffer, read ->
                    written += read
                    if (written > file.bytes) throw IOException("the download is larger than expected")
                    output.write(buffer, 0, read)
                    onBytes(written)
                }
            }
        }
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> input.forEachBlock { buffer, read -> digest.update(buffer, 0, read) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Reads to the end, and stops between blocks when the work is cancelled. */
    private suspend fun InputStream.forEachBlock(use: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            coroutineContext.ensureActive()
            val read = read(buffer)
            if (read < 0) return
            use(buffer, read)
        }
    }

    private fun part(
        model: LocalModel,
        file: ModelFile,
    ) = File(directory(model), "${file.name}.part")

    companion object {
        private const val BUFFER_BYTES = 256 * 1024
        private const val SPACE_MARGIN = 100_000_000L
        private const val MEGABYTE = 1_000_000.0
        private const val GIGABYTE = 1_000_000_000.0

        fun formatSize(bytes: Long): String =
            if (bytes >= GIGABYTE) {
                "%.1f GB".format(java.util.Locale.US, bytes / GIGABYTE)
            } else {
                "%.0f MB".format(java.util.Locale.US, bytes / MEGABYTE)
            }
    }
}
