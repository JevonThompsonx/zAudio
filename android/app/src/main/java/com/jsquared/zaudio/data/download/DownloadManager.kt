package com.jsquared.zaudio.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.jsquared.zaudio.data.store.SettingsStore
import com.jsquared.zaudio.data.store.decodeListOrSalvage
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import java.util.concurrent.ConcurrentHashMap

class DownloadManager(
    context: Context,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val headerProvider: () -> Map<String, String> = { emptyMap() },
    private val clientProvider: () -> OkHttpClient = { OkHttpClient() },
    private val baseUrlProvider: () -> String? = { null },
    private val accountIdProvider: () -> String? = { null },
    private val libraryIdProvider: () -> String? = { null },
    private val freeSpaceProvider: (File) -> Long = { it.usableSpace },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val isPlaying: (itemId: String, episodeId: String?) -> Boolean = { _, _ -> false },
    private val refreshAuth: suspend () -> Boolean = { false },
    private val rootDirProvider: () -> File = { File(context.applicationContext.filesDir, "downloads") },
    private val trustAllCertsProvider: () -> Boolean = { false },
    private val networkAllowedProvider: (() -> Boolean)? = null,
) {
    constructor(
        context: Context,
        okHttpClient: OkHttpClient,
        settingsStore: SettingsStore,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) : this(
        context = context,
        settingsStore = settingsStore,
        scope = scope,
        clientProvider = { okHttpClient },
    )

    private val appContext = context.applicationContext
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    private val jobs = mutableMapOf<String, Job>()
    private val calls = ConcurrentHashMap<String, Call>()
    private var indexWasDamaged = false
    private val stateFlows = mutableMapOf<String, MutableStateFlow<DownloadEntry?>>()

    private val rootDir: File get() = rootDirProvider().apply { mkdirs() }
    private val indexFile: File get() = File(rootDir, "index.json")

    // Full index (all accounts) kept in memory so we never lose another account's entries on persist.
    private val _allDownloads = MutableStateFlow<Map<String, DownloadEntry>>(emptyMap())
    // Filtered view exposed to UI: only the active account's entries (plus entries with no account id).
    private val _downloads = MutableStateFlow<Map<String, DownloadEntry>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadEntry>> = _downloads.asStateFlow()

    private fun visibleEntries(map: Map<String, DownloadEntry> = _allDownloads.value): Map<String, DownloadEntry> {
        val account = accountIdProvider()
        return if (account == null) map
        else map.filterValues { it.accountServerId == null || it.accountServerId == account }
    }

    private fun publish(map: Map<String, DownloadEntry>) {
        _allDownloads.value = map
        _downloads.value = visibleEntries(map)
    }

    init {
        val loaded = reconcile(loadIndex())
        publish(loaded)
        persistIndex()
        resumeInterrupted()
    }

    /** Shows the new account's downloads and continues the ones it left unfinished. */
    fun onAccountChanged() {
        synchronized(lock) { publish(_allDownloads.value) }
        resumeInterrupted()
    }

    fun state(itemId: String, episodeId: String?): StateFlow<DownloadEntry?> {
        val key = downloadEntryKey(itemId, episodeId)
        synchronized(lock) {
            val existing = stateFlows[key]
            if (existing != null) return existing
            val flow = MutableStateFlow(_allDownloads.value[key])
            stateFlows[key] = flow
            return flow
        }
    }

    fun enqueueDownload(entry: DownloadEntry) {
        val id = downloadEntryKey(entry.itemId, entry.episodeId)
        val existing = _allDownloads.value[id]
        if (existing != null && existing.isActive()) return
        if (existing != null && shareWithThisAccount(existing)) return

        val normalized = entry.copy(
            id = id,
            accountServerId = entry.accountServerId ?: accountIdProvider(),
            libraryId = entry.libraryId ?: libraryIdProvider(),
            createdAtMs = if (entry.createdAtMs > 0) entry.createdAtMs else nowMs(),
            status = DownloadStatus.QUEUED,
            errorMessage = null,
            waitingReason = null,
        )
        upsert(normalized)
        persistIndex()
        ensureForeground()
        runCatching { DownloadResumeWorker.kick(appContext) }
        pumpQueue()
    }

    /** True when another account already has all files of this item: both then use the same download. */
    private fun shareWithThisAccount(existing: DownloadEntry): Boolean {
        val owner = existing.accountServerId ?: return false
        if (owner == accountIdProvider() || getLocalTracks(existing.itemId, existing.episodeId) == null) return false
        updateEntry(existing.id) { it?.copy(accountServerId = null) }
        persistIndex()
        return true
    }

    /** Shows that a download could not start. A finished download stays as it is. */
    private fun upsertFailure(entry: DownloadEntry) {
        if (_allDownloads.value[entry.id]?.status == DownloadStatus.COMPLETED) return
        upsert(entry)
    }

    suspend fun enqueueItemDownload(itemId: String, episodeId: String? = null) {
        val base = baseUrlProvider()
        val accountId = accountIdProvider()
        val libraryId = libraryIdProvider()
        val id = downloadEntryKey(itemId, episodeId)
        if (base.isNullOrBlank()) {
            upsertFailure(
                DownloadEntry(
                    id = id,
                    itemId = itemId,
                    episodeId = episodeId,
                    title = "Download",
                    status = DownloadStatus.FAILED,
                    errorMessage = "No server is signed in.",
                    accountServerId = accountId,
                    libraryId = libraryId,
                    createdAtMs = nowMs(),
                ),
            )
            persistIndex()
            return
        }

        try {
            val item = fetchItem(base, itemId)
            val title = item.media?.metadata?.title ?: itemId
            val author = item.media?.metadata?.authorName
                ?: item.media?.metadata?.authors?.firstOrNull()?.name
                ?: ""
            val coverUrl = if (!item.media?.coverPath.isNullOrBlank()) {
                absoluteUrl(base, "/api/items/$itemId/cover")
            } else {
                null
            }
            val podcastTitle = if (episodeId != null) title else null

            val tracks: List<DownloadTrack>
            val chapters: List<DownloadChapter>
            val totalDurationMs: Long
            val displayTitle: String
            if (episodeId != null) {
                val episode = item.media?.episodes?.orEmpty()?.firstOrNull { it.id == episodeId }
                    ?: throw IOException("Episode not found on server")
                val track = episode.audioTrack ?: throw IOException("Episode has no audio file")
                tracks = listOf(track.toDownloadTrack(base, itemId, index = 0, prefix = episodeId))
                chapters = (episode.chapters ?: emptyList()).mapNotNull { it.toChapter() }
                totalDurationMs = ((episode.duration ?: track.duration ?: 0.0) * 1000).toLong()
                displayTitle = episode.title ?: title
            } else {
                val audioTracks = item.media?.tracks.orEmpty()
                if (audioTracks.isEmpty()) throw IOException("This item has no audio files")
                tracks = audioTracks.mapIndexed { i, t -> t.toDownloadTrack(base, itemId, i, "book") }
                chapters = item.media?.chapters.orEmpty().mapNotNull { it.toChapter() }
                totalDurationMs = ((item.media?.duration ?: 0.0) * 1000).toLong()
                displayTitle = title
            }

            val entry = DownloadEntry(
                id = id,
                itemId = itemId,
                episodeId = episodeId,
                title = displayTitle,
                author = author,
                coverUrl = coverUrl,
                tracks = tracks,
                accountServerId = accountId,
                libraryId = libraryId,
                podcastTitle = podcastTitle,
                chapters = chapters,
                totalDurationMs = totalDurationMs,
                createdAtMs = nowMs(),
            )
            enqueueDownload(entry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Diagnostics.log("Download", "Could not start download for $id: ${e.message}")
            upsertFailure(
                DownloadEntry(
                    id = id,
                    itemId = itemId,
                    episodeId = episodeId,
                    title = "Download",
                    status = DownloadStatus.FAILED,
                    errorMessage = friendlyError(e),
                    accountServerId = accountId,
                    libraryId = libraryId,
                    createdAtMs = nowMs(),
                ),
            )
            persistIndex()
        }
    }

    fun cancelDownload(id: String) {
        // Status first: the job reads it when it stops, to know that the person wanted this.
        updateEntry(id) {
            it?.copy(status = DownloadStatus.CANCELLED, errorMessage = null, waitingReason = null)
        }
        stopJob(id)
        persistIndex()
        maybeStopForeground()
    }

    /** Stops the work at once. The job stays registered until it has let go of its file. */
    private fun stopJob(id: String) {
        synchronized(lock) { jobs[id]?.cancel() }
        calls.remove(id)?.cancel()
    }

    fun retryDownload(id: String) {
        if (_allDownloads.value[id] == null) return
        updateEntry(id) {
            it?.copy(status = DownloadStatus.QUEUED, errorMessage = null, waitingReason = null)
        }
        persistIndex()
        ensureForeground()
        pumpQueue()
    }

    fun deleteDownload(id: String) {
        stopJob(id)
        val entry = _allDownloads.value[id] ?: return
        val job = synchronized(lock) { jobs[id] }
        removeEntry(id)
        deleteFiles(entry)
        // A write that was in flight may have left a part file behind.
        job?.invokeOnCompletion { if (_allDownloads.value[id] == null) deleteFiles(entry) }
        maybeStopForeground()
    }

    /** Removes the downloads of the signed-in account. Other accounts keep theirs. */
    fun deleteAll() {
        visibleEntries().keys.forEach(::deleteDownload)
    }

    /** Episodes of one podcast share a folder, so only the entry's own files go while others need it. */
    private fun deleteFiles(entry: DownloadEntry) {
        runCatching {
            val dir = itemDir(entry.itemId)
            val shared = _allDownloads.value.values.any { it.itemId == entry.itemId && it.id != entry.id }
            if (!shared) {
                dir.deleteRecursively()
            } else {
                for (track in entry.tracks) {
                    val name = trackFileName(track)
                    File(dir, name).delete()
                    File(dir, "$name.part").delete()
                    track.localPath?.let(::File)?.takeIf { it.parentFile?.canonicalFile == dir }?.delete()
                }
            }
        }
    }

    fun getLocalTracks(itemId: String, episodeId: String?): List<DownloadTrack>? {
        val key = downloadEntryKey(itemId, episodeId)
        val entry = _allDownloads.value[key]
            ?: _allDownloads.value.values.firstOrNull { it.itemId == itemId && it.episodeId == episodeId }
            ?: return null
        if (entry.status != DownloadStatus.COMPLETED) return null
        // A book with a missing part would skip ahead without a word, so it counts as not downloaded.
        return entry.tracks.takeIf { tracks ->
            tracks.isNotEmpty() && tracks.all { !it.localPath.isNullOrBlank() && File(it.localPath).exists() }
        }
    }

    fun getLocalCoverPath(itemId: String): String? {
        val entry = _allDownloads.value.values.firstOrNull {
            it.itemId == itemId && !it.localCoverPath.isNullOrBlank()
        } ?: return null
        val path = entry.localCoverPath ?: return null
        return path.takeIf { File(it).exists() }
    }

    fun totalBytes(): Long = visibleEntries().values.sumOf { it.downloadedBytes.coerceAtLeast(0L) }

    fun hasUnfinished(): Boolean = visibleEntries().values.any { it.isActive() }

    /** Called when a book or episode was heard to the end. Removes the files if the owner asked for that. */
    fun onFinished(itemId: String, episodeId: String?) {
        if (!settingsStore.settings.value.autoDeleteFinished) return
        val id = downloadEntryKey(itemId, episodeId)
        if (_allDownloads.value[id]?.status != DownloadStatus.COMPLETED || isPlaying(itemId, episodeId)) return
        deleteDownload(id)
    }

    private fun pumpQueue() {
        synchronized(lock) {
            val running = jobs.values.count { it.isActive }
            var available = (2 - running).coerceAtLeast(0)
            if (available == 0) return
            // Only the signed-in account's downloads run: the files need its sign-in.
            val candidates = visibleEntries().values
                .filter { it.status == DownloadStatus.QUEUED }
                .sortedWith(compareBy<DownloadEntry> { it.createdAtMs }.thenBy { it.id })
            for (entry in candidates) {
                if (available <= 0) break
                // A cancelled job that still holds its file starts the queue again when it ends.
                if (jobs[entry.id]?.isCompleted == false) continue
                val job = scope.launch {
                    runDownload(entry.id)
                }
                jobs[entry.id] = job
                job.invokeOnCompletion {
                    synchronized(lock) {
                        if (jobs[entry.id] === job) jobs.remove(entry.id)
                    }
                    maybeStopForeground()
                    pumpQueue()
                }
                available--
            }
        }
    }

    private fun resumeInterrupted() {
        val toResume = visibleEntries().values.filter {
            jobs[it.id]?.isCompleted != false
        }.filter {
            it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.WAITING
        }
        for (entry in toResume) {
            updateEntry(entry.id) { cur ->
                cur?.copy(status = DownloadStatus.QUEUED, waitingReason = cur.waitingReason)
            }
        }
        pumpQueue()
        if (toResume.isNotEmpty()) {
            ensureForeground()
            runCatching { DownloadResumeWorker.kick(appContext) }
        }
        persistIndex()
    }

    private suspend fun refreshedAuth(): Boolean = try {
        refreshAuth()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** A change by the job itself. It never undoes the person's own cancel. */
    private fun mark(id: String, change: (DownloadEntry?) -> DownloadEntry?) =
        updateEntry(id) { if (it?.status == DownloadStatus.CANCELLED) it else change(it) }

    private suspend fun runDownload(id: String) {
        var attempt = 0
        while (true) {
            try {
                val current = _allDownloads.value[id] ?: return
                if (current.status == DownloadStatus.CANCELLED) return
                val activeAccount = accountIdProvider()
                if (activeAccount != null && current.accountServerId != null && current.accountServerId != activeAccount) {
                    // Different account: do not run it now.
                    return
                }

                if (!networkAllowed()) {
                    mark(id) {
                        it?.copy(status = DownloadStatus.WAITING, waitingReason = "Waiting for Wi-Fi", errorMessage = null)
                    }
                    persistIndex()
                    ensureForeground()
                    waitForNetwork()
                    mark(id) { it?.copy(status = DownloadStatus.QUEUED, waitingReason = null) }
                    persistIndex()
                    continue
                }

                mark(id) { it?.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null, waitingReason = null) }
                persistIndex()
                ensureForeground()
                try {
                    downloadEntryFiles(id)
                    return
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    // A cancelled call ends as "Canceled", which is no reason to try again.
                    currentCoroutineContext().ensureActive()
                    Diagnostics.log("Download", "attempt ${attempt + 1} failed for $id: ${e.message}")
                    val retryable = isRetryable(e)
                    if (!retryable || attempt >= MAX_RETRIES) {
                        val msg = friendlyError(e)
                        mark(id) { it?.copy(status = DownloadStatus.FAILED, errorMessage = msg, waitingReason = null) }
                        persistIndex()
                        return
                    }
                    attempt += 1
                    if (!networkAvailable()) {
                        mark(id) { it?.copy(status = DownloadStatus.WAITING, waitingReason = "Waiting for network", errorMessage = null) }
                        persistIndex()
                        ensureForeground()
                        waitForNetwork()
                    } else {
                        val backoff = backoffMs(attempt)
                        mark(id) { it?.copy(status = DownloadStatus.WAITING, waitingReason = "Retrying in ${backoff / 1000}s", errorMessage = null) }
                        persistIndex()
                        sleep(backoff)
                    }
                    mark(id) { it?.copy(status = DownloadStatus.QUEUED, waitingReason = null) }
                    persistIndex()
                }
            } catch (ce: CancellationException) {
                // User cancel sets status to CANCELLED before cancelling the job.
                // If cancelled for another reason (scope shutdown/process stop), leave
                // the entry queued on disk so the next manager can resume it.
                val cur = _allDownloads.value[id]
                if (cur?.status != DownloadStatus.CANCELLED) {
                    mark(id) {
                        it?.copy(
                            status = DownloadStatus.QUEUED,
                            waitingReason = null,
                            errorMessage = null,
                        )
                    }
                    persistIndex()
                }
                throw ce
            }
        }
    }

    private suspend fun downloadEntryFiles(id: String) {
        val entry = _allDownloads.value[id] ?: return
        val dir = itemDir(entry.itemId)
        dir.mkdirs()

        // Cover is best-effort and never blocks the audio.
        val localCover = entry.coverUrl?.let { url ->
            try {
                val coverFile = File(dir, "cover.jpg")
                downloadToFile(
                    id = id,
                    url = url,
                    target = coverFile,
                    expectedSize = null,
                    resumeExisting = false,
                    headersAllowed = true,
                    onBytes = {},
                )
                coverFile.absolutePath
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        if (localCover != null) {
            updateEntry(id) { it?.copy(localCoverPath = localCover) }
        }

        val existingTracks = entry.tracks.associateBy { it.index }
        val updated = mutableListOf<DownloadTrack>()
        val knownTotal = entry.tracks.sumOf { it.sizeBytes }.takeIf { it > 0L } ?: 0L
        val onDisk = entry.tracks.sumOf { t -> trackBytesOnDisk(t, dir) }
        ensureFreeSpace(knownTotal - onDisk)

        for (track in entry.tracks.sortedBy { it.index }) {
            val name = trackFileName(track)
            val target = safeChild(dir, name)
            val part = File(dir, "$name.part")
            val existing = existingTracks[track.index]
            val existingPath = existing?.localPath
            val existingFile = existingPath?.let(::File)

            // If we already have the whole file, keep it.
            if (existingFile != null && existingFile.exists() && existingFile.length() > 0L &&
                (track.sizeBytes <= 0L || existingFile.length() == track.sizeBytes)
            ) {
                val verifiedSize = existingFile.length()
                val kept = track.copy(
                    localPath = existingFile.absolutePath,
                    sizeBytes = track.sizeBytes.takeIf { it > 0 } ?: verifiedSize,
                )
                updated += kept
                updateEntry(id) { cur ->
                    val merged = mergeTracks(cur?.tracks.orEmpty(), kept)
                    val doneBytes = merged.sumOf { t -> trackBytesOnDisk(t, dir) }
                    cur?.copy(
                        tracks = merged,
                        downloadedBytes = doneBytes,
                        totalBytes = merged.sumOf { it.sizeBytes }.takeIf { s -> s > 0L } ?: cur.totalBytes,
                    )
                }
                continue
            }

            val expected = track.sizeBytes.takeIf { it > 0L } ?: probeContentLength(track.contentUrl)
            if (expected != null && expected > 0L) {
                val alreadyOnDisk = when {
                    target.exists() -> target.length()
                    part.exists() -> part.length()
                    else -> 0L
                }
                ensureFreeSpace(expected - alreadyOnDisk)
                updateEntry(id) { cur ->
                    val merged = mergeTracks(cur?.tracks.orEmpty(), track.copy(sizeBytes = expected))
                    val total = merged.sumOf { it.sizeBytes }.takeIf { s -> s > 0L } ?: 0L
                    cur?.copy(tracks = merged, totalBytes = total)
                }
            }

            var lastShownMs = 0L
            val written = downloadToFile(
                id = id,
                url = track.contentUrl,
                target = target,
                expectedSize = expected ?: track.sizeBytes.takeIf { it > 0L },
                resumeExisting = true,
                headersAllowed = true,
                onBytes = {
                    // The screen needs a few updates a second, not one for each buffer.
                    val now = nowMs()
                    if (now - lastShownMs >= 300L) {
                        lastShownMs = now
                        updateEntry(id) { e ->
                            val doneBytes = e?.tracks.orEmpty().sumOf { t -> trackBytesOnDisk(t, dir) }
                            e?.copy(downloadedBytes = doneBytes, totalBytes = maxOf(e.totalBytes, doneBytes))
                        }
                        maybeNotifyProgress(id)
                    }
                },
            )

            val finalTrack = track.copy(
                localPath = target.absolutePath,
                sizeBytes = when {
                    (track.sizeBytes > 0L) -> track.sizeBytes
                    (expected != null && expected > 0L) -> expected
                    else -> written
                },
            )
            updated += finalTrack
            updateEntry(id) { e ->
                val merged = mergeTracks(e?.tracks.orEmpty(), finalTrack)
                val doneBytes = merged.sumOf { t -> trackBytesOnDisk(t, dir) }
                val totalBytes = merged.sumOf { it.sizeBytes }.takeIf { s -> s > 0L } ?: doneBytes
                e?.copy(tracks = merged, downloadedBytes = doneBytes, totalBytes = totalBytes)
            }
            persistIndex()
        }

        // Final validation: all files exist and have expected size when known.
        val finalEntry = _allDownloads.value[id] ?: return
        for (t in finalEntry.tracks) {
            val path = t.localPath ?: throw IOException("Downloaded file is missing")
            val file = File(path)
            if (!file.exists()) throw IOException("Downloaded file is missing")
            if (t.sizeBytes > 0L && file.length() != t.sizeBytes) {
                throw IOException("Downloaded file is incomplete")
            }
            if (file.length() <= 0L) throw IOException("Downloaded file is empty")
        }

        val finalBytes = finalEntry.tracks.sumOf { fileLengthOrZero(it.localPath) }
        updateEntry(id) {
            it?.copy(
                status = DownloadStatus.COMPLETED,
                downloadedBytes = finalBytes,
                totalBytes = finalBytes,
                errorMessage = null,
                waitingReason = null,
                localCoverPath = localCover ?: it?.localCoverPath,
            )
        }
        persistIndex()
        maybeStopForeground()
    }

    private fun mergeTracks(current: List<DownloadTrack>, updated: DownloadTrack): List<DownloadTrack> {
        val map = current.associateBy { it.index }.toMutableMap()
        map[updated.index] = updated
        return map.values.sortedBy { it.index }
    }

    private suspend fun downloadToFile(
        id: String,
        url: String,
        target: File,
        expectedSize: Long?,
        resumeExisting: Boolean,
        headersAllowed: Boolean,
        onBytes: (Long) -> Unit,
    ): Long {
        val safeUrl = url.trim()
        if (safeUrl.isBlank()) throw IOException("Missing download URL")

        var resumeFrom = 0L
        val part = File(target.parentFile, target.name + ".part")
        if (resumeExisting) {
            if (part.exists()) {
                resumeFrom = part.length()
            } else if (target.exists()) {
                // A finished file exists; keep it if size matches.
                if (expectedSize == null || expectedSize <= 0L || target.length() == expectedSize) {
                    return target.length()
                }
                target.delete()
            }
        } else {
            if (part.exists()) part.delete()
            if (target.exists()) target.delete()
        }

        val job = currentCoroutineContext().job
        val checkedOnBytes: (Long) -> Unit = { job.ensureActive(); onBytes(it) }
        val response = executeWithRedirects(
            id = id,
            initialUrl = safeUrl,
            headersAllowed = headersAllowed,
            resumeFrom = resumeFrom,
        )
        response.use { resp ->
            if (resp.code == 401) {
                val refreshed = if (headersAllowed && isOwnHost(safeUrl)) refreshedAuth() else false
                if (refreshed) {
                    val retry = executeWithRedirects(
                        id = id,
                        initialUrl = safeUrl,
                        headersAllowed = headersAllowed,
                        resumeFrom = resumeFrom,
                    )
                    retry.use { retryResp ->
                        return handleResponseToFile(retryResp, target, part, resumeFrom, expectedSize, checkedOnBytes)
                    }
                }
            }
            return handleResponseToFile(resp, target, part, resumeFrom, expectedSize, checkedOnBytes)
        }
    }

    /** Each hop is a new request, so the sign-in only ever goes to the owner's own server. */
    private fun executeWithRedirects(
        id: String?,
        initialUrl: String,
        headersAllowed: Boolean,
        resumeFrom: Long,
    ): okhttp3.Response {
        val baseClient = clientProvider()
        val builder = baseClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
        if (trustAllCertsProvider()) {
            applyTrustAll(builder)
        }
        val client = builder.build()

        var currentUrl = initialUrl
        var redirects = 0
        while (true) {
            val includeHeaders = headersAllowed && isOwnHost(currentUrl)
            val headers = if (includeHeaders) headerProvider() else emptyMap()
            val reqBuilder = Request.Builder().url(currentUrl).get()
            if (includeHeaders) {
                headers.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
            }
            if (resumeFrom > 0L) {
                reqBuilder.addHeader("Range", "bytes=$resumeFrom-")
            }
            val call = client.newCall(reqBuilder.build())
            if (id != null) calls[id] = call
            val resp = call.execute()
            val code = resp.code
            if (code in 300..399) {
                val location = resp.header("Location")
                resp.close()
                if (location.isNullOrBlank()) throw IOException("Redirect with no location")
                val next = resolveUrl(currentUrl, location)
                redirects += 1
                if (redirects > 5) throw IOException("Too many redirects")
                currentUrl = next
                // Loop: headers will only be attached if next is own host.
                continue
            }
            return resp
        }
    }

    private fun resolveUrl(currentUrl: String, location: String): String {
        return runCatching {
            val base = URI(currentUrl)
            val resolved = base.resolve(location)
            resolved.toString()
        }.getOrElse { throw IOException("Bad redirect") }
    }

    private fun handleResponseToFile(
        resp: okhttp3.Response,
        target: File,
        part: File,
        resumeFrom: Long,
        expectedSize: Long?,
        onBytes: (Long) -> Unit,
    ): Long {
        if (resp.code == 416) {
            // Range not satisfiable. If we already have the whole file, accept it.
            if (target.exists() && (expectedSize == null || expectedSize <= 0L || target.length() == expectedSize)) {
                if (part.exists()) part.delete()
                return target.length()
            }
            if (part.exists()) part.delete()
            throw IOException("Server could not resume this download")
        }
        if (!resp.isSuccessful) {
            throw IOException("HTTP ${resp.code}")
        }

        val contentType = resp.body?.contentType()?.toString()?.lowercase().orEmpty()
        val looksLikeHtml = contentType.contains("text/html") ||
            contentType.contains("application/xhtml+xml")
        if (looksLikeHtml) {
            throw IOException("Server returned a web page instead of the audio file")
        }

        val body = resp.body ?: throw IOException("Empty response")
        val isPartial = resp.code == 206
        val append = resumeFrom > 0L && isPartial
        if (resumeFrom > 0L && !isPartial) {
            // Server ignored Range; start over.
            if (part.exists()) part.delete()
        }

        val outputFile = part
        outputFile.parentFile?.mkdirs()
        var writtenTotal = if (append && outputFile.exists()) outputFile.length() else 0L
        if (!append && outputFile.exists()) {
            outputFile.delete()
            writtenTotal = 0L
        }

        val responseLength = body.contentLength().takeIf { it > 0L }
        val totalExpected = when {
            expectedSize != null && expectedSize > 0L -> expectedSize
            isPartial && responseLength != null -> resumeFrom + responseLength
            !isPartial && responseLength != null -> responseLength
            else -> null
        }

        val input = body.byteStream()
        val output = java.io.FileOutputStream(outputFile, append)
        try {
            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                if (read == 0) continue
                output.write(buf, 0, read)
                writtenTotal += read
                onBytes(read.toLong())
            }
            output.flush()
        } finally {
            try { output.fd.sync() } catch (_: Exception) {}
            try { output.close() } catch (_: Exception) {}
            try { input.close() } catch (_: Exception) {}
        }

        if (writtenTotal <= 0L) {
            throw IOException("Downloaded file is empty")
        }
        if (totalExpected != null && totalExpected > 0L && writtenTotal < totalExpected) {
            // Keep .part for resume; report as failure so retry continues.
            throw IOException("Download was interrupted")
        }
        if (totalExpected != null && totalExpected > 0L && writtenTotal != totalExpected) {
            // Larger than expected is also suspicious.
            runCatching { part.delete() }
            throw IOException("Downloaded file size does not match the server")
        }

        // Move part into place atomically-ish.
        if (target.exists()) target.delete()
        if (!outputFile.renameTo(target)) {
            outputFile.copyTo(target, overwrite = true)
            outputFile.delete()
        }
        return target.length()
    }

    private fun probeContentLength(url: String): Long? {
        val safeUrl = url.trim()
        if (safeUrl.isBlank()) return null
        val headers = if (isOwnHost(safeUrl)) headerProvider() else emptyMap()
        val req = Request.Builder().url(safeUrl).head().apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.build()
        val builder = clientProvider().newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
        if (trustAllCertsProvider()) applyTrustAll(builder)
        val client = builder.build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.code in 300..399) {
                    val loc = resp.header("Location") ?: return@use null
                    // Follow one redirect for probe only; do not leak headers to other hosts.
                    val next = resolveUrl(safeUrl, loc)
                    val req2 = Request.Builder().url(next).head().apply {
                        if (isOwnHost(next)) headerProvider().forEach { (k, v) -> addHeader(k, v) }
                    }.build()
                    client.newCall(req2).execute().use { r2 ->
                        if (!r2.isSuccessful) return@use null
                        r2.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                    }
                } else {
                    if (!resp.isSuccessful) return@use null
                    resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                }
            }
        }.getOrNull()
    }

    private fun ensureFreeSpace(bytesNeeded: Long) {
        if (bytesNeeded <= 0L) return
        val free = freeSpaceProvider(rootDir)
        // Keep a small safety margin.
        if (free < bytesNeeded + MIN_FREE_BYTES_MARGIN) {
            throw IOException("Not enough free space on this device")
        }
    }

    private fun isRetryable(e: Exception): Boolean {
        if (e is IOException) {
            val msg = (e.message ?: "").lowercase()
            if (msg.contains("not enough free space")) return false
            if (msg.contains("no audio files")) return false
            if (msg.contains("missing download url")) return false
            if (msg.contains("server returned a web page")) return false
            if (msg.contains("size does not match")) return false
            if (msg.contains("cannot resume")) return false
            return true
        }
        return false
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.message?.trim().orEmpty()
        return when {
            msg.contains("Not enough free space", ignoreCase = true) -> "Not enough free space on this device."
            msg.contains("Waiting for Wi-Fi", ignoreCase = true) -> "Waiting for Wi-Fi."
            msg.contains("HTTP 401", ignoreCase = true) -> "The server sign-in expired. Try again."
            msg.contains("HTTP 403", ignoreCase = true) -> "The server denied access to this file."
            msg.contains("HTTP 404", ignoreCase = true) -> "This file was not found on the server."
            msg.contains("web page", ignoreCase = true) -> "The server returned a web page instead of the audio file."
            msg.contains("interrupted", ignoreCase = true) -> "The download was interrupted."
            msg.contains("incomplete", ignoreCase = true) -> "The download did not finish."
            msg.contains("size does not match", ignoreCase = true) -> "The downloaded file does not match the server file."
            msg.contains("Unable to resolve host", ignoreCase = true) ||
                msg.contains("timeout", ignoreCase = true) ||
                msg.contains("failed to connect", ignoreCase = true) -> "Could not reach the server. Check your connection and try again."
            msg.isNotBlank() -> msg
            else -> "Download failed."
        }
    }

    private fun backoffMs(attempt: Int): Long {
        // 1s, 2s, 4s, 8s... capped.
        val base = 1000L
        val shift = (attempt - 1).coerceIn(0, 5)
        return (base * (1L shl shift)).coerceAtMost(15_000L)
    }

    private fun networkAvailable(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun networkAllowed(): Boolean {
        networkAllowedProvider?.let { return it() }
        if (!settingsStore.settings.value.wifiOnlyDownloads) return networkAvailable()
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        val unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val ethernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return unmetered || wifi || ethernet
    }

    private suspend fun waitForNetwork() {
        // A short poll also sees a changed "Wi-Fi only" setting, which a network callback does not.
        while (!networkAllowed()) sleep(2_000)
    }

    private fun itemDir(itemId: String): File {
        val safe = sanitizeId(itemId)
        return safeChild(rootDir, safe)
    }

    private fun upsert(entry: DownloadEntry) {
        synchronized(lock) {
            val map = _allDownloads.value.toMutableMap()
            map[entry.id] = entry
            publish(map.toMap())
            persistIndexLocked()
            updateStateFlowsLocked(map)
        }
    }

    private fun updateEntry(id: String, transform: (DownloadEntry?) -> DownloadEntry?) {
        synchronized(lock) {
            val map = _allDownloads.value.toMutableMap()
            val next = transform(map[id]) ?: return
            map[id] = next
            publish(map.toMap())
            updateStateFlowsLocked(map)
        }
    }

    private fun removeEntry(id: String) {
        synchronized(lock) {
            val map = _allDownloads.value.toMutableMap()
            val removed = map.remove(id) ?: return
            publish(map.toMap())
            persistIndexLocked()
            updateStateFlowsLocked(map)
            val flow = stateFlows[id]
            if (flow != null) flow.value = null
        }
    }

    private fun updateStateFlowsLocked(map: Map<String, DownloadEntry>) {
        for ((key, flow) in stateFlows) {
            val entry = map[key] ?: map.values.firstOrNull { downloadEntryKey(it.itemId, it.episodeId) == key }
            flow.value = entry
        }
    }

    private fun persistIndex() {
        synchronized(lock) { persistIndexLocked() }
    }

    private fun persistIndexLocked() {
        val list = _allDownloads.value.values.sortedByDescending { it.createdAtMs }
        val raw = json.encodeToString(ListSerializer(DownloadEntry.serializer()), list)
        atomicWrite(indexFile, raw)
    }

    private fun loadIndex(): Map<String, DownloadEntry> {
        if (!indexFile.exists()) return emptyMap()
        val raw = runCatching { indexFile.readText() }.getOrNull() ?: return emptyMap()
        val list = json.decodeListOrSalvage(DownloadEntry.serializer(), raw) {
            runCatching {
                val backup = File(indexFile.parentFile, "index.json.corrupt-${nowMs()}")
                indexFile.copyTo(backup, overwrite = true)
            }
            Diagnostics.log("Download", "Index file was damaged; kept the entries that could be read")
            indexWasDamaged = true
        }
        return list.associateBy { it.id }
    }

    private fun atomicWrite(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            runCatching { tmp.delete() }
        }
    }

    private fun reconcile(stored: Map<String, DownloadEntry>): Map<String, DownloadEntry> {
        val account = accountIdProvider()
        val result = linkedMapOf<String, DownloadEntry>()
        val knownDirs = mutableSetOf<String>()

        // Keep all entries (all accounts) in memory so we never lose them on persist.
        for ((id, entry) in stored) {
            val dir = itemDir(entry.itemId)
            knownDirs += dir.name

            val fixedTracks = entry.tracks.map { t ->
                val p = t.localPath
                if (p.isNullOrBlank()) t else if (File(p).exists()) t else t.copy(localPath = null)
            }
            val missingFile = fixedTracks.any { it.localPath.isNullOrBlank() }
            val isActiveAccount = account == null || entry.accountServerId == null || entry.accountServerId == account
            val nextStatus = when (entry.status) {
                DownloadStatus.COMPLETED -> if (missingFile) DownloadStatus.FAILED else DownloadStatus.COMPLETED
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.WAITING -> {
                    if (isActiveAccount) DownloadStatus.QUEUED else entry.status
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> entry.status
            }
            val nextError = when {
                nextStatus == DownloadStatus.FAILED && missingFile && entry.status == DownloadStatus.COMPLETED -> "Downloaded file is missing."
                nextStatus == DownloadStatus.FAILED && missingFile && entry.status != DownloadStatus.COMPLETED && !isActiveAccount -> entry.errorMessage
                nextStatus == DownloadStatus.QUEUED && (entry.status == DownloadStatus.DOWNLOADING || entry.status == DownloadStatus.WAITING) -> null
                else -> entry.errorMessage
            }
            val next = entry.copy(
                tracks = fixedTracks,
                status = nextStatus,
                errorMessage = nextError,
                waitingReason = if (nextStatus == DownloadStatus.QUEUED) null else entry.waitingReason,
                downloadedBytes = fixedTracks.sumOf { fileLengthOrZero(it.localPath) },
                totalBytes = fixedTracks.sumOf { it.sizeBytes }.takeIf { it > 0L } ?: entry.totalBytes,
            )
            result[id] = next
        }

        // Remove orphan download dirs that no entry (any account) references.
        val downloadRoot = rootDir
        downloadRoot.listFiles()?.forEach { child ->
            // After a damaged index every folder looks unused. Keep them: a new download reuses its files.
            if (indexWasDamaged || !child.isDirectory) return@forEach
            if (child.name !in knownDirs) {
                runCatching { child.deleteRecursively() }
            }
        }

        // Remove stray .part files for completed entries.
        for (entry in result.values) {
            if (entry.status == DownloadStatus.COMPLETED) {
                val dir = itemDir(entry.itemId)
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".part")) runCatching { f.delete() }
                }
            }
        }

        return result
    }



    private suspend fun fetchItem(baseUrl: String, itemId: String): DownloadItemResponse {
        val url = absoluteUrl(baseUrl, "/api/items/$itemId?expanded=1")
        fun get() = executeWithRedirects(id = null, initialUrl = url, headersAllowed = true, resumeFrom = 0L)
        var response = get()
        if (response.code == 401) {
            response.close()
            refreshAuth()
            response = get()
        }
        response.use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            return json.decodeFromString(DownloadItemResponse.serializer(), resp.body.string())
        }
    }

    private fun DownloadAudioTrack.toDownloadTrack(
        baseUrl: String,
        itemId: String,
        index: Int,
        prefix: String,
    ): DownloadTrack {
        val content = when {
            !contentUrl.isNullOrBlank() -> absoluteUrl(baseUrl, contentUrl)
            !ino.isNullOrBlank() -> absoluteUrl(baseUrl, "/api/items/$itemId/file/$ino/download")
            else -> throw IOException("Audio file has no download URL")
        }
        val ext = extensionFor(content, mimeType, metadata?.ext)
        // Discs can repeat "01.mp3" and episodes share a folder, so the server's name is not used.
        val name = "$prefix-track-%03d.%s".format(index + 1, ext)
        val size = metadata?.size?.takeIf { it > 0L } ?: 0L
        return DownloadTrack(
            index = index,
            contentUrl = content,
            filename = name,
            sizeBytes = size,
            startOffsetMs = ((startOffset ?: 0.0) * 1000.0).toLong(),
            durationMs = ((duration ?: 0.0) * 1000.0).toLong(),
            mimeType = mimeType,
        )
    }

    private fun DownloadChapterDto.toChapter(): DownloadChapter? {
        val start = start ?: return null
        val end = end ?: return null
        return DownloadChapter(
            title = title.orEmpty(),
            startMs = (start * 1000.0).toLong(),
            endMs = (end * 1000.0).toLong(),
        )
    }

    private fun isOwnHost(url: String): Boolean {
        val base = baseUrlProvider() ?: return false
        return runCatching {
            val u = URI(url)
            val b = URI(base)
            val uHost = (u.host ?: "").lowercase()
            val bHost = (b.host ?: "").lowercase()
            val uPort = if (u.port == -1) defaultPort(u.scheme) else u.port
            val bPort = if (b.port == -1) defaultPort(b.scheme) else b.port
            uHost == bHost && uPort == bPort && u.scheme.equals(b.scheme, ignoreCase = true)
        }.getOrDefault(false)
    }

    private fun defaultPort(scheme: String?): Int = when (scheme?.lowercase()) {
        "https" -> 443
        "http" -> 80
        else -> -1
    }

    private fun maybeNotifyProgress(id: String) {
        val now = nowMs()
        if (now - lastProgressNotifyMs < 800) return
        lastProgressNotifyMs = now
        val entry = _allDownloads.value[id] ?: return
        ensureForeground(entry)
    }

    @Volatile
    private var lastProgressNotifyMs: Long = 0L

    private fun ensureForeground(entry: DownloadEntry? = null) {
        val active = visibleEntries().values.firstOrNull { it.isActive() } ?: entry ?: return
        runCatching { DownloadForegroundService.ensureStarted(appContext, active) }
    }

    private fun maybeStopForeground() {
        val hasActive = visibleEntries().values.any { it.isActive() }
        if (!hasActive) {
            runCatching { DownloadForegroundService.stop(appContext) }
        } else {
            val active = visibleEntries().values.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
                ?: visibleEntries().values.firstOrNull { it.isActive() }
            if (active != null) runCatching { DownloadForegroundService.ensureStarted(appContext, active) }
        }
    }

    private fun DownloadEntry.isActive(): Boolean =
        status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING || status == DownloadStatus.WAITING

    private fun applyTrustAll(builder: OkHttpClient.Builder) {
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustManager), SecureRandom())
        builder.sslSocketFactory(sslContext.socketFactory, trustManager)
        builder.hostnameVerifier { _, _ -> true }
    }

    companion object {
        private const val MAX_RETRIES = 4
        private const val MIN_FREE_BYTES_MARGIN = 10L * 1024L * 1024L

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

        fun absoluteUrl(baseUrl: String, path: String): String {
            if (path.startsWith("http://") || path.startsWith("https://")) return path
            return baseUrl.trimEnd('/') + "/" + path.trimStart('/')
        }

        fun extensionFor(contentUrl: String, mimeType: String?, metadataExt: String?): String {
            val fromMeta = metadataExt?.trim()?.trimStart('.')?.lowercase().orEmpty()
            if (isSafeExt(fromMeta)) return fromMeta
            val fromUrl = contentUrl.substringBefore('?').substringAfterLast('.', "").lowercase()
            if (isSafeExt(fromUrl)) return fromUrl
            val fromMime = when (mimeType?.lowercase()?.substringBefore(';')?.trim()) {
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
                "audio/aac" -> "aac"
                "audio/ogg" -> "ogg"
                "audio/flac" -> "flac"
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/opus" -> "opus"
                else -> ""
            }
            return if (fromMime.isNotBlank()) fromMime else "bin"
        }

        private fun isSafeExt(ext: String): Boolean =
            ext.isNotBlank() && ext.length <= 5 && ext.all { it.isLetterOrDigit() }

        private fun fileLengthOrZero(path: String?): Long {
            if (path.isNullOrBlank()) return 0L
            val f = File(path)
            return if (f.exists()) f.length() else 0L
        }

        private fun trackFileName(track: DownloadTrack): String =
            safeFileName(track.filename.ifBlank { "track-${track.index}.bin" })

        internal fun trackBytesOnDisk(track: DownloadTrack, dir: File): Long {
            val finalPath = track.localPath
            if (!finalPath.isNullOrBlank()) {
                val f = File(finalPath)
                if (f.exists()) return f.length()
            }
            val safe = trackFileName(track)
            val part = File(dir, "$safe.part")
            if (part.exists()) return part.length()
            val target = File(dir, safe)
            if (target.exists()) return target.length()
            return 0L
        }
    }
}
