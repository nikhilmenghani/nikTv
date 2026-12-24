package com.nikhil.niktv.discovery.components

import com.nikhil.niktv.ui.*

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.material.icons.filled.*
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.InputMode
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
import com.nikhil.niktv.update.AppUpdates
import com.nikhil.niktv.update.UpdateDownloadState
import com.nikhil.niktv.update.UpdateInfo
import com.nikhil.niktv.update.DownloadedApkCleanup
import com.nikhil.niktv.update.formatDownloadBytes
import com.nikhil.niktv.data.OfflineMediaDownloads
import com.nikhil.niktv.data.OfflineDownloadStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.withTimeoutOrNull

// Keep the large renderer separate from the Compose defaults and restart bookkeeping
// for its 20 callbacks. Optimized DEX failed ART verification at class load,
// including on Torrent screens that only use ModernEpisodeCard from this file.
@androidx.compose.runtime.NonRestartableComposable
@Composable
internal fun DiscoverySeriesContent(
    state: NikTvState,
    play: (MediaItem) -> Unit,
    closeSeries: () -> Unit,
    toggleFavorite: (MediaItem) -> Unit,
    toggleSeriesWatch: () -> Unit,
    loadSeriesSeason: (Int) -> Unit,
    setUseTmdbEpisodeMetadata: (Boolean) -> Unit,
    refreshTmdbEpisodeCache: () -> Unit,
    downloadForOffline: (MediaItem, CatalogType, MediaItem?) -> Unit,
    removeOfflineDownload: (MediaItem, CatalogType) -> Unit,
    openSearch: () -> Unit,
    openSettings: () -> Unit,
    refreshCatalog: () -> Unit,
    loadMoreEpisodes: () -> Unit,
    openTmdbMovie: (TrendingMovie) -> Unit,
    openTmdbSeries: (TrendingSeries) -> Unit,
    goToEpisode: ((Int?) -> Unit)? = null,
    cancelEpisodeDestination: () -> Unit = {},
    refreshEpisodeTmdb: (MediaItem) -> Unit = {},
    visibleEpisodeMetadata: (List<MediaItem>) -> Unit = {},
    dismissEpisodeTmdbRefresh: () -> Unit = {},
    metadataSource: com.nikhil.niktv.discovery.DiscoveryDataSource? = null,
) {
    SeriesContentActions(
        play, closeSeries, toggleFavorite, toggleSeriesWatch, loadSeriesSeason, setUseTmdbEpisodeMetadata,
        refreshTmdbEpisodeCache, downloadForOffline, removeOfflineDownload, openSettings, refreshCatalog,
        loadMoreEpisodes, openTmdbMovie, openTmdbSeries, goToEpisode, cancelEpisodeDestination,
        refreshEpisodeTmdb, visibleEpisodeMetadata, dismissEpisodeTmdbRefresh, metadataSource
    ).RenderSeriesContent(state)
}

