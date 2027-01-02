package com.jsquared.zaudio

import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.jsquared.zaudio.ui.ScreenMemory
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
import com.jsquared.zaudio.data.api.AbsLibrary
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.auth.AuthRepository
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.download.DownloadManager
import com.jsquared.zaudio.data.store.LocalCacheStore
import com.jsquared.zaudio.data.store.SettingsStore
import com.jsquared.zaudio.platform.diagnostics.Diagnostics
import com.jsquared.zaudio.playback.AbsPlaybackBridge
import com.jsquared.zaudio.playback.PlaybackService
import com.jsquared.zaudio.playback.PlayerController
import com.jsquared.zaudio.security.SecretStore
import com.jsquared.zaudio.widget.WidgetUpdater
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
    val authRepository = AuthRepository(secretStore, AbsApiClient())
    val downloadManager: DownloadManager = DownloadManager(
        context = appContext,
        settingsStore = settingsStore,
        scope = scope,
        headerProvider = { authRepository.authHeaders() },
        clientProvider = { okHttpClient },
        baseUrlProvider = { authRepository.activeAccount()?.baseUrl },
        accountIdProvider = { authRepository.activeAccount()?.id },
        libraryIdProvider = { activeLibraryId() },
        isPlaying = { itemId, episodeId ->
            val s = playerController.uiState.value
            s.itemId == itemId && s.episodeId == episodeId && s.isPlaying
        },
        refreshAuth = { authRepository.refreshActiveToken() },
        trustAllCertsProvider = { authRepository.activeAccount()?.trustAllCerts ?: false },
    )

    private val playbackBridge = AbsPlaybackBridge(
        appContext = appContext,
        authRepository = authRepository,
        settingsStore = settingsStore,
        cacheStore = cacheStore,
        downloadManager = downloadManager,
        apiClientProvider = { apiClient() },
    )
    val playerController: PlayerController = PlayerController(playbackBridge, appContext)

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

    /** What the screens have loaded, so going back does not load it again. */
    val screens = ScreenMemory()

    init {
        AbsApiClient.deviceId = installId(appContext)
        authRepository.load()
        WidgetUpdater(appContext, playerController.uiState, scope).start()
        PlaybackService.bridge = playbackBridge
        PlaybackService.browserDelegate = playbackBridge
        scope.launch {
            var previous: String? = null
            authRepository.authState
                .map { (it as? AuthState.SignedIn)?.account?.id }
                .distinctUntilChanged()
                .collect { account ->
                    _libraries.value = emptyList()
                    _user.value = null
                    withContext(Dispatchers.Main) { screens.clear() }
                    if (previous != null) playerController.closeBook()
                    downloadManager.onAccountChanged()
                    if (account != null) {
                        refreshUser()
                    } else if (previous != null) {
                        WidgetUpdater.clear(appContext)
                    }
                    previous = account
                }
        }
    }

    fun apiClient(): AbsApiClient {
        val account = authRepository.activeAccount()
        return AbsApiClient(
            baseUrl = account?.baseUrl,
            // Tied to this account: after a switch, its requests never carry another account's sign-in.
            authHeadersProvider = { account?.let { authRepository.authHeaders(it.id) }.orEmpty() },
            trustAllCerts = account?.trustAllCerts ?: false,
            onUnauthorized = { account?.let { authRepository.refreshToken(it.id) } ?: false },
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
        val changed = activeLibraryId() != libraryId
        authRepository.setActiveLibrary(libraryId)
        settingsStore.update {
            // An author or genre of one library means nothing in another. Progress does.
            val dropFilter = changed && it.libraryFilterGroup != "progress"
            it.copy(
                activeLibraryId = libraryId,
                libraryFilterGroup = if (dropFilter) "all" else it.libraryFilterGroup,
                libraryFilterValue = if (dropFilter) "" else it.libraryFilterValue,
            )
        }
    }

    /** Switches the server account. What plays is closed first, so its place reaches its own server. */
    fun switchAccount(accountId: String) = leaveAccount { authRepository.switchAccount(accountId) }

    fun removeAccount(accountId: String) {
        if (authRepository.activeAccount()?.id != accountId) return authRepository.removeAccount(accountId)
        leaveAccount { authRepository.removeAccount(accountId) }
    }

    private fun leaveAccount(change: () -> Unit) {
        scope.launch {
            // A server that does not answer may not hold this up: the place is saved on the phone first.
            withTimeoutOrNull(3_000L) { playerController.closeBook() }
            change()
        }
    }

    suspend fun flushUnsyncedSessions(): Int = flushMutex.withLock {
        playbackBridge.flushPendingEvents()
    }

    fun enqueueItemDownload(item: AbsLibraryItem, episodeId: String? = null) {
        val itemId = item.id ?: return
        scope.launch {
            attempt("Download") {
                downloadManager.enqueueItemDownload(itemId, episodeId)
            }
        }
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
