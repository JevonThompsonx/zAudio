package com.jsquared.zaudio.playback

import com.jsquared.zaudio.data.api.ProgressPatchRequest
import com.jsquared.zaudio.data.api.SyncSessionRequest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.time.format.TextStyle
import java.time.ZoneId
import java.time.Instant
import android.content.Context
import android.media.MediaMetadataRetriever
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMediaProgress
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.LocalSessionSyncRequest
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.data.auth.AuthRepository
import com.jsquared.zaudio.data.auth.ServerAccount
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadManager
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.data.download.DownloadTrack
import com.jsquared.zaudio.data.store.LocalCacheStore
import com.jsquared.zaudio.data.store.PendingSync
import com.jsquared.zaudio.data.store.PlaybackHistoryRecord
import com.jsquared.zaudio.data.store.PlaybackProgress
import com.jsquared.zaudio.data.store.SettingsStore
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the bridge reads from the app: the signed-in server, the library, downloads and settings. Tests fake it. */
internal interface PlaybackEnvironment {
    fun activeAccount(): ServerAccount?

    fun authHeaders(): Map<String, String>

    fun activeLibraryId(): String?

    fun rememberLibrary(libraryId: String)

    fun playbackSettings(): PlaybackSettings

    fun localTracks(itemId: String, episodeId: String?): List<DownloadTrack>?

    fun completedDownloads(): List<DownloadEntry>

    /** A book or episode was heard to the end. */
    fun onFinished(itemId: String, episodeId: String?) {}
}

private class AppPlaybackEnvironment(
    private val authRepository: AuthRepository,
    private val settingsStore: SettingsStore,
    private val downloadManager: DownloadManager,
) : PlaybackEnvironment {
    override fun activeAccount(): ServerAccount? = authRepository.activeAccount()

    override fun authHeaders(): Map<String, String> = authRepository.authHeaders()

    override fun activeLibraryId(): String? =
        authRepository.activeAccount()?.activeLibraryId ?: settingsStore.settings.value.activeLibraryId

    override fun rememberLibrary(libraryId: String) {
        authRepository.setActiveLibrary(libraryId)
        settingsStore.update { it.copy(activeLibraryId = libraryId) }
    }

    override fun playbackSettings(): PlaybackSettings {
        val settings = settingsStore.settings.value
        return PlaybackSettings(
            skipBackSeconds = settings.skipBackSeconds,
            skipForwardSeconds = settings.skipForwardSeconds,
            defaultSpeed = settings.defaultSpeed,
            shakeToAdd = settings.shakeToReset,
            sleepFadeOut = settings.sleepFadeOut,
        )
    }

    override fun localTracks(itemId: String, episodeId: String?): List<DownloadTrack>? =
        downloadManager.getLocalTracks(itemId, episodeId)

    override fun completedDownloads(): List<DownloadEntry> =
        downloadManager.downloads.value.values.filter { it.status == DownloadStatus.COMPLETED }

    override fun onFinished(itemId: String, episodeId: String?) = downloadManager.onFinished(itemId, episodeId)
}

