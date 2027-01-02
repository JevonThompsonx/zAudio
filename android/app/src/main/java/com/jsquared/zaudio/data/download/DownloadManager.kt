package com.jsquared.zaudio.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.jsquared.zaudio.data.store.SettingsStore
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

class DownloadManager(
    context: Context,
    private val okHttpClient: OkHttpClient,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val semaphore = Semaphore(2)
    private val jobs = mutableMapOf<String, Job>()

    private val rootDir: File get() = File(appContext.filesDir, "downloads").apply { mkdirs() }
    private val indexFile: File get() = File(rootDir, "index.json")

    private val _downloads = MutableStateFlow<Map<String, DownloadEntry>>(loadIndex())
    val downloads: StateFlow<Map<String, DownloadEntry>> = _downloads.asStateFlow()

    fun enqueueDownload(entry: DownloadEntry, authHeaders: Map<String, String> = emptyMap()) {
        if (!networkAllowed()) {
            updateEntry(entry.id) { existing ->
                (existing ?: entry).copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = "Wi-Fi required for downloads",
                )
            }
            persistIndex()
            return
        }
        val base = entry.copy(
            status = DownloadStatus.QUEUED,
            errorMessage = null,
            createdAtMs = if (entry.createdAtMs > 0) entry.createdAtMs else System.currentTimeMillis(),
        )
        upsert(base)
        val job = scope.launch {
            semaphore.withPermit {
                runDownload(base.id, authHeaders)
            }
        }
        synchronized(lock) { jobs[base.id] = job }
    }

    fun cancelDownload(id: String) {
        synchronized(lock) { jobs.remove(id)?.cancel() }
        updateEntry(id) { it?.copy(status = DownloadStatus.CANCELLED, errorMessage = null) }
        persistIndex()
    }

    fun deleteDownload(id: String) {
        cancelDownload(id)
        val entry = _downloads.value[id]
        synchronized(lock) {
            val map = _downloads.value.toMutableMap()
            map.remove(id)
            _downloads.value = map.toMap()
            persistIndexLocked()
        }
        val dir = entry?.let { itemDir(it.itemId) }
        if (dir != null && dir.exists()) {
            runCatching { dir.deleteRecursively() }
        }
    }

    fun getLocalTracks(itemId: String, episodeId: String?): List<DownloadTrack>? {
        val entry = _downloads.value.values.firstOrNull {
            it.itemId == itemId && it.episodeId == episodeId && it.status == DownloadStatus.COMPLETED
        } ?: return null
        val tracks = entry.tracks.filter { !it.localPath.isNullOrBlank() && File(it.localPath).exists() }
        return tracks.ifEmpty { null }
    }

    fun getLocalCoverPath(itemId: String): String? {
        val entry = _downloads.value.values.firstOrNull {
            it.itemId == itemId && !it.localCoverPath.isNullOrBlank()
        } ?: return null
        val path = entry.localCoverPath ?: return null
        return path.takeIf { File(it).exists() }
    }

    fun totalBytes(): Long = _downloads.value.values.sumOf { it.downloadedBytes }

    private suspend fun runDownload(id: String, authHeaders: Map<String, String>) {
        val current = _downloads.value[id] ?: return
        updateEntry(id) { it?.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null) }
        try {
            val dir = itemDir(current.itemId)
            val updatedTracks = mutableListOf<DownloadTrack>()
            var downloaded = 0L
            val total = current.tracks.sumOf { it.sizeBytes }.takeIf { it > 0L } ?: 0L

            // Cover (best-effort)
            val localCover = current.coverUrl?.let { url ->
                val coverFile = File(dir, "cover.jpg")
                runCatching {
                    downloadToFile(url, coverFile, authHeaders) { /* no-op */ }
                    coverFile.absolutePath
                }
                    .onFailure { Diagnostics.log("Download", "cover failed ${current.itemId}: ${it.message}") }
                    .getOrNull()
            }

            for (track in current.tracks.sortedBy { it.index }) {
                val name = safeFileName(track.filename.ifBlank { "track-${track.index}.bin" })
                val target = safeChild(dir, name)
                val bytes = downloadToFile(track.contentUrl, target, authHeaders) { delta ->
                    downloaded += delta
                    updateEntry(id) { e ->
                        e?.copy(downloadedBytes = downloaded, totalBytes = maxOf(total, downloaded))
                    }
                }
                updatedTracks += track.copy(localPath = target.absolutePath, sizeBytes = bytes)
                updateEntry(id) { e -> e?.copy(tracks = updatedTracks.toList(), downloadedBytes = downloaded) }
            }

            val finalBytes = updatedTracks.sumOf { it.sizeBytes }
            updateEntry(id) {
                it?.copy(
                    status = DownloadStatus.COMPLETED,
                    tracks = updatedTracks.toList(),
                    localCoverPath = localCover ?: it.localCoverPath,
                    downloadedBytes = finalBytes,
                    totalBytes = finalBytes,
                    errorMessage = null,
                )
            }
            persistIndex()
        } catch (e: Exception) {
            if (e is IOException && Thread.currentThread().isInterrupted) {
                updateEntry(id) { it?.copy(status = DownloadStatus.CANCELLED) }
            } else {
                Diagnostics.log("Download", "failed $id: ${e.message}")
                updateEntry(id) {
                    it?.copy(status = DownloadStatus.FAILED, errorMessage = e.message ?: "Download failed")
                }
            }
            persistIndex()
        } finally {
            synchronized(lock) { jobs.remove(id) }
        }
    }

    private fun downloadToFile(
        url: String,
        target: File,
        headers: Map<String, String>,
        onBytes: (Long) -> Unit,
    ): Long {
        val req = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for $url")
            val body = resp.body ?: throw IOException("Empty body for $url")
            target.parentFile?.mkdirs()
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        total += read
                        onBytes(read.toLong())
                    }
                    output.flush()
                    return total
                }
            }
        }
    }

    private fun networkAllowed(): Boolean {
        if (!settingsStore.settings.value.wifiOnlyDownloads) return true
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        val unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val ethernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return unmetered || wifi || ethernet
    }

    private fun itemDir(itemId: String): File {
        val safe = sanitizeId(itemId)
        return safeChild(rootDir, safe)
    }

    private fun upsert(entry: DownloadEntry) {
        synchronized(lock) {
            val map = _downloads.value.toMutableMap()
            map[entry.id] = entry
            _downloads.value = map.toMap()
            persistIndexLocked()
        }
    }

    private fun updateEntry(id: String, transform: (DownloadEntry?) -> DownloadEntry?) {
        synchronized(lock) {
            val map = _downloads.value.toMutableMap()
            val next = transform(map[id]) ?: return
            map[id] = next
            _downloads.value = map.toMap()
        }
    }

    private fun persistIndex() {
        synchronized(lock) { persistIndexLocked() }
    }

    private fun persistIndexLocked() {
        val list = _downloads.value.values.sortedByDescending { it.createdAtMs }
        val raw = json.encodeToString(ListSerializer(DownloadEntry.serializer()), list)
        atomicWrite(indexFile, raw)
    }

    private fun loadIndex(): Map<String, DownloadEntry> {
        if (!indexFile.exists()) return emptyMap()
        val raw = runCatching { indexFile.readText() }.getOrNull() ?: return emptyMap()
        val list = runCatching {
            json.decodeFromString(ListSerializer(DownloadEntry.serializer()), raw)
        }.getOrDefault(emptyList())
        return list.associateBy { it.id }
    }

    private fun atomicWrite(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    companion object {
        fun sanitizeId(value: String): String {
            val cleaned = value.trim()
                .replace("..", "")
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .replace(Regex("_+"), "_")
                .trim('_', '.')
                .take(120)
            return cleaned.ifBlank { "item" }
        }

        fun safeFileName(value: String): String {
            val base = File(value).name
            val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_")
            return cleaned.take(160).ifBlank { "file.bin" }
        }

        fun safeChild(root: File, childName: String): File {
            val rootCanonical = root.canonicalFile
            val candidate = File(rootCanonical, childName).canonicalFile
            val rootPath = rootCanonical.path + File.separator
            require(candidate.path.startsWith(rootPath) || candidate == rootCanonical) {
                "Path traversal blocked: $childName"
            }
            return candidate
        }
    }
}
