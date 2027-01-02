package com.jsquared.zaudio

import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import com.jsquared.zaudio.ui.screens.LatestEpisodesScreen
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jsquared.zaudio.data.auth.AuthState
import com.jsquared.zaudio.data.store.ThemeMode
import com.jsquared.zaudio.data.store.UiStyle
import com.jsquared.zaudio.playback.PlayerUiState
import com.jsquared.zaudio.ui.components.MiniPlayerBar
import com.jsquared.zaudio.ui.navigation.AppTab
import com.jsquared.zaudio.ui.navigation.Route
import com.jsquared.zaudio.ui.screens.AboutScreen
import com.jsquared.zaudio.ui.screens.AuthorDetailScreen
import com.jsquared.zaudio.ui.screens.AuthorsScreen
import com.jsquared.zaudio.ui.screens.CollectionDetailScreen
import com.jsquared.zaudio.ui.screens.CollectionsScreen
import com.jsquared.zaudio.ui.screens.DownloadsScreen
import com.jsquared.zaudio.ui.screens.HomeScreen
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import com.jsquared.zaudio.ui.components.ErrorBanner
import com.jsquared.zaudio.ui.screens.AccountsScreen
import com.jsquared.zaudio.ui.screens.UploadScreen
import com.jsquared.zaudio.ui.screens.needsSignIn
import com.jsquared.zaudio.ui.screens.AddToListSheet
import com.jsquared.zaudio.ui.screens.ItemDetailScreen
import com.jsquared.zaudio.ui.screens.item.ItemEditScreen
import com.jsquared.zaudio.ui.screens.assistant.AbsAssistantLibrary
import com.jsquared.zaudio.ui.screens.assistant.AssistantScreen
import com.jsquared.zaudio.ui.screens.assistant.AssistantServersScreen
import com.jsquared.zaudio.ui.screens.assistant.AssistantState
import com.jsquared.zaudio.ui.screens.LibraryScreen
import com.jsquared.zaudio.ui.screens.LoginScreen
import com.jsquared.zaudio.ui.screens.LogsScreen
import com.jsquared.zaudio.ui.screens.MoreScreen
import com.jsquared.zaudio.ui.screens.NowPlayingSheet
import com.jsquared.zaudio.ui.screens.PlaylistDetailScreen
import com.jsquared.zaudio.ui.screens.PlaylistsScreen
import com.jsquared.zaudio.ui.screens.SearchScreen
import com.jsquared.zaudio.ui.screens.SeriesDetailScreen
import com.jsquared.zaudio.ui.screens.SeriesScreen
import com.jsquared.zaudio.ui.screens.SettingsScreen
import com.jsquared.zaudio.ui.screens.StatsScreen
import com.jsquared.zaudio.ui.theme.AppUiStyle
import com.jsquared.zaudio.ui.theme.ZAudioTheme

private const val WIDE_LAYOUT_MIN_WIDTH_DP = 600

/**
 * Root composable. Theme from settings, sign-in gate, responsive chrome (bottom bar or rail),
 * and a hand-rolled back stack. The mini player stays above the bottom bar while something plays.
 */
@Composable
fun ZAudioApp(container: AppContainer) {
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val playerState by container.playerController.uiState.collectAsStateWithLifecycle()

    val darkTheme = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // The app's own theme can differ from the phone's, so the clock and icons follow the app.
    val window = LocalActivity.current?.window
    LaunchedEffect(window, darkTheme) {
        window?.let {
            WindowCompat.getInsetsController(it, it.decorView).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    ZAudioTheme(
        darkTheme = darkTheme,
        pureBlack = settings.pureBlack,
        dynamicColor = settings.dynamicColor,
        uiStyle = settings.uiStyle.toAppUiStyle(),
    ) {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, density.fontScale * settings.fontScale),
        ) {
            when (val state = authState) {
                AuthState.SignedOut -> LoginScreen(container)
                is AuthState.SignedIn -> SignedInShell(container, state, playerState)
            }
        }
    }
}