private data class SeriesContentActions(
    val play: (MediaItem) -> Unit,
    val closeSeries: () -> Unit,
    val toggleFavorite: (MediaItem) -> Unit,
    val toggleSeriesWatch: () -> Unit,
    val loadSeriesSeason: (Int) -> Unit,
    val setUseTmdbEpisodeMetadata: (Boolean) -> Unit,
    val refreshTmdbEpisodeCache: () -> Unit,
    val downloadForOffline: (MediaItem, CatalogType, MediaItem?) -> Unit,
    val removeOfflineDownload: (MediaItem, CatalogType) -> Unit,
    val openSettings: () -> Unit,
    val refreshCatalog: () -> Unit,
    val loadMoreEpisodes: () -> Unit,
    val openTmdbMovie: (TrendingMovie) -> Unit,
    val openTmdbSeries: (TrendingSeries) -> Unit,
    val goToEpisode: ((Int?) -> Unit)?,
    val cancelEpisodeDestination: () -> Unit,
    val refreshEpisodeTmdb: (MediaItem) -> Unit,
    val visibleEpisodeMetadata: (List<MediaItem>) -> Unit,
    val dismissEpisodeTmdbRefresh: () -> Unit,
    val metadataSource: com.nikhil.niktv.discovery.DiscoveryDataSource?,
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun SeriesContentActions.RenderSeriesContent(state: NikTvState) {
    val series = state.selectedSeries ?: return
    var episodeSortDescending by rememberSaveable(series.id) { mutableStateOf(true) }
    var searchQuery by rememberSaveable(series.id) { mutableStateOf("") }
    var episodeTextEditing by rememberSaveable(series.id) { mutableStateOf(false) }
    var initialEpisodeFocusComplete by rememberSaveable(series.id) { mutableStateOf(false) }
    var focusedEpisodeId by remember(series.id) { mutableStateOf<String?>(null) }
    var handledPlaybackReturnFocusId by remember(series.id) { mutableStateOf<String?>(null) }
    // Playback return is an entry event. Keep its target even if a background
    // state update clears the shared marker before the episode list is ready.
    val rememberedPlaybackReturnFocusId = remember(series.id) { state.playbackReturnFocusId }
    val profile = (state.session?.profile ?: state.savedProfile)?.cacheKey().orEmpty()
    val watchedEntryEpisode = state.lastSeriesEpisode(profile, series.id)
    val newIds = remember(state.watchedSeries, profile, series.id) {
        state.watchedSeries.newEpisodeIds(profile, series.id)
    }
    val entryPlaybackReturnFocusId = state.playbackReturnFocusId ?: rememberedPlaybackReturnFocusId ?:
        watchedEntryEpisode?.id.takeIf { !initialEpisodeFocusComplete }
    var moreActionsExpanded by remember { mutableStateOf(false) }
    var expandedPanel by rememberSaveable(state.savedProfile?.cacheKey(), series.id) { mutableStateOf<SeriesDetailPanel?>(null) }
    val castButtonRequester = remember(series.id) { FocusRequester() }
    val relatedButtonRequester = remember(series.id) { FocusRequester() }
    var lastHeroControl by remember(series.id) { mutableStateOf<FocusRequester?>(null) }
    var inlinePanelFocused by remember { mutableStateOf(false) }
    var focusedPanel by remember { mutableStateOf<SeriesDetailPanel?>(null) }
    val seasonButtonRequester = remember(series.id) { FocusRequester() }
    var requestedSeasonFocus by remember(series.id) { mutableStateOf<Int?>(null) }
    val episodeSearchRequester = remember(series.id) { FocusRequester() }
    val entryEpisodeRequester = remember(series.id) { FocusRequester() }
    val firstEpisodeRequester = remember(series.id) { FocusRequester() }
    val detailPlayRequester = remember(series.id) { FocusRequester() }
    val toolbarRequester = remember(series.id) { FocusRequester() }
    var toolbarHeightPx by remember { mutableIntStateOf(0) }
    var paginationAttempt by remember(series.id, state.selectedSeriesSeason) { mutableStateOf<Int?>(null) }
    val loadMessage = state.episodeLoadMessage(series.id)
    val singleMetadataRefresh = state.episodeTmdbRefresh?.takeIf { it.profile == profile && it.series == series.id }
    val navigationTrace = com.nikhil.niktv.discovery.LocalDiscoveryNavigationTrace.current
    val reducedMotion = android.provider.Settings.Global.getFloat(LocalContext.current.contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val detailScope = rememberCoroutineScope()
    val episodeFocusParkingRequester = remember(series.id) { FocusRequester() }
    val heroActionRequesters = remember(series.id) { List(3) { FocusRequester() } }
    val episodeListState = key(series.id) { rememberLazyListState() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val episodeContext = LocalContext.current
    val downloadEpisodeSelection = rememberSeriesDownloadQueue(series,
        state.session?.profile?.cacheKey() ?: state.savedProfile?.cacheKey())
    val downloadEntireSeries = downloadEpisodeSelection?.let { queue -> { queue(null) } }
    val episodeConfiguration = LocalConfiguration.current
    val episodeIsTv = episodeContext.isTvLikeDevice(episodeConfiguration)
    val remoteNavigationActive = episodeContext.usesRemoteNavigation(episodeConfiguration) ||
        LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val compactPortrait = episodeConfiguration.screenWidthDp < 600 &&
        episodeConfiguration.orientation == Configuration.ORIENTATION_PORTRAIT
    val mobileEpisodeLayout = episodeConfiguration.usesSeriesPhoneLayout(episodeIsTv)
    val tabletEpisodeOverlay = !mobileEpisodeLayout
    val shortLandscapeEpisodes = episodeConfiguration.usesShortWideLayout(episodeIsTv)
    val (episodeListView, setEpisodeListView) = rememberSeriesEpisodeListView(defaultListView = mobileEpisodeLayout)
    val listColumns = seriesEpisodeListColumns(episodeConfiguration.smallestScreenWidthDp, episodeConfiguration.screenWidthDp, episodeIsTv)
    val twoColumnList = episodeListView && listColumns == 2
    val posterRow = !mobileEpisodeLayout && !episodeListView
    val viewportColumns = if (twoColumnList) listColumns else 1
    var pendingLayoutEpisode by remember(series.id) { mutableStateOf<Int?>(null) }
    // Episodes always own their scroll state; phones keep the compact header in view.
    val verticalEpisodeLayout = false
    var contentHeightPx by remember { mutableIntStateOf(0) }
    var heroHeightPx by remember { mutableIntStateOf(0) }
    var episodeViewportHeightPx by remember { mutableIntStateOf(0) }
    var panelViewportHeightPx by remember { mutableIntStateOf(0) }
    var lastEpisodeHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val phoneEpisodeHeight = with(density) { (contentHeightPx - heroHeightPx - toolbarHeightPx).toDp() }
        .coerceAtLeast(96.dp)
    val wideEpisodeHeight = with(density) { panelViewportHeightPx.toDp() }.coerceAtLeast(96.dp)
    val layoutRequester = remember(series.id) { FocusRequester() }

    val episodeRowState = rememberSeriesEpisodeViewport("$profile:${series.id}:${state.selectedSeriesSeason}", viewportColumns)
    LaunchedEffect(pendingLayoutEpisode, viewportColumns) {
        val firstEpisode = pendingLayoutEpisode ?: return@LaunchedEffect
        withFrameNanos { }
        episodeRowState.scrollToItem(seriesEpisodeViewportIndex(firstEpisode, viewportColumns), 0)
        withFrameNanos { }
        pendingLayoutEpisode = null
    }
    var episodeScrollReset by remember(series.id) { mutableIntStateOf(0) }
    LaunchedEffect(episodeScrollReset) {
        if (episodeScrollReset > 0) {
            // Wait for the reordered/filtered keys to be applied before overriding lazy key anchoring.
            withFrameNanos { }
            if (verticalEpisodeLayout) episodeListState.scrollToItem(SERIES_EPISODE_START_INDEX, -toolbarHeightPx)
            else episodeRowState.scrollToItem(0)
        }
    }
    val landscapeRequesters = remember(profile, series.id) { mutableMapOf<String, FocusRequester>() }
    val metadataResultHost = androidx.compose.ui.platform.LocalView.current
    if (singleMetadataRefresh?.running == false && singleMetadataRefresh.message != null)
        FullDescriptionDialog("Episode TMDB details", singleMetadataRefresh.message, dismiss = {
            dismissEpisodeTmdbRefresh()
            if (remoteNavigationActive) detailScope.launch {
                repeat(30) { withFrameNanos { }
                    if (metadataResultHost.hasWindowFocus() && runCatching {
                            landscapeRequesters[singleMetadataRefresh.episode]?.requestFocus() == true
                        }.getOrDefault(false)) return@launch
                }
            }
        })
    val sortRequester = remember(series.id) { FocusRequester() }
    val synopsisRequester = remember(series.id) { FocusRequester() }
    var hasSynopsis by remember(series.id) { mutableStateOf(false) }
    val wideFocusCoordinator = remember(series.id) { com.nikhil.niktv.discovery.DiscoveryScrollCoordinator(detailScope) }
    var episodePaneFocused by remember(series.id) { mutableStateOf(false) }
    fun Modifier.episodeViewportFocus() = onFocusChanged {
        if (!mobileEpisodeLayout && !tabletEpisodeOverlay && it.hasFocus && !episodePaneFocused)
            wideFocusCoordinator.align(episodeListState, seriesDetailFocusSlot(SeriesDetailFocus.SORT), reducedMotion)
        episodePaneFocused = it.hasFocus
    }.focusGroup()
    val moreRequester = remember(series.id) { FocusRequester() }
    var episodeMove by remember { mutableStateOf<Job?>(null) }

    val searchInputMode = LocalInputModeManager.current

    fun closeEpisodeSearch() {
        searchInputMode.requestInputMode(InputMode.Keyboard)
        runCatching { toolbarRequester.requestFocus() }
        episodeTextEditing = false
        expandedPanel = null
        keyboardController?.hide()
    }

    BackHandler(enabled = expandedPanel == SeriesDetailPanel.SEARCH) { closeEpisodeSearch() }
    SeriesSearchKeyboardDismiss(expandedPanel == SeriesDetailPanel.SEARCH && episodeTextEditing, ::closeEpisodeSearch)
    LaunchedEffect(expandedPanel) {
        if (expandedPanel != SeriesDetailPanel.SEARCH) {
            episodeTextEditing = false
            keyboardController?.hide()
        }
        if (expandedPanel == null && inlinePanelFocused && remoteNavigationActive) {
            withFrameNanos { }
            val origin = when (focusedPanel) {
                SeriesDetailPanel.SEARCH -> toolbarRequester
                SeriesDetailPanel.RELATED -> relatedButtonRequester
                else -> castButtonRequester
            }
            runCatching { origin.requestFocus() }
        }
        // Keep expansion owned by the user's toggle/Back, not transient IME
        // visibility while lazy content is revealed or the viewport resizes.
        if (expandedPanel == SeriesDetailPanel.SEARCH) {
            episodeMove?.cancel()
            wideFocusCoordinator.cancel()
            episodeListState.scrollToItem(seriesDetailFocusSlot(SeriesDetailFocus.SORT))
            repeat(12) {
                withFrameNanos { }
                if (runCatching { episodeSearchRequester.requestFocus() }.getOrDefault(false)) {
                    if (episodeTextEditing) { withFrameNanos { }; keyboardController?.show() }
                    return@LaunchedEffect
                }
            }
        }
    }
    // Closing search preserves the query for reopening. Only the explicit Clear
    // action erases it; a closed search never filters the episode list.
    val activeSearchQuery = searchQuery.takeIf { expandedPanel == SeriesDetailPanel.SEARCH }.orEmpty()

    val isFavorite = remember(state.favorites, series) {
        state.favorites.any { it.media.id == series.id && it.kind == FavoriteKind.SERIES }
    }
    val isWatched = state.watchedSeries.any { it.profileKey == profile && it.series.id == series.id }

    val availableSeasons = remember(state.availableSeriesSeasons) { state.availableSeriesSeasons.filter { it >= 0 }.distinct().sorted() }
    val selectedSeason = state.selectedSeriesSeason
    val seasonWindow = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(requestedSeasonFocus, selectedSeason, state.loading, state.items) {
        val requested = requestedSeasonFocus ?: return@LaunchedEffect
        repeat(30) {
            withFrameNanos { }
            if (seasonWindow.hasWindowFocus() && runCatching { seasonButtonRequester.requestFocus() }.getOrDefault(false)) {
                if (!state.loading && selectedSeason == requested && state.items.isNotEmpty()) requestedSeasonFocus = null
                return@LaunchedEffect
            }
        }
    }
    var tmdbSeasonCounts by remember(profile, series.id) { mutableStateOf(emptyMap<Int, Int>()) }
    val seasonCounts = seasonEpisodeCountLabels(
        state.seriesSeasonEpisodeCounts.takeIf { state.seriesSeasonEpisodeCountsKey == "$profile|${series.id}" }.orEmpty(),
        tmdbSeasonCounts, selectedSeason, state.items.size, state.episodeHasMore, state.loading)


    val comparator = remember(episodeSortDescending) {
        episodeComparator(episodeSortDescending)
    }

    val seasonFilteredItems = remember(state.items, selectedSeason) {
        state.items
    }

    val filteredEpisodes = remember(seasonFilteredItems, activeSearchQuery, comparator, episodeSortDescending) {
        val query = activeSearchQuery.trim()
        val baseList = if (query.isBlank()) seasonFilteredItems else {
            seasonFilteredItems.filter { ep ->
                val episodeNumber = ep.episodeNumber ?: ep.title.episodeNumberFromTitle()
                val seasonNumber = ep.seasonNumber ?: ep.title.seasonNumberFromTitle()
                val episodeDescription = ep.description?.takeUnless { description ->
                    description.trim().equals(series.description?.trim(), ignoreCase = true)
                }.orEmpty()
                val searchableDetails = buildString {
                    append(ep.title)
                    append(' ')
                    append(episodeDescription)
                    episodeNumber?.let { append(" episode $it e$it") }
                    if (seasonNumber != null && episodeNumber != null) append(" s${seasonNumber}e$episodeNumber")
                }
                val numericQuery = query.toIntOrNull()
                if (numericQuery != null) episodeNumber?.toString()?.contains(query) == true
                else searchableDetails.matchesTitleKeywords(query)
            }
                .sortedByDescending { it.title.titleKeywordScore(query) }
        }
        if (selectedSeason != null) {
            baseList.sortedWith(comparator)
        } else {
            val seasonComp = if (episodeSortDescending) {
                compareByDescending<Map.Entry<Int?, List<MediaItem>>> { it.key ?: -1 }
            } else {
                compareBy<Map.Entry<Int?, List<MediaItem>>>({ it.key == null }, { it.key ?: Int.MAX_VALUE })
            }
            baseList.groupBy { it.seasonNumber }.entries
                .sortedWith(seasonComp)
                .flatMap { (_, eps) -> eps.sortedWith(comparator) }
        }
    }

    val progressByEpisode = remember(state.playbackProgress, state.items, profile, series.id) {
        state.items.associate { episode -> episode.id to seriesEpisodeProgress(state.playbackProgress, profile, series, episode) }
    }
    var resumeLookupStarted by rememberSaveable(profile, series.id) { mutableStateOf(false) }
    LaunchedEffect(state.loading, state.selectedSeriesSeason, state.items, watchedEntryEpisode?.id) {
        val episode = watchedEntryEpisode ?: return@LaunchedEffect
        val season = episode.seasonNumber ?: episode.title.seasonNumberFromTitle()
        if (!initialEpisodeFocusComplete && !resumeLookupStarted && !state.loading &&
            season == state.selectedSeriesSeason && state.items.isNotEmpty() &&
            state.items.none { it.id == episode.id } && state.episodeHasMore) {
            // History can refer to a newer episode played through another source.
            // Older provider pages cannot contain it; do not start a blocking scan.
            val number = automaticEpisodeLookupNumber(episode, state.items)
            resumeLookupStarted = true
            if (number != null && goToEpisode != null) goToEpisode(number)
        }
    }
    val recentEpisode = remember(watchedEntryEpisode, progressByEpisode, state.items) {
        state.items.firstOrNull { it.id == watchedEntryEpisode?.id }
            ?: state.items.filter { progressByEpisode[it.id] != null }.maxByOrNull { progressByEpisode[it.id]!!.updatedAtMillis }
    }

    val chronologicalEpisodeOrder = compareBy<MediaItem>({ it.seasonNumber ?: it.title.seasonNumberFromTitle() ?: 0 },
        { it.episodeNumber ?: it.title.episodeNumberFromTitle() ?: 0 }, { it.title })
    val primaryEpisodeToPlay = recentEpisode ?: if (episodeSortDescending) state.items.maxWithOrNull(chronologicalEpisodeOrder)
        else state.items.minWithOrNull(chronologicalEpisodeOrder)
    var pendingWatchedJump by remember(profile, series.id) { mutableStateOf<MediaItem?>(null) }
    var playbackReturnSeasonHandled by remember(series.id) { mutableStateOf<String?>(null) }
    // Season restoration and episode focus must consume the same entry event.
    // Otherwise leaving the watched season triggers a second load back to it.
    val pendingPlaybackReturnMarker = entryPlaybackReturnFocusId?.takeUnless { it == handledPlaybackReturnFocusId }
    LaunchedEffect(pendingPlaybackReturnMarker, watchedEntryEpisode, selectedSeason, availableSeasons) {
        val marker = pendingPlaybackReturnMarker ?: return@LaunchedEffect
        val played = watchedEntryEpisode?.takeIf { it.id == marker } ?: return@LaunchedEffect
        val season = played.seasonNumber ?: return@LaunchedEffect
        if (marker != playbackReturnSeasonHandled && season != selectedSeason && season in availableSeasons) {
            playbackReturnSeasonHandled = marker
            pendingWatchedJump = played
            loadSeriesSeason(season)
        }
    }

    fun requestEpisodeFocus(revealParent: Boolean, fromStart: Boolean = false, exactId: String? = null, directional: Boolean = false) {
        if (filteredEpisodes.isEmpty()) return
        val index = if (exactId != null) filteredEpisodes.indexOfFirst { it.id == exactId }.takeIf { it >= 0 } ?: return
            else if (fromStart) 0 else filteredEpisodes.indexOfFirst { it.id == (focusedEpisodeId ?: recentEpisode?.id) }.coerceAtLeast(0)
        val targetId = filteredEpisodes[index].id
        val forceReveal = fromStart || exactId != null
        if (forceReveal) focusedEpisodeId = targetId
        episodeRowState.motion.cancelOther(episodeMove)
        wideFocusCoordinator.cancel()
        val verticalIndex = seriesEpisodeVerticalIndex(index, !verticalEpisodeLayout)
        val viewport = episodeListState.layoutInfo
        val parentVisible = viewport.visibleItemsInfo.any { it.index == verticalIndex }
        val innerViewport = episodeRowState.layoutInfo
        val innerItem = innerViewport.visibleItemsInfo.firstOrNull { it.index == seriesEpisodeViewportIndex(index, viewportColumns) }
        val innerVisible = verticalEpisodeLayout || (innerItem != null && innerItem.offset >= innerViewport.viewportStartOffset &&
            innerItem.offset + innerItem.size <= innerViewport.viewportEndOffset)
        navigationTrace?.invoke("provider-episode-enter remembered=$focusedEpisodeId target=$targetId innerVisible=$innerVisible parent=$revealParent")
        if (!verticalEpisodeLayout) {
            episodeMove = episodeRowState.focusEpisode(index, reducedMotion) {
                runCatching { landscapeRequesters[targetId]?.requestFocus() == true }.getOrDefault(false)
            }
            return
        }
        if ((!revealParent || parentVisible) && innerVisible) {
            val accepted = runCatching { landscapeRequesters[targetId]?.requestFocus() == true }.getOrDefault(false)
            navigationTrace?.invoke("provider-episode-focus target=$targetId accepted=$accepted")
            if (accepted) return
        }
        episodeMove = detailScope.launch {
            val visible = viewport.visibleItemsInfo.firstOrNull { it.index == verticalIndex }
            // Seasons and their episode list share this outer row. Scrolling it
            // during Right fights the sidebar's own focus reveal on short lists.
            if (!mobileEpisodeLayout && forceReveal && verticalEpisodeLayout) episodeListState.scrollToItem(verticalIndex, -toolbarHeightPx)
            else if (!mobileEpisodeLayout && !tabletEpisodeOverlay && revealParent && (visible == null || visible.offset < viewport.viewportStartOffset ||
                visible.offset + visible.size > viewport.viewportEndOffset))
                episodeListState.scrollToItem(verticalIndex)
            if (!verticalEpisodeLayout && (forceReveal || !innerVisible)) {
                if (directional) episodeRowState.revealSeriesEpisodeRow(seriesEpisodeViewportIndex(index, viewportColumns))
                else episodeRowState.scrollToItem(seriesEpisodeViewportIndex(
                    if (exactId != null) seriesEpisodeResumeAnchor(index, filteredEpisodes.size) else index, viewportColumns))
            }
            if (!directional && exactId != null && index == filteredEpisodes.lastIndex) {
                repeat(2) { withFrameNanos { } }
                episodeRowState.scrollToItem(seriesEpisodeViewportIndex(index, viewportColumns))
            }
            repeat(20) { withFrameNanos { }
                if (runCatching { landscapeRequesters[targetId]?.requestFocus() == true }.getOrDefault(false)) return@launch
            }
        }
    }
    val destination = state.episodeDestination?.takeIf { it.series == series.id &&
        it.profile == state.session?.profile?.cacheKey() && it.season == state.selectedSeriesSeason }
    LaunchedEffect(pendingWatchedJump, state.selectedSeriesSeason, state.loading, state.items) {
        val watched = pendingWatchedJump ?: return@LaunchedEffect
        val watchedSeason = watched.seasonNumber ?: watched.title.seasonNumberFromTitle()
        if (state.loading || (watchedSeason != null && state.selectedSeriesSeason != watchedSeason) || state.items.isEmpty()) return@LaunchedEffect
        pendingWatchedJump = null
        if (filteredEpisodes.any { it.id == watched.id }) requestEpisodeFocus(revealParent = true, exactId = watched.id)
        else (watched.episodeNumber ?: watched.title.episodeNumberFromTitle())?.let { goToEpisode?.invoke(it) }
    }
    var handledDestination by rememberSaveable(profile, series.id) { mutableStateOf<Long?>(null) }
    val episodeWindow = androidx.compose.ui.platform.LocalView.current
    var destinationHadPopup by remember { mutableStateOf(false) }
    LaunchedEffect(destination) {
        if (destination != null && (destination.running || destination.message != null)) destinationHadPopup = true
        else if (destinationHadPopup) {
            destinationHadPopup = false
            if (destination?.focusId == null) repeat(30) {
                withFrameNanos { }
                if (episodeWindow.hasWindowFocus() && runCatching { sortRequester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    }
    LaunchedEffect(destination, filteredEpisodes, expandedPanel) {
        val completed = destination?.takeIf { !it.running && it.focusId != null && it.request != handledDestination } ?: return@LaunchedEffect
        // A completed load/sort is a one-shot jump, not a playback-return target.
        // The screen may have been disposed while the player was open.
        if (entryPlaybackReturnFocusId != null && entryPlaybackReturnFocusId != handledPlaybackReturnFocusId) {
            handledDestination = completed.request
            return@LaunchedEffect
        }
        if (expandedPanel == SeriesDetailPanel.SEARCH) { expandedPanel = null; searchQuery = ""; return@LaunchedEffect }
        for (attempt in 0 until 30) { withFrameNanos { }; if (episodeWindow.hasWindowFocus()) break }
        requestEpisodeFocus(revealParent = true, exactId = completed.focusId)
        handledDestination = completed.request
    }
    if (destination != null && (destination.running || destination.message != null)) EpisodeDestinationDialog(destination,
        cancel = cancelEpisodeDestination, retry = { goToEpisode?.invoke(destination.number) })
    fun focusLandscapeEpisode() = requestEpisodeFocus(revealParent = true)
    fun requestWideFocus(target: SeriesDetailFocus, preferred: FocusRequester? = null) {
        if (target == SeriesDetailFocus.INFO && !hasSynopsis) {
            requestWideFocus(SeriesDetailFocus.TOOLS); return
        }
        if (target == SeriesDetailFocus.EPISODES) { focusLandscapeEpisode(); return }
        episodeMove?.cancel()
        val requester = preferred ?: when (target) {
            SeriesDetailFocus.TOP -> heroActionRequesters[0]
            SeriesDetailFocus.PLAY -> detailPlayRequester
            SeriesDetailFocus.INFO -> synopsisRequester
            SeriesDetailFocus.SEASONS -> seasonButtonRequester
            SeriesDetailFocus.SORT -> sortRequester
            else -> toolbarRequester
        }
        val focusTarget: suspend () -> Boolean = {
            if (target == SeriesDetailFocus.TOOLS && preferred == null) {
                runCatching { castButtonRequester.requestFocus() }.getOrDefault(false) ||
                    runCatching { relatedButtonRequester.requestFocus() }.getOrDefault(false) ||
                    runCatching { toolbarRequester.requestFocus() }.getOrDefault(false)
            } else runCatching { requester.requestFocus() }.getOrDefault(false)
        }
        if (tabletEpisodeOverlay && expandedPanel !in setOf(SeriesDetailPanel.CAST, SeriesDetailPanel.RELATED)) {
            wideFocusCoordinator.cancel()
            detailScope.launch {
                wideFocusCoordinator.withAutomaticRevealSuppressed {
                    episodeListState.scrollToItem(0)
                    focusTarget()
                }
            }
        } else wideFocusCoordinator.move(episodeListState, seriesDetailFocusSlot(target), reducedMotion, focus = focusTarget)
    }
    fun moveWideFocus(from: SeriesDetailFocus, delta: Int) {
        // Info/Cast/Related now share the Play action row. Crossing those controls
        // vertically would revisit the same artwork instead of reaching Episodes.
        val target = when (from) {
            SeriesDetailFocus.TOP -> if (delta > 0) SeriesDetailFocus.PLAY else null
            SeriesDetailFocus.PLAY, SeriesDetailFocus.INFO, SeriesDetailFocus.TOOLS ->
                if (delta > 0) SeriesDetailFocus.EPISODES else SeriesDetailFocus.TOP
            SeriesDetailFocus.SORT -> if (delta < 0) SeriesDetailFocus.TOP else SeriesDetailFocus.EPISODES
            SeriesDetailFocus.SEASONS -> if (delta < 0) SeriesDetailFocus.TOP else SeriesDetailFocus.EPISODES
            SeriesDetailFocus.EPISODES -> if (delta < 0) SeriesDetailFocus.SORT else null
        }
        target?.let { requestWideFocus(it, if (it == SeriesDetailFocus.PLAY) lastHeroControl else null) }
    }
    DisposableEffect(profile, series.id, selectedSeason, activeSearchQuery, episodeSortDescending, episodeListView) {
        onDispose { episodeMove?.cancel(); wideFocusCoordinator.cancel() }
    }
    val episodeIds = remember(filteredEpisodes) { filteredEpisodes.map { it.id } }
    val pendingPlaybackReturnId = providerEpisodeReturnFocusId(pendingPlaybackReturnMarker, watchedEntryEpisode, filteredEpisodes)
    val entryFocusTarget = seriesEpisodeEntryFocusTarget(
        episodeIds = episodeIds,
        loading = state.loading || (pendingPlaybackReturnId != null && pendingPlaybackReturnId !in episodeIds &&
            state.episodeHasMore && !resumeLookupStarted),
        returningEpisodeId = pendingPlaybackReturnId,
        initialEntryPending = !initialEpisodeFocusComplete
    )

    LaunchedEffect(remoteNavigationActive, series.id, episodeIds, state.loading, entryPlaybackReturnFocusId, initialEpisodeFocusComplete, handledPlaybackReturnFocusId, resumeLookupStarted) {
        navigationTrace?.invoke("provider-entry target=$entryFocusTarget remote=$remoteNavigationActive pending=$pendingPlaybackReturnId complete=$initialEpisodeFocusComplete")
        if (requestedSeasonFocus != null) return@LaunchedEffect
        if (!remoteNavigationActive && pendingPlaybackReturnId == null) return@LaunchedEffect
        if (pendingPlaybackReturnId == null && !initialEpisodeFocusComplete) {
            if (!mobileEpisodeLayout && primaryEpisodeToPlay == null && state.loading) {
                withFrameNanos { }; runCatching { episodeFocusParkingRequester.requestFocus() }
                return@LaunchedEffect
            }
            repeat(12) {
                withFrameNanos { }
                if (initialEpisodeFocusComplete) return@LaunchedEffect
                if (runCatching { (if (primaryEpisodeToPlay == null) heroActionRequesters[0] else detailPlayRequester).requestFocus() }.getOrDefault(false)) {
                    initialEpisodeFocusComplete = true
                    return@LaunchedEffect
                }
            }
            return@LaunchedEffect
        }
        if (destination?.running == true) return@LaunchedEffect
        val target = entryFocusTarget ?: return@LaunchedEffect
        if (target is SeriesEpisodeEntryFocus.Episode && pendingPlaybackReturnId == null && focusedEpisodeId != null) {
            // Do not steal a selection the user reached before the entry effect ran.
            initialEpisodeFocusComplete = true
            return@LaunchedEffect
        }
        if (pendingPlaybackReturnId != null) {
            // Returning to an episode keeps its position without reopening the IME.
            if (expandedPanel == SeriesDetailPanel.SEARCH) expandedPanel = null
            keyboardController?.hide()
        }
        val requester = when (target) {
            SeriesEpisodeEntryFocus.Loading -> {
                if (!remoteNavigationActive) return@LaunchedEffect
                episodeFocusParkingRequester
            }
            SeriesEpisodeEntryFocus.Back -> {
                if (!remoteNavigationActive) return@LaunchedEffect
                heroActionRequesters[0]
            }
            is SeriesEpisodeEntryFocus.Episode -> {
                val listIndex = seriesEpisodeVerticalIndex(target.index, !verticalEpisodeLayout)
                if (!verticalEpisodeLayout) episodeRowState.scrollToItem(seriesEpisodeViewportIndex(seriesEpisodeResumeAnchor(target.index, episodeIds.size), viewportColumns))
                if (!verticalEpisodeLayout && target.index == episodeIds.lastIndex) {
                    repeat(2) { withFrameNanos { } }
                    episodeRowState.scrollToItem(seriesEpisodeViewportIndex(target.index, viewportColumns))
                }
                if (!mobileEpisodeLayout && episodeListState.layoutInfo.visibleItemsInfo.none { it.index == listIndex }) {
                    episodeListState.scrollToItem(listIndex, -toolbarHeightPx)
                }
                entryEpisodeRequester
            }
        }
        if (!remoteNavigationActive && mobileEpisodeLayout && target is SeriesEpisodeEntryFocus.Episode) {
            // Touch restores scroll position, not keyboard focus. A failed focus request
            // must not leave an entry action alive to close a later user-opened search.
            initialEpisodeFocusComplete = true
            handledPlaybackReturnFocusId = entryPlaybackReturnFocusId
            return@LaunchedEffect
        }
        repeat(6) { attempt ->
            withFrameNanos { }
            val accepted = runCatching { requester.requestFocus() }.getOrDefault(false)
            navigationTrace?.invoke("provider-entry-request target=$target accepted=$accepted")
            if (accepted) {
                if (target != SeriesEpisodeEntryFocus.Loading) {
                    initialEpisodeFocusComplete = true
                    handledPlaybackReturnFocusId = entryPlaybackReturnFocusId
                }
                return@LaunchedEffect
            }
            delay(40L * (attempt + 1))
        }
    }

    val visibleMetadataEpisodes by rememberUpdatedState(filteredEpisodes)
    val reportVisibleMetadata by rememberUpdatedState(visibleEpisodeMetadata)
    LaunchedEffect(series.id, selectedSeason, verticalEpisodeLayout, viewportColumns) {
        try {
            snapshotFlow {
                if (verticalEpisodeLayout) episodeListState.layoutInfo.visibleItemsInfo.mapNotNull {
                    visibleMetadataEpisodes.getOrNull(it.index - SERIES_EPISODE_START_INDEX)
                } else episodeRowState.layoutInfo.visibleItemsInfo.flatMap { item ->
                    (0 until viewportColumns).mapNotNull { column ->
                        visibleMetadataEpisodes.getOrNull(item.index * viewportColumns + column)
                    }
                }
            }.distinctUntilChangedBy { rows -> rows.map { it.id } }.collect { reportVisibleMetadata(it) }
        } finally { reportVisibleMetadata(emptyList()) }
    }
    val currentLoadMore by rememberUpdatedState(loadMoreEpisodes)
    LaunchedEffect(series.id, selectedSeason, filteredEpisodes.size, state.episodeHasMore, state.episodeLoadingMore, destination, state.loading, activeSearchQuery, verticalEpisodeLayout, viewportColumns, pendingLayoutEpisode, state.episodePagingError) {
        if (pendingLayoutEpisode != null || state.episodePagingError?.let { it.profile == profile && it.series == series.id && it.season == selectedSeason } == true ||
            state.episodeLoadingMore || destination?.running == true || state.loading || !state.episodeHasMore || activeSearchQuery.isNotBlank()) return@LaunchedEffect
        snapshotFlow {
            if (verticalEpisodeLayout) shouldLoadMoreSeriesEpisodes(filteredEpisodes.size,
                episodeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1, state.episodeHasMore,
                state.loading, activeSearchQuery, episodeListState.isScrollInProgress || episodeListState.firstVisibleItemIndex > 1)
            else shouldLoadMoreLandscapeEpisodes(filteredEpisodes.size,
                seriesEpisodeLastVisible(episodeRowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1, viewportColumns, filteredEpisodes.size),
                state.episodeHasMore, state.loading, activeSearchQuery, episodeRowState.isScrollInProgress ||
                    episodeRowState.firstVisibleItemIndex > 0 || focusedEpisodeId != null)
        }
            .distinctUntilChanged().collect { nearEnd ->
                if (nearEnd && paginationAttempt != state.episodePage) {
                    paginationAttempt = state.episodePage
                    currentLoadMore()
                }
            }
    }

    val automaticEntryRequester = if (pendingPlaybackReturnId != null) when (entryFocusTarget) {
        is SeriesEpisodeEntryFocus.Episode -> entryEpisodeRequester
        SeriesEpisodeEntryFocus.Back -> heroActionRequesters[0]
        else -> episodeFocusParkingRequester
    } else if (primaryEpisodeToPlay != null) detailPlayRequester else episodeFocusParkingRequester
    Box(
        Modifier.fillMaxSize().background(Color(0xFF090B10))
            .initialFocusEntry(automaticEntryRequester,
                enabled = (remoteNavigationActive || (!mobileEpisodeLayout && pendingPlaybackReturnId != null)) &&
                    (!initialEpisodeFocusComplete || pendingPlaybackReturnId != null))
            .focusRequester(episodeFocusParkingRequester)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key in listOf(
                        Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)) {
                    episodeRowState.motion.cancelOther(episodeMove)
                    // Explicit navigation owns focus from this point. The first
                    // touch-to-D-pad switch must not run a late Resume entry request.
                    initialEpisodeFocusComplete = true
                    handledPlaybackReturnFocusId = entryPlaybackReturnFocusId
                }
                // Hold the entry cursor inside this screen while there is no episode
                // to select. Back continues through the normal navigation handler.
                remoteNavigationActive && pendingPlaybackReturnId != null && entryFocusTarget == SeriesEpisodeEntryFocus.Loading &&
                    event.key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
            }
            .focusable(remoteNavigationActive && (mobileEpisodeLayout ||
                (!initialEpisodeFocusComplete && state.loading) || entryFocusTarget == SeriesEpisodeEntryFocus.Loading))
    ) {
        com.nikhil.niktv.discovery.ProviderDetailHeader(series, CatalogType.SERIES, state,
            metadataSource = metadataSource,
            compactSeries = mobileEpisodeLayout,
            episodeLoadMessage = loadMessage,
            play = { primaryEpisodeToPlay?.let(play) ?: refreshCatalog() }, close = closeSeries,
            favorite = { toggleFavorite(series) }, isFavorite = isFavorite,
            openTmdbMovie = openTmdbMovie, openTmdbSeries = openTmdbSeries,
            playLabel = if (!mobileEpisodeLayout && (primaryEpisodeToPlay != null || state.loading)) {
                if (recentEpisode != null || watchedEntryEpisode != null) "Resume" else if (episodeSortDescending) "Play latest" else "Start series"
            } else if (primaryEpisodeToPlay == null && state.loading) "Loading episodes…" else if (primaryEpisodeToPlay == null) "Retry IPTV episodes" else if (recentEpisode != null) "Resume ${primaryEpisodeToPlay.actionEpisodeLabel()}" else if (episodeSortDescending) "Play latest" else "Start series",
            playEnabled = primaryEpisodeToPlay != null || !state.loading,
            progressLabel = (recentEpisode ?: watchedEntryEpisode)?.let { episode ->
                listOfNotNull(episode.actionEpisodeLabel(), episodeRemainingLabel(progressByEpisode[episode.id])).joinToString(" · ")
            },
            progressFraction = (recentEpisode ?: watchedEntryEpisode)?.let { progressByEpisode[it.id] }?.takeIf { it.durationMillis > 0 }?.let {
                (it.positionMillis.toFloat() / it.durationMillis).coerceIn(0f, 1f)
            },
            castUp = { if (!mobileEpisodeLayout) requestWideFocus(SeriesDetailFocus.TOOLS, castButtonRequester) else runCatching { castButtonRequester.requestFocus() } },
            relatedUp = { if (!mobileEpisodeLayout) requestWideFocus(SeriesDetailFocus.TOOLS, relatedButtonRequester) else runCatching { relatedButtonRequester.requestFocus() } },
            playRequester = detailPlayRequester, backRequester = heroActionRequesters[0],
            episodeDown = if (!mobileEpisodeLayout) ({ focusLandscapeEpisode() }) else null,
            heroUp = if (!mobileEpisodeLayout) ({ moveWideFocus(SeriesDetailFocus.PLAY, -1) }) else null,
            topDown = if (!mobileEpisodeLayout) ({ moveWideFocus(SeriesDetailFocus.TOP, 1) }) else null,
            seasonCounts = { tmdbSeasonCounts = it },
            synopsisRequester = synopsisRequester,
            synopsisAvailable = { hasSynopsis = it },
            synopsisUp = if (!mobileEpisodeLayout) ({ moveWideFocus(SeriesDetailFocus.INFO, -1) }) else null,
            synopsisDown = if (!mobileEpisodeLayout) ({ lastHeroControl = synopsisRequester; moveWideFocus(SeriesDetailFocus.INFO, 1) }) else null,
            down = {
                if (!mobileEpisodeLayout) { lastHeroControl = detailPlayRequester; moveWideFocus(SeriesDetailFocus.PLAY, 1) } else detailScope.launch {
                    if (filteredEpisodes.isNotEmpty()) {
                        if (!mobileEpisodeLayout) episodeListState.scrollToItem(SERIES_EPISODE_START_INDEX, -toolbarHeightPx)
                        repeat(12) { withFrameNanos { }; if (runCatching { firstEpisodeRequester.requestFocus() }.getOrDefault(false)) return@launch }
                    }
                }
            }, tools = {
                com.nikhil.niktv.discovery.DiscoveryAction(
                    if (isWatched) "Following" else "Notify me", if (isWatched) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                    iconOnly = true, modifier = Modifier.semantics { selected = isWatched }, onClick = toggleSeriesWatch)
                Box {
                    com.nikhil.niktv.discovery.DiscoveryAction("Series options", Icons.Default.Settings, iconOnly = true) { moreActionsExpanded = true }
                    NikMenuSheet(moreActionsExpanded,
                        { moreActionsExpanded = false }, title = "Series options") {
                        ProviderMetadataLookupMenuItem(series, CatalogType.SERIES) { moreActionsExpanded = false }
                        downloadEntireSeries?.let { action ->
                            NikDropdownMenuItem(text = { Text("Download entire series") },
                                leadingIcon = { Icon(Icons.Default.Download, null) },
                                onClick = { moreActionsExpanded = false; action() })
                        }
                        NikDropdownMenuItem(text = { Text("Refresh episodes") }, leadingIcon = { Icon(Icons.Default.Refresh, null) },
                            onClick = { moreActionsExpanded = false; refreshCatalog() })
                        NikDropdownMenuItem(text = { Text(if (state.useTmdbEpisodeMetadata) "Use IPTV episode details" else "Use TMDB episode details") },
                            leadingIcon = { Icon(Icons.Default.Info, null) },
                            onClick = { moreActionsExpanded = false; setUseTmdbEpisodeMetadata(!state.useTmdbEpisodeMetadata) })
                        NikDropdownMenuItem(text = { Text(if (state.tmdbEpisodeCacheRefreshing) "Refreshing episode details…" else "Refresh TMDB episode details") },
                            leadingIcon = { Icon(Icons.Default.Cached, null) }, enabled = !state.tmdbEpisodeCacheRefreshing,
                            onClick = { moreActionsExpanded = false; refreshTmdbEpisodeCache() })
                        NikDropdownMenuItem(text = { Text("Series settings") }, leadingIcon = { Icon(Icons.Default.Settings, null) },
                            onClick = { moreActionsExpanded = false; openSettings() })
                    }
                }
            }, layout = { hero, castRow, supplementary, focusCast, focusRelated ->
            val controls: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .then(if (mobileEpisodeLayout) Modifier.fillMaxWidth() else Modifier).onSizeChanged { toolbarHeightPx = it.height }
                        .seriesEpisodeToolbarInsets(mobileEpisodeLayout),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SeriesEpisodeToolbar(
                        season = {
                            SeriesSeasonDropdown(availableSeasons, selectedSeason, seasonButtonRequester,
                                choose = { season ->
                                                episodeMove?.cancel()
                                                wideFocusCoordinator.cancel()
                                                initialEpisodeFocusComplete = true
                                                handledPlaybackReturnFocusId = entryPlaybackReturnFocusId
                                                pendingWatchedJump = null
                                                requestedSeasonFocus = season
                                                loadSeriesSeason(season)
                                }, refresh = refreshCatalog)
                        },
                        loadMessage = loadMessage,
                        count = seriesEpisodeCountLabel(filteredEpisodes.size, state.episodeHasMore, activeSearchQuery.isNotBlank()),
                        compact = mobileEpisodeLayout, inline = !mobileEpisodeLayout, posterRowLayout = !mobileEpisodeLayout,
                        newestFirst = episodeSortDescending, onNewestFirst = {
                            episodeSortDescending = it
                            focusedEpisodeId = null
                        },
                        listView = episodeListView, onListView = {
                            // Capture before changing layout: LazyColumn may already re-anchor
                            // its shared episode keys when the new content is measured.
                            pendingLayoutEpisode = episodeRowState.firstVisibleItemIndex * viewportColumns
                            setEpisodeListView(it)
                        },
                        searchOpen = expandedPanel == SeriesDetailPanel.SEARCH,
                        onSearch = {
                            // Explicit interaction supersedes an unfinished automatic entry restore.
                            episodeMove?.cancel()
                            wideFocusCoordinator.cancel()
                            initialEpisodeFocusComplete = true
                            handledPlaybackReturnFocusId = entryPlaybackReturnFocusId
                            if (expandedPanel == SeriesDetailPanel.SEARCH) closeEpisodeSearch()
                            else { episodeTextEditing = true; expandedPanel = SeriesDetailPanel.SEARCH }
                        },
                        searchRequester = toolbarRequester, sortRequester = sortRequester, layoutRequester = layoutRequester,
                        onSortApplied = {
                            if (!episodeSortDescending && state.episodeHasMore && goToEpisode != null) goToEpisode(null)
                            else requestEpisodeFocus(revealParent = true, fromStart = true)
                        },
                        onGoToEpisode = goToEpisode?.let { callback -> { number -> callback(number) } },
                        onLastWatched = (watchedEntryEpisode ?: recentEpisode)?.let { watched -> {
                            if (expandedPanel == SeriesDetailPanel.SEARCH) closeEpisodeSearch()
                            initialEpisodeFocusComplete = true
                            handledPlaybackReturnFocusId = entryPlaybackReturnFocusId
                            pendingWatchedJump = watched
                            val season = watched.seasonNumber ?: watched.title.seasonNumberFromTitle()
                            if (season != null && season != state.selectedSeriesSeason) loadSeriesSeason(season)
                        } },
                        beforeAction = { episodeTextEditing = false; keyboardController?.hide() },
                        searchField = { SeriesEpisodeSearchField(
                                    value = searchQuery, change = {
                                        searchQuery = it
                                        episodeScrollReset++
                                    },
                                    close = ::closeEpisodeSearch,
                                    clear = { searchQuery = ""; episodeScrollReset++ },
                                    readOnly = !episodeTextEditing,
                                    activate = {
                                        episodeTextEditing = true
                                        detailScope.launch { withFrameNanos { }; episodeSearchRequester.requestFocus(); keyboardController?.show() }
                                    },
                                    modifier = Modifier.fillMaxWidth().focusRequester(episodeSearchRequester)
                                        .onPreviewKeyEvent { event ->
                                            when {
                                                event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp -> {
                                                    episodeTextEditing = false
                                                    keyboardController?.hide()
                                                    if (!mobileEpisodeLayout) moveWideFocus(SeriesDetailFocus.SORT, -1) else runCatching { sortRequester.requestFocus() }; true
                                                }
                                                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown -> {
                                                    episodeTextEditing = false
                                                    keyboardController?.hide()
                                                    detailScope.launch {
                                                        if (filteredEpisodes.isNotEmpty()) {
                                                            if (!mobileEpisodeLayout) episodeListState.scrollToItem(SERIES_EPISODE_START_INDEX, -toolbarHeightPx)
                                                            repeat(12) { withFrameNanos { }; if (runCatching { firstEpisodeRequester.requestFocus() }.getOrDefault(false)) return@launch }
                                                        }
                                                    }; true
                                                }
                                                else -> false
                                            }
                                        },
                                    options = KeyboardOptions(imeAction = ImeAction.Search),
                                    actions = KeyboardActions(onSearch = {
                                        runCatching { toolbarRequester.requestFocus() }
                                        episodeTextEditing = false
                                        keyboardController?.hide()
                                    })) },
                        modifier = Modifier.onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) when (event.key) {
                                Key.DirectionUp -> {
                                    if (!mobileEpisodeLayout) {
                                        episodeTextEditing = false; keyboardController?.hide()
                                        moveWideFocus(SeriesDetailFocus.SORT, -1); true
                                    } else false
                                }
                                Key.DirectionDown -> {
                                    episodeTextEditing = false; keyboardController?.hide()
                                    focusLandscapeEpisode()
                                    true
                                }
                                else -> false
                            } else false
                        }
                    )

                }
            }

        val detailsTools: @Composable () -> Unit = {
            com.nikhil.niktv.discovery.DetailMoreActions(
                Modifier.focusRequester(castButtonRequester).focusRequester(relatedButtonRequester)
                    .onFocusChanged { if (it.isFocused) lastHeroControl = castButtonRequester }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionDown) false else {
                            when (expandedPanel) {
                                SeriesDetailPanel.CAST -> detailScope.launch { repeat(20) { withFrameNanos { }; if (focusCast?.invoke() == true) return@launch } }
                                SeriesDetailPanel.RELATED -> detailScope.launch { repeat(20) { withFrameNanos { }; if (focusRelated?.invoke() == true) return@launch } }
                                else -> if (!mobileEpisodeLayout) requestWideFocus(SeriesDetailFocus.SEASONS) else focusLandscapeEpisode()
                            }
                            true
                        }
                    },
                cast = focusCast?.let { { expandedPanel = if (expandedPanel == SeriesDetailPanel.CAST) null else SeriesDetailPanel.CAST } },
                related = focusRelated?.let { { expandedPanel = if (expandedPanel == SeriesDetailPanel.RELATED) null else SeriesDetailPanel.RELATED } },
                trailer = com.nikhil.niktv.discovery.LocalSeriesTrailer.current, extrasInSheet = true)
        }
        com.nikhil.niktv.discovery.SeriesExtrasSheet(
            open = expandedPanel == SeriesDetailPanel.CAST || expandedPanel == SeriesDetailPanel.RELATED,
            title = if (expandedPanel == SeriesDetailPanel.CAST) "Cast" else "Related",
            origin = castButtonRequester,
            close = { expandedPanel = null },
            enter = if (expandedPanel == SeriesDetailPanel.CAST) focusCast else focusRelated
        ) { if (expandedPanel == SeriesDetailPanel.CAST) castRow() else supplementary() }
        val detailsPanel: @Composable () -> Unit = {}
        val seriesHero: @Composable () -> Unit = {
            CompositionLocalProvider(
                com.nikhil.niktv.discovery.LocalProviderSynopsisActions provides detailsTools,
                com.nikhil.niktv.discovery.LocalProviderEpisodeControls provides if (mobileEpisodeLayout) null else controls,
                com.nikhil.niktv.discovery.LocalProviderSynopsisPanel provides detailsPanel
            ) { Box(Modifier.onSizeChanged { heroHeightPx = it.height }) { hero() } }
        }
        val seriesContent: @Composable () -> Unit = {
        LazyColumn(
            Modifier.fillMaxSize().then(if (mobileEpisodeLayout) Modifier.statusBarsPadding().navigationBarsPadding().imePadding()
                .onSizeChanged { contentHeightPx = it.height } else Modifier.onSizeChanged { panelViewportHeightPx = it.height }),
            state = episodeListState,
            userScrollEnabled = false,
            contentPadding = PaddingValues(0.dp)
        ) {
            item("series-hero") {
                if (mobileEpisodeLayout) seriesHero()
            }


            if (mobileEpisodeLayout) stickyHeader("series-controls") { controls() }
            else item("series-controls") { /* Stable slot for episode focus/pagination indices. */ }

            item("series-inline-details") {
                // Retain the slot so saved episode and pagination indices stay stable.
                if (mobileEpisodeLayout) state.episodePagingError?.takeIf {
                    it.profile == profile && it.series == series.id && it.season == selectedSeason
                }?.let { failure ->
                    SeriesEpisodePagingError(failure.message) {
                        runCatching { sortRequester.requestFocus() }
                        loadMoreEpisodes()
                    }
                }
            }

            if (state.items.isEmpty() && state.loading && !(episodeListView && !mobileEpisodeLayout)) {
                item("episodes-loading") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text("Loading episodes from server…", color = Color.LightGray)
                        }
                    }
                }
            } else if (filteredEpisodes.isEmpty() && !(episodeListView && !mobileEpisodeLayout)) {
                item("episodes-empty") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (activeSearchQuery.isBlank()) "No episodes found for this series." else "No episodes matching “${activeSearchQuery.trim()}”",
                            color = Color.LightGray
                        )
                    }
                }
            } else {
                val episodeCard: @Composable (MediaItem, Modifier) -> Unit = { episode, cell ->
                    val progress = progressByEpisode[episode.id]
                    val isRecent = (watchedEntryEpisode ?: recentEpisode)?.id == episode.id

                    ModernEpisodeCard(
                        episode = episode,
                        series = series,
                        progress = progress,
                        isCurrentResume = isRecent,
                        isNew = episode.id in newIds,
                        landscapePoster = !episodeListView,
                        wideList = episodeListView && !mobileEpisodeLayout,
                        compactList = twoColumnList,
                        onClick = { play(episode) },
                        offlineDownload = state.offlineDownloads.firstOrNull { download ->
                            download.catalogType == CatalogType.SERIES && download.media.id == episode.id
                        },
                        offlineRevision = state.offlineDownloadRevision,
                        onDownload = { downloadForOffline(episode, CatalogType.SERIES, series) },
                        onDownloadSelection = downloadEpisodeSelection,
                        onRemoveDownload = { removeOfflineDownload(episode, CatalogType.SERIES) },
                        refreshTmdb = { refreshEpisodeTmdb(episode) },
                        refreshingTmdb = singleMetadataRefresh?.let { it.episode == episode.id && it.running } == true,
                        modifier = cell
                            .onSizeChanged { if (episode.id == filteredEpisodes.lastOrNull()?.id) lastEpisodeHeightPx = it.height }
                            .then(if (episodeListView || !mobileEpisodeLayout) Modifier.fillMaxWidth() else Modifier.width(170.dp))
                            .focusRequester(remember(landscapeRequesters, episode.id) { landscapeRequesters.getOrPut(episode.id) { FocusRequester() } })
                            // Wide Continue Watching entry also owns focus after a touch-open.
                            // Keep this permission stable as input mode changes.
                            .then(if (!mobileEpisodeLayout) Modifier.focusProperties { canFocus = true } else Modifier)
                            .onPreviewKeyEvent { event ->
                                if (posterRow && event.type == KeyEventType.KeyDown) {
                                    val index = filteredEpisodes.indexOfFirst { it.id == episode.id }
                                    when (event.key) {
                                        Key.DirectionUp, Key.Menu -> { requestWideFocus(SeriesDetailFocus.SORT); true }
                                        Key.DirectionDown -> true
                                        Key.DirectionLeft -> {
                                            if (index > 0) requestEpisodeFocus(revealParent = false, exactId = filteredEpisodes[index - 1].id, directional = true)
                                            else requestWideFocus(SeriesDetailFocus.SEASONS)
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            if (index < filteredEpisodes.lastIndex) requestEpisodeFocus(revealParent = false, exactId = filteredEpisodes[index + 1].id, directional = true)
                                            else requestWideFocus(SeriesDetailFocus.SORT)
                                            true
                                        }
                                        else -> false
                                    }
                                } else if (viewportColumns > 1 && event.type == KeyEventType.KeyDown) {
                                    val index = filteredEpisodes.indexOfFirst { it.id == episode.id }
                                    val target = when (event.key) {
                                        Key.DirectionLeft -> seriesEpisodeGridMove(index, filteredEpisodes.size, viewportColumns, dx = -1)
                                        Key.DirectionRight -> seriesEpisodeGridMove(index, filteredEpisodes.size, viewportColumns, dx = 1)
                                        Key.DirectionUp -> seriesEpisodeGridMove(index, filteredEpisodes.size, viewportColumns, dy = -1)
                                        Key.DirectionDown -> seriesEpisodeGridMove(index, filteredEpisodes.size, viewportColumns, dy = 1)
                                        Key.Menu -> null
                                        else -> -1
                                    }
                                    when {
                                        target == -1 -> false
                                        target == index -> true
                                        target == null -> { requestWideFocus(if (event.key == Key.DirectionLeft && availableSeasons.isNotEmpty()) SeriesDetailFocus.SEASONS else SeriesDetailFocus.SORT); true }
                                        else -> { requestEpisodeFocus(revealParent = false, exactId = filteredEpisodes[target].id, directional = true); true }
                                    }
                                } else if (episodeListView && !mobileEpisodeLayout && event.type == KeyEventType.KeyDown) when (event.key) {
                                    Key.DirectionUp -> if (episode.id == filteredEpisodes.firstOrNull()?.id) { requestWideFocus(SeriesDetailFocus.SORT); true } else false
                                    Key.DirectionLeft -> if (availableSeasons.isNotEmpty()) runCatching { seasonButtonRequester.requestFocus() }.getOrDefault(false) else false
                                    else -> false
                                } else false
                            }
                            .then(if (episode.id == filteredEpisodes.firstOrNull()?.id) Modifier.focusRequester(firstEpisodeRequester) else Modifier)
                            .then(if ((entryFocusTarget as? SeriesEpisodeEntryFocus.Episode)?.id == episode.id) {
                                Modifier.focusRequester(entryEpisodeRequester)
                            } else Modifier)
                            .onFocusChanged {
                                navigationTrace?.invoke("provider-episode-changed id=${episode.id} hasFocus=${it.hasFocus}")
                                if (it.hasFocus) focusedEpisodeId = episode.id
                            }
                            .padding(
                                horizontal = if (verticalEpisodeLayout) (if (mobileEpisodeLayout) 14.dp else 24.dp) else 0.dp,
                                vertical = if (mobileEpisodeLayout && episodeListView) 4.dp else 0.dp
                            )
                    )
                }
                if (verticalEpisodeLayout) items(filteredEpisodes, key = { it.id }) { episodeCard(it, Modifier) }
                else if (episodeListView && !twoColumnList) item("episode-row") {
                    Row(Modifier.fillMaxWidth().height(if (mobileEpisodeLayout) phoneEpisodeHeight else wideEpisodeHeight)
                        .episodeViewportFocus()
                        .padding(horizontal = if (mobileEpisodeLayout) 14.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.weight(1f).fillMaxHeight().onSizeChanged { episodeViewportHeightPx = it.height }) {
                        LazyColumn(Modifier.fillMaxSize().padding(end = 6.dp), state = episodeRowState.list,
                            contentPadding = PaddingValues(bottom = if (!state.episodeHasMore &&
                                recentEpisode?.id == filteredEpisodes.lastOrNull()?.id && lastEpisodeHeightPx > 0)
                                with(density) { (episodeViewportHeightPx - lastEpisodeHeightPx).coerceAtLeast(0).toDp() } else 0.dp),
                            verticalArrangement = Arrangement.spacedBy(if (shortLandscapeEpisodes) 4.dp else 8.dp)) {
                            if (filteredEpisodes.isEmpty()) item("episode-status") {
                                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                                    if (state.loading) Column(horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CircularProgressIndicator()
                                        Text("Loading episodes from server…", color = Color.LightGray)
                                    } else Text(if (activeSearchQuery.isBlank()) "No episodes found for this series."
                                        else "No episodes matching “${activeSearchQuery.trim()}”", color = Color.LightGray)
                                }
                            }
                            items(filteredEpisodes, key = { it.id }) { episodeCard(it, Modifier) }
                            if ((state.episodeHasMore || state.episodeLoadingMore) && activeSearchQuery.isBlank()) item("episodes-load-more") {
                                NikTvSecondaryActionButton(loadMoreEpisodes, Modifier.fillMaxWidth().focusRequester(moreRequester)) {
                                    Text(if (state.episodeLoadingMore) "Loading episodes…" else "Load more episodes")
                                }
                            }
                        }
                        SeriesEpisodeScrollIndicator(episodeRowState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                } else if (posterRow) item("episode-row") {
                    if (filteredEpisodes.isEmpty()) Box(Modifier.fillMaxWidth().height(wideEpisodeHeight), contentAlignment = Alignment.Center) {
                        Text(if (state.loading) "Loading episodes…" else if (activeSearchQuery.isBlank()) "No episodes found for this series."
                            else "No episodes matching “${activeSearchQuery.trim()}”", color = Color.LightGray)
                    } else SeriesEpisodeRow(filteredEpisodes, episodeRowState, key = { it.id },
                        animateNewItems = !reducedMotion,
                        modifier = Modifier.fillMaxWidth().height(wideEpisodeHeight).episodeViewportFocus(),
                        tail = if ((state.episodeHasMore || state.episodeLoadingMore) && activeSearchQuery.isBlank()) ({
                            NikTvSecondaryActionButton(loadMoreEpisodes, Modifier.fillMaxSize().focusRequester(moreRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) { requestWideFocus(SeriesDetailFocus.SORT); true } else false
                                }) { Text(if (state.episodeLoadingMore) "Loading episodes…" else "Load more episodes") }
                        }) else null) { _, episode, cell -> episodeCard(episode, cell) }
                } else if (!mobileEpisodeLayout) item("episode-row") {
                    if (filteredEpisodes.isEmpty()) Box(Modifier.fillMaxWidth().height(wideEpisodeHeight), contentAlignment = Alignment.Center) {
                        Text(if (state.loading) "Loading episodes…" else if (activeSearchQuery.isBlank()) "No episodes found for this series."
                            else "No episodes matching “${activeSearchQuery.trim()}”", color = Color.LightGray)
                    } else SeriesEpisodeGrid(filteredEpisodes, viewportColumns, episodeRowState, key = { it.id },
                        animateNewItems = !reducedMotion,
                        modifier = Modifier.fillMaxWidth().height(wideEpisodeHeight).episodeViewportFocus(),
                        fitRows = twoColumnList,
                        tail = if ((state.episodeHasMore || state.episodeLoadingMore) && activeSearchQuery.isBlank()) ({
                            NikTvSecondaryActionButton(loadMoreEpisodes, Modifier.fillMaxWidth().focusRequester(moreRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) { focusLandscapeEpisode(); true } else false
                                }) { Text(if (state.episodeLoadingMore) "Loading episodes…" else "Load more episodes") }
                        }) else null) { _, episode, cell -> episodeCard(episode, cell) }
                } else item("episode-row") {
                    SeriesEpisodeRow(filteredEpisodes, episodeRowState, key = { it.id }, phone = true,
                        modifier = Modifier.fillMaxWidth().then(if (!mobileEpisodeLayout) Modifier.height(wideEpisodeHeight) else Modifier)
                            .episodeViewportFocus().onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                                Key.DirectionUp -> {
                                    if (!mobileEpisodeLayout && availableSeasons.isNotEmpty()) requestWideFocus(SeriesDetailFocus.SEASONS)
                                    else moveWideFocus(SeriesDetailFocus.EPISODES, -1); true
                                }
                                Key.DirectionDown -> true
                                else -> false
                            }
                        }, tail = if ((state.episodeHasMore || state.episodeLoadingMore) && activeSearchQuery.isBlank()) ({
                                Box(Modifier.width(200.dp).heightIn(min = 200.dp), contentAlignment = Alignment.Center) {
                                    NikTvSecondaryActionButton(onClick = loadMoreEpisodes,
                                        modifier = Modifier.fillMaxWidth().focusRequester(moreRequester).onPreviewKeyEvent { event ->
                                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) { focusLandscapeEpisode(); true } else false
                                        }) {
                                        if (state.episodeLoadingMore) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Icon(Icons.Default.Add, null, Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (state.episodeLoadingMore) "Loading episodes…" else "Load more episodes")
                                    }
                                }
                        }) else null) { _, episode, cell -> episodeCard(episode, cell) }
                }
                if (verticalEpisodeLayout && (state.episodeHasMore || state.episodeLoadingMore) && activeSearchQuery.isBlank()) {
                    item("episodes-load-more") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp), contentAlignment = Alignment.Center) {
                            NikTvSecondaryActionButton(
                                onClick = loadMoreEpisodes,
                                // Keeping the button enabled preserves the current TV
                                // focus target while the next page is being appended.
                                enabled = true,
                                modifier = Modifier.heightIn(min = 48.dp).focusRequester(moreRequester)
                                    .then(if (!mobileEpisodeLayout) Modifier.onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) { focusLandscapeEpisode(); true } else false
                                    } else Modifier).remoteFocusFrame(RoundedCornerShape(10.dp)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                if (state.episodeLoadingMore) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                                else Icon(Icons.Default.Add, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (state.episodeLoadingMore) "Loading more episodes…" else "Load more episodes", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        }
        if (mobileEpisodeLayout) Box(Modifier.fillMaxSize()) {
            seriesContent()
            SeriesEpisodeRefreshProgress(loadMessage != null,
                Modifier.align(Alignment.TopCenter))
        }
        else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .onSizeChanged { contentHeightPx = it.height }) {
            seriesHero()
            SeriesEpisodePanel(Modifier.weight(1f).fillMaxWidth()
                .padding(start = if (shortLandscapeEpisodes) 16.dp else 24.dp,
                    end = if (shortLandscapeEpisodes) 16.dp else 24.dp,
                    bottom = if (shortLandscapeEpisodes) 8.dp else 16.dp),
                compact = shortLandscapeEpisodes, loading = seriesEpisodePanelLoading(state.loading, episodeIds, entryFocusTarget),
                loadingColumns = if (posterRow) 6 else viewportColumns, posterRow = posterRow, toolbar = null,
                refreshing = loadMessage != null, episodes = {
                    Column(Modifier.fillMaxSize()) {
                        state.episodePagingError?.takeIf { it.profile == profile && it.series == series.id && it.season == selectedSeason }?.let {
                            SeriesEpisodePagingError(it.message) {
                                // The retry row can disappear after success. Move to its
                                // surviving toolbar target before clearing the error.
                                runCatching { sortRequester.requestFocus() }
                                loadMoreEpisodes()
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) { seriesContent() }
                    }
                })
        }
        })

    }

}