class AbsPlaybackBridge internal constructor(
    private val appContext: Context,
    private val env: PlaybackEnvironment,
    private val cacheStore: LocalCacheStore,
    private val apiClientProvider: () -> AbsApiClient,
) : PlaybackBridge, PlaybackBrowser {
    constructor(
        appContext: Context,
        authRepository: AuthRepository,
        settingsStore: SettingsStore,
        cacheStore: LocalCacheStore,
        downloadManager: DownloadManager,
        apiClientProvider: () -> AbsApiClient,
    ) : this(
        appContext = appContext,
        env = AppPlaybackEnvironment(authRepository, settingsStore, downloadManager),
        cacheStore = cacheStore,
        apiClientProvider = apiClientProvider,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // One lock for every read and write of the pending syncs, so an event and a flush never
    // send the same listened time twice or drop time added while the other was sending.
    private val syncMutex = Mutex()

    // Which account each item was started with. Its listening belongs there, also after a switch.
    private val startedWith = ConcurrentHashMap<String, String>()

    init {
        configureSessionHeaders()
    }

    override suspend fun preparePlayback(itemId: String, episodeId: String?): Result<PlaybackStartInfo> {
        return try {
            val accountId = env.activeAccount()?.id
            Result.success(prepareInternal(itemId, episodeId)).also {
                if (accountId != null) startedWith["$itemId/$episodeId"] = accountId
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    override suspend fun reportPlaybackEvent(event: PlaybackEvent): PlaybackEventResult =
        withContext(Dispatchers.IO) {
            syncMutex.withLock {
                configureSessionHeaders()
                val accountId = startedWith["${event.itemId}/${event.episodeId}"] ?: requireAccountId()
                val now = event.occurredAtMs
                val sessionId = event.sessionId?.takeIf { it.isNotBlank() }
                    ?: cacheStore.getPendingSyncs(accountId).lastOrNull {
                        it.local && !it.closeRequested && it.itemId == event.itemId && it.episodeId == event.episodeId
                    }?.id
                    ?: newLocalSessionId()
                val existing = cacheStore.getPendingSyncs(accountId).firstOrNull { pending ->
                    pending.id == sessionId ||
                        (pending.itemId == event.itemId && pending.episodeId == event.episodeId &&
                            pending.serverSessionId == event.sessionId)
                }
                val pending = (
                    existing ?: PendingSync(
                        id = sessionId,
                        accountId = accountId,
                        serverSessionId = event.sessionId?.takeIf { !it.isLocalSessionId() },
                        local = sessionId.isLocalSessionId(),
                        itemId = event.itemId,
                        episodeId = event.episodeId,
                        positionMs = event.positionMs,
                        listenedMs = 0L,
                        durationMs = event.durationMs,
                        startedAtMs = now - event.listenedMs.coerceAtLeast(0L),
                        startPositionMs = (event.positionMs - event.listenedMs).coerceAtLeast(0L),
                        updatedAtMs = now,
                    )
                    ).copy(
                    positionMs = event.positionMs,
                    listenedMs = (existing?.listenedMs ?: 0L) + event.listenedMs.coerceAtLeast(0L),
                    totalListenedMs = (existing?.totalListenedMs ?: 0L) + event.listenedMs.coerceAtLeast(0L),
                    durationMs = event.durationMs,
                    closeRequested = (existing?.closeRequested ?: false) || event.close,
                    // New listened time must be sent, even if the last part was already accepted.
                    sessionDelivered = false,
                    finished = (existing?.finished ?: false) || event.markFinished,
                    reason = event.reason.name,
                    updatedAtMs = now,
                )
                cacheStore.upsertPendingSync(pending)
                cacheStore.saveProgress(
                    PlaybackProgress(
                        itemId = event.itemId,
                        accountId = accountId,
                        episodeId = event.episodeId,
                        positionMs = event.positionMs,
                        durationMs = event.durationMs,
                        finished = event.markFinished,
                        updatedAtMs = now,
                        sessionId = sessionId,
                    ),
                )
                val result = if (accountId == env.activeAccount()?.id) {
                    sendPending(pending)
                } else {
                    // Another account is active now. This waits until its own account is back.
                    PlaybackEventResult(sent = false, sessionId = pending.id)
                }
                result.also {
                    if (event.markFinished) env.onFinished(event.itemId, event.episodeId)
                }
            }
        }

    override suspend fun saveSnapshot(snapshot: PlaybackSnapshot) {
        withContext(Dispatchers.IO) {
            val accountId = env.activeAccount()?.id ?: return@withContext
            val stored = snapshot.copy(accountId = accountId)
            cacheStore.saveJson(SNAPSHOT_KEY, json.encodeToString(PlaybackSnapshot.serializer(), stored))
        }
    }

    override suspend fun loadSnapshot(): PlaybackSnapshot? = withContext(Dispatchers.IO) {
        val accountId = env.activeAccount()?.id ?: return@withContext null
        cacheStore.loadJson(SNAPSHOT_KEY)?.let { raw ->
            runCatching { json.decodeFromString(PlaybackSnapshot.serializer(), raw) }.getOrNull()
        }?.takeIf { it.accountId == null || it.accountId == accountId }
    }

    override suspend fun recordHistoryEvent(event: PlaybackHistoryEvent) {
        withContext(Dispatchers.IO) {
            cacheStore.recordPlaybackEvent(
                PlaybackHistoryRecord(
                    id = event.id,
                    itemId = event.itemId,
                    episodeId = event.episodeId,
                    kind = event.kind,
                    positionMs = event.positionMs,
                    listenedMs = event.listenedMs,
                    atMs = event.atMs,
                ),
            )
        }
    }

    override suspend fun saveEqualizer(state: EqualizerState) {
        withContext(Dispatchers.IO) {
            cacheStore.saveJson(EQUALIZER_KEY, json.encodeToString(EqualizerState.serializer(), state))
        }
    }

    override suspend fun loadEqualizer(): EqualizerState? = withContext(Dispatchers.IO) {
        cacheStore.loadJson(EQUALIZER_KEY)?.let { raw ->
            runCatching { json.decodeFromString(EqualizerState.serializer(), raw) }.getOrNull()
        }
    }

    override suspend fun flushPendingEvents(): Int = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            configureSessionHeaders()
            val accountId = env.activeAccount()?.id ?: return@withLock 0
            var sent = 0
            for (pending in cacheStore.getPendingSyncs(accountId)) {
                // The server has all of it; the entry only remembers the sum for the next report.
                if (pending.sessionDelivered && !pending.finished) continue
                val result = sendPending(pending)
                if (result.sent) sent += 1
                // One entry the server refuses, such as a removed book, must not hold up the others.
                if (!result.sent && !result.refused) break
            }
            sent
        }
    }

    override fun playbackSettings(): PlaybackSettings = env.playbackSettings()

    override suspend fun children(parentId: String, page: Int, pageSize: Int): List<BrowseNode> {
        return try {
            configureSessionHeaders()
            val api = apiClientProvider()
            when (parentId) {
                ROOT -> rootNodes()
                CONTINUE -> continueListening(api)
                RECENT -> recentlyAdded(api, pageSize)
                LIBRARY -> libraryByTitle(api, page, pageSize)
                DOWNLOADS -> downloadedNodes()
                SERIES -> seriesList(api, page)
                else -> when {
                    parentId.startsWith(SERIES_PREFIX) -> seriesChildren(api, parentId.removePrefix(SERIES_PREFIX))
                    parentId.startsWith(PODCAST_PREFIX) -> podcastChildren(api, parentId.removePrefix(PODCAST_PREFIX))
                    parentId.startsWith(ITEM_PREFIX) -> bookChildren(api, parentId.removePrefix(ITEM_PREFIX))
                    else -> emptyList()
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun search(query: String): List<BrowseNode> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return try {
            configureSessionHeaders()
            val api = apiClientProvider()
            val baseUrl = env.activeAccount()?.baseUrl.orEmpty()
            val found = api.searchLibrary(requireLibraryId(api), trimmed, SEARCH_RESULT_LIMIT)
            val books = (found.book.map { it.libraryItem } + found.podcast.map { it.libraryItem })
                .mapNotNull { item -> item?.let { nodeFromItem(it, baseUrl) } }
            val episodes = found.episodes.mapNotNull { hit ->
                val item = hit.libraryItem ?: return@mapNotNull null
                val episode = hit.episode ?: item.recentEpisode ?: return@mapNotNull null
                episodeNode(item, episode, baseUrl)
            }
            (books + episodes).take(SEARCH_RESULT_LIMIT)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun describe(mediaId: String): BrowseNode? = withContext(Dispatchers.IO) {
        val fromServer = runCatching { describeFromServer(mediaId) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        fromServer ?: downloadedNodes().firstOrNull { it.mediaId == mediaId }
    }

    private suspend fun describeFromServer(mediaId: String): BrowseNode? {
        configureSessionHeaders()
        val account = env.activeAccount() ?: return null
        val api = apiClientProvider()
        return when {
            mediaId.startsWith(EPISODE_PREFIX) -> {
                val parts = mediaId.removePrefix(EPISODE_PREFIX).split(":", limit = 2)
                if (parts.size < 2) return null
                val item = api.getItem(parts[0])
                item.media?.episodes?.firstOrNull { it.id == parts[1] }?.let { episodeNode(item, it, account.baseUrl) }
            }
            mediaId.startsWith(PODCAST_PREFIX) ->
                nodeFromItem(api.getItem(mediaId.removePrefix(PODCAST_PREFIX)), account.baseUrl)
            mediaId.startsWith(ITEM_PREFIX) ->
                nodeFromItem(api.getItem(mediaId.removePrefix(ITEM_PREFIX)), account.baseUrl)
            else -> null
        }
    }

    private suspend fun prepareInternal(itemId: String, episodeId: String?): PlaybackStartInfo {
        configureSessionHeaders()
        val account = env.activeAccount() ?: error("Not signed in")
        val localTracks = env.localTracks(itemId, episodeId)
        val downloadEntry = downloadFor(itemId, episodeId)
        val api = apiClientProvider()

        val session = try {
            api.startPlaybackSession(itemId, episodeId, forceDirectPlay = true)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (localTracks == null) throw error
            null
        }
        // A 404 means the server has no progress yet; any other failure is shown to the person,
        // or the download plays when there is one.
        val serverProgress = session?.let {
            try {
                Result.success(api.getItemProgress(itemId, episodeId))
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                if (localTracks == null) throw error
                Result.failure(error)
            }
        }

        return if (session != null && serverProgress?.isSuccess == true) {
            remoteStartInfo(itemId, episodeId, session, account, localTracks, serverProgress.getOrNull())
        } else {
            offlineStartInfo(itemId, episodeId, downloadEntry, localTracks.orEmpty(), account.id)
        }
    }

    private suspend fun remoteStartInfo(
        itemId: String,
        episodeId: String?,
        session: com.jsquared.zaudio.data.api.AbsPlaybackSession,
        account: ServerAccount,
        localTracks: List<DownloadTrack>?,
        serverProgress: AbsMediaProgress?,
    ): PlaybackStartInfo = withContext(Dispatchers.IO) {
        val sessionId = session.id ?: error("Server returned no playback session")
        val baseUrl = account.baseUrl
        val title = session.displayTitle.orEmpty().ifBlank { itemId }
        val author = session.displayAuthor.orEmpty()
        val coverUrl = absoluteUrl(baseUrl, "/api/items/$itemId/cover")
        val coverBytes = runCatching { PlaybackCoverLoader(appContext).loadBytes(coverUrl) }.getOrNull()

        var tracks = session.audioTracks
            .filter { !it.contentUrl.isNullOrBlank() }
            .sortedBy { it.index ?: 0 }
            .mapIndexed { index, track ->
                // Downloads count from 0 and the server from 1, so match by place, never by number.
                val downloaded = localTracks?.firstOrNull { it.index == index }
                QueueTrack(
                    itemId = itemId,
                    episodeId = episodeId,
                    title = title,
                    author = author,
                    coverUrl = coverUrl,
                    streamUrl = absoluteUrl(baseUrl, track.contentUrl.orEmpty()),
                    localPath = downloaded?.localPath?.takeIf { File(it).exists() },
                    startOffsetMs = ((track.startOffset ?: 0.0) * 1000).roundToLong(),
                    durationMs = ((track.duration ?: 0.0) * 1000).roundToLong(),
                    mimeType = track.mimeType,
                )
            }
        if (tracks.isEmpty()) error("Server returned no audio tracks")

        val serverDurationMs = ((session.duration ?: 0.0) * 1000).roundToLong()
        if (serverDurationMs > 0L && tracks.isNotEmpty()) {
            val last = tracks.last()
            tracks = tracks.dropLast(1) + last.copy(
                durationMs = (serverDurationMs - last.startOffsetMs).coerceAtLeast(last.durationMs),
            )
        }
        val timelineDuration = Timeline.fromTracks(tracks).durationMs
        val durationMs = serverDurationMs.takeIf { it > 0L } ?: timelineDuration

        val chapters = session.chapters.mapIndexedNotNull { index, chapter ->
            val start = ((chapter.start ?: 0.0) * 1000).roundToLong()
            val end = ((chapter.end ?: 0.0) * 1000).roundToLong()
            if (end <= start) return@mapIndexedNotNull null
            ChapterInfo(
                id = chapter.id ?: index,
                title = chapter.title?.takeIf { it.isNotBlank() } ?: "Chapter ${index + 1}",
                startMs = start,
                endMs = end,
            )
        }
        val server = serverProgress?.let {
            PositionCandidate(
                positionMs = ((it.currentTime ?: 0.0) * 1000).roundToLong(),
                updatedAtMs = it.lastUpdate ?: 0L,
                finished = it.isFinished == true,
            )
        }
        val initialPosition = resolveInitialPosition(
            itemId = itemId,
            episodeId = episodeId,
            accountId = account.id,
            server = server,
            durationMs = durationMs,
        )

        PlaybackStartInfo(
            sessionId = sessionId,
            itemId = itemId,
            episodeId = episodeId,
            title = title,
            author = author,
            coverUrl = coverUrl,
            tracks = tracks,
            chapters = chapters,
            initialPositionMs = initialPosition,
            durationMs = durationMs,
            isOffline = localTracks != null && session.id == null,
            coverBytes = coverBytes,
        )
    }

    private suspend fun offlineStartInfo(
        itemId: String,
        episodeId: String?,
        entry: DownloadEntry?,
        localTracks: List<DownloadTrack>,
        accountId: String,
    ): PlaybackStartInfo = withContext(Dispatchers.IO) {
        if (entry == null || localTracks.isEmpty()) error("This item is not downloaded")
        // Earlier listens that the server has in full are done with.
        cacheStore.getPendingSyncs(accountId)
            .filter { it.local && it.sessionDelivered && !it.finished }
            .forEach { cacheStore.removePendingSync(it.id) }
        var offset = 0L
        val tracks = localTracks.sortedBy { it.index }.map { track ->
            val path = track.localPath.orEmpty()
            val duration = track.durationMs.takeIf { it > 0L } ?: localDurationMs(path)
            val queueTrack = QueueTrack(
                itemId = itemId,
                episodeId = episodeId,
                title = entry.title,
                author = entry.author,
                coverUrl = entry.localCoverPath?.let { File(it).toURI().toString() } ?: entry.coverUrl,
                streamUrl = path,
                localPath = path,
                startOffsetMs = offset,
                durationMs = duration,
            )
            offset += duration
            queueTrack
        }
        val coverBytes = entry.localCoverPath?.let { runCatching { File(it).readBytes() }.getOrNull() }
        val initialPosition = resolveInitialPosition(
            itemId = itemId,
            episodeId = episodeId,
            accountId = accountId,
            server = null,
            durationMs = offset,
        )
        PlaybackStartInfo(
            sessionId = newLocalSessionId(),
            itemId = itemId,
            episodeId = episodeId,
            title = entry.title,
            author = entry.author,
            coverUrl = entry.localCoverPath?.let { File(it).toURI().toString() } ?: entry.coverUrl,
            tracks = tracks,
            chapters = entry.chapters.filter { it.endMs > it.startMs }.mapIndexed { index, chapter ->
                ChapterInfo(
                    id = index,
                    title = chapter.title.ifBlank { "Chapter ${index + 1}" },
                    startMs = chapter.startMs,
                    endMs = chapter.endMs,
                )
            },
            initialPositionMs = initialPosition,
            durationMs = offset,
            isOffline = true,
            coverBytes = coverBytes,
        )
    }

    /**
     * The newest of the server's progress and the unsent local positions wins. The server time is the
     * progress `lastUpdate`; no server progress means the local position always counts as newer.
     */
    private fun resolveInitialPosition(
        itemId: String,
        episodeId: String?,
        accountId: String,
        server: PositionCandidate?,
        durationMs: Long,
    ): Long {
        val progress = cacheStore.getProgress(itemId, episodeId, accountId)
        val pending = cacheStore.getPendingSyncs(accountId).filter {
            it.itemId == itemId && it.episodeId == episodeId
        }
        val newestLocal = buildList {
            if (progress != null) add(PositionCandidate(progress.positionMs, progress.updatedAtMs, progress.finished))
            pending.forEach { add(PositionCandidate(it.positionMs, it.updatedAtMs, it.finished)) }
        }.maxByOrNull { it.updatedAtMs }
        val serverCandidate = server ?: PositionCandidate(positionMs = 0L, updatedAtMs = 0L, finished = false)
        val chosen = if (newestLocal != null && newestLocal.updatedAtMs >= serverCandidate.updatedAtMs) {
            newestLocal
        } else {
            serverCandidate
        }
        // Only a finished book starts over. Near the end it goes on, so the place is never lost.
        if (chosen.finished || (durationMs > 0L && chosen.positionMs >= durationMs)) return 0L
        return chosen.positionMs.coerceIn(0L, durationMs.takeIf { it > 0L } ?: chosen.positionMs)
    }

    /**
     * Sends one pending entry. Callers hold [syncMutex]. Whole listened seconds are sent; the rest is
     * kept for the next send. A finished mark is sent as its own progress update after the session part.
     */
    private suspend fun sendPending(pending: PendingSync): PlaybackEventResult {
        var current = pending
        try {
            val api = apiClientProvider()
            if (!current.sessionDelivered) {
                postSession(api, current)
                val rest = if (current.local || current.closeRequested) 0L else current.listenedMs % 1000L
                current = current.copy(listenedMs = rest, sessionDelivered = true)
                cacheStore.upsertPendingSync(current)
            }
            if (current.finished) {
                api.patchProgress(
                    current.itemId,
                    ProgressPatchRequest(
                        currentTime = current.positionMs / 1000.0,
                        duration = current.durationMs / 1000.0,
                        isFinished = true,
                    ),
                    current.episodeId,
                )
                current = current.copy(finished = false)
            }
            if (current.closeRequested || (!current.local && current.listenedMs == 0L)) {
                cacheStore.removePendingSync(current.id)
            } else {
                cacheStore.upsertPendingSync(current)
            }
            return PlaybackEventResult(sent = true, sessionId = current.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error is ApiException && error.code == 404 && !current.local && !current.sessionDelivered) {
                // The server forgot this session: keep the listening as a local session and send that once.
                val converted = current.copy(
                    id = localIdForServerSession(current.id),
                    serverSessionId = current.id,
                    local = true,
                    totalListenedMs = current.listenedMs,
                )
                cacheStore.replacePendingSync(current.id, converted)
                return sendPending(converted)
            }
            return PlaybackEventResult(
                sent = false,
                sessionId = current.id,
                errorMessage = error.message ?: "Could not sync playback",
                refused = error is ApiException && error.code in REFUSED_CODES,
            )
        }
    }

    private suspend fun postSession(api: AbsApiClient, pending: PendingSync) {
        val position = pending.positionMs.coerceAtLeast(0L) / 1000.0
        val duration = pending.durationMs.coerceAtLeast(0L) / 1000.0
        if (pending.local) {
            val day = Instant.ofEpochMilli(pending.updatedAtMs).atZone(ZoneId.systemDefault()).toLocalDate()
            api.syncLocalSession(
                LocalSessionSyncRequest(
                    id = pending.id.removePrefix(LOCAL_PREFIX),
                    libraryItemId = pending.itemId,
                    episodeId = pending.episodeId,
                    mediaType = if (pending.episodeId == null) "book" else "podcast",
                    duration = duration,
                    startTime = pending.startPositionMs / 1000.0,
                    currentTime = position,
                    timeListening = pending.totalListenedMs / 1000.0,
                    startedAt = pending.startedAtMs,
                    updatedAt = pending.updatedAtMs,
                    date = day.toString(),
                    dayOfWeek = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
                    deviceInfo = AbsApiClient.defaultDeviceInfo(),
                ),
            )
            return
        }
        // Whole seconds while it plays; the rest waits. The last report carries everything.
        val listened = if (pending.closeRequested) pending.listenedMs / 1000.0 else (pending.listenedMs / 1000L).toDouble()
        val request = SyncSessionRequest(currentTime = position, timeListened = listened, duration = duration)
        if (pending.closeRequested) {
            api.closePlaybackSession(pending.id, request)
        } else {
            api.syncPlaybackSession(pending.id, request)
        }
    }

    private suspend fun rootNodes(): List<BrowseNode> = listOf(
        BrowseNode(CONTINUE, "Continue listening", browsable = true),
        BrowseNode(RECENT, "Recently added", browsable = true),
        BrowseNode(LIBRARY, "Library", browsable = true),
        BrowseNode(DOWNLOADS, "Downloads", browsable = true),
        BrowseNode(SERIES, "Series", browsable = true),
    )

    private suspend fun continueListening(api: AbsApiClient): List<BrowseNode> {
        val account = env.activeAccount() ?: return emptyList()
        val progress = api.getMe().mediaProgress
            .filter { it.isFinished != true && (it.currentTime ?: 0.0) > 0.0 }
            .sortedByDescending { it.lastUpdate ?: 0L }
            .take(BROWSE_PAGE_SIZE)
        return progress.mapNotNull { itemProgress ->
            val item = runCatching { api.getItem(itemProgress.libraryItemId ?: return@mapNotNull null) }.getOrNull() ?: return@mapNotNull null
            if (itemProgress.episodeId != null) {
                val episode = item.media?.episodes?.firstOrNull { it.id == itemProgress.episodeId }
                episode?.let { episodeNode(item, it, account.baseUrl) }
            } else {
                nodeFromItem(item, account.baseUrl)
            }
        }
    }

    private suspend fun recentlyAdded(api: AbsApiClient, pageSize: Int): List<BrowseNode> {
        val account = env.activeAccount() ?: return emptyList()
        val libraryId = requireLibraryId(api)
        return api.getLibraryItems(
            libraryId = libraryId,
            limit = pageSize.coerceIn(1, BROWSE_PAGE_SIZE),
            page = 0,
            sort = "addedAt",
            desc = true,
            filter = null,
        ).results.mapNotNull { nodeFromItem(it, account.baseUrl) }
    }

    private suspend fun libraryByTitle(api: AbsApiClient, page: Int, pageSize: Int): List<BrowseNode> {
        val account = env.activeAccount() ?: return emptyList()
        val libraryId = requireLibraryId(api)
        val size = pageSize.coerceIn(1, BROWSE_PAGE_SIZE)
        return api.getLibraryItems(
            libraryId = libraryId,
            limit = size,
            page = page,
            sort = "media.metadata.title",
            desc = false,
            filter = null,
        ).results.mapNotNull { nodeFromItem(it, account.baseUrl) }
    }

    private fun downloadedNodes(): List<BrowseNode> {
        return env.completedDownloads().map { entry ->
            BrowseNode(
                mediaId = if (entry.episodeId == null) "$ITEM_PREFIX${entry.itemId}" else "$EPISODE_PREFIX${entry.itemId}:${entry.episodeId}",
                title = entry.title,
                subtitle = entry.author,
                itemId = entry.itemId,
                episodeId = entry.episodeId,
                coverUrl = entry.localCoverPath?.let { File(it).toURI().toString() } ?: entry.coverUrl,
                playable = true,
                browsable = false,
            )
        }
    }

    private suspend fun seriesList(api: AbsApiClient, page: Int): List<BrowseNode> {
        val libraryId = requireLibraryId(api)
        val size = BROWSE_PAGE_SIZE
        return api.getSeries(libraryId, size, page, "name", false).results.map { series ->
            BrowseNode(
                mediaId = "$SERIES_PREFIX${series.id}",
                title = series.name ?: "Series",
                subtitle = series.numBooks?.let { "$it books" },
                browsable = true,
            )
        }
    }

    private suspend fun seriesChildren(api: AbsApiClient, seriesId: String): List<BrowseNode> {
        val account = env.activeAccount() ?: return emptyList()
        return runCatching { api.getSeriesItems(requireLibraryId(api), seriesId).results }
            .getOrDefault(emptyList())
            .mapNotNull { nodeFromItem(it, account.baseUrl) }
    }

    private suspend fun bookChildren(api: AbsApiClient, itemId: String): List<BrowseNode> {
        val account = env.activeAccount() ?: return emptyList()
        val item = runCatching { api.getItem(itemId) }.getOrNull() ?: return emptyList()
        return if (item.isPodcast) podcastChildren(api, itemId) else listOfNotNull(nodeFromItem(item, account.baseUrl))
    }

    private suspend fun podcastChildren(api: AbsApiClient, itemId: String): List<BrowseNode> {
        val account = env.activeAccount() ?: return emptyList()
        val item = runCatching { api.getItem(itemId) }.getOrNull() ?: return emptyList()
        return item.media?.episodes.orEmpty()
            .sortedBy { it.index ?: 0 }
            .mapNotNull { episodeNode(item, it, account.baseUrl) }
    }

    private fun nodeFromItem(item: AbsLibraryItem, baseUrl: String): BrowseNode? {
        val id = item.id ?: return null
        val title = item.displayTitle ?: return null
        val isPodcast = item.isPodcast
        return BrowseNode(
            mediaId = if (isPodcast) "$PODCAST_PREFIX$id" else "$ITEM_PREFIX$id",
            title = title,
            subtitle = item.displayAuthor,
            itemId = id,
            coverUrl = item.media?.coverPath?.let { absoluteUrl(baseUrl, "/api/items/$id/cover") },
            playable = !isPodcast,
            browsable = isPodcast,
        )
    }

    private fun episodeNode(
        item: AbsLibraryItem,
        episode: com.jsquared.zaudio.data.api.AbsPodcastEpisode,
        baseUrl: String,
    ): BrowseNode? {
        val itemId = item.id ?: return null
        val episodeId = episode.id ?: return null
        return BrowseNode(
            mediaId = "$EPISODE_PREFIX$itemId:$episodeId",
            title = episode.title ?: "Episode",
            subtitle = item.displayAuthor,
            itemId = itemId,
            episodeId = episodeId,
            coverUrl = item.media?.coverPath?.let { absoluteUrl(baseUrl, "/api/items/$itemId/cover") },
            playable = true,
            browsable = false,
        )
    }

    private suspend fun requireLibraryId(api: AbsApiClient): String {
        val active = env.activeLibraryId()
        if (!active.isNullOrBlank()) return active
        val first = api.getLibraries().libraries.firstOrNull()?.id
            ?: error("No library is available")
        env.rememberLibrary(first)
        return first
    }

    private fun downloadFor(itemId: String, episodeId: String?): DownloadEntry? =
        env.completedDownloads().firstOrNull { it.itemId == itemId && it.episodeId == episodeId }

    private fun requireAccountId(): String = env.activeAccount()?.id ?: error("Not signed in")

    private fun configureSessionHeaders() {
        val account = env.activeAccount()
        PlaybackSessionHeaders.headers = env.authHeaders()
        PlaybackSessionHeaders.host = account?.baseUrl?.toHttpUrlOrNull()?.host
        PlaybackSessionHeaders.trustAllCertificates = account?.trustAllCerts ?: false
    }

    /** A new id for every offline listen, as the server keeps one line of history for each. */
    private fun newLocalSessionId(): String = LOCAL_PREFIX + UUID.randomUUID()

    private fun localIdForServerSession(serverSessionId: String): String =
        LOCAL_PREFIX + UUID.nameUUIDFromBytes("zaudio-session:$serverSessionId".toByteArray())

    private fun String.isLocalSessionId(): Boolean = startsWith(LOCAL_PREFIX)

    private fun absoluteUrl(baseUrl: String, path: String): String {
        if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("file:")) return path
        return baseUrl.trimEnd('/') + "/" + path.trimStart('/')
    }

    private fun localDurationMs(path: String): Long = runCatching {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }
    }.getOrDefault(0L)

    private data class PositionCandidate(
        val positionMs: Long,
        val updatedAtMs: Long,
        val finished: Boolean = false,
    )

    companion object {
        private const val SNAPSHOT_KEY = "playback_snapshot"
        private const val EQUALIZER_KEY = "equalizer_state"
        private const val LOCAL_PREFIX = "local:"
        private val REFUSED_CODES = setOf(400, 404, 410, 413, 422)
        private const val BROWSE_PAGE_SIZE = 80
        private const val SEARCH_RESULT_LIMIT = 20

        const val ROOT = "root"
        const val CONTINUE = "continue"
        const val RECENT = "recent"
        const val LIBRARY = "library"
        const val DOWNLOADS = "downloads"
        const val SERIES = "series"
        const val ITEM_PREFIX = "item:"
        const val PODCAST_PREFIX = "podcast:"
        const val EPISODE_PREFIX = "episode:"
        const val SERIES_PREFIX = "series:"
    }
}
