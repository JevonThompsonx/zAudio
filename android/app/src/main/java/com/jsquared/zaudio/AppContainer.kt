package com.jsquared.zaudio

import android.content.Context
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.AbsAudioTrack
import com.jsquared.zaudio.data.api.AbsLibrary
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.displayTitle
import com.jsquared.zaudio.data.auth.AuthRepository
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.download.DownloadEntry
import com.jsquared.zaudio.data.download.DownloadManager
import com.jsquared.zaudio.data.download.DownloadStatus
import com.jsquared.zaudio.data.download.DownloadTrack
import com.jsquared.zaudio.data.store.LocalCacheStore
import com.jsquared.zaudio.data.store.SettingsStore
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import com.jsquared.zaudio.playback.AbsPlaybackBridge
import com.jsquared.zaudio.playback.PlaybackService
import com.jsquared.zaudio.playback.PlayerController
import com.jsquared.zaudio.security.SecretStore
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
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
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushMutex = Mutex()
    private val sessionTargets = ConcurrentHashMap<String, String>()
    private val _libraries = MutableStateFlow<List<AbsLibrary>>(emptyList())

    val secretStore = SecretStore(appContext)
    val settingsStore = SettingsStore(appContext)
    val cacheStore = LocalCacheStore(appContext)
    val okHttpClient: OkHttpClient = OkHttpClient.Builder().build()
    val downloadManager = DownloadManager(appContext, okHttpClient, settingsStore)

    val authRepository = AuthRepository(secretStore, AbsApiClient())

    private val playbackBridge = AbsPlaybackBridge(
        appContext = appContext,
        authRepository = authRepository,
        settingsStore = settingsStore,
        cacheStore = cacheStore,
        downloadManager = downloadManager,
        apiClientProvider = { apiClient() },
    )
    val playerController = PlayerController(playbackBridge, appContext)

    val libraries: StateFlow<List<AbsLibrary>> = _libraries.asStateFlow()

    init {
        authRepository.load()
        PlaybackService.bridge = playbackBridge
        PlaybackService.browserDelegate = playbackBridge
        scope.launch {
            authRepository.authState
                .map { (it as? AuthState.SignedIn)?.account?.id }
                .distinctUntilChanged()
                .collect { _libraries.value = emptyList() }
        }
    }

    fun apiClient(): AbsApiClient {
        val account = authRepository.activeAccount()
        return AbsApiClient(
            baseUrl = account?.baseUrl,
            authHeaders = authRepository.authHeaders(),
            trustAllCerts = account?.trustAllCerts ?: false,
            onUnauthorized = { authRepository.refreshActiveToken() },
        )
    }

    /** Sessions that still wait for the server, for the active account only. */
    fun unsyncedSessions() = cacheStore.getUnsyncedSessions(authRepository.activeAccount()?.id)

    fun activeLibraryId(): String? =
        authRepository.activeAccount()?.activeLibraryId ?: settingsStore.settings.value.activeLibraryId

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

    suspend fun flushUnsyncedSessions(): Int = flushMutex.withLock {
        playbackBridge.flushPendingEvents()
    }

    fun enqueueItemDownload(item: AbsLibraryItem, episodeId: String? = null) {
        val itemId = item.id ?: return
        val account = authRepository.activeAccount() ?: return
        scope.launch {
            attempt("Download") {
                val audio: List<AbsAudioTrack> = if (episodeId != null) {
                    listOfNotNull(item.media?.episodes?.firstOrNull { it.id == episodeId }?.audioTrack)
                } else {
                    val session = apiClient().startPlaybackSession(itemId, null, forceDirectPlay = true)
                    val sessionId = session.id
                    if (sessionId != null) {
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
                    coverUrl = if (item.media?.coverPath != null) {
                        absoluteUrl(account.baseUrl, "/api/items/$itemId/cover")
                    } else {
                        null
                    },
                    tracks = tracks,
                )
                downloadManager.enqueueDownload(entry, authRepository.authHeaders())
            }
        }
    }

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
}

private inline fun <T> attempt(tag: String, block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Diagnostics.log(tag, e.message ?: e.javaClass.simpleName)
        Result.failure(e)
    }
