package com.jsquared.zaudio

import android.content.Context
import android.media.MediaMetadataRetriever
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsAudioTrack
import com.jsquared.zaudio.data.api.AbsLibrary
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.LocalSessionSyncRequest
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.auth.AuthRepository
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadManager
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.data.download.DownloadTrack
import com.jsquared.zaudio.data.store.LocalCacheStore
import com.jsquared.zaudio.data.store.PlaybackHistoryEntry
import com.jsquared.zaudio.data.store.SettingsStore
import com.jsquared.zaudio.data.store.UnsyncedSession
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import com.jsquared.zaudio.playback.PlaybackBridge
import com.jsquared.zaudio.playback.PlaybackService
import com.jsquared.zaudio.playback.PlaybackSessionHeaders
import com.jsquared.zaudio.playback.PlaybackStartInfo
import com.jsquared.zaudio.playback.PlayerController
import com.jsquared.zaudio.playback.QueueTrack
import com.jsquared.zaudio.security.SecretStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Manual dependency container. Created once by [ZAudioApplication] and shared by
 * every screen. Holds no Android views; screens read state through the flows it exposes.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushMutex = Mutex()
    private val sessionTargets = ConcurrentHashMap<String, SessionTarget>()
    private val _libraries = MutableStateFlow<List<AbsLibrary>>(emptyList())

    val secretStore = SecretStore(appContext)
    val settingsStore = SettingsStore(appContext)
    val cacheStore = LocalCacheStore(appContext)
    val okHttpClient: OkHttpClient = OkHttpClient.Builder().build()
    val downloadManager = DownloadManager(appContext, okHttpClient, settingsStore)

    // The repository's own client only serves the OIDC callback. No base URL is set here yet.
    val authRepository = AuthRepository(secretStore, AbsApiClient())

    private val bridge = Bridge()
    val playerController = PlayerController(bridge, appContext)

    val libraries: StateFlow<List<AbsLibrary>> = _libraries.asStateFlow()

    init {
        authRepository.load()
        PlaybackService.bridge = bridge
        // Libraries belong to one server account; drop them when the account changes.
        scope.launch {
            authRepository.authState
                .map { (it as? AuthState.SignedIn)?.account?.id }
                .distinctUntilChanged()
                .collect { _libraries.value = emptyList() }
        }
    }

    /** API client bound to the active account. Create a fresh one per use. */
    fun apiClient(): AbsApiClient {
        val account = authRepository.activeAccount()
        return AbsApiClient(
            baseUrl = account?.baseUrl,
            authHeaders = authRepository.authHeaders(),
            trustAllCerts = account?.trustAllCerts ?: false,
            onUnauthorized = { authRepository.refreshActiveToken() },
        )
    }

    fun activeLibraryId(): String? =
        authRepository.activeAccount()?.activeLibraryId ?: settingsStore.settings.value.activeLibraryId

    /** Loads the server's libraries and keeps a valid one selected. */
    suspend fun refreshLibraries(): Result<List<AbsLibrary>> = attempt("Library") {
        val list = apiClient().getLibraries().libraries
        _libraries.value = list
        val current = activeLibraryId()
        if (list.none { it.id == current }) {
            list.firstOrNull()?.id?.let { selectLibrary(it) }
        }
        list
    }

    fun selectLibrary(libraryId: String) {
        authRepository.setActiveLibrary(libraryId)
        settingsStore.update { it.copy(activeLibraryId = libraryId) }
    }

    /** Sends sessions that were recorded offline. Stops at the first retryable failure. */
    suspend fun flushUnsyncedSessions(): Int = flushMutex.withLock {
        var synced = 0
        for (session in cacheStore.getUnsyncedSessions()) {
            val result = attempt("Sync") {
                apiClient().syncLocalSession(
                    LocalSessionSyncRequest(
                        id = session.id,
                        libraryItemId = session.itemId,
                        episodeId = session.episodeId,
                        currentTime = session.currentTimeSec.roundToLong(),
                        timeListened = session.timeListenedSec.roundToLong(),
                    ),
                )
            }
            val error = result.exceptionOrNull()
            if (error != null && !isPermanent(error)) break
            cacheStore.removeUnsyncedSession(session.id)
            if (error == null) synced++
        }
        synced
    }

    /** Downloads one book, or one podcast episode when [episodeId] is set. */
    fun enqueueItemDownload(item: AbsLibraryItem, episodeId: String? = null) {
        val itemId = item.id ?: return
        val account = authRepository.activeAccount() ?: return
        scope.launch {
            attempt("Download") {
                val audio: List<AbsAudioTrack> = if (episodeId != null) {
                    listOfNotNull(item.media?.episodes?.firstOrNull { it.id == episodeId }?.audioTrack)
                } else {
                    // A play session is the only source of book audio files in the client.
                    val session = apiClient().startPlaybackSession(itemId, null, forceDirectPlay = true)
                    val sessionId = session.id
                    if (sessionId != null) {
                        // Close with the server's own position so no progress is reset.
                        runCatching {
                            apiClient().closePlaybackSession(sessionId, session.currentTime, 0L, session.duration)
                        }
                    }
                    session.audioTracks
                }
                val prefix = episodeId ?: "book"
                val tracks = audio
                    .filter { !it.contentUrl.isNullOrBlank() }
                    .sortedBy { it.index ?: 0 }
                    .mapIndexed { position, track ->
                        DownloadTrack(
                            index = position,
                            contentUrl = absoluteUrl(account.baseUrl, track.contentUrl.orEmpty()),
                            filename = "$prefix-track-%03d.%s".format(position + 1, extensionOf(track.contentUrl)),
                            sizeBytes = 0L,
                        )
                    }
                if (tracks.isEmpty()) error("No audio files for $itemId")
                val entry = DownloadEntry(
                    id = listOfNotNull(itemId, episodeId).joinToString("/"),
                    itemId = itemId,
                    episodeId = episodeId,
                    title = item.displayTitle ?: itemId,
                    author = item.displayAuthor.orEmpty(),
                    coverUrl = if (item.media?.coverPath != null) absoluteUrl(account.baseUrl, "/api/items/$itemId/cover") else null,
                    tracks = tracks,
                )
                downloadManager.enqueueDownload(entry, authRepository.authHeaders())
            }
        }
    }

    private fun queueUnsynced(
        sessionId: String,
        target: SessionTarget,
        currentTimeSec: Double,
        timeListenedSec: Double,
        durationSec: Double,
        isFinished: Boolean,
    ) {
        cacheStore.enqueueUnsyncedSession(
            UnsyncedSession(
                id = sessionId,
                itemId = target.itemId,
                episodeId = target.episodeId,
                currentTimeSec = currentTimeSec,
                timeListenedSec = timeListenedSec,
                durationSec = durationSec,
                isFinished = isFinished,
                recordedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun downloadFor(itemId: String, episodeId: String?): DownloadEntry? =
        downloadManager.downloads.value.values.firstOrNull {
            it.itemId == itemId && it.episodeId == episodeId && it.status == DownloadStatus.COMPLETED
        }

    /** Bridge from the playback package to the data layer. */
    private inner class Bridge : PlaybackBridge {
        override suspend fun authHeaders(): Map<String, String> = authRepository.authHeaders()

        override suspend fun preparePlayback(itemId: String, episodeId: String?): Result<PlaybackStartInfo> {
            // The media interceptor reads this value on every request; set it before any playback.
            PlaybackSessionHeaders.headers = authRepository.authHeaders()
            val local = downloadManager.getLocalTracks(itemId, episodeId)
            val entry = downloadFor(itemId, episodeId)
            if (local != null && entry != null) {
                return attempt("Playback") { offlineStartInfo(itemId, episodeId, entry, local) }
            }
            return attempt("Playback") {
                val account = authRepository.activeAccount() ?: error("Not signed in")
                val session = apiClient().startPlaybackSession(itemId, episodeId, forceDirectPlay = true)
                val sessionId = session.id ?: error("Server returned no playback session")
                sessionTargets[sessionId] = SessionTarget(itemId, episodeId)
                val title = session.displayTitle.orEmpty()
                val author = session.displayAuthor.orEmpty()
                val coverUrl = absoluteUrl(account.baseUrl, "/api/items/$itemId/cover")
                val tracks = session.audioTracks
                    .filter { !it.contentUrl.isNullOrBlank() }
                    .sortedBy { it.index ?: 0 }
                    .map { track ->
                        QueueTrack(
                            itemId = itemId,
                            episodeId = episodeId,
                            title = title,
                            author = author,
                            coverUrl = coverUrl,
                            streamUrl = absoluteUrl(account.baseUrl, track.contentUrl.orEmpty()),
                            startOffsetMs = (track.startOffset ?: 0L) * 1000L,
                            durationMs = (track.duration ?: 0L) * 1000L,
                            mimeType = track.mimeType,
                        )
                    }
                if (tracks.isEmpty()) error("Server returned no audio tracks")
                PlaybackStartInfo(
                    sessionId = sessionId,
                    itemId = itemId,
                    episodeId = episodeId,
                    title = title,
                    author = author,
                    coverUrl = coverUrl,
                    tracks = tracks,
                    // The play response does not carry chapters in the current models.
                    chapters = emptyList(),
                    initialPositionMs = (session.currentTime ?: 0L) * 1000L,
                    durationMs = (session.duration ?: 0L) * 1000L,
                    isOffline = false,
                )
            }
        }

        private suspend fun offlineStartInfo(
            itemId: String,
            episodeId: String?,
            entry: DownloadEntry,
            local: List<DownloadTrack>,
        ): PlaybackStartInfo = withContext(Dispatchers.IO) {
            // Offline tracks need real durations so the global timeline stays correct.
            var offset = 0L
            val tracks = local.map { track ->
                val path = track.localPath.orEmpty()
                val duration = localDurationMs(path)
                val queue = QueueTrack(
                    itemId = itemId,
                    episodeId = episodeId,
                    title = entry.title,
                    author = entry.author,
                    coverUrl = entry.localCoverPath?.let { "file://$it" },
                    streamUrl = path,
                    localPath = path,
                    startOffsetMs = offset,
                    durationMs = duration,
                )
                offset += duration
                queue
            }
            val resume = cacheStore.getHistory()
                .lastOrNull { it.itemId == itemId && it.episodeId == episodeId }
            PlaybackStartInfo(
                sessionId = null,
                itemId = itemId,
                episodeId = episodeId,
                title = entry.title,
                author = entry.author,
                coverUrl = entry.localCoverPath?.let { "file://$it" },
                tracks = tracks,
                chapters = emptyList(),
                initialPositionMs = resume?.positionMs ?: 0L,
                durationMs = offset,
                isOffline = true,
            )
        }

        override suspend fun syncSession(
            sessionId: String,
            currentTimeSec: Double,
            timeListenedSec: Double,
            durationSec: Double,
        ) {
            val result = attempt("Sync") {
                apiClient().syncPlaybackSession(
                    sessionId,
                    currentTimeSec.roundToLong(),
                    timeListenedSec.roundToLong(),
                    durationSec.roundToLong(),
                )
            }
            val target = sessionTargets[sessionId]
            if (result.isFailure && target != null) {
                queueUnsynced(sessionId, target, currentTimeSec, timeListenedSec, durationSec, isFinished = false)
            }
        }

        override suspend fun closeSession(
            sessionId: String,
            currentTimeSec: Double,
            timeListenedSec: Double,
            durationSec: Double,
        ) {
            val result = attempt("Sync") {
                apiClient().closePlaybackSession(
                    sessionId,
                    currentTimeSec.roundToLong(),
                    timeListenedSec.roundToLong(),
                    durationSec.roundToLong(),
                )
            }
            val target = sessionTargets.remove(sessionId)
            if (result.isFailure && target != null) {
                queueUnsynced(sessionId, target, currentTimeSec, timeListenedSec, durationSec, isFinished = false)
            }
        }

        override suspend fun recordLocalProgress(
            itemId: String,
            episodeId: String?,
            currentTimeSec: Double,
            timeListenedSec: Double,
            durationSec: Double,
            isFinished: Boolean,
        ) = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            cacheStore.enqueueUnsyncedSession(
                UnsyncedSession(
                    id = UUID.randomUUID().toString(),
                    itemId = itemId,
                    episodeId = episodeId,
                    currentTimeSec = currentTimeSec,
                    timeListenedSec = timeListenedSec,
                    durationSec = durationSec,
                    isFinished = isFinished,
                    recordedAtMs = now,
                ),
            )
            val entry = downloadFor(itemId, episodeId)
            cacheStore.recordHistory(
                PlaybackHistoryEntry(
                    itemId = itemId,
                    episodeId = episodeId,
                    title = entry?.title ?: itemId,
                    author = entry?.author.orEmpty(),
                    coverUrl = entry?.localCoverPath?.let { "file://$it" },
                    positionMs = (currentTimeSec * 1000).toLong(),
                    durationMs = (durationSec * 1000).toLong(),
                    playedAtMs = now,
                ),
            )
        }

        override fun defaultSkipBackSeconds(): Int = settingsStore.settings.value.skipBackSeconds

        override fun defaultSkipForwardSeconds(): Int = settingsStore.settings.value.skipForwardSeconds

        override fun defaultSpeed(): Float = settingsStore.settings.value.defaultSpeed
    }

    private data class SessionTarget(val itemId: String, val episodeId: String?)
}

/** Runs [block] and returns its result. Cancellation is rethrown; other failures are logged. */
private inline fun <T> attempt(tag: String, block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Diagnostics.log(tag, e.message ?: e.javaClass.simpleName)
        Result.failure(e)
    }

/** A 4xx error other than timeout or rate limit will not succeed on retry. */
private fun isPermanent(error: Throwable): Boolean =
    error is ApiException && error.code in 400..499 && error.code != 408 && error.code != 429

private fun absoluteUrl(baseUrl: String, path: String): String {
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    return baseUrl.trimEnd('/') + "/" + path.trimStart('/')
}

private fun extensionOf(contentUrl: String?): String {
    val ext = contentUrl
        ?.substringBefore('?')
        ?.substringAfterLast('.', "")
        .orEmpty()
    return if (ext.isNotEmpty() && ext.length <= 5 && ext.all { it.isLetterOrDigit() }) ext else "bin"
}

private fun localDurationMs(path: String): Long =
    runCatching {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }
    }.getOrDefault(0L)
