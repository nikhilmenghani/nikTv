package com.nikhil.niktv.discovery
import androidx.compose.ui.layout.onSizeChanged

import com.nikhil.niktv.ui.*

import com.nikhil.niktv.discovery.components.*

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.R
import com.nikhil.niktv.data.TrendingMovie
import com.nikhil.niktv.data.TrendingSeries
import com.nikhil.niktv.data.TmdbMovie
import com.nikhil.niktv.data.artworkRequest
import com.nikhil.niktv.data.cast4kLegacyDeviceIdentity
import com.nikhil.niktv.model.*
import com.nikhil.niktv.discovery.DiscoveryPhoneBottomNavigation
import com.nikhil.niktv.discovery.DiscoveryPhoneDestination
import com.nikhil.niktv.update.AppUpdates
import com.nikhil.niktv.update.UpdateDownloadState
import com.nikhil.niktv.update.UpdateInfo
import com.nikhil.niktv.update.DownloadedApkCleanup
import com.nikhil.niktv.update.formatDownloadBytes
import com.nikhil.niktv.data.OfflineMediaDownloads
import com.nikhil.niktv.data.RecordedLiveTvMedia
import com.nikhil.niktv.data.OfflineDownloadStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull


@Composable
internal fun DiscoveryScreenHost(
    state: NikTvState,
    selectType: (CatalogType) -> Unit,
    selectCategory: (Category) -> Unit,
    play: (MediaItem) -> Unit,
    openTrendingMovie: (TrendingMovie) -> Unit,
    selectTmdbMovieMatch: (MediaItem) -> Unit,
    closeTmdbMovieMatches: () -> Unit,
    openTrendingSeries: (TrendingSeries) -> Unit,
    selectTmdbSeriesMatch: (MediaItem) -> Unit,
    closeTmdbSeriesMatches: () -> Unit,
    closeSeries: () -> Unit,
    refreshCatalog: () -> Unit,
    openFavorites: () -> Unit,
    closeFavorites: () -> Unit,
    openHome: () -> Unit,
    openRecent: (RecentItem) -> Unit,
    openSeriesFromHome: (MediaItem) -> Unit,
    removeRecent: (RecentItem) -> Unit,
    dismissRecommendation: (com.nikhil.niktv.data.HistoryRecommendationRow) -> Unit,
    dismissWatchedEpisode: (WatchedSeries, MediaItem) -> Unit,
    markEpisodeWatched: (WatchedSeries, MediaItem) -> Unit,
    clearRecent: (FavoriteKind) -> Unit,
    openFavorite: (FavoriteItem) -> Unit,
    toggleFavorite: (MediaItem) -> Unit,
    toggleFavoriteEntry: (FavoriteItem) -> Unit,
    openSettings: () -> Unit,
    closeSettings: () -> Unit,
    reauthenticate: () -> Unit,
    editProfile: () -> Unit,
    logout: () -> Unit,
    setCacheIntervalMinutes: (Int) -> Unit,
    setInitialCatalogItems: (Int) -> Unit,
    setPlayerControlsTimeoutSeconds: (Int) -> Unit,
    setKeepAwakeOnlyDuringPlayback: (Boolean) -> Unit,
    setAutomaticReauthentication: (Boolean) -> Unit,
    setPlaybackEngine: (PlaybackEngine) -> Unit,
    setSeriesStartSeason: (SeriesStartSeason) -> Unit,
    loadSeriesSeason: (Int) -> Unit,
    setUseTmdbEpisodeMetadata: (Boolean) -> Unit,
    refreshTmdbEpisodeCache: () -> Unit,
    refreshEpisodeTmdb: (MediaItem) -> Unit = {},
    visibleEpisodeMetadata: (List<MediaItem>) -> Unit = {},
    dismissEpisodeTmdbRefresh: () -> Unit = {},
    downloadForOffline: (MediaItem, CatalogType, MediaItem?) -> Unit,
    removeOfflineDownload: (MediaItem, CatalogType) -> Unit,
    removeOfflineEntry: (OfflineMediaDownload) -> Unit,
    removeAllOfflineDownloads: () -> Unit,
    toggleSeriesWatch: () -> Unit,
    openWatchedEpisode: (WatchedSeries, MediaItem) -> Unit,
    setBrowseLayout: (BrowseLayout) -> Unit,
    openSearch: () -> Unit,
    closeSearch: () -> Unit,
    setSearchType: (SearchContentType) -> Unit,
    setSearchQuery: (String) -> Unit,
    search: (Boolean) -> Unit,
    useRecentSearch: (RecentSearch) -> Unit,
    deleteRecentSearch: (RecentSearch) -> Unit,
    openSearchResult: (MediaItem) -> Unit,
    loadMoreSearch: () -> Unit,
    loadMoreCatalog: () -> Unit,
    loadMoreEpisodes: () -> Unit,
    setSearchCategory: (String) -> Unit,
    addProfile: () -> Unit,
    exportBackup: (android.net.Uri) -> Unit,
    importBackup: (android.net.Uri) -> Unit,
    importBackupContent: (String) -> Unit,
    openProfileSwitcher: () -> Unit,
    switchProfile: (PortalProfile) -> Unit,
    removeProfile: (PortalProfile) -> Unit,
    setPreconfiguredProfileEnabled: (PortalProfile, Boolean) -> Unit,
    openCategoryManager: (CatalogType) -> Unit,
    removeCategoryFilter: (CatalogType, String) -> Unit,
    setTmdbSections: (DashboardSurface, List<TmdbHomeSection>) -> Unit,
    resetScreenConfiguration: (DashboardSurface) -> Unit,
    openModernTmdbSection: (TmdbHomeSection) -> Unit,
    openModernIptvCategory: (Category) -> Unit,
    closeModernSection: () -> Unit,
    loadMoreModernTmdbSection: () -> Unit,
    enrichFocusedCatalogMetadata: suspend (MediaItem, CatalogType) -> Unit,
    enrichVisibleLiveGuides: (List<MediaItem>) -> Unit,
    refreshLiveProgramme: (MediaItem) -> Unit,
    refreshTmdbMatches: (Int, CatalogType) -> Unit,
    findChannelsInCategory: (String) -> Unit,
    cancelCategoryFind: () -> Unit,
    openOfflineDownloads: () -> Unit,
    closeOfflineDownloads: () -> Unit,
    playOfflineDownload: (OfflineMediaDownload) -> Unit,
    playRecording: (RecordedLiveTvMedia) -> Unit,
    playInContext: ((MediaItem, List<MediaItem>, com.nikhil.niktv.model.PlaybackQueueFilter) -> Unit)? = null,
    playProviderMovie: () -> Unit,
    closeProviderMovie: () -> Unit,
    openGlobalSearch: (() -> Unit)? = null,
    goToSeriesEpisode: ((Int?) -> Unit)? = null,
    cancelEpisodeDestination: () -> Unit = {},
    cancelSearch: () -> Unit = {},
    playEasyTitle: (MediaItem) -> Unit = play,
    openEasyFavorite: (FavoriteItem) -> Unit = openFavorite,
    openEasySearchResult: (MediaItem) -> Unit = openSearchResult,
    configureTmdbBrowse: (TmdbBrowseOptions) -> Unit = {},
    searchEditingChanged: (Boolean) -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val activity = context.findHostActivity()
    val isTv = context.isTvLikeDevice(configuration)
    val phoneExperience = com.nikhil.niktv.discovery.usesDiscoveryPhoneLayout(configuration, isTv)
    val liveState = state
    val modernMenuSearch = com.nikhil.niktv.ui.SearchLayoutPreferences.rememberModern()
    val retainSearch = modernMenuSearch && !phoneExperience && LocalViewerLayout.current != com.nikhil.niktv.data.ViewerLayout.EASY &&
        usesDiscoverySearchShell(liveState.searchOpen, liveState.settingsOpen, liveState.offlineDownloadsOpen,
            liveState.movieMatchSelection != null || liveState.seriesMatchSelection != null)
    val sceneSnapshot = remember(liveState.savedProfile?.cacheKey()) { SearchSceneSnapshot(liveState.copy(searchOpen = false)) }
    if (!liveState.searchOpen) sceneSnapshot.state = liveState
    // Keep the actual browse route and its data stable while Search owns live query state.
    val state = if (retainSearch) sceneSnapshot.state else liveState

    var phoneDetailOpen by remember(state.savedProfile?.cacheKey()) { mutableStateOf(false) }
    val phoneExit = usesDiscoveryPhoneLayout(configuration.smallestScreenWidthDp, isTv)
    var exitConfirmationOpen by rememberSaveable(phoneExit) { mutableStateOf(false) }
    val exitFocusRequester = remember { FocusRequester() }
    val modernSectionOpen =
        (state.modernTmdbSection != null || state.modernIptvCategory != null)
    val openTrial = com.nikhil.niktv.discovery.LocalOpenDiscovery.current
    val openHomeExperiment = com.nikhil.niktv.discovery.LocalOpenDiscoveryExperiment.current
    val openPreviousHome = com.nikhil.niktv.discovery.LocalOpenPreviousHome.current
    val openPreviousDiscovery = com.nikhil.niktv.discovery.LocalOpenPreviousDiscovery.current
    val playTrialEpisode = com.nikhil.niktv.discovery.LocalPlayDiscoveryEpisode.current
    val openProviders = com.nikhil.niktv.discovery.LocalOpenWatchProviders.current
    val providersVisible = state.watchProvidersOpen && state.homeOpen && !state.settingsOpen && !state.searchOpen &&
        !state.favoritesOpen && !state.offlineDownloadsOpen && state.selectedSeries == null &&
        state.movieMatchSelection == null && state.seriesMatchSelection == null && !modernSectionOpen
    val previewVisible = !providersVisible && state.discoverySurface != null && !state.settingsOpen && !state.searchOpen &&
        !state.favoritesOpen && !state.offlineDownloadsOpen && state.selectedSeries == null &&
        state.movieMatchSelection == null && state.seriesMatchSelection == null && !modernSectionOpen
    val easyLayout = LocalViewerLayout.current == com.nikhil.niktv.data.ViewerLayout.EASY
    val easyMobileNavigation = phoneExit
    val easyHome = easyLayout && previewVisible && state.discoverySurface == DashboardSurface.HOME
    var easyHomeReturn by rememberSaveable(LocalViewingOwner.current, state.savedProfile?.cacheKey()) {
        mutableStateOf(if (easyMobileNavigation) EasyHomeAction.HOME else EasyHomeAction.LIVE)
    }
    var easyActivityReturn by rememberSaveable(LocalViewingOwner.current, state.savedProfile?.cacheKey()) {
        mutableStateOf<String?>(null)
    }
    var easyHomeCollection by rememberSaveable(LocalViewingOwner.current, state.savedProfile?.cacheKey()) {
        mutableStateOf<EasyHomeSection?>(null)
    }
    fun landingHome() {
        if (easyHomeCollection != null) {
            easyHomeCollection = null
            easyActivityReturn = null
            easyHomeReturn = if (easyMobileNavigation) EasyHomeAction.HOME else EasyHomeAction.LIVE
        }
        openTrial(DashboardSurface.HOME)
    }
    LaunchedEffect(state.blockedTabs, state.discoverySurface, state.favoritesOpen, state.selectedType, previewVisible, state.settingsOpen) {
        val denied = state.blockedTabs
        if (denied.isEmpty() || state.settingsOpen || state.searchOpen || state.favoritesOpen ||
            state.offlineDownloadsOpen || state.nowPlaying != null) return@LaunchedEffect
        val current = state.discoverySurface?.let { when (it) {
            DashboardSurface.HOME -> "Home"
            DashboardSurface.MOVIES -> "Movies"
            DashboardSurface.SERIES -> "Series"
            DashboardSurface.LIVE_TV -> "Live TV"
        } } ?: state.selectedType.title
        if (current in denied) when {
            "Home" !in denied -> openTrial(DashboardSurface.HOME)
            "Movies" !in denied -> openTrial(DashboardSurface.MOVIES)
            "Series" !in denied -> openTrial(DashboardSurface.SERIES)
            "Live TV" !in denied -> selectType(CatalogType.LIVE_TV)
            "My List" !in denied -> openFavorites()
        }
    }
    fun closeEasyHomeCollection() {
        easyActivityReturn = easyHomeCollection?.viewAllKey()
        easyHomeCollection = null
    }
    var downloadsFromMyList by rememberSaveable(LocalViewingOwner.current, state.savedProfile?.cacheKey()) {
        mutableStateOf(false)
    }
    fun returnFromDownloads() {
        downloadsFromMyList = false
        openFavorites()
    }
    fun openDownloadsPane() {
        downloadsFromMyList = state.favoritesOpen
        openOfflineDownloads()
    }
    val previewProviderCategory = state.discoverySurface != null && state.modernIptvCategory?.type in setOf(CatalogType.MOVIES, CatalogType.SERIES) &&
        state.selectedSeries == null && !state.settingsOpen && !state.searchOpen && !state.favoritesOpen && !state.offlineDownloadsOpen
    val discoveryMatches = state.movieMatchSelection != null || state.seriesMatchSelection != null
    val easyPage = easyLayout && !state.settingsOpen && !discoveryMatches && !providersVisible && state.modernTmdbSection == null
    val easyCatalogType = when {
        !easyPage -> null
        state.discoverySurface == DashboardSurface.MOVIES -> CatalogType.MOVIES
        state.discoverySurface == DashboardSurface.SERIES -> CatalogType.SERIES
        !state.homeOpen && state.selectedType == CatalogType.LIVE_TV -> CatalogType.LIVE_TV
        else -> null
    }
    val easyCategoryRoot = easyCatalogType != null && !modernSectionOpen && !state.searchOpen &&
        !state.favoritesOpen && !state.offlineDownloadsOpen && state.selectedSeries == null
    val easyNavigationRequesters = remember { EasyHomeAction.entries.associateWith { FocusRequester() } }
    fun selectEasyAction(action: EasyHomeAction) {
        easyHomeReturn = action
        easyActivityReturn = null
        if (action != EasyHomeAction.PROFILES && action != EasyHomeAction.SETTINGS) easyHomeCollection = null
        when (action) {
            EasyHomeAction.HOME -> landingHome()
            EasyHomeAction.LIVE -> selectType(CatalogType.LIVE_TV)
            EasyHomeAction.MOVIES -> openTrial(DashboardSurface.MOVIES)
            EasyHomeAction.SERIES -> openTrial(DashboardSurface.SERIES)
            EasyHomeAction.SEARCH -> (openGlobalSearch ?: openSearch)()
            EasyHomeAction.SAVED -> openFavorites()
            EasyHomeAction.RESUME -> Unit
            EasyHomeAction.PROFILES -> openProfileSwitcher()
            EasyHomeAction.SETTINGS -> openSettings()
        }
    }
    // Landscape uses the tablet content layout, but remains a phone for its navigation dock.
    val easyNavigation = if (easyLayout && easyMobileNavigation && !state.settingsOpen && !providersVisible &&
        !discoveryMatches && !state.offlineDownloadsOpen && state.selectedSeries == null) {
        val selected = when {
            state.searchOpen -> EasyHomeAction.SEARCH
            easyHome -> EasyHomeAction.HOME
            state.favoritesOpen -> EasyHomeAction.SAVED
            easyCatalogType == CatalogType.LIVE_TV -> EasyHomeAction.LIVE
            easyCatalogType == CatalogType.MOVIES -> EasyHomeAction.MOVIES
            easyCatalogType == CatalogType.SERIES -> EasyHomeAction.SERIES
            else -> null
        }
        EasyNavigation(selected, easyNavigationRequesters, ::selectEasyAction)
    } else null
    fun closeMatches() { if (state.movieMatchSelection != null) closeTmdbMovieMatches() else closeTmdbSeriesMatches() }
    val discoverySearch = com.nikhil.niktv.discovery.usesDiscoverySearchShell(
        state.searchOpen, state.settingsOpen, state.offlineDownloadsOpen,
        state.movieMatchSelection != null || state.seriesMatchSelection != null)
    val discoveryLibrary = com.nikhil.niktv.discovery.discoveryLibraryDestination(
        state.homeOpen && state.modernIptvCategory?.type != CatalogType.LIVE_TV, state.selectedType, state.favoritesOpen,
        state.settingsOpen || state.searchOpen || state.offlineDownloadsOpen || state.movieMatchSelection != null || state.seriesMatchSelection != null,
        state.selectedSeries != null && !state.favoritesOpen,
        discoveryPageVisible = providersVisible || previewVisible || previewProviderCategory)
    // Keep established Live TV browsing on every device, within modern chrome.
    val useEstablishedLibrary = com.nikhil.niktv.discovery.useEstablishedLibraryBrowser(discoveryLibrary, phoneExperience)
    var libraryMenuEpoch by rememberSaveable { mutableLongStateOf(0L) }
    var libraryBrowseAll by remember(state.savedProfile?.cacheKey(), state.favoritesOpen, state.discoverySurface) { mutableStateOf(false) }
    var libraryKind by remember { mutableStateOf<FavoriteKind?>(null) }
    var libraryPresentation by remember { mutableStateOf<com.nikhil.niktv.discovery.DiscoveryCard?>(null) }
    val navigateDiscovery: (String) -> Unit = { label -> when (label) {
        "Providers" -> openProviders()
        "Home" -> openTrial(DashboardSurface.HOME)
        "Home 2" -> openHomeExperiment()
        "Previous Home" -> openPreviousHome()
        "Previous Movies" -> openPreviousDiscovery(DashboardSurface.MOVIES)
        "Previous Series" -> openPreviousDiscovery(DashboardSurface.SERIES)
        "Movies" -> openTrial(DashboardSurface.MOVIES)
        "Series" -> openTrial(DashboardSurface.SERIES)
        "Live TV" -> { libraryMenuEpoch++; if (!state.searchOpen && libraryBrowseAll && !state.favoritesOpen) libraryBrowseAll = false else if (state.searchOpen || state.homeOpen || state.favoritesOpen || state.selectedType != CatalogType.LIVE_TV || modernSectionOpen) selectType(CatalogType.LIVE_TV) }
        "My List" -> { libraryMenuEpoch++; if (!state.searchOpen && libraryBrowseAll && state.favoritesOpen) libraryBrowseAll = false else if (state.searchOpen || !state.favoritesOpen) openFavorites() }
        "Search" -> if (state.searchOpen) closeSearch() else (openGlobalSearch ?: openSearch)()
        "Settings" -> openSettings()
        "Offline" -> openDownloadsPane()
        "Profile" -> openProfileSwitcher()
    } }



    // One owner follows MainContent's visible-screen precedence. Editors and
    // dialogs composed below keep their own Back override before this handler.
    val backAction = catalogBackAction(
        movieMatchesOpen = state.movieMatchSelection != null,
        seriesMatchesOpen = state.seriesMatchSelection != null,
        downloadsOpen = state.offlineDownloadsOpen,
        settingsOpen = state.settingsOpen,
        searchOpen = state.searchOpen,
        favoritesOpen = state.favoritesOpen,
        seriesOpen = state.selectedSeries != null,
        modernSectionOpen = modernSectionOpen,
        homeOpen = state.homeOpen
    )
    // Both system gestures and navigation buttons reach this same Home action.
    var lastHomeBack by remember(state.savedProfile?.cacheKey(), state.discoverySurface, backAction,
        easyHomeCollection, phoneDetailOpen, providersVisible, phoneExit) { mutableStateOf<Long?>(null) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
        lastHomeBack = null
    }
    fun requestHomeExit() {
        val now = android.os.SystemClock.elapsedRealtime()
        when (homeExit(phoneExit, lastHomeBack, now)) {
            HomeExit.CONFIRM -> exitConfirmationOpen = true
            HomeExit.EXIT -> {
                lastHomeBack = null
                activity?.finishAffinity()
            }
            HomeExit.HINT -> {
                lastHomeBack = now
                android.widget.Toast.makeText(context, "Press Back again to exit", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    BackHandler(enabled = !exitConfirmationOpen && (!previewVisible || easyHome || easyCategoryRoot) && !providersVisible) {
        if (easyHome && easyHomeCollection != null) closeEasyHomeCollection()
        else if (easyHome) requestHomeExit()
        // A fast Back can arrive between tapping Downloads and its first rendered frame.
        else if (downloadsFromMyList && backAction == CatalogBackAction.CLOSE_FAVORITES) returnFromDownloads()
        else if (easyCategoryRoot || (easyPage && backAction == CatalogBackAction.CLOSE_FAVORITES)) landingHome()
        else if (downloadsFromMyList && backAction == CatalogBackAction.CLOSE_DOWNLOADS) returnFromDownloads()
        else if (libraryBrowseAll && discoveryLibrary != null && !modernSectionOpen) libraryBrowseAll = false else when (backAction) {
            CatalogBackAction.CLOSE_MOVIE_MATCHES -> closeTmdbMovieMatches()
            CatalogBackAction.CLOSE_SERIES_MATCHES -> closeTmdbSeriesMatches()
            CatalogBackAction.CLOSE_DOWNLOADS -> closeOfflineDownloads()
            CatalogBackAction.CLOSE_SETTINGS -> closeSettings()
            CatalogBackAction.CLOSE_SEARCH -> closeSearch()
            CatalogBackAction.CLOSE_FAVORITES -> closeFavorites()
            CatalogBackAction.CLOSE_SERIES -> closeSeries()
            CatalogBackAction.CLOSE_MODERN_SECTION -> closeModernSection()
            CatalogBackAction.OPEN_HOME -> landingHome()
            CatalogBackAction.SHOW_EXIT_CONFIRMATION -> requestHomeExit()
        }
    }


    // Keep browse state when details/settings replace MainContent. Modern
    // destinations have their own nested keys; category selection must not
    // discard the Home hub's saved viewport.
    val browseStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val browseStateKey = "modern"

    // Determine the current content to show in the main pane
    @Composable
    fun MainContent(modifier: Modifier = Modifier, searchUnderlay: Boolean = false, contentState: NikTvState = state) {
        val state = contentState
        Box(modifier) {
            when {
                state.offlineDownloadsOpen -> {
                    OfflineDownloadsScreen(
                        state = state,
                        play = playOfflineDownload,
                        playRecording = playRecording,
                        remove = removeOfflineEntry,
                        close = if (downloadsFromMyList) ::returnFromDownloads else closeOfflineDownloads
                    )
                }
                state.settingsOpen -> ModernSettingsScreen(
                    state = state,
                    closeSettings = closeSettings,
                    reauthenticate = reauthenticate,
                    editProfile = editProfile,
                    addProfile = addProfile,
                    exportBackup = exportBackup,
                    importBackup = importBackup,
                    importBackupContent = importBackupContent,
                    switchProfile = switchProfile,
                    removeProfile = removeProfile,
                    setPreconfiguredProfileEnabled = setPreconfiguredProfileEnabled,
                    logout = logout,
                    setCacheIntervalMinutes = setCacheIntervalMinutes,
                    setInitialCatalogItems = setInitialCatalogItems,
                    setPlayerControlsTimeoutSeconds = setPlayerControlsTimeoutSeconds,
                    setKeepAwakeOnlyDuringPlayback = setKeepAwakeOnlyDuringPlayback,
                    setAutomaticReauthentication = setAutomaticReauthentication,
                    setPlaybackEngine = setPlaybackEngine,
                    setSeriesStartSeason = setSeriesStartSeason,
                    setBrowseLayout = setBrowseLayout,
                    openCategoryManager = openCategoryManager
                )
                state.searchOpen && !searchUnderlay -> DiscoverySearchContent(
                    editingChanged = searchEditingChanged,
                    state = state,
                    close = closeSearch,
                    setType = setSearchType,
                    setCategory = setSearchCategory,
                    setQuery = setSearchQuery,
                    search = search,
                    cancelSearch = cancelSearch,
                    useRecent = useRecentSearch,
                    deleteRecent = deleteRecentSearch,
                    openResult = openSearchResult,
                    loadMore = loadMoreSearch,
                    toggleFavorite = toggleFavoriteEntry,
                    headerFocusRequester = com.nikhil.niktv.discovery.LocalDiscoverySearchHeaderFocus.current,
                    queryFocusRequester = com.nikhil.niktv.discovery.LocalDiscoverySearchQueryFocus.current,
                    headerHasFocus = com.nikhil.niktv.discovery.LocalDiscoverySearchHeaderFocused.current
                )
                state.favoritesOpen -> StableTileFocusViewport { DiscoveryFavoritesContent(
                    state = if (libraryBrowseAll && libraryKind != null) state.copy(favorites = state.favorites.filter { it.kind == libraryKind }) else state,
                    openFavorite = openFavorite,
                    toggleFavorite = toggleFavoriteEntry,
                    heroPresentation = { libraryPresentation = it },
                    refreshLiveProgramme = refreshLiveProgramme
                ) }
                state.selectedSeries != null -> StableTileFocusViewport { DiscoverySeriesContent(
                    state = state,
                    play = play,
                    closeSeries = closeSeries,
                    toggleFavorite = toggleFavorite,
                    toggleSeriesWatch = toggleSeriesWatch,
                    loadSeriesSeason = loadSeriesSeason,
                    setUseTmdbEpisodeMetadata = setUseTmdbEpisodeMetadata,
                    refreshTmdbEpisodeCache = refreshTmdbEpisodeCache,
                    refreshEpisodeTmdb = refreshEpisodeTmdb,
                    visibleEpisodeMetadata = visibleEpisodeMetadata,
                    dismissEpisodeTmdbRefresh = dismissEpisodeTmdbRefresh,
                    downloadForOffline = downloadForOffline,
                    removeOfflineDownload = removeOfflineDownload,
                    openSearch = openSearch,
                    openSettings = openSettings,
                    refreshCatalog = refreshCatalog,
                    loadMoreEpisodes = loadMoreEpisodes,
                    goToEpisode = goToSeriesEpisode,
                    cancelEpisodeDestination = cancelEpisodeDestination,
                    openTmdbMovie = openTrendingMovie, openTmdbSeries = openTrendingSeries
                ) }
                providersVisible -> browseStateHolder.SaveableStateProvider("watch-providers:${state.savedProfile?.cacheKey()}") { com.nikhil.niktv.discovery.WatchProvidersScreen(state,
                    back = { openTrial(DashboardSurface.HOME) }, select = openTrial, navigate = navigateDiscovery,
                    playCard = { card -> if (card.series) openTrendingSeries(com.nikhil.niktv.data.TrendingSeries(card.show()))
                        else openTrendingMovie(com.nikhil.niktv.data.TrendingMovie(card.movie())) },
                    detailVisibilityChanged = { phoneDetailOpen = it }) }
                (previewVisible || searchUnderlay && state.discoverySurface != null) -> browseStateHolder.SaveableStateProvider("discovery2:${state.savedProfile?.cacheKey()}:${state.discoverySurface}:${state.discoveryExperiment}") {
                    CompositionLocalProvider(LocalDiscoveryExperiment provides state.discoveryExperiment) {
                    com.nikhil.niktv.discovery.DiscoveryPreviewScreen(
                    app = if (searchUnderlay) state.copy(searchOpen = false) else state, surface = requireNotNull(state.discoverySurface), selectSurface = openTrial,
                    exit = {
                        if (state.discoverySurface == DashboardSurface.HOME) requestHomeExit()
                        else landingHome()
                    }, navigate = { label -> when (label) {
                        "Home" -> openHome(); "Home 2" -> openHomeExperiment(); "Previous Home" -> openPreviousHome(); "Live TV" -> selectType(CatalogType.LIVE_TV)
                        "Previous Movies" -> openPreviousDiscovery(DashboardSurface.MOVIES)
                        "Previous Series" -> openPreviousDiscovery(DashboardSurface.SERIES)
                        "Movies" -> openTrial(DashboardSurface.MOVIES); "Series" -> openTrial(DashboardSurface.SERIES)
                        "My List" -> openFavorites(); "Offline" -> openOfflineDownloads()
                        "Search" -> openSearch(); "Settings" -> openSettings(); "Profile" -> openProfileSwitcher()
                    } }, playCard = { card -> if (card.series) openTrendingSeries(com.nikhil.niktv.data.TrendingSeries(card.show()))
                        else openTrendingMovie(com.nikhil.niktv.data.TrendingMovie(card.movie())) },
                    playEpisode = playTrialEpisode, openRecent = openRecent, openWatched = openWatchedEpisode,
                    toggleFavorite = toggleFavoriteEntry, openCategory = openModernIptvCategory, openSection = openModernTmdbSection,
                    removeRecent = removeRecent, markWatched = markEpisodeWatched, dismissEpisode = dismissWatchedEpisode,
                    detailVisibilityChanged = { phoneDetailOpen = it }, dismissRecommendation = dismissRecommendation,
                    parentModalOpen = exitConfirmationOpen,
                    experiment = state.discoveryExperiment,
                    vm = androidx.lifecycle.viewmodel.compose.viewModel(key = "${com.nikhil.niktv.ui.LocalViewingOwner.current}:" + discoverySurfaceVmKey(state.savedProfile?.cacheKey(), state.discoverySurface, state.discoveryExperiment))
                    )
                    }
                }
                previewProviderCategory -> browseStateHolder.SaveableStateProvider("provider-trial:${state.savedProfile?.cacheKey()}:${state.modernIptvCategory?.id}:${state.modernIptvCategoryOpenId}") {
                    com.nikhil.niktv.discovery.DiscoveryProviderCategory(state, requireNotNull(state.modernIptvCategory),
                        close = closeModernSection, selectSurface = openTrial,
                        navigate = { label -> when (label) {
                            "Home" -> openHome(); "Home 2" -> openHomeExperiment(); "Previous Home" -> openPreviousHome(); "Movies" -> openTrial(DashboardSurface.MOVIES); "Series" -> openTrial(DashboardSurface.SERIES)
                            "Previous Movies" -> openPreviousDiscovery(DashboardSurface.MOVIES)
                            "Previous Series" -> openPreviousDiscovery(DashboardSurface.SERIES)
                            "Live TV" -> selectType(CatalogType.LIVE_TV); "My List" -> openFavorites(); "Offline" -> openOfflineDownloads()
                            "Search" -> openSearch(); "Settings" -> openSettings(); "Profile" -> openProfileSwitcher()
                        } }, open = { item, queue, filter -> playInContext?.invoke(item, queue, filter) ?: play(item) },
                        favorite = toggleFavoriteEntry, more = loadMoreCatalog, refresh = refreshCatalog, download = downloadForOffline)
                }
                else -> browseStateHolder.SaveableStateProvider(browseStateKey) { DiscoveryCatalogBrowser(
                    state = state,
                    playInContext = playInContext,
                    selectType = selectType,
                    play = play,
                    openTrendingMovie = openTrendingMovie,
                    openTrendingSeries = openTrendingSeries,
                    openHome = openHome,
                    openRecent = openRecent,
                    openSeriesFromHome = openSeriesFromHome,
                    removeRecent = removeRecent,
                    dismissRecommendation = dismissRecommendation,
                            dismissWatchedEpisode = dismissWatchedEpisode,
                            markEpisodeWatched = markEpisodeWatched,
                    clearRecent = clearRecent,
                    openWatchedEpisode = openWatchedEpisode,
                    toggleFavoriteEntry = toggleFavoriteEntry,
                    openFavorites = openFavorites,
                    openSearch = openSearch,
                    openSettings = openSettings,
                    openProfileSwitcher = openProfileSwitcher,
                    refreshCatalog = refreshCatalog,
                    openCategoryManager = openCategoryManager,
                    removeCategoryFilter = removeCategoryFilter,
                    setTmdbSections = setTmdbSections,
                    resetScreenConfiguration = resetScreenConfiguration,
                    loadMoreCatalog = loadMoreCatalog,
                    openModernTmdbSection = openModernTmdbSection,
                    openModernIptvCategory = openModernIptvCategory,
                    closeModernSection = closeModernSection,
                    loadMoreModernTmdbSection = loadMoreModernTmdbSection,
                    configureTmdbBrowse = configureTmdbBrowse,
                    enrichFocusedCatalogMetadata = enrichFocusedCatalogMetadata,
                    enrichVisibleLiveGuides = enrichVisibleLiveGuides,
                    refreshLiveProgramme = refreshLiveProgramme,
            refreshTmdbMatches = refreshTmdbMatches,
                    findChannelsInCategory = findChannelsInCategory,
                    cancelCategoryFind = cancelCategoryFind
                )
                }
            }
        }
    }

    @Composable fun LibraryContent(modifier: Modifier = Modifier) {
        CompositionLocalProvider(LocalDiscoveryExperiment provides (LocalDiscoveryExperiment.current ||
            (state.discoveryExperiment && state.modernTmdbSection != null))) {
        RetainedSearchScene(retainSearch, modifier, background = {
        Box(Modifier.fillMaxSize()) {
            if (discoveryMatches) com.nikhil.niktv.discovery.DiscoveryMatchScreen(
                state, close = ::closeMatches,
                selectSurface = { closeMatches(); openTrial(it) },
                navigate = { label ->
                    closeMatches()
                    if (label != "Search" || !state.searchOpen) navigateDiscovery(label)
                },
                chooseMovie = selectTmdbMovieMatch, chooseSeries = selectTmdbSeriesMatch)
            else if (discoverySearch) com.nikhil.niktv.discovery.DiscoverySearchScreen(
                state, back = closeSearch, select = openTrial, navigate = navigateDiscovery,
                underlay = { MainContent(Modifier.fillMaxSize(), searchUnderlay = true) }
            ) { MainContent(Modifier.fillMaxSize()) }
            else if (discoveryLibrary != null) com.nikhil.niktv.discovery.DiscoveryLibraryScreen(
                state, discoveryLibrary,
                back = { if (libraryBrowseAll) libraryBrowseAll = false else if (state.favoritesOpen) closeFavorites() else if (modernSectionOpen) closeModernSection() else landingHome() },
                select = openTrial, navigate = navigateDiscovery,
                presentation = libraryPresentation.takeIf { (!useEstablishedLibrary || state.favoritesOpen) && !modernSectionOpen && !libraryBrowseAll },
                focusNavigationOnEntry = !retainSearch,
                atTabRoot = !modernSectionOpen && !libraryBrowseAll) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (!useEstablishedLibrary && !modernSectionOpen && !libraryBrowseAll) browseStateHolder.SaveableStateProvider("library-feed:${state.savedProfile?.cacheKey()}:$discoveryLibrary") {
                            com.nikhil.niktv.discovery.DiscoveryLibraryFeed(
                                state, discoveryLibrary, libraryMenuEpoch, openFavorite, toggleFavoriteEntry, openRecent,
                                openChannel = { item, queue, filter -> playInContext?.invoke(item, queue, filter) ?: play(item) },
                                openCategory = openModernIptvCategory,
                                browseCategories = { libraryBrowseAll = true },
                                configureCategories = { openCategoryManager(CatalogType.LIVE_TV) },
                                browseSaved = { libraryKind = it; libraryBrowseAll = true }, search = openSearch,
                                refreshProgramme = refreshLiveProgramme, enrichGuides = enrichVisibleLiveGuides,
                                background = { libraryPresentation = it })
                            } else MainContent(Modifier.fillMaxSize())
                        }
                    }
                }
            else MainContent(Modifier.fillMaxSize())
        }
        }, overlay = {
            DiscoverySearchScreen(liveState, back = closeSearch, select = openTrial, navigate = navigateDiscovery,
                underlay = {}, retainedBackground = true) {
                MainContent(Modifier.fillMaxSize(), contentState = liveState)
            }
        })
        }
    }
    val sharedHeader = remember { SharedDiscoveryHeader() }
    val phoneTabFocus = remember {
        DiscoveryPhoneDestination.entries.associateWith { FocusRequester() }
    }
    // Read pin and order preferences once for the dashboard, across tab replacement.
    val pinObservation = state.savedProfile?.cacheKey()?.let { rememberIptvPinObservation(it) }
    CompositionLocalProvider(LocalEasyNavigation provides easyNavigation,
        LocalIptvPinObservation provides pinObservation,
        LocalSharedDiscoveryHeader provides sharedHeader,
        LocalDiscoveryPhoneTabFocus provides if (phoneExperience && !easyLayout) phoneTabFocus else emptyMap()) {
    if (state.settingsOpen) {
        // Settings owns its header, navigation and system insets on every layout.
        MainContent(Modifier.fillMaxSize())
    } else if (easyHome) {
        val sections = easyHomeMedia(state, returnTo = { key ->
            easyHomeReturn = EasyHomeAction.RESUME
            easyActivityReturn = key
        }, openRecent, openWatchedEpisode, openSeriesFromHome, toggleFavoriteEntry,
            removeRecent, markEpisodeWatched, dismissWatchedEpisode)
        val collection = easyHomeCollection
        if (collection != null) {
            browseStateHolder.SaveableStateProvider("easy-home-history:${state.savedProfile?.cacheKey()}:${collection.name}") {
                EasyBrowsePage(collection.title, sections[collection] ?: EasyBrowseRows.Empty, collection.emptyMessage,
                    home = ::landingHome, back = ::closeEasyHomeCollection)
            }
        } else EasyHomeScreen(sections, easyHomeReturn, easyActivityReturn, onAction = ::selectEasyAction, viewAll = { section ->
            easyHomeReturn = EasyHomeAction.RESUME
            easyActivityReturn = section.viewAllKey()
            easyHomeCollection = section
        })
    } else if (easyPage && downloadsFromMyList && state.offlineDownloadsOpen) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            OfflineDownloadsScreen(state, playOfflineDownload, playRecording, removeOfflineEntry, close = ::returnFromDownloads)
        }
    } else if (easyPage && state.searchOpen) {
        browseStateHolder.SaveableStateProvider("easy-search:${state.savedProfile?.cacheKey()}") {
            val results = remember(state.searchResults) { state.searchResults.filter(MediaItem::isEasyIptvTitle) }
            DiscoverySearchContent(
                editingChanged = searchEditingChanged,
                state = state.copy(searchResults = results), close = closeSearch,
                setType = setSearchType, setCategory = setSearchCategory, setQuery = setSearchQuery, search = search,
                cancelSearch = cancelSearch, useRecent = useRecentSearch, deleteRecent = deleteRecentSearch,
                openResult = openEasySearchResult, loadMore = loadMoreSearch, toggleFavorite = toggleFavoriteEntry,
                easyHome = ::landingHome
            )
        }
    } else if (easyPage && state.favoritesOpen) {
        browseStateHolder.SaveableStateProvider("easy-favorites:${state.savedProfile?.cacheKey()}") {
            EasyMyListPage(state, ::landingHome, ::openDownloadsPane, openEasyFavorite, toggleFavoriteEntry)
        }
    } else if (easyPage && state.selectedSeries != null) {
        browseStateHolder.SaveableStateProvider("easy-episodes:${state.savedProfile?.cacheKey()}:${state.selectedSeries.id}") {
            EasySeriesPage(state, state.selectedSeries, ::landingHome, closeSeries, loadSeriesSeason,
                playEasyTitle, refreshCatalog, loadMoreEpisodes, toggleSeriesWatch, toggleFavorite,
                markEpisodeWatched, downloadForOffline)
        }
    } else if (easyPage && state.modernIptvCategory != null) {
        val category = state.modernIptvCategory
        browseStateHolder.SaveableStateProvider("easy-titles:${state.savedProfile?.cacheKey()}:${category.type}:${category.id}") {
            EasyTitlesPage(state, category, ::landingHome, closeModernSection, playEasyTitle, refreshCatalog,
                loadMoreCatalog, toggleFavorite, downloadForOffline)
        }
    } else if (easyCategoryRoot) {
        val refresh = com.nikhil.niktv.discovery.components.LocalRefreshProviderCategories.current
        browseStateHolder.SaveableStateProvider("easy-categories:${state.savedProfile?.cacheKey()}:$easyCatalogType") {
            EasyCategoriesPage(state, easyCatalogType, ::landingHome, { refresh(easyCatalogType) },
                edit = { openCategoryManager(easyCatalogType) }, select = openModernIptvCategory)
        }
    } else if (state.settingsOpen) {
        MainContent(Modifier.fillMaxSize())
    } else if (phoneExperience) {
        val showPhoneBar = !phoneDetailOpen && state.selectedSeries == null && state.providerMovieDetails == null &&
            state.movieMatchSelection == null && state.seriesMatchSelection == null && !state.categoryManagerOpen
        val destination = when {
            state.searchOpen -> null
            state.favoritesOpen || state.offlineDownloadsOpen -> DiscoveryPhoneDestination.LIBRARY
            state.settingsOpen -> null
            providersVisible -> DiscoveryPhoneDestination.HOME
            previewVisible || previewProviderCategory -> when (state.discoverySurface) {
                DashboardSurface.MOVIES -> DiscoveryPhoneDestination.MOVIES
                DashboardSurface.SERIES -> DiscoveryPhoneDestination.SERIES
                else -> DiscoveryPhoneDestination.HOME
            }
            !state.homeOpen && state.selectedType == CatalogType.LIVE_TV -> DiscoveryPhoneDestination.LIVE
            else -> DiscoveryPhoneDestination.HOME
        }
        @Composable fun PhoneBottomBar() {
            @OptIn(ExperimentalLayoutApi::class)
            val keyboardVisible = WindowInsets.isImeVisible
            DiscoveryPhoneBottomNavigation(destination, select = { page ->
                val atLanding = !providersVisible && !previewProviderCategory && !modernSectionOpen &&
                    !state.offlineDownloadsOpen && !libraryBrowseAll && !phoneDetailOpen
                if (page != destination || !atLanding) when (page) {
                DiscoveryPhoneDestination.HOME -> openTrial(DashboardSurface.HOME)
                DiscoveryPhoneDestination.LIVE -> selectType(CatalogType.LIVE_TV)
                DiscoveryPhoneDestination.MOVIES -> openTrial(DashboardSurface.MOVIES)
                DiscoveryPhoneDestination.SERIES -> openTrial(DashboardSurface.SERIES)
                DiscoveryPhoneDestination.PROVIDERS -> openProviders()
                DiscoveryPhoneDestination.LIBRARY -> openFavorites()
            } }, modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).then(
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    // Observe IME in this child, keeping the search composition
                    // and focused editor alive while reclaiming the bar's space.
                    layout(placeable.width, if (keyboardVisible) 0 else placeable.height) {
                        if (!keyboardVisible) placeable.placeRelative(0, 0)
                    }
                }))
        }
        var bottomChromeHeight by remember { mutableStateOf(0.dp) }
        val chromeDensity = androidx.compose.ui.platform.LocalDensity.current
        Box(Modifier.fillMaxSize().background(Color(0xFF090B10))) {
            CompositionLocalProvider(LocalPhoneBottomChromeHeight provides if (showPhoneBar && !state.favoritesOpen) bottomChromeHeight else 0.dp) {
            Column(Modifier.fillMaxSize()
                // Downloads and Storage own a bounded scrolling viewport above
                // both library tabs and the phone dock, rather than behind them.
                .padding(bottom = if ((state.offlineDownloadsOpen || state.favoritesOpen) && showPhoneBar) bottomChromeHeight else 0.dp)
                .then(if (state.offlineDownloadsOpen) Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                else if (providersVisible || previewVisible || previewProviderCategory || state.selectedSeries != null || discoveryLibrary != null || discoverySearch || discoveryMatches) Modifier
                else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))) {
                LibraryContent(Modifier.weight(1f).fillMaxWidth())
            }
            }
            if (showPhoneBar) Column(Modifier.align(Alignment.BottomCenter).onSizeChanged {
                bottomChromeHeight = with(chromeDensity) { it.height.toDp() }
            }) {
                if (!state.searchOpen && (state.favoritesOpen || state.offlineDownloadsOpen)) MobileLibrarySwitcher(
                    downloadsSelected = state.offlineDownloadsOpen,
                    openFavorites = openFavorites, openOfflineDownloads = ::openDownloadsPane)
                PhoneBottomBar()
            }
        }
    } else if (providersVisible || previewVisible || previewProviderCategory || state.selectedSeries != null || discoveryLibrary != null || discoverySearch || discoveryMatches) {
        LibraryContent(Modifier.fillMaxSize())
    } else {
        // Secondary destinations, including downloads, use the same modern header.
        com.nikhil.niktv.discovery.DiscoveryLibraryScreen(
            state, com.nikhil.niktv.discovery.DiscoveryLibraryDestination.MY_LIST,
            back = ::landingHome, select = openTrial, navigate = navigateDiscovery, atTabRoot = false
        ) {
            Column(Modifier.fillMaxSize()) {
                MainContent(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }

    }
    // The retained state freezes only the browse scene. Modal selections must
    // follow live state, including those opened from the search above that scene.
    liveState.providerMovieDetails?.takeIf { it.profile == liveState.savedProfile?.cacheKey() && it.profile == liveState.session?.profile?.cacheKey() && liveState.nowPlaying == null &&
        liveState.movieMatchSelection == null && liveState.seriesMatchSelection == null && (liveState.selectedSeries == null || liveState.searchOpen || liveState.favoritesOpen) }?.let { selected ->
        com.nikhil.niktv.discovery.ProviderMovieDetailDialog(liveState, selected, playProviderMovie, closeProviderMovie,
            favorite = toggleFavoriteEntry, download = downloadForOffline, removeDownload = removeOfflineDownload,
            openTmdbMovie = openTrendingMovie, openTmdbSeries = openTrendingSeries)
    }
    if (!phoneExit && exitConfirmationOpen) {
        AlertDialog(
            modifier = Modifier.initialFocusEntry(exitFocusRequester),
            onDismissRequest = { exitConfirmationOpen = false },
            icon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, null, tint = Color(0xFFE50914)) },
            title = { Text("Exit NikTV?") },
            text = { Text("Are you sure you want to close the app?") },
            confirmButton = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NikTvSecondaryActionButton(
                        onClick = { exitConfirmationOpen = false },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", style = MaterialTheme.typography.labelLarge)
                    }
                    NikTvPrimaryActionButton(
                        onClick = { activity?.finishAffinity() },
                        modifier = Modifier.weight(1f).focusRequester(exitFocusRequester)
                    ) {
                        Text("Exit", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            },
            shape = RoundedCornerShape(24.dp),
            containerColor = Color(0xFF181818),
            titleContentColor = Color.White,
            textContentColor = Color.LightGray
        )
    }
}