@Composable
private fun SignedInShell(
    container: AppContainer,
    signedIn: AuthState.SignedIn,
    playerState: PlayerUiState,
) {
    val accountId = signedIn.account.id
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle()
    val backStack = rememberSaveable(
        accountId,
        saver = Saver<SnapshotStateList<Route>, String>(
            save = { Route.save(it) },
            restore = { Route.restore(it).toMutableStateList() },
        ),
    ) { mutableStateListOf(Route.Home) }
    val saveableStateHolder = rememberSaveableStateHolder()
    // A closed screen starts fresh next time: no old search text, no old scroll place.
    val navigator = remember(backStack) { AppNavigator(backStack) { saveableStateHolder.removeState(it.key) } }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    val widthDp: Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val wide = widthDp >= WIDE_LAYOUT_MIN_WIDTH_DP.dp

    val showChrome = backStack.size == 1
    val selectedTab = Route.tabFor(backStack.first()) ?: AppTab.HOME

    // Fetch libraries and push offline sessions whenever a server account becomes active.
    LaunchedEffect(accountId) {
        container.refreshLibraries()
        container.flushUnsyncedSessions()
    }

    BackHandler(enabled = backStack.size > 1 || backStack.first() != Route.Home) {
        navigator.pop()
    }

    val authHeaders = remember(accountId) { container.authRepository.authHeaders() }

    // A screen reader sees only the player while it is open.
    Row(if (showNowPlaying) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
        if (showChrome && wide) {
            NavigationRail {
                AppTab.entries.forEach { tab ->
                    NavigationRailItem(
                        selected = tab == selectedTab,
                        onClick = { navigator.selectTab(tabRoute(tab)) },
                        icon = { Icon(tabIcon(tab), contentDescription = null) },
                        label = { TabLabel(tab.label) },
                    )
                }
            }
        }

        Scaffold(
            modifier = Modifier.weight(1f),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                Column {
                    if (playerState.itemId != null) {
                        // The bar sits above the nav bar, which already handles the system inset.
                        val insetModifier = if (showChrome && !wide) {
                            Modifier
                        } else {
                            Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                        }
                        MiniPlayerBar(
                            title = playerState.title,
                            subtitle = playerState.author,
                            coverUrl = playerState.coverUrl,
                            modifier = insetModifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            authHeaders = authHeaders,
                            skipBackSeconds = settings.skipBackSeconds,
                            isPlaying = playerState.isPlaying,
                            isBuffering = playerState.isBuffering,
                            progress = playerProgress(playerState),
                            onTogglePlayPause = { container.playerController.playPause() },
                            onSkipBack = { container.playerController.skipBack() },
                            onClick = { showNowPlaying = true },
                        )
                    }
                    if (showChrome && !wide) {
                        NavigationBar {
                            AppTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = tab == selectedTab,
                                    onClick = { navigator.selectTab(tabRoute(tab)) },
                                    icon = { Icon(tabIcon(tab), contentDescription = null) },
                                    label = { TabLabel(tab.label) },
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()) {
                val route = backStack.last()
                Column {
                    // Not a wall: downloaded books still play while the server wants a new sign-in.
                    if (signedIn.account.needsSignIn() && route != Route.Accounts) {
                        ErrorBanner(
                            message = "Your session on ${signedIn.account.name} ended.",
                            modifier = Modifier.statusBarsPadding().padding(12.dp),
                            onRetry = { navigator.push(Route.Accounts) },
                            retryLabel = "Sign in again",
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        saveableStateHolder.SaveableStateProvider(route.key) {
                            RouteContent(route, container, navigator, onOpenPlayer = { showNowPlaying = true })
                        }
                    }
                }
            }
        }
    }

    if (showNowPlaying) {
        NowPlayingSheet(
            container = container,
            onDismiss = { showNowPlaying = false },
            recapRunner = container.recapRunner,
        )
    }
}

/** One line at every text size: large text shrinks to fit instead of breaking the word. */
@Composable
private fun TabLabel(text: String) {
    val style = LocalTextStyle.current
    Text(
        text = text,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}

/** Maps every route to its screen. Screens receive plain callbacks, never the back stack. */
@Composable
private fun RouteContent(
    route: Route,
    container: AppContainer,
    navigator: AppNavigator,
    onOpenPlayer: () -> Unit,
) {
    val openItem: (String) -> Unit = { itemId -> navigator.push(Route.ItemDetail(itemId)) }
    val openSeries: (String, String) -> Unit = { id, name -> navigator.push(Route.SeriesDetail(id, name)) }
    val openAuthor: (String, String) -> Unit = { id, name -> navigator.push(Route.AuthorDetail(id, name)) }
    val openCollection: (String, String) -> Unit = { id, name -> navigator.push(Route.CollectionDetail(id, name)) }
    val openPlaylist: (String, String) -> Unit = { id, name -> navigator.push(Route.PlaylistDetail(id, name)) }
    val openSearch: () -> Unit = { navigator.push(Route.Search) }
    val back: () -> Unit = { navigator.pop() }

    var adding by rememberSaveable { mutableStateOf<Pair<String, String?>?>(null) }
    adding?.let { (itemId, episodeId) ->
        AddToListSheet(container, itemId, episodeId, onDismiss = { adding = null })
    }

    when (route) {
        Route.Home -> HomeScreen(
            container = container,
            onOpenItem = openItem,
            onOpenSeries = openSeries,
            onOpenSearch = openSearch,
            onOpenLibrary = { navigator.selectTab(Route.Library) },
            onOpenAuthor = openAuthor,
            onOpenLatestEpisodes = { navigator.push(Route.LatestEpisodes) },
        )
        Route.Library -> LibraryScreen(container = container, onOpenItem = openItem, onOpenSearch = openSearch)
        Route.Series -> SeriesScreen(container = container, onOpenSeries = openSeries)
        Route.Downloads -> DownloadsScreen(container = container, onOpenItem = openItem)
        Route.More -> MoreScreen(container = container, onNavigate = { navigator.push(it) })
        Route.Authors -> AuthorsScreen(container = container, onBack = back, onOpenAuthor = openAuthor)
        is Route.AuthorDetail -> AuthorDetailScreen(
            container = container,
            authorId = route.authorId,
            authorName = route.name,
            onBack = back,
            onOpenItem = openItem,
            onOpenSeries = openSeries,
        )
        is Route.SeriesDetail -> SeriesDetailScreen(
            container = container,
            seriesId = route.seriesId,
            seriesName = route.name,
            onBack = back,
            onOpenItem = openItem,
        )
        Route.Collections -> CollectionsScreen(container = container, onBack = back, onOpenCollection = openCollection)
        is Route.CollectionDetail -> CollectionDetailScreen(
            container = container,
            collectionId = route.collectionId,
            collectionName = route.name,
            onBack = back,
            onOpenItem = openItem,
        )
        Route.Playlists -> PlaylistsScreen(container = container, onBack = back, onOpenPlaylist = openPlaylist)
        is Route.PlaylistDetail -> PlaylistDetailScreen(
            container = container,
            playlistId = route.playlistId,
            playlistName = route.name,
            onBack = back,
            onOpenItem = openItem,
        )
        Route.Search -> SearchScreen(
            container = container,
            onOpenItem = openItem,
            onOpenSeries = openSeries,
            onOpenAuthor = openAuthor,
            onBack = back,
            onOpenFilter = { group, value -> navigator.push(Route.FilteredLibrary(group, value)) },
        )
        is Route.ItemDetail -> ItemDetailScreen(
            container = container,
            itemId = route.itemId,
            onBack = back,
            onOpenSeries = openSeries,
            onOpenAuthor = openAuthor,
            onOpenPlayer = onOpenPlayer,
            onOpenEdit = { navigator.push(Route.EditItem(it)) },
            onAddToList = { itemId, episodeId -> adding = itemId to episodeId },
        )
        is Route.EditItem -> ItemEditScreen(
            container = container,
            itemId = route.itemId,
            // Titles and covers may have changed in every list that is kept.
            onBack = {
                container.screens.clear()
                navigator.pop()
            },
            onRemoved = {
                container.screens.clear()
                navigator.forgetItem(route.itemId)
            },
        )
        Route.Assistant -> AssistantRoute(container, back, openItem) { navigator.push(Route.AssistantServers) }
        Route.AssistantServers -> AssistantServersScreen(container.assistantSettings, container.phoneModel, back)
        Route.LatestEpisodes -> LatestEpisodesScreen(container = container, onOpenItem = openItem, onBack = back)
        is Route.FilteredLibrary -> LibraryScreen(
            container = container,
            onOpenItem = openItem,
            onOpenSearch = openSearch,
            onBack = back,
            initialFilterGroup = route.group,
            initialFilterValue = route.value,
        )
        Route.Accounts -> AccountsScreen(container = container, onBack = back, onAddAccount = { navigator.push(Route.Servers) })
        Route.Upload -> UploadScreen(container = container, onBack = back)
        Route.Stats -> StatsScreen(container = container, onBack = back)
        Route.Servers -> LoginScreen(container = container, onBack = back)
        Route.Settings -> SettingsScreen(container = container, onBack = back)
        Route.Logs -> LogsScreen(container = container, onBack = back)
        Route.About -> AboutScreen(container = container, onBack = back)
    }
}

@Composable
private fun AssistantRoute(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenServers: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = remember(container) {
        AssistantState(
            library = AbsAssistantLibrary(
                api = { container.apiClient() },
                baseUrl = { container.authRepository.activeBaseUrl().orEmpty() },
                libraryId = { container.activeLibraryId() },
            ),
            reader = { container.aiReader() },
            zmedia = { container.zMedia() },
            canEdit = container.canUpdate(),
            scope = scope,
        )
    }
    AssistantScreen(state, container.authRepository.authHeaders(), onBack, onOpenItem, onOpenServers)
}

/**
 * Hand-rolled back stack. The root is always a tab route; the bottom bar shows only at the root.
 */
private class AppNavigator(
    private val stack: SnapshotStateList<Route>,
    private val onClosed: (Route) -> Unit,
) {
    fun push(route: Route) {
        if (stack.last() != route) stack.add(route)
    }

    fun pop() {
        when {
            stack.size > 1 -> {
                val closed = stack.removeAt(stack.lastIndex)
                if (closed !in stack) onClosed(closed)
            }
            stack.first() != Route.Home -> {
                stack.clear()
                stack.add(Route.Home)
            }
        }
    }

    /** Leaves every screen of an item that is no longer in the library. */
    fun forgetItem(itemId: String) {
        stack.removeAll { it == Route.ItemDetail(itemId) || it == Route.EditItem(itemId) }
        if (stack.isEmpty()) stack.add(Route.Home)
    }

    fun selectTab(route: Route) {
        stack.clear()
        stack.add(route)
    }
}

private fun playerProgress(state: PlayerUiState): Float =
    if (state.durationMs > 0L) (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f) else 0f

private fun UiStyle.toAppUiStyle(): AppUiStyle =
    when (this) {
        UiStyle.MATERIAL -> AppUiStyle.MATERIAL
        UiStyle.LIQUID_GLASS -> AppUiStyle.LIQUID_GLASS
    }

private fun tabRoute(tab: AppTab): Route =
    when (tab) {
        AppTab.HOME -> Route.Home
        AppTab.LIBRARY -> Route.Library
        AppTab.SERIES -> Route.Series
        AppTab.DOWNLOADS -> Route.Downloads
        AppTab.MORE -> Route.More
    }

private fun tabIcon(tab: AppTab) =
    when (tab) {
        AppTab.HOME -> Icons.Filled.Home
        AppTab.LIBRARY -> Icons.Rounded.LibraryBooks
        AppTab.SERIES -> Icons.Rounded.Book
        AppTab.DOWNLOADS -> Icons.Rounded.Download
        AppTab.MORE -> Icons.Filled.MoreVert
    }