@Composable
private fun SeriesEpisodeScrollIndicator(state: SeriesEpisodeViewportState, modifier: Modifier = Modifier) {
    Canvas(modifier.width(3.dp).padding(vertical = 6.dp)) {
        val info = state.layoutInfo
        if (info.totalItemsCount <= info.visibleItemsInfo.size || info.visibleItemsInfo.isEmpty()) return@Canvas
        val first = info.visibleItemsInfo.first()
        val fraction = (info.visibleItemsInfo.size.toFloat() / info.totalItemsCount).coerceIn(.04f, 1f)
        val thumbHeight = size.height * fraction
        val progress = ((first.index + state.firstVisibleItemScrollOffset.toFloat() / first.size.coerceAtLeast(1)) /
            (info.totalItemsCount - info.visibleItemsInfo.size).coerceAtLeast(1)).coerceIn(0f, 1f)
        drawRoundRect(Color.White.copy(alpha = .12f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width))
        drawRoundRect(Color.White.copy(alpha = .6f), topLeft = androidx.compose.ui.geometry.Offset(0f, (size.height - thumbHeight) * progress),
            size = androidx.compose.ui.geometry.Size(size.width, thumbHeight), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width))
    }
}

@Composable
private fun SeriesToolbarButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    NikTvSecondaryActionButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).widthIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
    ) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModernEpisodeCard(
    episode: MediaItem,
    series: MediaItem,
    progress: PlaybackProgress?,
    isCurrentResume: Boolean,
    onClick: () -> Unit,
    offlineDownload: OfflineMediaDownload?,
    offlineRevision: Long,
    onDownload: (() -> Unit)?,
    onRemoveDownload: (() -> Unit)?,
    landscapePoster: Boolean = false,
    wideList: Boolean = false,
    compactList: Boolean = false,
    refreshTmdb: (() -> Unit)? = null,
    refreshingTmdb: Boolean = false,
    modifier: Modifier = Modifier,
    showAlternateSources: Boolean = true,
    isNew: Boolean = false,
    onOptionsRequest: (() -> Unit)? = null,
    onDownloadSelection: ((com.nikhil.niktv.data.EpisodeDownloadSelection?) -> Unit)? = null
) {
    val overlayFocusManager = LocalFocusManager.current
    val overlayKeyboard = LocalSoftwareKeyboardController.current
    fun releaseSearchEditingFocus() {
        // A touch-opened episode dialog must not restore an offscreen text caret.
        // BasicTextField otherwise reveals that caret again when the window regains focus.
        overlayKeyboard?.hide()
    }
    var focused by remember { mutableStateOf(false) }
    var episodeActionsExpanded by remember(episode.id) { mutableStateOf(false) }
    var descriptionDialogOpen by remember(episode.id) { mutableStateOf(false) }
    val episodeFocusRequester = remember(episode.id) { FocusRequester() }
    fun retainEpisodeFocus() {
        releaseSearchEditingFocus()
        runCatching { episodeFocusRequester.requestFocus() }
    }
    fun openEpisodeActions() {
        retainEpisodeFocus()
        if (onOptionsRequest != null) onOptionsRequest() else episodeActionsExpanded = true
    }
    val episodeInteractionSource = remember(episode.id) { MutableInteractionSource() }
    val episodeContext = LocalContext.current
    val episodeConfiguration = LocalConfiguration.current
    val isTv = episodeContext.isTvLikeDevice(episodeConfiguration)
    var confirmRemoval by remember { mutableStateOf(false) }
    val episodeHost = androidx.compose.ui.platform.LocalView.current
    var hadOverlay by remember(episode.id) { mutableStateOf(false) }
    LaunchedEffect(landscapePoster, wideList, episodeActionsExpanded, descriptionDialogOpen, confirmRemoval) {
        if (landscapePoster || wideList) {
            if (episodeActionsExpanded || descriptionDialogOpen || confirmRemoval) hadOverlay = true
            else if (hadOverlay) {
                hadOverlay = false
                repeat(30) { withFrameNanos { }
                    if (episodeHost.hasWindowFocus() && runCatching { episodeFocusRequester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                }
            }
        }
    }
    val offlineInfo = observedOfflineDownloadInfo(offlineDownload)
    val offlineStatus = offlineInfo?.status
    var downloadRequested by remember(episode.id) { mutableStateOf(false) }
    LaunchedEffect(downloadRequested, offlineDownload?.requestId) {
        when {
            offlineDownload != null -> downloadRequested = false
            downloadRequested -> {
                // URL resolution and persistence happen asynchronously. Keep the
                // row responsive immediately, but allow another attempt if they fail.
                delay(5_000L)
                downloadRequested = false
            }
        }
    }
    val displayedOfflineStatus =
        if (downloadRequested && offlineDownload == null) OfflineDownloadStatus.QUEUED else offlineStatus

    val mobileLayout =
        !isTv &&
            episodeConfiguration.smallestScreenWidthDp < 600
    val imageUrl = episode.logo?.takeIf(String::isNotBlank) ?: series.logo
    val episodeDescription = episode.description?.takeUnless { description ->
        description.trim().equals(series.description?.trim(), ignoreCase = true)
    }
    val hasEpisodeActions = showAlternateSources || onDownload != null || onRemoveDownload != null ||
        refreshTmdb != null || !episodeDescription.isNullOrBlank() || onOptionsRequest != null

    val progressFraction = remember(progress) {
        if (progress != null && progress.durationMillis > 0L) {
            (progress.positionMillis.toFloat() / progress.durationMillis.toFloat()).coerceIn(0f, 1f)
        } else 0f
    }

    // Anchor the menu to this row, rather than the enclosing episode list.
    Box(modifier = modifier) {
    if (landscapePoster || wideList) com.nikhil.niktv.discovery.DiscoveryEpisodeTile(
        title = episode.displayTitle(series), artwork = imageUrl,
        label = listOfNotNull((episode.seasonNumber ?: episode.title.seasonNumberFromTitle())?.let { "S$it" },
            (episode.episodeNumber ?: episode.title.episodeNumberFromTitle())?.let { "E$it" }).joinToString(" · "),
        metadata = episode.displayAirDate().orEmpty(), progress = progressFraction,
        downloadMedia = episode,
        remaining = episodeRemainingLabel(progress), resume = isCurrentResume, isNew = isNew,
        listView = wideList, compactList = compactList, overview = episodeDescription,
        portrait = landscapePoster && (isTv || episodeConfiguration.smallestScreenWidthDp >= 600 ||
            episodeConfiguration.screenWidthDp > episodeConfiguration.screenHeightDp),
        modifier = Modifier.fillMaxWidth().focusRequester(episodeFocusRequester),
        onClick = onClick, onLongClick = ::openEpisodeActions)
    else Surface(
        shape = RoundedCornerShape(12.dp),
        color = when {
            focused || episodeActionsExpanded -> Color(0xFF303A49)
            else -> Color.White.copy(alpha = .055f)
        },
        border = when {
            focused || episodeActionsExpanded -> BorderStroke(2.dp, Color(0xFFF1F3F5))
            else -> BorderStroke(1.dp, Color.White.copy(alpha = .15f))
        },
        shadowElevation = if (focused) 8.dp else 0.dp,
        modifier = Modifier.fillMaxWidth()
            .focusRequester(episodeFocusRequester)
            .onFocusChanged { focused = it.isFocused }
            .remoteCombinedClickable(
                interactionSource = episodeInteractionSource,
                onClick = onClick,
                onLongClick = if (hasEpisodeActions) ::openEpisodeActions else null
            )
    ) {
        Column {
        Row(
            modifier = Modifier.padding(
                horizontal = if (mobileLayout) 8.dp else 10.dp,
                vertical = if (mobileLayout) 8.dp else 9.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(
                if (mobileLayout) 10.dp else 14.dp
            )
        ) {
            Box(
                modifier = Modifier
                    .then(
                        if (mobileLayout) {
                            Modifier
                                .width(92.dp)
                                .aspectRatio(16f / 9f)
                        } else {
                            Modifier
                                .width(120.dp)
                                .height(68.dp)
                        }
                    )
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1E293B)),
                contentAlignment = Alignment.Center
            ) {
                if (!imageUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = artworkRequest(episodeContext, episode.copy(logo = imageUrl)),
                        contentDescription = episode.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (progressFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Color.Black.copy(alpha = 0.6f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progressFraction)
                                .background(Color(0xFFE50914))
                        )
                    }
                }

            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val epNumber = episode.episodeNumber ?: episode.title.episodeNumberFromTitle()
                val seasonNumber = episode.seasonNumber ?: episode.title.seasonNumberFromTitle()
                val badge = when {
                    seasonNumber != null && epNumber != null -> "S${seasonNumber}:E${epNumber}"
                    epNumber != null -> "EP $epNumber"
                    else -> null
                }
                Text(
                    text = episode.displayTitle(series),
                    modifier = Modifier.fillMaxWidth(),
                    style = if (mobileLayout) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = Color.White,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    badge?.let { Text(it, color = Color(0xFFB9BDC7), style = MaterialTheme.typography.labelSmall) }
                    episode.displayAirDate()?.let { Text(it, color = Color(0xFF9CA3AF), style = MaterialTheme.typography.labelSmall) }
                }
                // Reserve the same status slot for watched and unwatched cards.
                Box(Modifier.heightIn(min = com.nikhil.niktv.ui.NikDesign.episodeStatusHeight)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            com.nikhil.niktv.ui.EpisodeViewingStatus(episodeRemainingLabel(progress), isCurrentResume, isNew, compact = mobileLayout)
                        }
                        com.nikhil.niktv.ui.MediaDownloadBadge(episode, series = series, compact = true)
                    }
                }
                if (!mobileLayout) episode.episodeAddedAtMillis?.let { added ->
                    Text("Added ${formatEpisodeAddedTime(added)}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFA8ADB7))
                }

                if (!mobileLayout && !episodeDescription.isNullOrBlank()) {
                    Text(
                        text = episodeDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray.copy(alpha = 0.8f),
                        maxLines = if (mobileLayout) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

        }
        if (mobileLayout && !episodeDescription.isNullOrBlank()) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
                InlineEpisodeDescription(episodeDescription) { releaseSearchEditingFocus(); descriptionDialogOpen = true }
            }
        }
        }
    }
    if (refreshingTmdb) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp), strokeWidth = 2.dp)
    val batchDownloads = rememberEpisodeDownloadMenuActions(episode, onDownloadSelection) { episodeActionsExpanded = false }
    if (episodeActionsExpanded) {
        val dismissActions = { episodeActionsExpanded = false }
        val request = alternateSourceRequest(episode, CatalogType.SERIES, series,
            episode.seasonNumber ?: episode.title.seasonNumberFromTitle(),
            episode.episodeNumber ?: episode.title.episodeNumberFromTitle())
        val sources = if (showAlternateSources) sourceTileMenuActions(request, dismissActions) else emptyList()
        val prefetch = if (showAlternateSources) request?.let { LocalEpisodePrefetchActions.current?.invoke(it) } else null
        val canDownload = offlineDownload == null || displayedOfflineStatus in setOf(OfflineDownloadStatus.FAILED, OfflineDownloadStatus.MISSING)
        val downloads = batchDownloads + prefetchTileMenuActions(prefetch, dismissActions) + buildList {
            if (canDownload && onDownload != null) add(TileMenuAction("download", "Download episode", Icons.Default.DownloadForOffline,
                enabled = !downloadRequested) { dismissActions(); downloadRequested = true; onDownload() })
            else if (!canDownload && onRemoveDownload != null) add(TileMenuAction("remove-download",
                if (displayedOfflineStatus == OfflineDownloadStatus.COMPLETE) "Delete download" else "Cancel download", Icons.Default.DeleteOutline) {
                dismissActions(); confirmRemoval = true
            })
        }
        val details = listOfNotNull(episodeDescription?.takeIf(String::isNotBlank)?.let {
            TileMenuAction("description", "View description", Icons.Default.Info) {
                dismissActions(); releaseSearchEditingFocus(); descriptionDialogOpen = true
            }
        })
        val reset = LocalResetTileSources.current
        val manage = buildList {
            refreshTmdb?.let { action -> add(TileMenuAction("metadata", if (refreshingTmdb) "Refreshing TMDB details…" else "Refresh TMDB details",
                Icons.Default.Cached, enabled = !refreshingTmdb) { dismissActions(); action() }) }
            if (showAlternateSources && reset != null && request != null) add(TileMenuAction("reset", "Reset this tile", Icons.Default.RestartAlt) { dismissActions(); reset(request) })
        }
        CategorizedTileActionSheet(episode.displayTitle(series), listOfNotNull(
            tileMenuGroup("sources", "Play from another source", Icons.Default.AltRoute, sources),
            tileMenuGroup("downloads", "Downloads", Icons.Default.Download, downloads),
            tileMenuGroup("details", "Details & discover", Icons.Default.Info, details),
            tileMenuGroup("manage", "Manage tile", Icons.Default.Tune, manage)), dismissActions)
    }
    } // Episode row and menu share a fixed overlay anchor.
    episodeDescription?.takeIf(String::isNotBlank)?.let { description ->
        if (descriptionDialogOpen) {
            FullDescriptionDialog(
                title = episode.displayTitle(series),
                description = description,
                cast = episode.cast,
                dismiss = { descriptionDialogOpen = false }
            )
        }
    }
    if (confirmRemoval) AlertDialog(
        onDismissRequest = { confirmRemoval = false },
        title = { Text(if (offlineStatus == OfflineDownloadStatus.COMPLETE) "Delete download?" else "Cancel download?") },
        text = { Text("Remove “${episode.displayTitle(series)}” from offline downloads?") },
        dismissButton = { NikTvTextActionButton(onClick = { confirmRemoval = false }) { Text("Keep") } },
        confirmButton = { NikTvPrimaryActionButton(onClick = { confirmRemoval = false; onRemoveDownload?.invoke() }) { Text("Remove") } }
    )
}
