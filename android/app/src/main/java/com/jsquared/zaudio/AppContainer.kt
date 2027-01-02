package com.jsquared.zaudio

import android.content.Context
import com.jsquared.zaudio.data.api.AbsUser
import com.jsquared.zaudio.data.api.AbsUserPermissions
import com.jsquared.zaudio.assistant.AbsRecapSource
import com.jsquared.zaudio.assistant.AiReader
import com.jsquared.zaudio.assistant.AiServer
import com.jsquared.zaudio.assistant.AssistantSettings
import com.jsquared.zaudio.assistant.EncryptedAssistantSettings
import com.jsquared.zaudio.assistant.PhoneTextModel
import com.jsquared.zaudio.assistant.RecapAudio
import com.jsquared.zaudio.assistant.RecapRunner
import com.jsquared.zaudio.assistant.ZMedia
import com.jsquared.zaudio.assistant.newServiceHttpClient
import com.jsquared.zaudio.localai.PhoneModel
import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.SyncSessionRequest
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
import java.util.UUID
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
    private val _user = MutableStateFlow<AbsUser?>(null)

    /** Who is signed in, with rights and progress. Null until the server answered. */
    val user: StateFlow<AbsUser?> = _user.asStateFlow()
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

    val assistantSettings: AssistantSettings = EncryptedAssistantSettings(appContext)
    private val serviceHttp by lazy { newServiceHttpClient() }
    val phoneModel: PhoneModel by lazy { PhoneModel(appContext) }

    val recapRunner: RecapRunner by lazy {
        val source = AbsRecapSource(
            baseUrl = { authRepository.activeBaseUrl() },
            headers = { authRepository.authHeaders() },
            http = { AbsApiClient.sharedClient(authRepository.activeAccount()?.trustAllCerts ?: false) },
            onUnauthorized = { authRepository.refreshActiveToken() },
        )
        RecapRunner(aiReader(), RecapAudio(source), scope)
    }

    val libraries: StateFlow<List<AbsLibrary>> = _libraries.asStateFlow()

    init {
        AbsApiClient.deviceId = installId(appContext)
        authRepository.load()
        PlaybackService.bridge = playbackBridge
        PlaybackService.browserDelegate = playbackBridge
        scope.launch {
            authRepository.authState
                .map { (it as? AuthState.SignedIn)?.account?.id }
                .distinctUntilChanged()
                .collect { account ->
                    _libraries.value = emptyList()
                    _user.value = null
                    if (account != null) refreshUser()
                }
        }
    }

    fun apiClient(): AbsApiClient {
        val account = authRepository.activeAccount()
        return AbsApiClient(
            baseUrl = account?.baseUrl,
            authHeadersProvider = { authRepository.authHeaders() },
            trustAllCerts = account?.trustAllCerts ?: false,
            onUnauthorized = { authRepository.refreshActiveToken() },
        )
    }

    fun zMedia(): ZMedia? = assistantSettings.state.value.zmedia?.let { ZMedia(it, serviceHttp) }

    /** Asks the phone's model and the owner's AI server, as the settings are at that moment. */
    fun aiReader(): AiReader = AiReader(
        phone = object : PhoneTextModel {
            override suspend fun ask(system: String, user: String, most: Int, writes: Boolean): String? =
                phoneModel.ask(system, user, writes)
        },
        serverNow = { assistantSettings.state.value.ai?.let { AiServer(it, serviceHttp) } },
        routeNow = { assistantSettings.state.value.place },
    )

    /** Sessions that still wait for the server, for the active account only. */
    fun unsyncedSessions() = cacheStore.getUnsyncedSessions(authRepository.activeAccount()?.id)

    fun activeLibraryId(): String? =
        authRepository.activeAccount()?.activeLibraryId ?: settingsStore.settings.value.activeLibraryId

    suspend fun refreshUser(): Result<AbsUser> = attempt("Account") {
        apiClient().getMe().also { _user.value = it }
    }

    fun canUpdate(): Boolean = user.value.may { it.update }

    fun canDelete(): Boolean = user.value.may { it.delete }

    fun canUpload(): Boolean = user.value.may { it.upload }

    fun canDownload(): Boolean = user.value.may { it.download }

    fun isAdmin(): Boolean = user.value?.type in ADMINS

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
                            apiClient().closePlaybackSession(
                                sessionId,
                                SyncSessionRequest(session.currentTime, 0.0, session.duration),
                            )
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

private val ADMINS = setOf("root", "admin")

private fun AbsUser?.may(right: (AbsUserPermissions) -> Boolean?): Boolean =
    this != null && (type in ADMINS || permissions?.let(right) == true)

private fun installId(context: Context): String {
    val prefs = context.getSharedPreferences("install", Context.MODE_PRIVATE)
    return prefs.getString("id", null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString("id", it).apply() }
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
