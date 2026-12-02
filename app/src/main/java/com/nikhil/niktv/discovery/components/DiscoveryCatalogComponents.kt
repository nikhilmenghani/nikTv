package com.nikhil.niktv.discovery.components

import com.nikhil.niktv.ui.*
import com.nikhil.niktv.discovery.LocalDiscoveryExperiment
import com.nikhil.niktv.discovery.providerCollectionOccurrences
import com.nikhil.niktv.discovery.providerCollectionRestoreIndex

import androidx.compose.material.icons.filled.SportsCricket

import com.nikhil.niktv.data.providerDisplayTitle
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication

// MODERN_TILE_BROWSE_V1
//
// Tile-first destination browsing for Home / Movies / Series.
// Shared category and collection browsing inside the modern navigation shell.

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.Gravity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.nikhil.niktv.data.TrendingMovie
import com.nikhil.niktv.data.TrendingSeries
import com.nikhil.niktv.data.artworkRequest
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.data.OfflineMediaDownloads
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.Category
import com.nikhil.niktv.model.DashboardSurface
import com.nikhil.niktv.model.FavoriteKind
import com.nikhil.niktv.model.FavoriteItem
import com.nikhil.niktv.model.FavoriteSource
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.CategoryOrganization
import com.nikhil.niktv.model.LiveChannelSubcategory
import com.nikhil.niktv.model.LiveChannelSubcategories
import com.nikhil.niktv.model.CategoryBrowseMode
import com.nikhil.niktv.data.CategoryCollectionPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.nikhil.niktv.model.PortalType
import com.nikhil.niktv.model.isMissingLiveProgrammeTitle
import com.nikhil.niktv.model.matchesLiveChannelQuery
import com.nikhil.niktv.model.currentLiveProgramme
import com.nikhil.niktv.model.OfflineMediaDownload
import com.nikhil.niktv.model.PlaybackProgress
import com.nikhil.niktv.R
import com.nikhil.niktv.model.RecentItem
import com.nikhil.niktv.model.TmdbHomeSection
import com.nikhil.niktv.model.WatchedSeries
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val ModernAppBackground = Color(0xFF0B0B0F)
private val ModernChromeSurface = Color(0xFF101116)
private val ModernCardSurface = Color(0xFF151720)
private val ModernOutline = Color(0xFF2A2D36)

/** Keeps category viewports alive while the fullscreen player replaces browse UI. */
private val ModernCollectionViewportMemory = com.nikhil.niktv.discovery.CollectionVisitViewportMemory()
private val ModernBrandAccent = Color(0xFF7C8CFF)
private val ModernBrandViolet = Color(0xFFA275FF)

@Composable
private fun modernTvTileTitleStyle(shadowed: Boolean = false): TextStyle =
    MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.sp,
        lineHeight = 14.sp,
        shadow = if (shadowed) Shadow(
            color = Color.Black.copy(alpha = 0.95f),
            offset = Offset(1f, 1f),
            blurRadius = 4f
        ) else null
    )

@Composable
private fun modernTvTileSubtitleStyle(shadowed: Boolean = false): TextStyle =
    MaterialTheme.typography.labelSmall.copy(
        fontSize = 10.sp,
        lineHeight = 12.sp,
        shadow = if (shadowed) Shadow(
            color = Color.Black,
            offset = Offset(1f, 1f),
            blurRadius = 3f
        ) else null
    )

// touchTileShadow is shared in NikTvApp.kt so TV focus never installs
// a zero-elevation shadow layer while touch layouts keep their existing lift.

@Composable
internal fun DiscoveryCatalogContent(
    state: NikTvState,
    dashboardSurface: DashboardSurface,
    openHome: () -> Unit,
    selectType: (CatalogType) -> Unit,
    openFavorites: () -> Unit,
    openSearch: () -> Unit,
    openSettings: () -> Unit,
    openProfileSwitcher: () -> Unit,
    openRecent: (RecentItem) -> Unit,
    removeRecent: (RecentItem) -> Unit,
    openSeries: (MediaItem) -> Unit,
    clearRecentChannels: () -> Unit,
    openWatchedEpisode: (WatchedSeries, MediaItem) -> Unit,
    dismissRecommendation: (com.nikhil.niktv.data.HistoryRecommendationRow) -> Unit,
    dismissWatchedEpisode: (WatchedSeries, MediaItem) -> Unit,
    markEpisodeWatched: (WatchedSeries, MediaItem) -> Unit,
    openTmdbSection: (TmdbHomeSection) -> Unit,
    openIptvCategory: (Category) -> Unit,
    closeSection: () -> Unit,
    openTmdbMovie: (TrendingMovie) -> Unit,
    openTmdbSeries: (TrendingSeries) -> Unit,
    openIptvItem: (MediaItem) -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit,
    loadMoreTmdb: () -> Unit,
    loadMoreIptv: () -> Unit,
    refreshIptv: () -> Unit,
    enrichFocusedCatalogMetadata: suspend (MediaItem, CatalogType) -> Unit,
    enrichVisibleLiveGuides: (List<MediaItem>) -> Unit,
    refreshLiveProgramme: (MediaItem) -> Unit,
    refreshTmdbMatches: (Int, CatalogType) -> Unit,
    findChannelsInCategory: (String) -> Unit,
    cancelCategoryFind: () -> Unit,
    configureTmdb: () -> Unit,
    configureIptv: (CatalogType) -> Unit,
    removeIptvCategory: (CatalogType, String) -> Unit,
    resetSurface: () -> Unit,
    playInContext: ((MediaItem, List<MediaItem>, com.nikhil.niktv.model.PlaybackQueueFilter) -> Unit)? = null
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = context.isModernTileTv(configuration)
    val wide = configuration.screenWidthDp >= 720 || isTv
    val activeTmdb = state.modernTmdbSection
    val activeIptv = state.modernIptvCategory

    val destinationStateHolder = rememberSaveableStateHolder()
    val destinationKey = "${dashboardSurface}:${activeTmdb}:${activeIptv?.id}"
    val liveRoot = dashboardSurface == DashboardSurface.LIVE_TV && activeTmdb == null && activeIptv == null
    StableTileFocusViewport {
    destinationStateHolder.SaveableStateProvider(destinationKey) {
        val destinationModifier = Modifier.fillMaxSize()
        Surface(
            modifier = if (liveRoot) destinationModifier else destinationModifier.destinationEntrance(destinationKey, isTv),
            color = ModernAppBackground
        ) {
            when {
                activeTmdb != null -> {
                    androidx.compose.runtime.key(state.modernTmdbSectionOpenId) {
                    ModernTmdbCollection(
                        state = state,
                        section = activeTmdb,
                        close = closeSection,
                        openMovie = openTmdbMovie,
                        refreshMatches = refreshTmdbMatches,
                        openSeries = openTmdbSeries,
                        toggleFavorite = toggleFavorite,
                        loadMore = loadMoreTmdb,
                        enrichFocusedMetadata = enrichFocusedCatalogMetadata,
                        isTv = isTv
                    )
                    }
                }

                activeIptv != null -> {
                    androidx.compose.runtime.key(state.modernIptvCategoryOpenId) {
                    ModernIptvCollection(
                        state = state,
                        category = activeIptv,
                        close = closeSection,
                        openItem = openIptvItem,
                        playInContext = playInContext,
                        toggleFavorite = toggleFavorite,
                        loadMore = loadMoreIptv,
                        refresh = refreshIptv,
                        enrichFocusedMetadata = enrichFocusedCatalogMetadata,
                        enrichVisibleLiveGuides = enrichVisibleLiveGuides,
                        refreshLiveProgramme = refreshLiveProgramme,
                        findChannelsInCategory = findChannelsInCategory,
                        cancelCategoryFind = cancelCategoryFind,
                        isTv = isTv
                    )
                    }
                }

                else -> {
                    Column(Modifier.fillMaxSize()) {
                        ModernDestinationHub(
                            state = state,
                            refreshLiveProgramme = refreshLiveProgramme,
                            dashboardSurface = dashboardSurface,
                            openRecommendedMovie = openTmdbMovie,
                            openRecommendedSeries = openTmdbSeries,
                            openRecent = openRecent,
                            removeRecent = removeRecent,
                            openSeries = openSeries,
                            clearRecentChannels = clearRecentChannels,
                            openWatchedEpisode = openWatchedEpisode,
                            dismissRecommendation = dismissRecommendation,
                            dismissWatchedEpisode = dismissWatchedEpisode,
                            markEpisodeWatched = markEpisodeWatched,
                            toggleFavorite = toggleFavorite,
                            openTmdbSection = openTmdbSection,
                            openIptvCategory = openIptvCategory,
                            openSearch = openSearch,
                            configureTmdb = configureTmdb,
                            configureIptv = configureIptv,
                            removeIptvCategory = removeIptvCategory,
                            resetSurface = resetSurface,
                            isTv = isTv,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
    }
}

internal fun Context.isModernTileTv(configuration: Configuration): Boolean =
    packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_TELEVISION ||
        !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

@Composable
private fun ModernDestinationHub(
    state: NikTvState,
    openRecommendedMovie: (TrendingMovie) -> Unit,
    openRecommendedSeries: (TrendingSeries) -> Unit,
    refreshLiveProgramme: (MediaItem) -> Unit,
    dashboardSurface: DashboardSurface,
    openRecent: (RecentItem) -> Unit,
    removeRecent: (RecentItem) -> Unit,
    openSeries: (MediaItem) -> Unit,
    clearRecentChannels: () -> Unit,
    openWatchedEpisode: (WatchedSeries, MediaItem) -> Unit,
    dismissRecommendation: (com.nikhil.niktv.data.HistoryRecommendationRow) -> Unit,
    dismissWatchedEpisode: (WatchedSeries, MediaItem) -> Unit,
    markEpisodeWatched: (WatchedSeries, MediaItem) -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit,
    openTmdbSection: (TmdbHomeSection) -> Unit,
    openIptvCategory: (Category) -> Unit,
    openSearch: () -> Unit,
    configureTmdb: () -> Unit,
    configureIptv: (CatalogType) -> Unit,
    removeIptvCategory: (CatalogType, String) -> Unit,
    resetSurface: () -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val profileKey = state.savedProfile?.cacheKey().orEmpty()
    val screenTitle = when (dashboardSurface) {
        DashboardSurface.HOME -> "Home"
        DashboardSurface.MOVIES -> "Movies"
        DashboardSurface.SERIES -> "Series"
        DashboardSurface.LIVE_TV -> "Live TV"
    }
    var recentChannelsOpen by rememberSaveable(profileKey, dashboardSurface) { mutableStateOf(false) }
    var confirmClearChannels by remember(profileKey) { mutableStateOf(false) }
    if (confirmClearChannels) {
        ProjectCardConfirmationDialog(
            title = "Clear recently played channels?",
            message = "Clear channel history for this user profile in this GitHub account across devices after sync. Other user profiles, channels and My List are kept.",
            confirmLabel = "Clear history",
            close = { confirmClearChannels = false },
            confirm = { clearRecentChannels(); confirmClearChannels = false }
        )
    }
    val recentChannels = state.recentlyPlayed
        .filter { it.kind == FavoriteKind.CHANNEL && it.profileKey == profileKey }
        .sortedByDescending { it.playedAtMillis }
        .distinctBy { it.media.id }
    if (recentChannelsOpen && dashboardSurface == DashboardSurface.LIVE_TV) {
        ModernRecentChannelsCollection(
            recents = recentChannels,
            refreshLiveProgramme = refreshLiveProgramme,
            xtream = state.savedProfile?.portalType == PortalType.XTREAM,
            favorites = state.favorites,
            categories = state.rawCategoriesByType[CatalogType.LIVE_TV].orEmpty(),
            clear = removeRecent,
            clearAll = { confirmClearChannels = true },
            open = openRecent,
            toggleFavorite = toggleFavorite,
            close = { recentChannelsOpen = false },
            isTv = isTv,
            modifier = modifier,
            availabilityProfile = profileKey
        )
        return
    }
    var customizeHomeOpen by rememberSaveable(profileKey, dashboardSurface) { mutableStateOf(false) }
    if (customizeHomeOpen && dashboardSurface == DashboardSurface.HOME) {
        ModernCustomizeHomeDialog(
            dismiss = { customizeHomeOpen = false },
            configureTmdb = configureTmdb,
            configureIptv = configureIptv,
            resetSurface = resetSurface
        )
    }
    if (customizeHomeOpen && dashboardSurface != DashboardSurface.HOME) {
        ModernBrowseOptionsDialog(
            dashboardSurface = dashboardSurface,
            screenTitle = screenTitle,
            recentChannelCount = recentChannels.size,
            dismiss = { customizeHomeOpen = false },
            openSearch = openSearch,
            openRecentChannels = { recentChannelsOpen = true },
            clearRecentChannels = { confirmClearChannels = true },
            configureTmdb = configureTmdb,
            configureIptv = configureIptv,
            resetSurface = resetSurface
        )
    }
    val categoryPins = rememberIptvPins(profileKey)
    var arrangingCategories by remember { mutableStateOf(false) }
    val pinnedLiveCategories = categoryPins.pinnedCategories(CatalogType.LIVE_TV)
    val pinnedMovieCategories = categoryPins.pinnedCategories(CatalogType.MOVIES)
    val pinnedSeriesCategories = categoryPins.pinnedCategories(CatalogType.SERIES)
    /*
     * PROFILE_TILE_VISUAL_LANGUAGE_V33
     *
     * Fire TV focus must remain obvious at couch distance. Content tiles use
     * a larger profile-inspired lift, a fixed white focus ring and enough
     * spacing that scaled cards never visually collide with their neighbors.
     *
     * ADAPTIVE_TOUCH_TILES_V34
     *
     * Tablet and phone share the same visual language, but touch uses a
     * restrained press lift instead of the persistent TV focus treatment.
     */
    val isTablet = !isTv && !configuration.usesPhoneLayout(isTv)
    val destinationColumns = when {
        dashboardSurface == DashboardSurface.LIVE_TV &&
            (isTv || (!configuration.usesPhoneLayout(isTv) && configuration.screenWidthDp >= 720)) -> 4
        isTv -> 3
        configuration.usesPhoneLayout(isTv) -> 1
        configuration.screenWidthDp >= 1200 -> 4
        configuration.screenWidthDp >= 720 -> 3
        else -> 2
    }
    val fullSpan:
        androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() ->
            GridItemSpan = {
        GridItemSpan(maxLineSpan)
    }

    val tmdbSections = orderedForDisplay(if (dashboardSurface == DashboardSurface.LIVE_TV) {
        emptyList()
    } else state.tmdbSectionsBySurface[dashboardSurface]
        .orEmpty().filter { section ->
            when (dashboardSurface) {
                DashboardSurface.MOVIES -> !section.series
                DashboardSurface.SERIES -> section.series
                else -> true
            }
        }, categoryPins.tmdbOrder(dashboardSurface)) { it.name }

    @Composable fun visibleCategories(type: CatalogType, surface: DashboardSurface, pinned: Set<String>): List<Category> {
        if (dashboardSurface != DashboardSurface.HOME && dashboardSurface != surface) return emptyList()
        val cache = state.browseCachesByType[type]
        return remember(profileKey, dashboardSurface, state.rawCategoriesByType[type], cache?.profileKey, cache?.categories,
            state.categoryFilters["$profileKey|${type.name}"], pinned) {
            state.modernVisibleIptvCategories(type, requireExplicitSelection = dashboardSurface == DashboardSurface.HOME)
                .sortedBy { it.id !in pinned }
        }
    }

    val browseLiveVisibility = rememberLiveChannelVisibility(profileKey)
    val rawLiveCategories = visibleCategories(CatalogType.LIVE_TV, DashboardSurface.LIVE_TV, pinnedLiveCategories)
    val rawMovieCategories = visibleCategories(CatalogType.MOVIES, DashboardSurface.MOVIES, pinnedMovieCategories)
    val rawSeriesCategories = visibleCategories(CatalogType.SERIES, DashboardSurface.SERIES, pinnedSeriesCategories)

    val organizedBrowse = state.savedProfile?.portalType == PortalType.XTREAM && dashboardSurface != DashboardSurface.HOME
    val browseType = when (dashboardSurface) {
        DashboardSurface.MOVIES -> CatalogType.MOVIES
        DashboardSurface.SERIES -> CatalogType.SERIES
        else -> CatalogType.LIVE_TV
    }
    var categoryBrowseMode by rememberSaveable(profileKey, dashboardSurface) {
        mutableStateOf(CategoryCollectionPreferences.browseMode(context, profileKey, browseType))
    }
    var categoryQuery by rememberSaveable(profileKey, dashboardSurface) { mutableStateOf("") }
    var createCollection by remember { mutableStateOf(false) }
    var customCollections by remember(profileKey, browseType) {
        mutableStateOf(CategoryCollectionPreferences.read(context, profileKey, browseType))
    }
    val providerCategories = remember(rawLiveCategories, rawMovieCategories, rawSeriesCategories) {
        rawLiveCategories + rawMovieCategories + rawSeriesCategories
    }
    val organizeInBackground = organizedBrowse && categoryBrowseMode != CategoryBrowseMode.PROVIDER && providerCategories.isNotEmpty()
    val projectionKey = CategoryBrowseProjectionKey(LocalViewingOwner.current, profileKey, browseType, categoryBrowseMode)
    val input = remember(providerCategories, categoryBrowseMode, customCollections) {
        CategoryBrowseInput(providerCategories, customCollections.takeIf { categoryBrowseMode == CategoryBrowseMode.CUSTOM }.orEmpty())
    }
    val retained = remember(projectionKey, input, organizeInBackground) {
        if (organizeInBackground) CategoryBrowseProjectionMemory.get(projectionKey)?.takeIf { it.canDisplayFor(input) } else null
    }
    val projection by produceState<Pair<CategoryBrowseProjectionKey, CategoryBrowseProjection>?>(null, projectionKey, input, organizeInBackground) {
        if (organizeInBackground && retained?.input != input) {
            val grouped = withContext(Dispatchers.Default) { organizeCategoryBrowse(input, categoryBrowseMode) }
            CategoryBrowseProjectionMemory.put(projectionKey, grouped)
            value = projectionKey to grouped
        }
    }
    val current = projection?.takeIf { (key, result) -> key == projectionKey && result.input == input }?.second
    val organizedCategories = if (organizeInBackground) (current ?: retained)?.categories.orEmpty() else providerCategories
    val rawBrowseCategories = state.rawCategoriesByType[browseType].orEmpty()
    val matchingCategories = remember(organizedCategories, rawBrowseCategories, categoryQuery, pinnedLiveCategories, pinnedMovieCategories, pinnedSeriesCategories, categoryPins, browseLiveVisibility.excluded) {
        CategoryOrganization.search(organizedCategories, rawBrowseCategories, categoryQuery)
            .filter { category -> category.type != CatalogType.LIVE_TV || LiveChannelSubcategory.entries.any { type ->
                val members = category.sourceCategoryIds.mapNotNull { id -> rawBrowseCategories.firstOrNull { it.id == id } }
                    .ifEmpty { listOf(category) }
                members.any { !LiveChannelSubcategories.hidden(type, it, category, browseLiveVisibility.excluded) }
            } }
            .sortedBy { category -> category.id !in when (category.type) {
                CatalogType.LIVE_TV -> pinnedLiveCategories
                CatalogType.MOVIES -> pinnedMovieCategories
                else -> pinnedSeriesCategories
            } }.groupBy { it.type }.flatMap { (type, categories) ->
                orderedForDisplay(categories, categoryPins.categoryOrder(type), ::categoryDisplayOrderId)
            }
    }
    if (arrangingCategories) CategoryOrderDialog(profileKey, browseType, matchingCategories) { arrangingCategories = false }
    val liveCategories = matchingCategories.filter { it.type == CatalogType.LIVE_TV }
    val movieCategories = matchingCategories.filter { it.type == CatalogType.MOVIES }
    val seriesCategories = matchingCategories.filter { it.type == CatalogType.SERIES }
    fun removeVisibleCategory(category: Category) {
        if (category.id.startsWith("@custom:")) {
            customCollections = customCollections.filterNot { category.id.startsWith(it.id + ":") }
            CategoryCollectionPreferences.save(context, profileKey, browseType, customCollections)
        } else if (category.sourceCategoryIds.isEmpty()) removeIptvCategory(category.type, category.id)
    }
    if (createCollection) {
        CreateCategoryCollectionDialog(providerCategories, { createCollection = false }) { name, ids ->
            customCollections = customCollections + CategoryCollectionPreferences.create(name, browseType, ids)
            CategoryCollectionPreferences.save(context, profileKey, browseType, customCollections)
            categoryBrowseMode = CategoryBrowseMode.CUSTOM
            CategoryCollectionPreferences.saveBrowseMode(context, profileKey, browseType, categoryBrowseMode)
            categoryQuery = ""
            createCollection = false
        }
    }

    val recents = if (dashboardSurface == DashboardSurface.HOME) {
        state.recentlyPlayed
            .filter {
                it.kind == FavoriteKind.MOVIE ||
                    it.kind == FavoriteKind.SERIES
            }
            .take(12)
    } else {
        emptyList()
    }

    // The fullscreen player removes the entire nested browse composition.
    // Retain the overview independently, just as we retain channel grids.
    val hubViewportKey = "$profileKey:hub:${dashboardSurface.name}"
    val restoredHubViewport = remember(hubViewportKey) {
        ModernCollectionViewportMemory.get(hubViewportKey)
    }
    val hubGridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = restoredHubViewport?.index ?: 0,
        initialFirstVisibleItemScrollOffset = restoredHubViewport?.offset ?: 0
    )
    val hubRemoteNavigation = isTv || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var hubReturnTile by rememberSaveable(hubViewportKey) { mutableStateOf<String?>(null) }
    var hubEntryFocusComplete by remember(hubViewportKey) { mutableStateOf(false) }
    val hubEntryRequester = remember(hubViewportKey) { FocusRequester() }
    val firstHubTile = tmdbSections.firstOrNull()?.let { "tmdb:${it.name}" }
        ?: liveCategories.firstOrNull()?.let { "live:${it.id}" }
        ?: movieCategories.firstOrNull()?.let { "movie:${it.id}" }
        ?: seriesCategories.firstOrNull()?.let { "series:${it.id}" }
    val hubEntryTile = hubReturnTile ?: firstHubTile
    val availableHubTiles = tmdbSections.map { "tmdb:${it.name}" } +
        liveCategories.map { "live:${it.id}" } + movieCategories.map { "movie:${it.id}" } +
        seriesCategories.map { "series:${it.id}" }
    fun hubEntryModifier(key: String) = if (hubEntryTile == key) Modifier.focusRequester(hubEntryRequester) else Modifier
    LaunchedEffect(hubViewportKey, hubRemoteNavigation, hubEntryTile, availableHubTiles) {
        if ((dashboardSurface == DashboardSurface.LIVE_TV && hubReturnTile == null) || !hubRemoteNavigation || (dashboardSurface == DashboardSurface.HOME && recents.isNotEmpty()) || hubEntryFocusComplete || hubEntryTile == null) return@LaunchedEffect
        if (hubEntryTile !in availableHubTiles) return@LaunchedEffect
        if (hubReturnTile == null) hubGridState.scrollToItem(0)
        else restoredHubViewport?.let { hubGridState.scrollToItem(it.index, it.offset) }
        repeat(8) { attempt ->
            withFrameNanos { }
            if (runCatching { hubEntryRequester.requestFocus() }.getOrDefault(false)) {
                hubEntryFocusComplete = true
                hubReturnTile = null
                return@LaunchedEffect
            }
            delay(40L * (attempt + 1))
        }
    }
    LaunchedEffect(hubViewportKey, hubGridState) {
        snapshotFlow { hubGridState.firstVisibleItemIndex to hubGridState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> ModernCollectionViewportMemory.put(hubViewportKey, index, offset) }
    }
    DisposableEffect(hubViewportKey, hubGridState) {
        onDispose {
            ModernCollectionViewportMemory.put(hubViewportKey,
                hubGridState.firstVisibleItemIndex, hubGridState.firstVisibleItemScrollOffset)
        }
    }
    val libraryOptions = com.nikhil.niktv.discovery.LocalDiscoveryLibraryOptions.current
    val refreshProviderCategories = LocalRefreshProviderCategories.current
    val metadataLoading = state.categoryRootLoading == (profileKey to browseType)
    val metadataRefreshing = (profileKey to browseType) in state.categoryRefreshes
    val categoriesLoading = metadataLoading || (metadataRefreshing && providerCategories.isEmpty()) ||
        (organizeInBackground && current == null && retained?.input != input)

    Column(modifier.fillMaxSize()) {
        if (libraryOptions?.live != true) {
            Row(
                Modifier.fillMaxWidth().padding(
                    start = if (isTv) 32.dp else if (isTablet) 24.dp else 14.dp,
                    end = if (isTv) 32.dp else if (isTablet) 24.dp else 14.dp,
                    top = if (isTv) 28.dp else if (isTablet) 22.dp else 16.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    screenTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                if (isTv || isTablet) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val catalogType = when (dashboardSurface) {
                            DashboardSurface.MOVIES -> CatalogType.MOVIES
                            DashboardSurface.SERIES -> CatalogType.SERIES
                            else -> CatalogType.LIVE_TV
                        }
                        if (dashboardSurface != DashboardSurface.HOME) {
                            ModernHeaderOptionsIcon("Search", Icons.Default.Search, openSearch)
                        }
                        if (dashboardSurface == DashboardSurface.LIVE_TV) {
                            ModernHeaderOptionsIcon("Recently played (" + recentChannels.size + ")", Icons.Default.History) { recentChannelsOpen = true }
                        } else {
                            ModernHeaderOptionsIcon("TMDB sections", Icons.Default.DashboardCustomize, configureTmdb)
                        }
                        if (dashboardSurface == DashboardSurface.HOME) {
                            ModernHeaderOptionsIcon("Live TV categories", Icons.Default.LiveTv) { configureIptv(CatalogType.LIVE_TV) }
                            ModernHeaderOptionsIcon("Movie categories", Icons.Default.SmartDisplay) { configureIptv(CatalogType.MOVIES) }
                            ModernHeaderOptionsIcon("Series categories", Icons.Default.Tv) { configureIptv(CatalogType.SERIES) }
                        } else {
                            ModernHeaderOptionsIcon("IPTV categories", Icons.Default.Tv) { configureIptv(catalogType) }
                        }
                        if (dashboardSurface == DashboardSurface.LIVE_TV && recentChannels.isNotEmpty()) {
                            ModernHeaderOptionsIcon("Clear recently played channels", Icons.Default.DeleteOutline) { confirmClearChannels = true }
                        }
                        ModernHeaderOptionsIcon("Restore $screenTitle defaults", Icons.Default.RestartAlt, resetSurface)
                    }
                }
                ModernHeaderOptionsIcon(
                    label = if (dashboardSurface == DashboardSurface.HOME) "Customize Home" else "Browse options",
                    icon = if (dashboardSurface == DashboardSurface.HOME) Icons.Default.DashboardCustomize else Icons.Default.Tune,
                    onClick = { customizeHomeOpen = true }
                )

            }
        }
        Spacer(Modifier.height(if (libraryOptions?.live == true) 12.dp else if (isTv || isTablet) 38.dp else 12.dp))
    LazyVerticalGrid(
        columns = GridCells.Fixed(destinationColumns),
        state = hubGridState,
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(
            start =
                if (isTv) 32.dp
                else if (isTablet) 24.dp
                else 14.dp,
            end =
                if (isTv) 32.dp
                else if (isTablet) 24.dp
                else 14.dp,
            top = 0.dp,
            bottom = maxOf(72.dp, com.nikhil.niktv.discovery.LocalPhoneBottomChromeHeight.current + 16.dp)
        ),
        verticalArrangement = Arrangement.spacedBy(
            if (isTv) 16.dp
            else if (isTablet) 12.dp
            else 8.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(
            if (isTv) 16.dp
            else if (isTablet) 12.dp
            else 12.dp
        )
    ) {
        if (organizedBrowse || dashboardSurface == DashboardSurface.LIVE_TV) {
            item("category-browse-controls", span = fullSpan) {
                CategoryBrowseControls(categoryBrowseMode, categoryQuery,
                    onMode = {
                        categoryBrowseMode = it
                        CategoryCollectionPreferences.saveBrowseMode(context, profileKey, browseType, it)
                        hubGridState.requestScrollToItem(0)
                    }, onQuery = { categoryQuery = it; hubGridState.requestScrollToItem(0) },
                    create = { createCollection = true }, organized = organizedBrowse,
                    refresh = { refreshProviderCategories(browseType) },
                    refreshing = metadataLoading || metadataRefreshing,
                    visibleCount = providerCategories.size,
                    totalCount = state.rawCategoriesByType[browseType]?.size ?: providerCategories.size,
                    arrange = if (matchingCategories.size > 1) ({ arrangingCategories = true }) else null)
            }
            if (matchingCategories.isEmpty()) {
                item("category-browse-status", span = fullSpan) {
                    Text(if (categoriesLoading) "Loading categories…"
                    else if (categoryBrowseMode == CategoryBrowseMode.CUSTOM && categoryQuery.isBlank())
                        "Create a collection with + to combine your provider categories."
                    else "No matching categories. Try another browse option or Provider categories.")
                }
            }
        }

        if (dashboardSurface == DashboardSurface.HOME) {
            if (recents.isNotEmpty()) {
                item("continue-header", span = fullSpan) {
                    ModernHubSectionHeading("Continue Watching")
                }
                item("continue-row", span = fullSpan) {
                    ModernContinueRow(
                        recents = recents,
                        playbackProgress = state.playbackProgress,
                        favorites = state.favorites,
                        returnFocusId = state.playbackReturnFocusId,
                        onRowFocused = { hubGridState.requestScrollToItem(0) },
                        open = openRecent,
                        clear = removeRecent,
                        openSeries = openSeries,
                        toggleFavorite = toggleFavorite
                    )
                }
            }

            item("new-episodes", span = fullSpan) {
                NewEpisodesSection(
                    watchedSeries = state.watchedSeries,
                    profileKey = profileKey,
                    favorites = state.favorites,
                    horizontal = !configuration.usesPhoneLayout(isTv),
                    open = openWatchedEpisode,
                    clear = dismissWatchedEpisode,
                    markWatched = markEpisodeWatched,
                    openSeries = openSeries,
                    toggleFavorite = toggleFavorite
                )
            }

        }

        if (dashboardSurface == DashboardSurface.HOME) {
            if (state.historyRecommendations.isEmpty()) state.historyRecommendationsMessage?.let { message ->
                item("history-recommendations-status", span = fullSpan) { HistoryRecommendationStatus(message, compact = true) }
            }
            state.historyRecommendations.filter { it.profile == state.session?.profile?.cacheKey() }.forEach { row ->
                item("history-recommendations-${row.key}", span = fullSpan) {
                    HistoryRecommendationRail(row, openRecommendedMovie, openRecommendedSeries, dismiss = { dismissRecommendation(row) },
                        favorites = state.favorites, toggleFavorite = toggleFavorite, compact = true)
                }
            }
        }

        if (tmdbSections.isNotEmpty()) {
            item("tmdb-heading", span = fullSpan) {
                ModernHubSectionHeading("TMDB collections")
            }
            gridItems(
                items = tmdbSections,
                key = {
                    "tmdb-${dashboardSurface.name}-${it.name}"
                },
                span = { GridItemSpan(1) }
            ) { section ->
                ModernDestinationTile(
                    title = section.title,
                    subtitle = if (dashboardSurface == DashboardSurface.HOME) {
                        if (section.series) "Series" else "Movies"
                    } else null,
                    icon =
                        if (section.series) Icons.Default.Tv
                        else Icons.Default.SmartDisplay,
                    seed = "tmdb:${section.name}",
                    isTv = isTv,
                    modifier = hubEntryModifier("tmdb:${section.name}"),
                    onClick = { hubReturnTile = "tmdb:${section.name}"; openTmdbSection(section) }
                )
            }
        }

        if (liveCategories.isNotEmpty()) {
            if (dashboardSurface == DashboardSurface.HOME) {
                item("iptv-live-heading", span = fullSpan) {
                    ModernHubSectionHeading("Live TV")
                }
            }
            gridItems(
                items = liveCategories,
                key = { "iptv-live-${it.id}" },
                span = { GridItemSpan(1) }
            ) { category ->
                ModernDestinationTile(
                    title = category.title,
                    subtitle = if (category.sourceCategoryIds.isNotEmpty()) "${category.sourceCategoryIds.size} ${if (category.sourceCategoryIds.size == 1) "category" else "categories"}" else null,
                    icon = Icons.Default.LiveTv,
                    seed = "live:${category.id}:${category.title}",
                    isTv = isTv,
                    modifier = hubEntryModifier("live:${category.id}"),
                    pinned = category.id in pinnedLiveCategories,
                    onTogglePin = {
                        IptvPinPreferences.toggleCategory(
                            context, profileKey, CatalogType.LIVE_TV, category.id
                        )
                    },
                    onRemove = if (category.sourceCategoryIds.isEmpty() || category.id.startsWith("@custom:")) { { removeVisibleCategory(category) } } else null,
                    onClick = { hubReturnTile = "live:${category.id}"; openIptvCategory(category) }
                )
            }
        }

        if (movieCategories.isNotEmpty()) {
            if (dashboardSurface == DashboardSurface.HOME || tmdbSections.isNotEmpty()) {
                item("iptv-movie-heading", span = fullSpan) {
                    ModernHubSectionHeading(
                        if (dashboardSurface == DashboardSurface.HOME) "IPTV Movies" else "Provider categories"
                    )
                }
            }
            gridItems(
                items = movieCategories,
                key = { "iptv-movie-${it.id}" },
                span = { GridItemSpan(1) }
            ) { category ->
                ModernDestinationTile(
                    title = category.title,
                    subtitle = if (category.sourceCategoryIds.isNotEmpty()) "${category.sourceCategoryIds.size} ${if (category.sourceCategoryIds.size == 1) "category" else "categories"}" else null,
                    icon = Icons.Default.SmartDisplay,
                    seed = "movie:${category.id}:${category.title}",
                    isTv = isTv,
                    modifier = hubEntryModifier("movie:${category.id}"),
                    pinned = category.id in pinnedMovieCategories,
                    onTogglePin = {
                        IptvPinPreferences.toggleCategory(
                            context, profileKey, CatalogType.MOVIES, category.id
                        )
                    },
                    onRemove = if (category.sourceCategoryIds.isEmpty() || category.id.startsWith("@custom:")) { { removeVisibleCategory(category) } } else null,
                    onClick = { hubReturnTile = "movie:${category.id}"; openIptvCategory(category) }
                )
            }
        }

        if (seriesCategories.isNotEmpty()) {
            if (dashboardSurface == DashboardSurface.HOME || tmdbSections.isNotEmpty()) {
                item("iptv-series-heading", span = fullSpan) {
                    ModernHubSectionHeading(
                        if (dashboardSurface == DashboardSurface.HOME) "IPTV Series" else "Provider categories"
                    )
                }
            }
            gridItems(
                items = seriesCategories,
                key = { "iptv-series-${it.id}" },
                span = { GridItemSpan(1) }
            ) { category ->
                ModernDestinationTile(
                    title = category.title,
                    subtitle = if (category.sourceCategoryIds.isNotEmpty()) "${category.sourceCategoryIds.size} ${if (category.sourceCategoryIds.size == 1) "category" else "categories"}" else null,
                    icon = Icons.Default.Tv,
                    seed = "series:${category.id}:${category.title}",
                    isTv = isTv,
                    modifier = hubEntryModifier("series:${category.id}"),
                    pinned = category.id in pinnedSeriesCategories,
                    onTogglePin = {
                        IptvPinPreferences.toggleCategory(
                            context, profileKey, CatalogType.SERIES, category.id
                        )
                    },
                    onRemove = if (category.sourceCategoryIds.isEmpty() || category.id.startsWith("@custom:")) { { removeVisibleCategory(category) } } else null,
                    onClick = { hubReturnTile = "series:${category.id}"; openIptvCategory(category) }
                )
            }
        }

        if (
            !organizedBrowse && tmdbSections.isEmpty() &&
            liveCategories.isEmpty() &&
            movieCategories.isEmpty() &&
            seriesCategories.isEmpty()
        ) {
            item("empty-hub", span = fullSpan) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = ModernCardSurface,
                    border = BorderStroke(
                        1.dp,
                        ModernOutline
                    )
                ) {
                    Column(
                        Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.DashboardCustomize,
                            null,
                            Modifier.size(30.dp),
                            tint = ModernBrandViolet
                        )
                        Text(
                            "Choose your destinations",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (dashboardSurface == DashboardSurface.HOME)
                                "Add collections and provider categories to make Home your own."
                            else "Choose collections or provider categories using the controls above.",
                            color = Color(0xFFB9B9B9)
                        )
                        if (dashboardSurface == DashboardSurface.HOME) {
                            NikTvSecondaryActionButton(
                                onClick = { customizeHomeOpen = true }
                            ) {
                                Text("Choose what appears on Home")
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ModernHeaderOptionsIcon(label: String, icon: ImageVector, onClick: () -> Unit) {
    val tooltip = androidx.compose.material3.rememberTooltipState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val windowWidth = LocalConfiguration.current.screenWidthDp.dp
    val captionPosition = remember(density) {
        val gap = with(density) { 12.dp.roundToPx() }
        val margin = with(density) { 16.dp.roundToPx() }
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize
            ): androidx.compose.ui.unit.IntOffset {
                val centeredX = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
                val x = centeredX.coerceIn(margin,
                    (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
                val y = (anchorBounds.bottom + gap).coerceAtMost(
                    (windowSize.height - popupContentSize.height - margin).coerceAtLeast(0))
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    var focused by remember { mutableStateOf(false) }
    val focusScale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "headerActionFocus"
    )
    LaunchedEffect(focused) {
        if (focused) tooltip.show() else tooltip.dismiss()
    }
    androidx.compose.material3.TooltipBox(
        positionProvider = captionPosition,
        tooltip = {
            PlainTooltip(modifier = Modifier.widthIn(max = minOf(320.dp, windowWidth - 32.dp))) {
                Text(label, softWrap = true)
            }
        },
        state = tooltip
    ) {
        NikTvSecondaryActionButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp)
                .semantics { contentDescription = label }
                .onFocusChanged { focused = it.isFocused },
            contentPadding = PaddingValues(0.dp)
        ) {
            // Animate inside the fixed button, so its focus border never crosses
            // the lazy grid's clipped viewport at the top edge.
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp)
                .graphicsLayer { scaleX = focusScale; scaleY = focusScale })
        }
    }
}

@Composable
internal fun ModernRecentChannelsCollection(
    recents: List<RecentItem>,
    refreshLiveProgramme: (MediaItem) -> Unit,
    xtream: Boolean,
    favorites: List<FavoriteItem>,
    categories: List<Category>,
    clear: (RecentItem) -> Unit,
    clearAll: () -> Unit,
    open: (RecentItem) -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit,
    close: () -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    availabilityProfile: String = ""
) {
    val availability = rememberIptvAvailability(availabilityProfile)
    val availabilityFocus = remember(availabilityProfile) { FocusRequester() }
    val availabilityScope = rememberCoroutineScope()
    val recentGrid = rememberLazyGridState()
    BackHandler(onBack = close)
    val configuration = LocalConfiguration.current
    val guideNow by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000L)
            value = System.currentTimeMillis()
        }
    }
    val columns = when {
        configuration.usesPhoneLayout(isTv) -> 1
        isTv -> 2
        configuration.screenWidthDp >= 800 -> 3
        else -> 2
    }
    var categoryToClear by remember { mutableStateOf<Pair<String?, String>?>(null) }
    val grouped = recents.filter { availability.filter.includes(availability.flags[it.media.id]) }.groupBy { recent ->
        recent.media.portalCategoryId to (recent.categoryTitle
            ?: categories.firstOrNull { it.id == recent.media.portalCategoryId }?.title
            ?: "Unknown category")
    }
    categoryToClear?.let { category ->
        ProjectCardConfirmationDialog(
            title = "Clear ${category.second} history?",
            message = "Remove this category's channel history for this user profile in this GitHub account across devices after sync. Other user profiles, categories and My List are kept.",
            confirmLabel = "Clear category",
            close = { categoryToClear = null },
            confirm = {
                grouped[category].orEmpty().forEach(clear)
                categoryToClear = null
            }
        )
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = recentGrid,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(if (isTv) 24.dp else 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 8.dp)
    ) {
        item("header", span = { GridItemSpan(maxLineSpan) }) {
            ModernCollectionHeader(
                title = "Recently Played",
                subtitle = "Live TV · Grouped by category · Most recent first",
                close = close,
                action = {
                    if (recents.isNotEmpty()) {
                        NikTvTextActionButton(onClick = clearAll) { Text("Clear channel history") }
                    }
                }
            )
        }
        item("availability", span = { GridItemSpan(maxLineSpan) }) { IptvAvailabilityControl(availability, Modifier.focusRequester(availabilityFocus)) }
        if (grouped.isEmpty()) {
            item("empty", span = { GridItemSpan(maxLineSpan) }) {
                Text(if (recents.isNotEmpty()) "No recently played channels match this availability filter."
                    else "Watch a live TV channel to find it here next time.", color = Color(0xFFAFAFAF))
            }
        }
        grouped.forEach { (category, channels) ->
        item("recent-category-${category.first}-${category.second}", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    category.second,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                NikTvTextActionButton(onClick = { categoryToClear = category }) {
                    Text("Clear category")
                }
            }
        }
        gridItems(channels, key = { it.key }) { recent ->
            ModernLiveChannelTile(
                item = recent.media,
                availabilityProfile = availabilityProfile,
                onAvailabilityChanged = { if (availability.filter != IptvAvailabilityFilter.ALL) availabilityScope.launch {
                    recentGrid.scrollToItem(0); withFrameNanos { }; runCatching { availabilityFocus.requestFocus() }
                } },
                onRefreshProgramme = { refreshLiveProgramme(recent.media) },
                categoryTitle = category.second,
                xtream = xtream,
                guideNow = guideNow,
                programmeLoading = false,
                programmeWaitingUntil = null,
                programmeStatusNow = guideNow,
                showQualityBadge = true,
                isFavorite = favorites.any { it.key == recent.key },
                onFavorite = {
                    toggleFavorite(FavoriteItem(
                        kind = recent.kind,
                        media = recent.media,
                        profileKey = recent.profileKey
                    ))
                },
                isPinned = false,
                onTogglePin = null,
                onClear = { clear(recent) },
                onClick = { open(recent) },
                isTv = isTv
            )
        }
        }
    }
}

internal fun NikTvState.modernVisibleIptvCategories(
    type: CatalogType,
    requireExplicitSelection: Boolean
): List<Category> {
    val profileKey = savedProfile?.cacheKey() ?: return emptyList()
    val raw = rawCategoriesByType[type]
        .orEmpty()
        .ifEmpty {
            browseCachesByType[type]?.takeIf { it.profileKey == profileKey }?.categories.orEmpty()
        }
    val enabledIds =
        categoryFilters["$profileKey|${type.name}"]

    if (enabledIds == null) {
        return if (requireExplicitSelection) {
            emptyList()
        } else {
            raw
        }
    }

    val enabled = enabledIds.toSet()
    return raw.filter { it.id in enabled }
}

@Composable
internal fun ModernHubSectionHeading(
    title: String
) {
    Text(
        title,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = Color(0xFFD5D7DC)
    )
}

@Composable
private fun ModernCustomizeHomeDialog(
    dismiss: () -> Unit,
    configureTmdb: () -> Unit,
    configureIptv: (CatalogType) -> Unit,
    resetSurface: () -> Unit
) {
    val firstAction = remember { FocusRequester() }
    val configuration = LocalConfiguration.current
    val compactLandscape = configuration.smallestScreenWidthDp < 600 &&
        configuration.screenWidthDp > configuration.screenHeightDp
    val bodyMaxHeight =
        (configuration.screenHeightDp * if (compactLandscape) .55f else .68f).dp
    AlertDialog(
        onDismissRequest = dismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = Color(0xF21A1A1A),
        title = {
            val dialogView = LocalView.current
            SideEffect {
                (dialogView.parent as? DialogWindowProvider)?.window?.setGravity(Gravity.END)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Customize Home", color = Color.White)
                Text(
                    "Choose the collections and categories that appear on Home.",
                    color = Color.White.copy(alpha = 0.62f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        text = {
            Column(
                Modifier.widthIn(max = 520.dp)
                    .heightIn(max = bodyMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val actions = listOf<Pair<String, () -> Unit>>(
                    "TMDB sections" to configureTmdb,
                    "Live TV categories" to { configureIptv(CatalogType.LIVE_TV) },
                    "Movie categories" to { configureIptv(CatalogType.MOVIES) },
                    "Series categories" to { configureIptv(CatalogType.SERIES) },
                    "Restore Home defaults" to resetSurface
                )
                actions.forEachIndexed { index, (label, action) ->
                    if (index == actions.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    }
                    NikTvSecondaryActionButton(
                        onClick = { dismiss(); action() },
                        modifier = Modifier.fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(firstAction) else Modifier)
                    ) {
                        Text(label, Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            NikTvTextActionButton(
                onClick = dismiss
            ) { Text("Done") }
        }
    )
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstAction.requestFocus()
    }
}

@Composable
private fun ModernBrowseOptionsDialog(
    dashboardSurface: DashboardSurface,
    screenTitle: String,
    recentChannelCount: Int,
    dismiss: () -> Unit,
    openSearch: () -> Unit,
    openRecentChannels: () -> Unit,
    clearRecentChannels: () -> Unit,
    configureTmdb: () -> Unit,
    configureIptv: (CatalogType) -> Unit,
    resetSurface: () -> Unit
) {
    val firstAction = remember { FocusRequester() }
    val configuration = LocalConfiguration.current
    val compactLandscape = configuration.smallestScreenWidthDp < 600 &&
        configuration.screenWidthDp > configuration.screenHeightDp
    val bodyMaxHeight =
        (configuration.screenHeightDp * if (compactLandscape) .55f else .68f).dp
    val catalogType = when (dashboardSurface) {
        DashboardSurface.LIVE_TV -> CatalogType.LIVE_TV
        DashboardSurface.MOVIES -> CatalogType.MOVIES
        DashboardSurface.SERIES -> CatalogType.SERIES
        DashboardSurface.HOME -> CatalogType.LIVE_TV
    }
    val actions = buildList<Pair<String, () -> Unit>> {
        add("Search" to openSearch)
        if (dashboardSurface == DashboardSurface.LIVE_TV) {
            add("Recently played · $recentChannelCount" to openRecentChannels)
        } else {
            add("TMDB sections" to configureTmdb)
        }
        add("IPTV categories" to { configureIptv(catalogType) })
        if (dashboardSurface == DashboardSurface.LIVE_TV && recentChannelCount > 0) {
            add("Clear recently played channels" to clearRecentChannels)
        }
        add("Restore $screenTitle defaults" to resetSurface)
    }

    AlertDialog(
        onDismissRequest = dismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = Color(0xF21A1A1A),
        title = {
            val dialogView = LocalView.current
            SideEffect {
                (dialogView.parent as? DialogWindowProvider)?.window?.setGravity(Gravity.END)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("$screenTitle options", color = Color.White)
                Text(
                    "Search, browse collections, or configure provider categories.",
                    color = Color.White.copy(alpha = 0.62f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        text = {
            Column(
                Modifier.widthIn(max = 520.dp)
                    .heightIn(max = bodyMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                actions.forEachIndexed { index, (label, action) ->
                    if (index == actions.lastIndex || label.startsWith("Clear recently")) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    }
                    NikTvSecondaryActionButton(
                        onClick = { dismiss(); action() },
                        modifier = Modifier.fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(firstAction) else Modifier)
                    ) {
                        Text(label, Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            NikTvTextActionButton(onClick = dismiss) { Text("Done") }
        }
    )
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstAction.requestFocus()
    }
}

@Composable
private fun ModernHubQuickActions(
    dashboardSurface: DashboardSurface,
    openSearch: () -> Unit,
    configureTmdb: () -> Unit,
    configureIptv: (CatalogType) -> Unit,
    resetSurface: () -> Unit,
    openRecentChannels: () -> Unit,
    clearRecentChannels: () -> Unit,
    recentChannelCount: Int,
    isTv: Boolean
) {
    val configuration = LocalConfiguration.current
    val columns = if (configuration.screenWidthDp >= 720) 3 else 2
    val actions = buildList {
        add(ModernQuickAction("search", "Search", Icons.Default.Search, ModernBrandAccent, openSearch))
        if (dashboardSurface == DashboardSurface.LIVE_TV) {
            add(
                ModernQuickAction(
                    "recent",
                    "Recently played · $recentChannelCount",
                    Icons.Default.History,
                    ModernBrandViolet,
                    openRecentChannels,
                    clearRecentChannels
                )
            )
        } else {
            add(ModernQuickAction("tmdb", "TMDB sections", Icons.Default.DashboardCustomize, ModernBrandViolet, configureTmdb))
        }
        val catalogType = when (dashboardSurface) {
            DashboardSurface.LIVE_TV -> CatalogType.LIVE_TV
            DashboardSurface.MOVIES -> CatalogType.MOVIES
            DashboardSurface.SERIES -> CatalogType.SERIES
            DashboardSurface.HOME -> CatalogType.LIVE_TV
        }
        val accent = when (catalogType) {
            CatalogType.LIVE_TV -> Color(0xFFE65D68)
            CatalogType.MOVIES -> Color(0xFF55B8FF)
            CatalogType.SERIES -> Color(0xFF9A80FF)
            CatalogType.RADIO -> ModernBrandAccent
        }
        add(ModernQuickAction("iptv", "IPTV categories", Icons.Default.Tune, accent, { configureIptv(catalogType) }))
        add(ModernQuickAction("reset", "Reset layout", Icons.Default.RestartAlt, Color(0xFFA7ADB8), resetSurface))
    }

    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        actions.chunked(columns).forEach { rowActions ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowActions.forEach { action ->
                    ModernQuickActionCell(action, isTv, Modifier.weight(1f))
                }
                repeat(columns - rowActions.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private data class ModernQuickAction(
    val key: String,
    val title: String,
    val icon: ImageVector,
    val accent: Color,
    val onClick: () -> Unit,
    val onClear: (() -> Unit)? = null
)

@Composable
private fun ModernQuickActionCell(action: ModernQuickAction, isTv: Boolean, modifier: Modifier) {
    var menuOpen by remember(action.key) { mutableStateOf(false) }
    Box(modifier) {
        ModernQuickActionTile(
            title = action.title,
            icon = action.icon,
            accent = action.accent,
            isTv = isTv,
            modifier = Modifier.fillMaxWidth(),
            onClick = action.onClick,
            onLongClick = action.onClear?.let { { menuOpen = true } }
        )
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            containerColor = Color(0xFF202020),
            shape = RoundedCornerShape(12.dp)
        ) {
            action.onClear?.let { clear ->
                NikDropdownMenuItem(
                    text = { Text("Clear recently played channels") },
                    leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                    onClick = { menuOpen = false; clear() }
                )
            }
        }
    }
}

@Composable
private fun ModernQuickActionTile(
    title: String,
    icon: ImageVector,
    accent: Color,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val remoteNavigationActive = context.usesRemoteNavigation(configuration)
    val isPhone = configuration.usesPhoneLayout(isTv)
    val isTablet = !isTv && !configuration.usesPhoneLayout(isTv)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val focusProgress by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(durationMillis = if (isTv) 90 else 170),
        label = "modernQuickActionFocus"
    )
    val pressProgress by animateFloatAsState(
        targetValue = if (!remoteNavigationActive && pressed) 1f else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "modernQuickActionPress"
    )
    val visualProgress = if (remoteNavigationActive) focusProgress else pressProgress
    val scale = 1f + (
        if (remoteNavigationActive) {
            if (isTv) 0f else 0.035f
        } else if (isTablet) {
            0.025f
        } else {
            0.018f
        }
    ) * visualProgress
    val shape = RoundedCornerShape(if (isTv) 18.dp else 16.dp)
    val tileHeight = when {
        isTv -> 82.dp
        isPhone -> 72.dp
        else -> 78.dp
    }

    Surface(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .remoteCombinedClickable(interactionSource = interactionSource, onClick = onClick, onLongClick = onLongClick)
            .height(tileHeight)
            .zIndex(visualProgress)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .touchTileShadow(isTv = isTv,
                elevation = ((if (isTv) 0f else 8f) * visualProgress).dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.42f),
                spotColor = accent.copy(alpha = if (isTv) 0.34f else 0.18f)
            ),
        shape = shape,
        color = ModernCardSurface,
        border = BorderStroke(
            if (remoteNavigationActive && focused) {
                if (isTv) 3.dp else 2.dp
            } else {
                1.dp
            },
            if (remoteNavigationActive && focused) {
                accent.copy(alpha = 0.95f)
            } else {
                ModernOutline
            }
        )
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(accent.copy(alpha = 0.16f), Color.Transparent)
                    )
                )
                .padding(horizontal = if (isPhone) 12.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Surface(
                modifier = Modifier.size(
                    when {
                        isTv -> 46.dp
                        isPhone -> 38.dp
                        else -> 42.dp
                    }
                ),
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.16f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        null,
                        Modifier.size(
                            when {
                                isTv -> 25.dp
                                isPhone -> 20.dp
                                else -> 22.dp
                            }
                        ),
                        tint = accent
                    )
                }
            }
            Text(
                title,
                modifier = Modifier.weight(1f),
                style = if (isTv || isPhone) MaterialTheme.typography.bodyMedium
                    else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ModernDestinationTile(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    seed: String,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val returningTile = rememberReturningTile(onClick)
    var focused by remember { mutableStateOf(false) }
    var pinMenuOpen by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val isTablet = !isTv && !configuration.usesPhoneLayout(isTv)
    val isPhone = configuration.usesPhoneLayout(isTv)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focusProgress = animateFloatAsState(
        targetValue = if (focused || pinMenuOpen) 1f else 0f,
        animationSpec = tween(durationMillis = 170),
        label = "modernDestinationProfileFocus"
    )
    val pressProgress by animateFloatAsState(
        targetValue = if (!isTv && pressed) 1f else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "modernDestinationTouchPress"
    )
    val visualProgress =
        if (isTv) 0f
        else maxOf(focusProgress.value, pressProgress)
    val active = focused || pressed
    val scale =
        1f + (
            when {
                isTv -> 0f
                isTablet -> 0.035f
                else -> 0.025f
            } * visualProgress
        )
    val iconScale =
        1f + (
            when {
                isTv -> 0.04f
                isTablet -> 0.06f
                else -> 0.04f
            } * visualProgress
        )
    val shape = RoundedCornerShape(if (isTv) 18.dp else 16.dp)
    val borderColor = lerp(
        Color(0xFF35383F),
        when {
            isTv -> Color(0xFFF2F3F5)
            focused -> Color(0xFFBFC3CA)
            else -> Color(0xFF555A63)
        },
        visualProgress
    )
    val palette = remember(seed) {
        destinationPalette(seed)
    }

    Box(Modifier.fillMaxWidth()) {
        Surface(
            modifier = returningTile.modifier.then(modifier)
                .fillMaxWidth()
            .zIndex(if (isTv) { if (focused || pinMenuOpen) 1f else 0f } else visualProgress)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .touchTileShadow(isTv = isTv,
                elevation =
                    (
                        when {
                            isTv -> 0f
                            isTablet -> 10f
                            else -> 6f
                        } * visualProgress
                    ).dp,
                shape = shape,
                clip = false,
                ambientColor =
                    if (isTv) Color(0x88000000)
                    else Color(0x55000000),
                spotColor =
                    if (isTv) ModernBrandViolet.copy(alpha = 0.34f)
                    else ModernBrandAccent.copy(alpha = 0.18f)
            )
                .clip(shape)
                .tileFocusOutline(isTv, focusProgress, shape, Color(0xFF35383F), 3.dp)
                .onFocusChanged {
                    focused = it.isFocused
                }
                .remoteCombinedClickable(
                    interactionSource = interactionSource,
                    onClick = returningTile.open,
                    onLongClick = if (onTogglePin != null || onRemove != null) ({ pinMenuOpen = true }) else null
                ),
            shape = shape,
            color = Color.Transparent,
            border = if (isTv) null else BorderStroke(
                when {
                    isTv && focused -> 3.dp
                    !isTv && focused -> 2.dp
                    else -> 1.dp
                },
                borderColor
            )
        ) {
            Box(
            Modifier
                .fillMaxWidth()
                .then(
                    Modifier.heightIn(min = if (isPhone) 64.dp else 76.dp)
                )
                .background(
                    Brush.linearGradient(
                        listOf(
                            palette.first,
                            palette.second
                        )
                    )
                )
                .padding(horizontal = if (isPhone) 9.dp else 12.dp, vertical = 10.dp)
        ) {
            if (subtitle == null) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    ModernProviderCategoryLabel(title, icon, pinned, isTv)
                }
            } else Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .padding(end = if (onTogglePin != null) 38.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier
                        .size(
                            when {
                                isTv -> 32.dp
                                isPhone -> 30.dp
                                else -> 32.dp
                            }
                        )
                        .graphicsLayer {
                            scaleX = if (isTv) 1f + .04f * focusProgress.value else iconScale
                            scaleY = scaleX
                        },
                    shape = RoundedCornerShape(if (isTv) 14.dp else 12.dp),
                    color = ModernBrandAccent.copy(alpha = 0.13f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            icon,
                            null,
                            Modifier.size(
                                when {
                                    isTv -> 25.dp
                                    isPhone -> 20.dp
                                    else -> 23.dp
                                }
                            ),
                            tint = Color(0xFFD9DEFF)
                        )
                    }
                }
                Spacer(
                    Modifier.width(
                        when {
                            isTv -> 14.dp
                            isPhone -> 10.dp
                            else -> 12.dp
                        }
                    )
                )
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        title,
                        style = when {
                            isTv -> modernTvTileTitleStyle()
                            else -> MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 18.sp)
                        },
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = if (isTv) 3 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        subtitle,
                        style = when {
                            isTv -> MaterialTheme.typography.labelSmall
                            isPhone -> MaterialTheme.typography.labelSmall
                            else -> MaterialTheme.typography.labelMedium
                        },
                        color =
                            if (active) {
                                Color(0xFFD5D7DC)
                            } else {
                                Color.White.copy(alpha = 0.72f)
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (pinned && subtitle != null) {
                Box(
                    modifier = Modifier.align(Alignment.TopEnd).size(34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PushPin,
                        "Pinned $title",
                        modifier = Modifier.size(18.dp),
                        tint = ModernBrandAccent
                    )
                }
            }

            if (isTv && focused && subtitle != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .width(72.dp)
                        .height(4.dp)
                        .background(ModernBrandAccent)
                )
            }
        }
        }
        if (onTogglePin != null || onRemove != null) {
            DropdownMenu(
                expanded = pinMenuOpen,
                onDismissRequest = { pinMenuOpen = false },
                containerColor = Color(0xFF202020),
                shape = RoundedCornerShape(12.dp)
            ) {
                onTogglePin?.let { togglePin ->
                    NikDropdownMenuItem(
                        text = { Text(if (pinned) "Unpin category" else "Pin category to top") },
                        leadingIcon = { Icon(Icons.Default.PushPin, null) },
                        onClick = { pinMenuOpen = false; togglePin() }
                    )
                }
                onRemove?.let { remove ->
                    NikDropdownMenuItem(
                        text = { Text("Remove from this tab") },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                        onClick = { pinMenuOpen = false; remove() }
                    )
                }
            }
        }
    }
}

/** Compact category rows; source/type already live in the section heading. */
@Composable
private fun ModernProviderCategoryLabel(
    title: String,
    icon: ImageVector,
    pinned: Boolean,
    isTv: Boolean
) {
    val parts = remember(title) { liveCategoryLabelParts(title) }
    val compactPhone = LocalConfiguration.current.usesPhoneLayout(isTv)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compactPhone) 7.dp else 10.dp)) {
        Icon(icon, null, Modifier.size(if (compactPhone) 18.dp else 22.dp), tint = Color(0xFFB9BDD0))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (parts != null) {
                Text(parts.first(),
                    fontSize = if (isTv) 10.sp else 11.sp,
                    lineHeight = 14.sp, fontWeight = FontWeight.Medium,
                    color = Color(0xFFB9BDD0), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(parts?.last() ?: title,
                modifier = Modifier.fillMaxWidth(),
                fontSize = if (isTv) 12.sp else 14.sp,
                lineHeight = if (isTv) 16.sp else 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFF2F3F7), maxLines = if (compactPhone) 5 else 3,
                overflow = TextOverflow.Ellipsis)
        }
        if (pinned) {
            Icon(Icons.Default.PushPin, "Pinned $title", Modifier.size(15.dp),
                tint = ModernBrandAccent)
        }
    }
}

private fun compactCategoryNeedsFullWidth(title: String): Boolean {
    val displayTitle = liveCategoryLabelParts(title)?.last() ?: title
    return displayTitle.length > 24 || displayTitle.split(' ').any { it.length > 16 }
}

private fun destinationPalette(
    seed: String
): Pair<Color, Color> {
    val palettes = listOf(
        Color(0xFF182238) to Color(0xFF11141C),
        Color(0xFF211A35) to Color(0xFF12131A),
        Color(0xFF142A2C) to Color(0xFF111419),
        Color(0xFF282033) to Color(0xFF141219),
        Color(0xFF17263D) to Color(0xFF11151E),
        Color(0xFF202536) to Color(0xFF12141B)
    )
    return palettes[
        (seed.hashCode() and Int.MAX_VALUE) %
            palettes.size
    ]
}

@Composable
private fun ModernContinueRow(
    recents: List<RecentItem>,
    playbackProgress: List<PlaybackProgress>,
    favorites: List<FavoriteItem>,
    returnFocusId: String?,
    onRowFocused: () -> Unit,
    open: (RecentItem) -> Unit,
    clear: (RecentItem) -> Unit,
    openSeries: (MediaItem) -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit
) {
    val listState = rememberLazyListState()
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    val focusIds = remember(recents) {
        recents.map { recent ->
            if (recent.kind == FavoriteKind.SERIES) {
                recent.lastPlayed?.id ?: recent.media.id
            } else {
                recent.media.id
            }
        }
    }
    val context = LocalContext.current
    val remoteNavigationActive = context.usesRemoteNavigation(LocalConfiguration.current) ||
        LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var initialFocusApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(remoteNavigationActive, focusIds) {
        if (!remoteNavigationActive || initialFocusApplied || focusIds.isEmpty()) return@LaunchedEffect
        val target = focusIds.indexOf(returnFocusId).takeIf { it >= 0 } ?: 0
        listState.scrollToItem(target)
        repeat(6) { attempt ->
            withFrameNanos { }
            if (runCatching { requesters.getOrPut(focusIds[target]) { FocusRequester() }.requestFocus() }.getOrDefault(false)) {
                initialFocusApplied = true
                return@LaunchedEffect
            }
            delay(40L * (attempt + 1))
        }
    }
    Column(Modifier.fillMaxWidth()
        .onFocusChanged { if (it.hasFocus) onRowFocused() }
        .focusGroup()) {
    CompactHomeMediaRow(listState) {
        items(
            items = recents,
            key = { "modern-recent-${it.key}" }
        ) { recent ->
            val focusId = if (recent.kind == FavoriteKind.SERIES) {
                recent.lastPlayed?.id ?: recent.media.id
            } else {
                recent.media.id
            }
            ModernCompactMediaCard(
                item = recent.media,
                subtitle =
                    if (recent.kind == FavoriteKind.SERIES) {
                        recent.lastPlayed?.let { episode ->
                            listOfNotNull(
                                episode.seasonNumber?.let { season -> episode.episodeNumber?.let { ep -> "S$season:E$ep" } },
                                episode.compactEpisodeTitle().takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                        } ?: "Series"
                    } else {
                        "Movie"
                    },
                onClick = { open(recent) },
                isFavorite = favorites.any { it.key == recent.key },
                onFavorite = {
                    toggleFavorite(
                        FavoriteItem(
                            kind = recent.kind,
                            media = recent.media,
                            series = recent.series,
                            profileKey = recent.profileKey
                        )
                    )
                },
                onClear = { clear(recent) },
                onOpenSeries = if (recent.kind == FavoriteKind.SERIES) {
                    { openSeries(recent.media) }
                } else {
                    null
                },
                progress = playbackProgress.firstOrNull { saved ->
                    val episode = recent.lastPlayed
                    if (recent.kind == FavoriteKind.SERIES && episode != null) {
                        saved.key.contains("series:${recent.media.id}|") &&
                            saved.key.contains("|s:${episode.seasonNumber ?: -1}|") &&
                            saved.key.contains("|e:${episode.episodeNumber ?: -1}|") ||
                            saved.key == "SERIES:${episode.id}"
                    } else {
                        saved.key.contains(recent.media.id)
                    }
                },
                homeCardScale = 0.82f,
                modifier = Modifier.focusRequester(
                    remember(requesters, focusId) { requesters.getOrPut(focusId) { FocusRequester() } }
                )
            )
        }
    }
    }

}

/** Shared Home rail geometry for Continue Watching and recommendations. */
@Composable
internal fun CompactHomeMediaRow(
    state: androidx.compose.foundation.lazy.LazyListState,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    LazyRow(state = state, modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(start = 0.dp, top = 18.dp, end = 18.dp, bottom = 26.dp),
        content = content)
}

@Composable
internal fun ModernCompactMediaCard(
    item: MediaItem,
    subtitle: String,
    onClick: () -> Unit,
    isFavorite: Boolean,
    onFavorite: () -> Unit,
    onClear: (() -> Unit)? = null,
    onMarkWatched: (() -> Unit)? = null,
    onOpenSeries: (() -> Unit)? = null,
    progress: PlaybackProgress? = null,
    sourceLabel: String? = null,
    homeCardScale: Float = 1f,
    titleScale: Float = 1f,
    titleMaxLines: Int = 3,
    subtitleMaxLines: Int = 3,
    modifier: Modifier = Modifier
) {
    val returningTile = rememberReturningTile(onClick)

    var focused by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isTv = context.isModernTileTv(configuration)
    val remoteNavigationActive = context.usesRemoteNavigation(configuration) ||
        LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val isTablet = !isTv && !configuration.usesPhoneLayout(isTv)
    val collectionPosterColumns = modernPosterColumns(configuration, isTv)
    val collectionPosterHorizontalPaddingDp = if (isTv) 24f else 18f
    val collectionPosterHorizontalSpacingDp = if (isTv) 20f else 12f
    val collectionPosterWidth = ((
        (
            configuration.screenWidthDp.toFloat() -
                (collectionPosterHorizontalPaddingDp * 2f) -
                (collectionPosterHorizontalSpacingDp * (collectionPosterColumns - 1).toFloat())
        ) / collectionPosterColumns.toFloat()
    ) * if (isTv) homeCardScale else 1f).coerceAtLeast(1f).dp
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focusProgress = animateFloatAsState(
        targetValue = if (focused || menuOpen) 1f else 0f,
        animationSpec = tween(durationMillis = 170),
        label = "modernCompactProfileFocus"
    )
    val pressProgress by animateFloatAsState(
        targetValue = if (!remoteNavigationActive && pressed) 1f else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "modernCompactTouchPress"
    )
    val visualProgress =
        if (remoteNavigationActive) 0f else pressProgress
    val remoteFocusScale = animateFloatAsState(
        targetValue = if (remoteNavigationActive && (focused || menuOpen)) 1.06f else 1f,
        animationSpec = tween(170, easing = FastOutSlowInEasing),
        label = "modernCompactTvFocusScale"
    )
    // Reserve the focused card's maximum footprint in the row. The animated
    // surface can grow without changing focus bounds, pushing the next Home
    // section, or expanding beyond the leading edge of the LazyRow.
    val focusEnvelopeScale = if (remoteNavigationActive) 1.06f else 1f
    val active =
        if (remoteNavigationActive) focused else pressed
    val artworkScale =
        1f + (
            when {
                isTv -> 0f
                isTablet -> 0.035f
                else -> 0.025f
            } * visualProgress
        )
    val shape = RoundedCornerShape(14.dp)
    val borderColor = lerp(
        if (sourceLabel == null) Color(0xFF30343B) else Color(0xFF4D7C91),
        when {
            isTv -> Color(0xFFF2F3F5)
            focused -> Color(0xFFBFC3CA)
            else -> Color(0xFF555A63)
        },
        visualProgress
    )
    val watchedFraction =
        if (progress != null && progress.durationMillis > 0L) {
            (progress.positionMillis.toFloat() / progress.durationMillis)
                .coerceIn(0f, 1f)
        } else {
            0f
        }

    /*
     * HOME_MEDIA_READABLE_METADATA_V53
     *
     * Keep metadata inside the poster, but do not force episode details into
     * one line. Responsive compact type gives phones, tablets and TVs enough
     * room for the series title and the episode name without hiding artwork.
     */
    Box(
        modifier = modifier.then(returningTile.modifier)
            .width(collectionPosterWidth * focusEnvelopeScale)
            .aspectRatio(2f / 3f)
            .zIndex(if (remoteNavigationActive) { if (focused || menuOpen) 2f else 0f } else visualProgress)
            .touchTileShadow(isTv = isTv,
                elevation =
                    (
                        when {
                            isTv -> 0f
                            isTablet -> 10f
                            else -> 6f
                        } * visualProgress
                    ).dp,
                shape = shape,
                clip = false,
                ambientColor =
                    if (isTv) Color(0x88000000)
                    else Color(0x55000000),
                spotColor =
                    if (isTv) ModernBrandViolet.copy(alpha = 0.32f)
                    else ModernBrandAccent.copy(alpha = 0.14f)
            )
            .onFocusChanged {
                focused = it.isFocused
            }
            .remoteCombinedClickable(
                interactionSource = interactionSource,
                onClick = returningTile.open,
                onLongClick = { menuOpen = true },
                showIndication = false
            )
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .width(collectionPosterWidth)
                .aspectRatio(2f / 3f)
                .graphicsLayer {
                    scaleX = remoteFocusScale.value
                    scaleY = scaleX
                }
                .tileFocusOutline(remoteNavigationActive, focusProgress, shape,
                    Color(0xFF30343B), if (isTv) 3.dp else 2.dp),
            shape = shape,
            color = Color(0xFF202020),
            border = if (remoteNavigationActive) null else BorderStroke(
                when {
                    remoteNavigationActive && focused -> if (isTv) 3.dp else 2.dp
                    else -> 1.dp
                },
                borderColor
            )
        ) {
            Box(Modifier.fillMaxSize()
                .clip(shape)
                .then(if (remoteNavigationActive) Modifier else
                    Modifier.indication(interactionSource, LocalIndication.current))) {
                ModernPosterImage(
                    item = item,
                    context = context,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = artworkScale
                            scaleY = artworkScale
                        }
                )

                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.05f),
                                    Color.Black.copy(alpha = 0.48f),
                                    Color.Black.copy(alpha = 0.94f)
                                )
                            )
                        )
                )

                sourceLabel?.let { label ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding((10f * if (isTv) homeCardScale else 1f).dp),
                        shape = RoundedCornerShape(7.dp),
                        color = Color(0xFF28556A),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.padding(
                                horizontal = (8f * if (isTv) homeCardScale else 1f).dp,
                                vertical = (4f * if (isTv) homeCardScale else 1f).dp
                            ),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(
                            start = (9f * if (isTv) homeCardScale else 1f).dp,
                            end = (9f * if (isTv) homeCardScale else 1f).dp,
                            bottom = (
                                (if (watchedFraction > 0f) 11f else 8f) *
                                    if (isTv) homeCardScale else 1f
                            ).dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(
                        (2f * if (isTv) homeCardScale else 1f).dp
                    )
                ) {
                    Text(
                        providerDisplayTitle(item.title, if (onOpenSeries != null) CatalogType.SERIES else CatalogType.MOVIES),
                        style = when {
                            isTv -> modernTvTileTitleStyle(shadowed = true).copy(
                                fontSize = (12f * homeCardScale * titleScale).sp,
                                lineHeight = (14f * homeCardScale * titleScale).sp
                            )
                            isTablet -> MaterialTheme.typography.labelLarge.copy(
                                fontSize = (12f * titleScale).sp,
                                lineHeight = (14f * titleScale).sp
                            )
                            else -> MaterialTheme.typography.labelLarge.copy(
                                fontSize = (11f * titleScale).sp,
                                lineHeight = (13f * titleScale).sp
                            )
                        },
                        fontWeight =
                            if (active) FontWeight.Bold
                            else FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = titleMaxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            color = Color.White.copy(alpha = 0.76f),
                            style = when {
                                isTv -> modernTvTileSubtitleStyle(shadowed = true).copy(
                                    fontSize = (10f * homeCardScale).sp,
                                    lineHeight = (12f * homeCardScale).sp
                                )
                                isTablet -> MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp
                                )
                                else -> MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp
                                )
                            },
                            maxLines = subtitleMaxLines,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (watchedFraction > 0f) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(if (isTv) (5f * homeCardScale).dp else 4.dp)
                            .background(
                                Color.White.copy(alpha = 0.16f),
                                RoundedCornerShape(50)
                            )
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(watchedFraction)
                                .background(ModernBrandAccent, RoundedCornerShape(50))
                        )
                    }
                }
            }
        }
        ModernTileActionsMenu(
            expanded = menuOpen,
            isFavorite = isFavorite,
            dismiss = { menuOpen = false },
            toggleFavorite = onFavorite,
            openSeries = onOpenSeries,
            trailerItem = item.takeUnless { it.episodeNumber != null },
            trailerSeries = onOpenSeries != null || subtitle.startsWith("Series"),
            alternateSource = item.takeIf { it.episodeNumber != null }?.let {
                AlternateSourceRequest(it, CatalogType.SERIES, season = it.seasonNumber, episode = it.episodeNumber)
            },
            onTrailerReturned = returningTile.requestFocus,
            markWatched = onMarkWatched,
            clear = onClear
        )
    }
}
internal fun MediaItem.compactEpisodeTitle(): String = title
    .replaceFirst(Regex("^\\s*(?:S\\d+\\s*[:._-]?\\s*E(?:P(?:ISODE)?)?\\s*\\d+|(?:EPISODE|EP|E)\\s*#?\\s*\\d+)\\s*[. :|\\-–—]*\\s*", RegexOption.IGNORE_CASE), "")
    .trim()

@Composable
internal fun ModernTileActionsMenu(
    expanded: Boolean,
    isFavorite: Boolean,
    dismiss: () -> Unit,
    toggleFavorite: () -> Unit,
    openSeries: (() -> Unit)? = null,
    viewDescription: (() -> Unit)? = null,
    clear: (() -> Unit)?,
    isPinned: Boolean = false,
    togglePin: (() -> Unit)? = null,
    refreshProgramme: (() -> Unit)? = null,
    refreshMatches: (() -> Unit)? = null,
    markWatched: (() -> Unit)? = null,
    recommendationItem: MediaItem? = null,
    recommendationType: CatalogType? = null,
    trailerItem: MediaItem? = null,
    trailerSeries: Boolean = false,
    onTrailerReturned: (() -> Boolean)? = null,
    playAction: (() -> Unit)? = null,
    downloadAction: (() -> Unit)? = null,
    alternateSource: AlternateSourceRequest? = null,
    movieForVersionChoice: com.nikhil.niktv.data.TmdbMovie? = null,
    availabilityFlag: IptvChannelFlag? = null,
    toggleAvailability: (() -> Unit)? = null,
    showFavorite: Boolean = true
) {
    val chooseVersion = LocalChooseIptvMovieVersion.current
    val versionItem = trailerItem ?: recommendationItem
    val versionMovie = movieForVersionChoice ?: versionItem?.takeIf { it.id.startsWith("tmdb-movie:") }
        ?.let { item -> item.id.substringAfter(':').toIntOrNull()?.let { id ->
            com.nikhil.niktv.data.TmdbMovie(id, item.title, item.title, item.description, item.logo, null, null, null)
        } }
    val trailerContext = LocalContext.current
    var trailerOpen by remember(trailerItem?.id) { mutableStateOf(false) }
    var restoringTrailerFocus by remember(trailerItem?.id) { mutableStateOf(false) }
    var trailerRemoteReturn by remember(trailerItem?.id) { mutableStateOf(false) }
    val trailerInputMode = LocalInputModeManager.current
    val trailerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        trailerRemoteReturn = result.data?.getBooleanExtra("remote_navigation", false) == true
        restoringTrailerFocus = true
    }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(restoringTrailerFocus, windowFocused, inputMode) {
        if (!restoringTrailerFocus || !windowFocused || onTrailerReturned == null) return@LaunchedEffect
        if (trailerRemoteReturn) trailerInputMode.requestInputMode(InputMode.Keyboard)
        repeat(8) {
            withFrameNanos { }
            if (onTrailerReturned()) { restoringTrailerFocus = false; return@LaunchedEffect }
            delay(40L)
        }
    }
    if (trailerOpen && trailerItem != null) TrailerDialog(trailerItem, trailerSeries,
        launch = { key ->
            trailerLauncher.launch(android.content.Intent(trailerContext,
                com.nikhil.niktv.TrailerPlayerActivity::class.java)
                .putExtra("video_key", key).putExtra("title", trailerItem.title))
        }, dismiss = { trailerOpen = false })
    TileActionsDropdown(expanded = expanded, onDismissRequest = dismiss) {
        val alternateItem = alternateSource?.item ?: recommendationItem ?: trailerItem
        playAction?.let { action ->
            NikDropdownMenuItem(text = { Text("Play") },
                leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                onClick = { dismiss(); action() })
        }
        openSeries?.let { openAction ->
            NikDropdownMenuItem(
                text = { Text("Open series") },
                leadingIcon = { Icon(Icons.Default.Tv, null) },
                onClick = {
                    dismiss()
                    openAction()
                }
            )
        }
        alternateItem?.let { item ->
            AlternateSourceMenuItem(item,
                alternateSource?.type ?: recommendationType ?: if (trailerSeries) CatalogType.SERIES else null,
                dismiss, alternateSource?.series, alternateSource?.season, alternateSource?.episode, includeReset = false)
        }
        if (versionMovie != null && chooseVersion != null) {
            NikDropdownMenuItem(text = { Text("Choose IPTV version") },
                leadingIcon = { Icon(Icons.Default.Tune, null) },
                onClick = { dismiss(); chooseVersion(versionMovie) })
        }
        viewDescription?.let { descriptionAction ->
            NikDropdownMenuItem(
                text = { Text("View description") },
                leadingIcon = { Icon(Icons.Default.Info, null) },
                onClick = {
                    dismiss()
                    descriptionAction()
                }
            )
        }

        trailerItem?.takeUnless { it.isAdult }?.let {
            NikDropdownMenuItem(text = { Text("Watch trailer") },
                leadingIcon = { Icon(Icons.Default.SmartDisplay, null) },
                onClick = { dismiss(); trailerOpen = true })
        }
        (recommendationItem ?: trailerItem)?.let { item ->
            ShowRecommendationsMenuItem(item,
                recommendationType ?: if (trailerSeries) CatalogType.SERIES else null, dismiss)
        }
        if (showFavorite) NikDropdownMenuItem(
            text = {
                Text(if (isFavorite) "Remove from My List" else "Add to My List")
            },
            leadingIcon = {
                Icon(
                    if (isFavorite) Icons.Default.HeartBroken
                    else Icons.Default.FavoriteBorder,
                    null
                )
            },
            onClick = {
                dismiss()
                toggleFavorite()
            }
        )
        togglePin?.let { pinAction ->
            NikDropdownMenuItem(
                text = { Text(if (isPinned) "Unpin" else "Pin channel") },
                leadingIcon = { Icon(Icons.Default.PushPin, null) },
                onClick = {
                    dismiss()
                    pinAction()
                }
            )
        }
        downloadAction?.let { action ->
            NikDropdownMenuItem(text = { Text("Download") }, leadingIcon = { Icon(Icons.Default.Download, null) },
                onClick = { dismiss(); action() })
        }
        alternateItem?.let { item ->
            MarkUnwatchedMenuItem(item, alternateSource?.type ?: recommendationType ?: if (trailerSeries) CatalogType.SERIES else null,
                alternateSource?.series, dismiss)
        }
        markWatched?.let { action ->
            NikDropdownMenuItem(
                text = { Text("Mark as watched") },
                leadingIcon = { Icon(Icons.Default.Check, null) },
                onClick = { dismiss(); action() }
            )
        }
        alternateItem?.let { item ->
            ProviderMetadataLookupMenuItem(item, alternateSource?.type ?: recommendationType, dismiss)
        }
        refreshMatches?.let { refresh ->
            NikDropdownMenuItem(
                text = { Text("Refresh IPTV matches") },
                leadingIcon = { Icon(Icons.Default.Refresh, null) },
                onClick = { dismiss(); refresh() }
            )
        }
        refreshProgramme?.let { refresh ->
            NikDropdownMenuItem(
                text = { Text("Force fetch programme") },
                leadingIcon = { Icon(Icons.Default.Refresh, null) },
                onClick = {
                    dismiss()
                    refresh()
                }
            )
        }
        alternateItem?.let { item ->
            ResetTileMenuItem(item,
                alternateSource?.type ?: recommendationType ?: if (trailerSeries) CatalogType.SERIES else null,
                dismiss, alternateSource?.series, alternateSource?.season, alternateSource?.episode)
        }
        toggleAvailability?.let { action ->
            availabilityFlag?.let { flag -> Text(iptvFlagDescription(flag), Modifier.widthIn(max = 300.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                color = Color(0xFFB5BBC7), style = MaterialTheme.typography.bodySmall) }
            NikDropdownMenuItem(text = { Text(if (availabilityFlag == null) "Flag as unavailable" else "Remove flag") },
                leadingIcon = { Icon(Icons.Default.Flag, null, tint = IptvAvailabilityAmber) },
                onClick = { dismiss(); action() })
        }
        clear?.let { clearAction ->
            NikDropdownMenuItem(
                text = { Text("Clear from this list") },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                onClick = {
                    dismiss()
                    clearAction()
                }
            )
        }
    }
}

/*
 * GRID_COLUMN_FOCUS_V27
 *
 * LazyGrid geometry-based focus search can change columns after scrolling
 * because only a window of rows is composed. On TV, vertical navigation is
 * therefore index-based: Up/Down target the same logical column in the
 * previous/next row. Horizontal navigation remains Compose-native.
 */
private fun Modifier.modernGridVerticalFocus(
    enabled: Boolean,
    index: () -> Int,
    columns: Int,
    itemCount: Int,
    moveFocus: (Int) -> Unit,
    sectionGrid: com.nikhil.niktv.discovery.ChannelSectionGrid? = null
): Modifier {
    if (!enabled) return this

    return onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) {
            return@onPreviewKeyEvent false
        }

        val currentIndex = index()
        if (currentIndex < 0) return@onPreviewKeyEvent false
        val targetIndex =
            when (event.key) {
                Key.DirectionDown -> sectionGrid?.vertical(currentIndex, true) ?: (currentIndex + columns)
                Key.DirectionUp -> sectionGrid?.vertical(currentIndex, false) ?: (currentIndex - columns)
                else -> return@onPreviewKeyEvent false
            }

        if (targetIndex !in 0 until itemCount) {
            // Keep edge behavior native so the header / Load More controls
            // remain reachable when there is no same-column poster.
            return@onPreviewKeyEvent false
        }

        moveFocus(targetIndex)
        true
    }
}

/*
 * TV_COLLECTION_INITIAL_FOCUS_V80
 *
 * Category grids are composed after the rail already owns focus. Give the
 * existing per-tile return-focus hook time to restore playback focus first;
 * otherwise focus the first available tile. Pagination is not keyed here, so
 * appending a page cannot steal focus from the stable Load More flow.
 */
@Composable
private fun TvCollectionInitialFocus(
    enabled: Boolean,
    focusKey: String,
    hasItems: Boolean,
    focusedIndex: () -> Int,
    restoreIndex: () -> Int = { 0 },
    moveFocus: (Int) -> Unit
) {
    var seenWithItems by rememberSaveable(focusKey) {
        mutableStateOf(false)
    }
    LaunchedEffect(enabled, focusKey, hasItems) {
        if (!enabled || !hasItems) return@LaunchedEffect
        val restoringExistingCollection = seenWithItems
        seenWithItems = true
        withFrameNanos { }
        if (restoringExistingCollection) {
            delay(420L)
        } else {
            delay(80L)
        }
        if (focusedIndex() < 0) {
            moveFocus(restoreIndex().coerceAtLeast(0))
        }
    }
}

@Composable
private fun ModernTmdbCollection(
    state: NikTvState,
    refreshMatches: (Int, CatalogType) -> Unit,
    section: TmdbHomeSection,
    close: () -> Unit,
    openMovie: (TrendingMovie) -> Unit,
    openSeries: (TrendingSeries) -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit,
    loadMore: () -> Unit,
    enrichFocusedMetadata: suspend (MediaItem, CatalogType) -> Unit,
    isTv: Boolean
) {
    val configuration = LocalConfiguration.current
    val trialCollection = LocalDiscoveryExperiment.current
    val remoteNavigationActive = isTv || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    // Own Back in the visible destination, including after its saved state is
    // restored on older TV Android versions. Popup handlers still take priority.
    BackHandler(onBack = close)
    val columns = modernCollectionPosterColumns(configuration, isTv)
    val fullSpan:
        androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() ->
            GridItemSpan = {
        GridItemSpan(maxLineSpan)
    }
    val focusIds =
        if (section.series) {
            state.modernTmdbSeries.map {
                it.tmdb.asMediaItem().id
            }
        } else {
            state.modernTmdbMovies.map {
                it.tmdb.asMediaItem().id
            }
        }
    val count = focusIds.size
    var focusedPosterIndex by remember(section) {
        mutableIntStateOf(-1)
    }
    val currentTmdbFocusItems by rememberUpdatedState(
        if (section.series) state.modernTmdbSeries.map { it.tmdb.asMediaItem() }
        else state.modernTmdbMovies.map { it.tmdb.asMediaItem() })
    val currentEnrichTmdbFocus by rememberUpdatedState(enrichFocusedMetadata)
    LaunchedEffect(section, trialCollection) {
        // Trial collections keep supplementary cast/description work explicit.
        // The existing hold/info actions still request it when the user chooses.
        if (trialCollection) return@LaunchedEffect
        snapshotFlow { currentTmdbFocusItems.getOrNull(focusedPosterIndex)?.id }.collectLatest { id ->
            if (id != null) {
                delay(450L)
                currentTmdbFocusItems.firstOrNull { it.id == id }?.let {
                    currentEnrichTmdbFocus(it, if (section.series) CatalogType.SERIES else CatalogType.MOVIES)
                }
            }
        }
    }

    // The destination's saveable scope retains the viewport across playback
    // and details; each tile remembers whether it launched the next screen.
    val gridState = rememberLazyGridState()
    val itemFocusRequesters =
        remember(section) {
            mutableMapOf<String, FocusRequester>()
        }

    PrefetchCatalogPage(
        scope = "tmdb:${section.name}",
        ids = focusIds,
        enabled = state.modernTmdbHasMore && !state.modernTmdbLoading,
        loading = state.modernTmdbLoading,
        grid = gridState,
        loadMore = loadMore
    )
    val appendPage = rememberCollectionPagination(
        focusIds,
        state.modernTmdbLoading,
        gridState,
        itemFocusRequesters,
        loadMore,
        itemOffset = 0
    )
    val focusScope = rememberCoroutineScope()
    var focusMoveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val moveFocusToIndex: (Int) -> Unit = { targetIndex ->
        focusIds.getOrNull(targetIndex)?.let { targetId ->
            val targetRequester =
                itemFocusRequesters.getOrPut(targetId) {
                    FocusRequester()
                }
            focusMoveJob?.cancel()
            if (gridState.focusVisibleTile(targetIndex, targetRequester)) {
                focusMoveJob = null
            } else focusMoveJob = focusScope.launch {
                val targetGridIndex = targetIndex
                val targetInfo = gridState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == targetGridIndex }
                val fullyVisible = targetInfo != null &&
                    targetInfo.offset.y >= gridState.layoutInfo.viewportStartOffset &&
                    targetInfo.offset.y + targetInfo.size.height <= gridState.layoutInfo.viewportEndOffset
                if (!fullyVisible) {
                    // Reveal only the clipped part of an already composed
                    // row. This avoids snapping the destination to the top.
                    if (targetInfo != null) {
                        val viewportStart = gridState.layoutInfo.viewportStartOffset
                        val viewportEnd = gridState.layoutInfo.viewportEndOffset
                        val itemStart = targetInfo.offset.y
                        val itemEnd = itemStart + targetInfo.size.height
                        val delta = when {
                            itemStart < viewportStart -> itemStart - viewportStart
                            itemEnd > viewportEnd -> itemEnd - viewportEnd
                            else -> 0
                        }
                        if (delta != 0) {
                            // Finish before a normal remote repeat, while
                            // keeping row-to-row movement visually continuous.
                            gridState.animateScrollBy(
                                delta.toFloat(),
                                animationSpec = tween(160, easing = FastOutSlowInEasing)
                            )
                        }
                    } else {
                        gridState.revealTileRow(targetGridIndex, columns)
                    }
                    withTimeoutOrNull(1_000L) {
                        snapshotFlow {
                            gridState.layoutInfo.visibleItemsInfo.any {
                                it.index == targetGridIndex
                            }
                        }.first { it }
                    }
                }
                repeat(6) {
                    if (runCatching {
                            targetRequester.requestFocus()
                        }.getOrDefault(false)) {
                        return@launch
                    }
                    withFrameNanos { }
                }
            }
        }
    }

    TvCollectionInitialFocus(
        enabled = remoteNavigationActive,
        focusKey = "tmdb:${section.name}",
        hasItems = focusIds.isNotEmpty(),
        focusedIndex = { focusedPosterIndex },
        restoreIndex = { gridState.firstVisibleItemIndex },
        moveFocus = moveFocusToIndex
    )
    Column(Modifier.fillMaxSize().collectionRemoteBack(close)) {
        ModernCollectionHeader(
            title = section.title,
            subtitle =
                "TMDB · " +
                    if (section.series) {
                        "Series · $count loaded"
                    } else {
                        "Movies · $count loaded"
                    },
            close = close,
            modifier = Modifier.padding(
                start = if (isTv) 24.dp else 18.dp,
                end = if (isTv) 24.dp else 18.dp,
                top = 16.dp
            )
        )

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .modernGridVerticalFocus(
                enabled = remoteNavigationActive,
                index = { focusedPosterIndex },
                columns = columns,
                itemCount = count,
                moveFocus = moveFocusToIndex
            ),
        contentPadding = PaddingValues(
            start = if (isTv) 24.dp else 18.dp,
            end = if (isTv) 24.dp else 18.dp,
            top = 16.dp,
            bottom = 54.dp
        ),
        verticalArrangement = Arrangement.spacedBy(
            if (isTv) 28.dp else 16.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(
            if (isTv) 20.dp else 12.dp
        )
    ) {
        if (section.series) {
            gridItemsIndexed(
                items = state.modernTmdbSeries,
                key = { _, entry ->
                    "modern-tmdb-series-${entry.tmdb.id}"
                }
            ) { index, entry ->
                val media =
                    entry.tmdb.asMediaItem().let { tmdbMedia ->
                        if (!tmdbMedia.logo.isNullOrBlank()) {
                            tmdbMedia
                        } else {
                            tmdbMedia.copy(
                                logo = entry.iptv?.logo
                            )
                        }
                    }

                ModernCollectionPoster(
                    item = media,
                    iptvResultCount = state.modernTmdbSeriesMatches[entry.tmdb.id]?.size,
                    refreshIptvMatches = { refreshMatches(entry.tmdb.id, CatalogType.SERIES) },
                    modifier = Modifier
                        .onFocusChanged {
                            if (it.hasFocus) focusedPosterIndex = index
                        }
                        .focusRequester(
                            remember(itemFocusRequesters, media.id) {
                                itemFocusRequesters.getOrPut(media.id) { FocusRequester() }
                            }
                        ),
                    subtitle = buildList {
                        entry.tmdb.firstAirYear?.let {
                            add(it.toString())
                        }
                        entry.tmdb.voteAverage
                            ?.takeIf { it > 0.0 }
                            ?.let {
                                add(
                                    "★ ${
                                        String.format(
                                            java.util.Locale.US,
                                            "%.1f",
                                            it
                                        )
                                    }"
                                )
                            }
                    }.joinToString(" · "),
                    onClick = {
                        openSeries(entry)
                    },
                    isFavorite = state.favorites.any {
                        it.kind == FavoriteKind.SERIES && it.media.id == media.id
                    },
                    onFavorite = {
                        toggleFavorite(FavoriteItem(FavoriteKind.SERIES, media, source = FavoriteSource.TMDB))
                    },
                    onRequestDescriptionMetadata = {
                        focusScope.launch {
                            enrichFocusedMetadata(media, CatalogType.SERIES)
                        }
                    },
                    isTv = isTv
                )
            }
        } else {
            gridItemsIndexed(
                items = state.modernTmdbMovies,
                key = { _, entry ->
                    "modern-tmdb-movie-${entry.tmdb.id}"
                }
            ) { index, entry ->
                val media =
                    entry.tmdb.asMediaItem().let { tmdbMedia ->
                        if (!tmdbMedia.logo.isNullOrBlank()) {
                            tmdbMedia
                        } else {
                            tmdbMedia.copy(
                                logo = entry.iptv?.logo
                            )
                        }
                    }

                ModernCollectionPoster(
                    item = media,
                    iptvResultCount = state.modernTmdbMovieMatches[entry.tmdb.id]?.size,
                    refreshIptvMatches = { refreshMatches(entry.tmdb.id, CatalogType.MOVIES) },
                    offlineDownload = state.offlineDownloads.firstOrNull { download ->
                        download.catalogType == CatalogType.MOVIES &&
                            (download.media.id == media.id || download.media.id == entry.iptv?.id)
                    },
                    offlineRevision = state.offlineDownloadRevision,
                    modifier = Modifier
                        .onFocusChanged {
                            if (it.hasFocus) focusedPosterIndex = index
                        }
                        .focusRequester(
                            remember(itemFocusRequesters, media.id) {
                                itemFocusRequesters.getOrPut(media.id) { FocusRequester() }
                            }
                        ),
                    subtitle = buildList {
                        entry.tmdb.releaseYear?.let {
                            add(it.toString())
                        }
                        entry.tmdb.voteAverage
                            ?.takeIf { it > 0.0 }
                            ?.let {
                                add(
                                    "★ ${
                                        String.format(
                                            java.util.Locale.US,
                                            "%.1f",
                                            it
                                        )
                                    }"
                                )
                            }
                    }.joinToString(" · "),
                    onClick = {
                        openMovie(entry)
                    },
                    isFavorite = state.favorites.any {
                        it.kind == FavoriteKind.MOVIE && it.media.id == media.id
                    },
                    onFavorite = {
                        toggleFavorite(FavoriteItem(FavoriteKind.MOVIE, media, source = FavoriteSource.TMDB))
                    },
                    onRequestDescriptionMetadata = {
                        focusScope.launch {
                            enrichFocusedMetadata(media, CatalogType.MOVIES)
                        }
                    },
                    isTv = isTv
                )
            }
        }

        // Initial loading needs its own placeholder. Pagination loading is
        // rendered in the stable Load More focus target below.
        if (state.modernTmdbLoading && count == 0) {
            item("tmdb-loading", span = fullSpan) {
                ModernCollectionLoading(
                    "Loading titles…"
                )
            }
        }

        state.modernTmdbError?.let { error ->
            item("tmdb-error", span = fullSpan) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF241415)
                ) {
                    Text(
                        error,
                        Modifier.padding(16.dp),
                        color = Color(0xFFFFB4AB)
                    )
                }
            }
        }

        if (!(state.modernTmdbLoading && count == 0) &&
            (state.modernTmdbHasMore || state.modernTmdbLoading || appendPage.pending)) {
            item("tmdb-load-more", span = fullSpan) {
                ModernLoadMoreButton(
                    label = "Load 20 more",
                    loading = state.modernTmdbLoading || appendPage.pending,
                    onClick = appendPage.load
                )
            }
        }

        if (
            count == 0 &&
            !state.modernTmdbLoading &&
            state.modernTmdbError == null
        ) {
            item("tmdb-empty", span = fullSpan) {
                ModernEmptyCollection(
                    "No titles returned for this TMDB section."
                )
            }
        }
    }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun ModernIptvCollection(
    state: NikTvState,
    category: Category,
    close: () -> Unit,
    openItem: (MediaItem) -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit,
    loadMore: () -> Unit,
    refresh: () -> Unit,
    enrichFocusedMetadata: suspend (MediaItem, CatalogType) -> Unit,
    enrichVisibleLiveGuides: (List<MediaItem>) -> Unit,
    refreshLiveProgramme: (MediaItem) -> Unit,
    findChannelsInCategory: (String) -> Unit,
    cancelCategoryFind: () -> Unit,
    isTv: Boolean,
    playInContext: ((MediaItem, List<MediaItem>, com.nikhil.niktv.model.PlaybackQueueFilter) -> Unit)? = null
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isLiveTv = category.type == CatalogType.LIVE_TV
    val isPhone = configuration.usesPhoneLayout(isTv)
    val wideLiveCollection = isLiveTv && !isPhone
    val modernLiveCards = rememberModernLiveChannelCards()
    val compactPhoneHeader = isLiveTv && isPhone
    val shortWide = configuration.usesShortWideLayout(isTv)
    val localTitleSearch = state.savedProfile?.portalType == PortalType.XTREAM
    val canSearchCollection = isLiveTv || localTitleSearch
    val profileKey = state.savedProfile?.cacheKey().orEmpty()
    val availability = rememberIptvAvailability(profileKey)
    val availabilityFocus = remember(profileKey, category.id) { FocusRequester() }
    val refreshFocus = remember(profileKey, category.id) { FocusRequester() }
    var availabilityFocusPending by remember(profileKey, category.id) { mutableStateOf(false) }
    val availabilityWindowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var collectionControlsOwnNavigation by remember(profileKey, category.id) { mutableStateOf(false) }
    val availabilityToken = availability.filter to availability.flags
    var appliedAvailability by remember(profileKey, category.id) {
        mutableStateOf<Pair<IptvAvailabilityFilter, Map<String, IptvChannelFlag>>?>(null)
    }
    var channelQuery by rememberSaveable(category.id) { mutableStateOf("") }
    val trimmedChannelQuery = channelQuery.trim()
    var sourceFilter by rememberSaveable(profileKey, category.id) { mutableStateOf<String?>(null) }
    val providerSourceCategories = state.rawCategoriesByType[category.type].orEmpty().ifEmpty {
        state.browseCachesByType[category.type]?.categories.orEmpty().ifEmpty { state.categories.filter { it.type == category.type } }
    }
    val sourceCategoriesById = remember(providerSourceCategories) { providerSourceCategories.associateBy { it.id } }
    val sources = remember(providerSourceCategories, category) {
        val ids = category.sourceCategoryIds.toSet()
        providerSourceCategories.filter { it.id in ids }
    }
    val liveVisibility = rememberLiveChannelVisibility(profileKey)
    var channelSubcategories by remember(state.items, sourceCategoriesById) {
        mutableStateOf<Map<String, LiveChannelSubcategory>>(emptyMap())
    }
    val filteredSourceIds = remember(sourceFilter, sources) {
        sourceFilter?.let { filter ->
            if (filter.startsWith("@type:")) null
            else if (filter.startsWith("@quality:")) sources.filter {
                filter.substringAfter(':') in CategoryOrganization.labels(it, CategoryBrowseMode.QUALITY)
            }.map { it.id }.toSet() else setOf(filter)
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val channelInputMode = LocalInputModeManager.current
    val remoteNavigationActive = isTv || channelInputMode.inputMode == InputMode.Keyboard
    var channelSearchEditing by rememberSaveable(category.id) { mutableStateOf(false) }
    var channelSearchSawIme by remember { mutableStateOf(false) }
    val channelSearchRequester = remember(category.id) { FocusRequester() }
    val channelSearchAction = remember(category.id) { FocusRequester() }
    var channelSearchExpanded by rememberSaveable(category.id) { mutableStateOf(false) }
    fun closeChannelSearch() {
        // The trigger survives editor removal; transfer focus before collapsing.
        if (compactPhoneHeader) {
            collectionControlsOwnNavigation = true
            channelInputMode.requestInputMode(InputMode.Keyboard)
            channelSearchAction.requestFocus()
        }
        channelSearchEditing = false
        channelSearchExpanded = false
        keyboard?.hide()
    }
    LaunchedEffect(channelSearchEditing) {
        if (channelSearchEditing) {
            withFrameNanos { }
            runCatching { channelSearchRequester.requestFocus() }
            withFrameNanos { }
            keyboard?.show()
        }
    }
    val backFromCollection: () -> Unit = {
        if (channelSearchEditing || (compactPhoneHeader && channelSearchExpanded)) {
            closeChannelSearch()
        } else {
            close()
        }
    }
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(channelSearchEditing, imeVisible) {
        when {
            !channelSearchEditing -> channelSearchSawIme = false
            imeVisible -> channelSearchSawIme = true
            // Fire TV's floating keyboard can report hidden insets while its
            // editor is still open. Making the field read-only then disables
            // the keyboard's Search action and lets Back leave the category.
            channelSearchSawIme && !isTv -> closeChannelSearch()
        }
    }
    val guideClock = produceState(System.currentTimeMillis(), category.id) {
        while (true) {
            // Local clock only: cached schedules advance without another provider request.
            delay(5_000L)
            value = System.currentTimeMillis()
        }
    }
    val guideWaitClock = produceState(
        System.currentTimeMillis(),
        category.id,
        state.manualLiveGuideLoadingId?.let(state.liveGuideWaitingUntilById::containsKey) == true
    ) {
        value = System.currentTimeMillis()
        while (state.manualLiveGuideLoadingId?.let(state.liveGuideWaitingUntilById::containsKey) == true) {
            delay(1_000L)
            value = System.currentTimeMillis()
        }
    }
    val channelPins = rememberIptvPins(profileKey)
    val pinnedChannelIds = if (isLiveTv) channelPins.pinnedChannelOrder(category.id) else emptyList()
    var arrangingPins by remember(profileKey, category.id) { mutableStateOf(false) }
    if (arrangingPins) PinnedChannelOrderDialog(profileKey, category, state.items) { arrangingPins = false }
    val visitId = state.modernIptvCategoryOpenId
    var pinnedOnly by rememberSaveable(profileKey, category.id, visitId) { mutableStateOf(false) }
    val pinsForView = pinnedChannelIds.takeIf { isLiveTv && pinnedOnly }
    val allChannelsFocus = remember(profileKey, category.id) { FocusRequester() }
    val pinnedChannelsFocus = remember(profileKey, category.id) { FocusRequester() }
    val channelViewFocus = if (pinnedOnly) pinnedChannelsFocus else allChannelsFocus
    // A previous empty projection is not the result for newly delivered channels.
    // Otherwise the footer can be laid out first and become their scroll anchor.
    var collectionProjectionReady by remember(state.items, sourceCategoriesById, pinnedOnly, trimmedChannelQuery, sourceFilter, availabilityToken, liveVisibility.excluded, liveVisibility.ready) {
        mutableStateOf(!isLiveTv)
    }
    val matchingOccurrences by androidx.compose.runtime.key(pinnedOnly) {
        produceState(
            if (isLiveTv) emptyList() else providerCollectionOccurrences(emptyList(), state.items),
            state.items, sourceCategoriesById, pinsForView, pinnedChannelIds, trimmedChannelQuery, sourceFilter, availabilityToken, liveVisibility.excluded, liveVisibility.ready,
            if (trimmedChannelQuery.isEmpty() || !isLiveTv) 0L else guideClock.value
        ) {
            if (isLiveTv && !liveVisibility.ready) return@produceState
            val projection = withContext(Dispatchers.Default) {
                val now = System.currentTimeMillis()
                val matchesTitle = CategoryOrganization.titleMatcher(trimmedChannelQuery)
                val types = if (!isLiveTv) emptyMap() else channelSubcategories.ifEmpty {
                    state.items.associate { it.id to LiveChannelSubcategories.classify(it, sourceCategoriesById[it.portalCategoryId] ?: category.takeIf { it.sourceCategoryIds.isEmpty() }) }
                }
                val hiddenBySource = if (!isLiveTv || liveVisibility.excluded.isEmpty()) emptyMap() else
                    state.items.map { it.portalCategoryId }.distinct().associateWith { sourceId ->
                        val source = sourceCategoriesById[sourceId] ?: category.takeIf { it.sourceCategoryIds.isEmpty() }
                        LiveChannelSubcategory.entries.filterTo(mutableSetOf()) {
                            LiveChannelSubcategories.hidden(it, source, category, liveVisibility.excluded)
                        }
                    }
                val candidates = state.items.filter { item ->
                    (sourceFilter == null || sourceFilter?.startsWith("@type:") == true || item.portalCategoryId in filteredSourceIds.orEmpty()) &&
                        (!isLiveTv || (sourceFilter?.startsWith("@type:") != true || types[item.id]?.name == sourceFilter?.substringAfter(':'))) &&
                        (!isLiveTv || types[item.id] !in hiddenBySource[item.portalCategoryId].orEmpty()) &&
                        (!isLiveTv || availability.filter.includes(availability.flags[item.id])) &&
                        (trimmedChannelQuery.isEmpty() || if (isLiveTv)
                            item.matchesLiveChannelQuery(trimmedChannelQuery, now) else matchesTitle(item.title))
                }
                // All keeps provider order, so pin delivery cannot change its viewport or keys.
                val items = if (pinsForView == null) candidates else {
                    val byId = buildMap { candidates.forEach { putIfAbsent(it.id, it) } }
                    pinsForView.mapNotNull(byId::get)
                }
                val pinned = if (isLiveTv && !pinnedOnly) {
                    val byId = candidates.associateBy { it.id }
                    pinnedChannelIds.mapNotNull(byId::get)
                } else emptyList()
                providerCollectionOccurrences(pinned, items) to types
            }
            channelSubcategories = projection.second
            value = projection.first
            appliedAvailability = availabilityToken
            collectionProjectionReady = true
        }
    }
    var localVisibleCount by rememberSaveable(profileKey, category.id, trimmedChannelQuery, sourceFilter, availability.filter) { mutableIntStateOf(120) }
    val matchingItems = remember(matchingOccurrences) { matchingOccurrences.map { it.media } }
    val visibleChannelCount = remember(matchingItems) { matchingItems.distinctBy { it.id }.size }
    val displayedOccurrences = remember(matchingOccurrences, localVisibleCount) {
        if (localTitleSearch) matchingOccurrences.take(localVisibleCount) else matchingOccurrences
    }
    val displayedItems = remember(displayedOccurrences) { displayedOccurrences.map { it.media } }
    val hasLocalMore = displayedItems.size < matchingItems.size
    val loadMoreVisible: () -> Unit = {
        if (hasLocalMore) localVisibleCount += 120 else loadMore()
    }
    val showQualityBadge = remember(state.items, category) {
        if (!isLiveTv) false else if (category.sourceCategoryIds.isNotEmpty()) true else state.items.map { item ->
            Regex("\\((4K|8K|UHD|FHD|HD)\\)\\s*$", RegexOption.IGNORE_CASE)
                .find(item.title)?.groupValues?.get(1)?.uppercase()
        }.distinct().size > 1
    }
    val columns = when {
        isLiveTv && isPhone -> 1
        isLiveTv -> 4
        else -> modernCollectionPosterColumns(configuration, isTv)
    }
    val pinnedShortcutCount = displayedOccurrences.takeWhile { it.key.startsWith("pinned:") }.size
    val sectionGrid = remember(pinnedShortcutCount, displayedItems.size, columns) {
        com.nikhil.niktv.discovery.ChannelSectionGrid(pinnedShortcutCount, displayedItems.size, columns)
    }
    val fullSpan:
        androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() ->
            GridItemSpan = {
        GridItemSpan(maxLineSpan)
    }
    val kind = when (category.type) {
        CatalogType.LIVE_TV -> FavoriteKind.CHANNEL
        CatalogType.MOVIES -> FavoriteKind.MOVIE
        CatalogType.SERIES -> FavoriteKind.SERIES
        CatalogType.RADIO -> FavoriteKind.CHANNEL
    }
    val focusIds = remember(displayedOccurrences) { displayedOccurrences.map { it.key } }
    var lastFocusedOccurrenceKey by rememberSaveable(profileKey, category.id, state.modernIptvCategoryOpenId) {
        mutableStateOf<String?>(null)
    }
    var lastFocusedMediaId by rememberSaveable(profileKey, category.id, state.modernIptvCategoryOpenId) {
        mutableStateOf<String?>(null)
    }
    fun restoredChannelIndex() = providerCollectionRestoreIndex(displayedOccurrences, lastFocusedOccurrenceKey, lastFocusedMediaId)
    var focusedPosterIndex by remember(category.id) {
        mutableIntStateOf(-1)
    }
    val currentMetadataItems by rememberUpdatedState(displayedItems)
    val currentEnrichMetadata by rememberUpdatedState(enrichFocusedMetadata)
    LaunchedEffect(category.id, category.type) {
        if (category.type in setOf(CatalogType.MOVIES, CatalogType.SERIES)) {
            snapshotFlow { currentMetadataItems.getOrNull(focusedPosterIndex)?.id }.collectLatest { id ->
                if (id != null) {
                    // Rapid focus changes only enrich the title the user settles on.
                    delay(450L)
                    currentMetadataItems.firstOrNull { it.id == id }?.let { currentEnrichMetadata(it, category.type) }
                }
            }
        }
    }
    val viewer = LocalViewingOwner.current
    val viewportKey = "$viewer:$profileKey:${category.type.name}:${category.id}:$visitId"
    // Opening from the category hub is a new visit. Returning from playback keeps
    // the same visit, so its position must survive without restoring a loading row.
    val collectionLayout = "$columns:$isPhone:${configuration.orientation}"
    val restoredViewport = remember(viewportKey, collectionLayout) {
        ModernCollectionViewportMemory.entry(viewportKey).forLayout(collectionLayout)
    }
    // Every mount/reflow must wait for real projected rows. A retained "ready"
    // visit can otherwise anchor to the temporary footer before channels return.
    var positionedLayout by remember(viewportKey) { mutableStateOf<String?>(null) }
    val initialTilesPositioned = positionedLayout == collectionLayout
    // Use standard prefetching: the cache-window strategy crashes when visible rows become empty.
    // Saved LazyGridState can override its initializer, even for a fresh opening.
    // The visit memory owns restoration; a new visit always constructs position 0.
    val gridState = remember(viewportKey) { androidx.compose.foundation.lazy.grid.LazyGridState(
        firstVisibleItemIndex = restoredViewport.index,
        firstVisibleItemScrollOffset = restoredViewport.offset
    ) }
    LaunchedEffect(focusIds) {
        if (focusedPosterIndex >= 0) restoredChannelIndex()?.let { focusedPosterIndex = it }
    }
    LaunchedEffect(gridState, displayedItems, isLiveTv) {
        // Live tiles draw a channel/programme card; provider logos are intentionally hidden.
        if (isLiveTv) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collectLatest { lastVisible ->
                if (lastVisible >= 0) {
                    delay(120)
                    com.nikhil.niktv.data.prefetchArtwork(context,
                        displayedItems.drop(lastVisible + 1).take(8), limit = 8)
                }
            }
    }
    LaunchedEffect(viewportKey, collectionLayout, collectionProjectionReady, displayedItems.isNotEmpty(), state.loading) {
        if (!initialTilesPositioned && collectionProjectionReady && displayedItems.isNotEmpty() && !state.loading) {
            if (!restoredViewport.ready) {
                lastFocusedOccurrenceKey = null
                lastFocusedMediaId = null
                focusedPosterIndex = -1
            }
            // Apply on the next measure so a temporary loading/footer key cannot
            // retain its bottom position when the first channel batch is inserted.
            val target = restoredViewport.index.coerceAtMost(sectionGrid.gridIndex(displayedItems.lastIndex))
            gridState.requestScrollToItem(target, restoredViewport.offset)
            snapshotFlow {
                gridState.layoutInfo.visibleItemsInfo.any { it.index == target &&
                    (it.key.toString().startsWith("modern-iptv-") || it.key.toString().startsWith("channel-section-")) } &&
                    (target != 0 || restoredViewport.offset != 0 ||
                        (gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0))
            }.first { it }
            ModernCollectionViewportMemory.markReady(viewportKey)
            positionedLayout = collectionLayout
        }
    }
    LaunchedEffect(isLiveTv, collectionLayout, availability.filter, collectionProjectionReady, displayedItems.isEmpty(), remoteNavigationActive, state.loading) {
        if (isLiveTv && !initialTilesPositioned && collectionProjectionReady && displayedItems.isEmpty() && !state.loading) {
            ModernCollectionViewportMemory.markReady(viewportKey)
            positionedLayout = collectionLayout
            collectionControlsOwnNavigation = true
            if (remoteNavigationActive) {
                val target = if (availability.filter == IptvAvailabilityFilter.ALL) channelViewFocus else availabilityFocus
                target.requestFocus()
            }
        }
    }
    BackHandler(onBack = backFromCollection)
    val filterRevision = Triple(trimmedChannelQuery, sourceFilter, liveVisibility.excluded)
    var previousFilterRevision by remember(category.id) { mutableStateOf(filterRevision) }
    LaunchedEffect(filterRevision) {
        if (previousFilterRevision != filterRevision) {
            previousFilterRevision = filterRevision
            gridState.scrollToItem(0)
        }
    }
    val viewportCanPersist by rememberUpdatedState(initialTilesPositioned && collectionProjectionReady && displayedItems.isNotEmpty())
    val viewportLayout by rememberUpdatedState(collectionLayout)
    LaunchedEffect(viewportKey, gridState, collectionLayout, initialTilesPositioned, collectionProjectionReady) {
        if (!initialTilesPositioned || !collectionProjectionReady || displayedItems.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            ModernCollectionViewportMemory.put(viewportKey, index, offset, collectionLayout)
        }
    }
    DisposableEffect(viewportKey, gridState) {
        onDispose {
            if (viewportCanPersist) ModernCollectionViewportMemory.put(viewportKey,
                gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset, viewportLayout)
        }
    }
    val currentGuideItems by rememberUpdatedState(displayedItems)
    val touchedGuideId by rememberUpdatedState(state.liveGuidePriorityId)
    val guideLoadingPaused by rememberUpdatedState(
        state.loading || state.catalogLoadingMore || state.categoryFindSearching || state.nowPlaying != null
    )
    DisposableEffect(viewportKey, isLiveTv) {
        onDispose { if (isLiveTv) enrichVisibleLiveGuides(emptyList()) }
    }
    LaunchedEffect(viewportKey, gridState, isLiveTv, sectionGrid) {
        if (!isLiveTv) return@LaunchedEffect
        snapshotFlow {
            val visibleIds = gridState.layoutInfo.visibleItemsInfo.sortedBy { it.index }.mapNotNull { visible ->
                currentGuideItems.getOrNull(sectionGrid.tileIndex(visible.index))?.id
            }
            Triple(
                prioritizeVisibleLiveGuides(visibleIds,
                    currentGuideItems.getOrNull(focusedPosterIndex)?.id, touchedGuideId),
                guideLoadingPaused || gridState.isScrollInProgress,
                guideClock.value
            )
        }.collectLatest { (visibleIds, paused, _) ->
            if (paused) {
                enrichVisibleLiveGuides(emptyList())
                return@collectLatest
            }
            // Ignore transient rows during flings and rapid remote navigation.
            delay(200L)
            val visible = visibleIds.mapNotNull { id ->
                currentGuideItems.firstOrNull { it.id == id }
            }
            enrichVisibleLiveGuides(visible)
        }
    }
    val itemFocusRequesters =
        remember(category.id) {
            mutableMapOf<String, FocusRequester>()
        }

    val gridFocusParking = remember(category.id) { FocusRequester() }
    var gridOwnsFocus by remember(category.id) { mutableStateOf(false) }
    var focusMoveInProgress by remember(category.id) { mutableStateOf(false) }
    var focusMoveGeneration by remember(category.id) { mutableIntStateOf(0) }
    val focusScope = rememberCoroutineScope()
    var focusMoveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val moveFocusToIndex: (Int) -> Unit = { targetIndex ->
        focusIds.getOrNull(targetIndex)?.let { targetId ->
            val targetRequester =
                itemFocusRequesters.getOrPut(targetId) {
                    FocusRequester()
                }
            focusMoveGeneration++
            val generation = focusMoveGeneration
            focusMoveInProgress = true
            focusedPosterIndex = targetIndex
            focusMoveJob?.cancel()
            if (gridState.focusVisibleTile(sectionGrid.gridIndex(targetIndex), targetRequester)) {
                focusMoveJob = null
                focusMoveInProgress = false
            } else focusMoveJob = focusScope.launch {
                try {
                // Hold focus inside this grid while its lazy rows are recycled.
                // Otherwise removal of the source tile sends focus to Profile.
                runCatching { gridFocusParking.requestFocus() }

                val targetGridIndex = sectionGrid.gridIndex(targetIndex)
                val targetInfo = gridState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == targetGridIndex }
                val fullyVisible = targetInfo != null &&
                    targetInfo.offset.y >= gridState.layoutInfo.viewportStartOffset &&
                    targetInfo.offset.y + targetInfo.size.height <= gridState.layoutInfo.viewportEndOffset
                if (!fullyVisible) {
                    if (targetInfo != null) {
                        val viewportStart = gridState.layoutInfo.viewportStartOffset
                        val viewportEnd = gridState.layoutInfo.viewportEndOffset
                        val itemStart = targetInfo.offset.y
                        val itemEnd = itemStart + targetInfo.size.height
                        val delta = when {
                            itemStart < viewportStart -> itemStart - viewportStart
                            itemEnd > viewportEnd -> itemEnd - viewportEnd
                            else -> 0
                        }
                        if (delta != 0) {
                            // Finish before a normal remote repeat, while
                            // keeping row-to-row movement visually continuous.
                            gridState.animateScrollBy(
                                delta.toFloat(),
                                animationSpec = tween(160, easing = FastOutSlowInEasing)
                            )
                        }
                    } else {
                        if (sectionGrid.sectioned) gridState.scrollToItem(targetGridIndex)
                        else gridState.revealTileRow(targetGridIndex, columns)
                    }
                    withTimeoutOrNull(1_000L) {
                        snapshotFlow {
                            gridState.layoutInfo.visibleItemsInfo.any {
                                it.index == targetGridIndex
                            }
                        }.first { it }
                    }
                }
                repeat(6) {
                    if (runCatching {
                            targetRequester.requestFocus()
                        }.getOrDefault(false)) {
                        return@launch
                    }
                    withFrameNanos { }
                }
                } finally {
                    if (focusMoveGeneration == generation) focusMoveInProgress = false
                }
            }
        }
    }

    val retainFocusAfterItemChange = remember(focusIds) { focusedPosterIndex >= 0 }
    LaunchedEffect(focusIds, remoteNavigationActive, availabilityFocusPending) {
        if (remoteNavigationActive && !availabilityFocusPending && !collectionControlsOwnNavigation && initialTilesPositioned && retainFocusAfterItemChange && focusIds.isNotEmpty()) {
            withFrameNanos { }
            if (focusedPosterIndex < 0 && !focusMoveInProgress) {
                val target = restoredChannelIndex() ?: sectionGrid.tileIndex(gridState.firstVisibleItemIndex).coerceAtMost(displayedItems.lastIndex)
                moveFocusToIndex(target)
            }
        }
    }
    LaunchedEffect(remoteNavigationActive, initialTilesPositioned, state.loading) {
        if (remoteNavigationActive && !initialTilesPositioned) {
            // Keep the incoming screen's cursor out of the sidebar until its
            // first media row is ready. Back still bubbles to the catalog route.
            runCatching { gridFocusParking.requestFocus() }
        }
    }
    LaunchedEffect(remoteNavigationActive, gridOwnsFocus, initialTilesPositioned, focusIds.isNotEmpty(), availabilityFocusPending) {
        if (remoteNavigationActive && !availabilityFocusPending && !collectionControlsOwnNavigation && gridOwnsFocus && initialTilesPositioned && !focusMoveInProgress) {
            val targetIndex = restoredChannelIndex() ?: sectionGrid.tileIndex(gridState.firstVisibleItemIndex)
            moveFocusToIndex(targetIndex)
        }
    }

    LaunchedEffect(availabilityFocusPending, appliedAvailability, availabilityToken, availabilityWindowFocused) {
        if (availabilityFocusPending && availabilityWindowFocused && appliedAvailability == availabilityToken) {
            focusMoveJob?.cancel()
            focusedPosterIndex = -1
            gridOwnsFocus = false
            gridState.scrollToItem(0)
            withFrameNanos { }
            if (runCatching { availabilityFocus.requestFocus() }.getOrDefault(false)) {
                withFrameNanos { }
                availabilityFocusPending = false
            }
        }
    }

    TvCollectionInitialFocus(
        enabled = remoteNavigationActive && initialTilesPositioned,
        focusKey = "${category.type.name}:${category.id}:$visitId",
        hasItems = focusIds.isNotEmpty(),
        focusedIndex = { if (availabilityFocusPending || collectionControlsOwnNavigation) 0 else focusedPosterIndex },
        restoreIndex = {
            restoredChannelIndex() ?: sectionGrid.tileIndex(gridState.firstVisibleItemIndex).coerceAtMost((displayedItems.size - 1).coerceAtLeast(0))
        },
        moveFocus = moveFocusToIndex
    )

    PrefetchCatalogPage(
        scope = "${state.session?.profile?.cacheKey()}:${category.type}:${category.id}",
        ids = displayedItems.map { it.id },
        enabled = (hasLocalMore || (!pinnedOnly && trimmedChannelQuery.isEmpty() && state.catalogHasMore)) &&
            !state.loading && !state.categoryRefreshing && !state.categoryFindSearching,
        loading = state.catalogLoadingMore,
        grid = gridState,
        loadMore = loadMoreVisible
    )

    val appendPage = if (trimmedChannelQuery.isEmpty() || hasLocalMore) {
        rememberCollectionPagination(
            displayedItems.map { it.id }, state.catalogLoadingMore, gridState,
            itemFocusRequesters, loadMoreVisible, itemOffset = if (sectionGrid.sectioned) 2 else 0, focusKeys = focusIds
        )
    } else CollectionPagination(false) {}

    val collectionInset = if (isTv) 24.dp else if (shortWide) 12.dp else 18.dp
    val toolbarHeight = (32f + 16f * configuration.fontScale.coerceAtLeast(1f)).dp
    val canSubmitProgrammeSearch = isLiveTv && category.sourceCategoryIds.isEmpty()
    fun focusFirstChannel(): Boolean {
        if (focusIds.isEmpty()) return false
        collectionControlsOwnNavigation = false
        moveFocusToIndex(0)
        return true
    }
    fun focusChannelView(): Boolean {
        collectionControlsOwnNavigation = true
        return channelViewFocus.requestFocus()
    }
    fun selectChannelView(pinned: Boolean, requester: FocusRequester) {
        collectionControlsOwnNavigation = true
        if (remoteNavigationActive) requester.requestFocus()
        if (pinnedOnly == pinned) return
        focusMoveJob?.cancel()
        focusedPosterIndex = -1
        lastFocusedOccurrenceKey = null
        lastFocusedMediaId = null
        gridState.requestScrollToItem(0)
        pinnedOnly = pinned
    }
    val refreshCategory = {
        if (!state.loading && !state.catalogLoadingMore &&
            !state.categoryRefreshing && !state.categoryFindSearching) refresh()
    }
    val refreshIcon: @Composable () -> Unit = {
        if (state.categoryRefreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else Icon(Icons.Default.RestartAlt, if (wideLiveCollection) null else "Refresh category", Modifier.size(20.dp))
    }
    val availabilityControl: @Composable () -> Unit = {
        IptvAvailabilityControl(
            availability,
            Modifier.focusRequester(availabilityFocus)
                .then(when {
                    compactPhoneHeader -> Modifier.size(40.dp)
                    wideLiveCollection -> Modifier.height(toolbarHeight)
                    else -> Modifier
                })
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false
                    else when (event.key) {
                        Key.DirectionDown -> if (isLiveTv) focusChannelView() else channelSearchRequester.requestFocus()
                        Key.DirectionLeft -> wideLiveCollection && channelSearchRequester.requestFocus()
                        Key.DirectionRight -> when {
                            compactPhoneHeader -> channelSearchAction.requestFocus()
                            wideLiveCollection -> refreshFocus.requestFocus()
                            else -> false
                        }
                        else -> false
                    }
                },
            compact = wideLiveCollection,
            iconOnly = compactPhoneHeader
        ) {
            collectionControlsOwnNavigation = true
            availabilityFocusPending = true
        }
    }
    val searchLabel = if (isLiveTv) "Find channel or programme" else "Find a title in this collection"
    val collectionSearch: @Composable (Modifier) -> Unit = { fieldModifier ->
        OutlinedTextField(
            value = channelQuery,
            onValueChange = { value ->
                if (state.categoryFindSearching) cancelCategoryFind()
                channelQuery = value
            },
            modifier = fieldModifier.focusRequester(channelSearchRequester)
                .then(if (wideLiveCollection) Modifier.height(toolbarHeight)
                    .semantics { contentDescription = searchLabel } else Modifier)
                .onPreviewKeyEvent { event ->
                    if (!remoteNavigationActive || channelSearchEditing || event.type != KeyEventType.KeyDown) false
                    else when (event.key) {
                        Key.DirectionDown -> if (isLiveTv) focusChannelView() else focusFirstChannel()
                        Key.DirectionRight -> wideLiveCollection && availabilityFocus.requestFocus()
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            channelSearchEditing = true
                            true
                        }
                        else -> false
                    }
                }
                .then(if (!channelSearchEditing) {
                    Modifier.pointerInput(Unit) { detectTapGestures { channelSearchEditing = true } }
                } else Modifier),
            singleLine = true,
            readOnly = remoteNavigationActive && !channelSearchEditing,
            textStyle = if (wideLiveCollection) MaterialTheme.typography.bodySmall else LocalTextStyle.current,
            shape = RoundedCornerShape(if (wideLiveCollection) 10.dp else 14.dp),
            colors = collectionFieldColors(),
            label = if (wideLiveCollection || compactPhoneHeader) null else ({ Text(searchLabel) }),
            placeholder = if (wideLiveCollection || compactPhoneHeader) ({
                Text(searchLabel, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }) else null,
            leadingIcon = { Icon(if (isLiveTv) Icons.Default.ManageSearch else Icons.Default.Search, null, Modifier.size(if (wideLiveCollection) 18.dp else 24.dp)) },
            trailingIcon = if (channelQuery.isNotEmpty() && !compactPhoneHeader) {{
                IconButton(onClick = {
                    if (state.categoryFindSearching) cancelCategoryFind()
                    channelQuery = ""
                }) { Icon(Icons.Default.Close, "Clear channel search") }
            }} else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = false),
            keyboardActions = KeyboardActions(onSearch = {
                channelSearchEditing = false
                keyboard?.hide()
                if (canSubmitProgrammeSearch && trimmedChannelQuery.isNotEmpty()) findChannelsInCategory(trimmedChannelQuery)
            })
        )
    }
    Column(Modifier.fillMaxSize().collectionRemoteBack(backFromCollection)) {
        if (wideLiveCollection) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = collectionInset, vertical = if (shortWide) 3.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (shortWide) 6.dp else 10.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(category.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        style = if (shortWide) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                    Text("${visibleChannelCount} channels loaded", color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                }
                collectionSearch(Modifier.weight(1f))
                availabilityControl()
                NikTvSecondaryActionButton(
                    onClick = refreshCategory,
                    modifier = Modifier.size(toolbarHeight)
                        .focusRequester(refreshFocus)
                        .semantics { contentDescription = "Refresh category" }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false
                            else when (event.key) {
                                Key.DirectionDown -> focusChannelView()
                                Key.DirectionLeft -> availabilityFocus.requestFocus()
                                else -> false
                            }
                        },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(0.dp),
                    content = { refreshIcon() }
                )
            }
        } else if (compactPhoneHeader) {
            Column(Modifier.fillMaxWidth().padding(horizontal = collectionInset, vertical = 4.dp)) {
                Text(category.title, color = Color.White, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Live TV · ${visibleChannelCount} channels", color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                }
                Box(Modifier.size(40.dp)) { availabilityControl() }
                NikTvSecondaryActionButton(
                    onClick = { collectionControlsOwnNavigation = true; channelSearchExpanded = true; channelSearchEditing = true },
                    modifier = Modifier.size(40.dp).focusRequester(channelSearchAction)
                        .semantics { contentDescription = "Find channel or programme" }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                                Key.DirectionLeft -> availabilityFocus.requestFocus()
                                Key.DirectionRight -> refreshFocus.requestFocus()
                                Key.DirectionDown -> focusChannelView()
                                else -> false
                            }
                        },
                    shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(0.dp)
                ) { Icon(Icons.Default.ManageSearch, null, Modifier.size(20.dp),
                    tint = if (channelSearchExpanded || channelQuery.isNotBlank()) NikColors.primary else Color.White) }
                NikTvSecondaryActionButton(onClick = refreshCategory,
                    modifier = Modifier.size(40.dp).focusRequester(refreshFocus).semantics { contentDescription = "Refresh category" }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                                Key.DirectionLeft -> channelSearchAction.requestFocus()
                                Key.DirectionDown -> focusChannelView()
                                else -> false
                            }
                        },
                    shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(0.dp)) { refreshIcon() }
            }
            }
        } else {
            ModernCollectionHeader(
                title = category.title,
                subtitle = "IPTV · ${category.type.title} · ${state.items.size} loaded",
                close = close,
                trailingAction = { FilledTonalIconButton(onClick = refreshCategory) { refreshIcon() } },
                modifier = Modifier.padding(horizontal = collectionInset, vertical = 4.dp)
            )
        }

        if (canSearchCollection) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = collectionInset, vertical = if (shortWide) 2.dp else 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isLiveTv) {
                    val configure = com.nikhil.niktv.discovery.LocalConfigureProviderDiscovery.current
                    LiveChannelCollectionFilters(category, sources, profileKey, channelSubcategories.values.toSet(), sourceFilter,
                        select = { collectionControlsOwnNavigation = true; sourceFilter = it },
                        configureCategories = { configure(CatalogType.LIVE_TV) })
                } else if (sources.isNotEmpty()) CollectionSourceFilter(sources, sourceFilter) { sourceFilter = it }
                if (compactPhoneHeader && channelSearchExpanded) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        collectionSearch(Modifier.weight(1f).height(48.dp))
                        NikTvSecondaryActionButton(onClick = {
                            closeChannelSearch()
                            if (state.categoryFindSearching) cancelCategoryFind()
                            channelQuery = ""
                        }, modifier = Modifier.size(42.dp).semantics { contentDescription = "Close channel search" },
                            shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(0.dp)) {
                            Icon(Icons.Default.Close, null, Modifier.size(20.dp))
                        }
                    }
                } else if (!wideLiveCollection && !compactPhoneHeader) {
                    if (isLiveTv) availabilityControl()
                    collectionSearch(Modifier.fillMaxWidth())
                }
                if (isLiveTv) {
                    if (compactPhoneHeader) LiveChannelCardDesignSwitch(modernLiveCards) { LiveChannelCardStyle.set(context, it) }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Channels", style = MaterialTheme.typography.titleSmall, color = Color.White, modifier = Modifier.weight(1f))
                        if (!compactPhoneHeader) {
                            LiveChannelCardDesignSwitch(modernLiveCards) { LiveChannelCardStyle.set(context, it) }
                            Spacer(Modifier.width(10.dp))
                        }
                        if (pinnedChannelIds.size > 1) {
                            LiveChannelViewTab("Arrange pinned channels", false, Modifier, icon = Icons.Default.SwapVert) {
                                arrangingPins = true
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val tabKeys = Modifier.onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) false
                                else when (event.key) {
                                    Key.DirectionUp -> if (compactPhoneHeader) channelSearchAction.requestFocus() else channelSearchRequester.requestFocus()
                                    Key.DirectionDown -> focusFirstChannel()
                                    else -> false
                                }
                            }
                            LiveChannelViewTab("All", !pinnedOnly, tabKeys.focusRequester(allChannelsFocus)) {
                                selectChannelView(false, allChannelsFocus)
                            }
                            LiveChannelViewTab("Pinned", pinnedOnly, tabKeys.focusRequester(pinnedChannelsFocus)) {
                                selectChannelView(true, pinnedChannelsFocus)
                            }
                        }
                    }
                }
                if (isLiveTv && availability.filter != IptvAvailabilityFilter.ALL) Text(
                    "${matchingItems.distinctBy { it.id }.size} matching loaded channels",
                    color = Color.White.copy(alpha = .68f), style = MaterialTheme.typography.bodySmall)
                if (trimmedChannelQuery.isNotEmpty()) {
                    val matchCount = if (isLiveTv && !pinnedOnly) matchingItems.size - pinnedShortcutCount else matchingItems.size
                    val searchIsCurrent = state.categoryFindQuery.equals(trimmedChannelQuery, ignoreCase = true)
                    val status = when {
                        !isLiveTv -> "$matchCount titles found · This collection only"
                        category.sourceCategoryIds.isNotEmpty() -> "$matchCount channels found · Titles and cached programmes"
                        state.categoryFindSearching && searchIsCurrent && state.categoryFindCheckingGuides ->
                            "Checking programme guides ${state.categoryFindGuideChecked} of ${state.categoryFindGuideTotal} · $matchCount found"
                        state.categoryFindSearching && searchIsCurrent ->
                            "Checking page ${state.categoryFindPage}" +
                                (state.categoryFindTotalPages?.let { " of $it" } ?: "") +
                                " · $matchCount found"
                        searchIsCurrent && state.categoryFindMessage != null ->
                            "${state.categoryFindMessage} · $matchCount found"
                        else -> "$matchCount in loaded channels and current programmes · This category only"
                    }
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = .68f)
                    )
                    if (state.categoryFindSearching && searchIsCurrent) {
                        val total = if (state.categoryFindCheckingGuides) state.categoryFindGuideTotal
                            else state.categoryFindTotalPages ?: 0
                        if (total > 0) {
                            LinearProgressIndicator(
                                progress = { ((if (state.categoryFindCheckingGuides) state.categoryFindGuideChecked
                                    else state.categoryFindPage).toFloat() / total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(3.dp)
                            )
                        }
                    }
                    if (state.categoryFindSearching && searchIsCurrent) {
                        Button(
                            onClick = cancelCategoryFind,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF282B34), contentColor = Color.White
                            )
                        ) { Text("Stop search") }
                    } else if (isLiveTv && category.sourceCategoryIds.isEmpty() && !state.loading && !state.catalogLoadingMore) {
                        Button(
                            onClick = { findChannelsInCategory(trimmedChannelQuery) },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF282B34), contentColor = Color.White
                            )
                        ) {
                            Text("Search channels & programmes")
                        }
                    }
                }
            }
        }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .focusRequester(gridFocusParking)
            .onFocusChanged { focusState ->
                gridOwnsFocus = focusState.isFocused
                // The rail can enter the focusable parking container directly.
                // Parking is only an intermediate stop during lazy-row moves;
                // an ordinary entry must hand focus to an actual media tile.
                if (remoteNavigationActive && !availabilityFocusPending && !collectionControlsOwnNavigation && initialTilesPositioned && focusState.isFocused && !focusMoveInProgress) {
                    val targetIndex = restoredChannelIndex() ?: sectionGrid.tileIndex(gridState.firstVisibleItemIndex)
                    moveFocusToIndex(targetIndex.coerceIn(0, (focusIds.size - 1).coerceAtLeast(0)))
                }
            }
            .onPreviewKeyEvent { event ->
                isLiveTv && remoteNavigationActive && event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionUp && focusedPosterIndex >= 0 && sectionGrid.vertical(focusedPosterIndex, false) < 0 && focusChannelView()
            }
            .modernGridVerticalFocus(
                enabled = remoteNavigationActive,
                index = { focusedPosterIndex },
                columns = columns,
                itemCount = focusIds.size,
                moveFocus = moveFocusToIndex,
                sectionGrid = sectionGrid
            )
            .focusable(remoteNavigationActive),
        contentPadding = PaddingValues(
            start = collectionInset,
            end = collectionInset,
            top = if (isLiveTv) 8.dp else 16.dp,
            bottom = (if (isLiveTv) 16.dp else 54.dp) +
                if (isPhone) com.nikhil.niktv.discovery.LocalPhoneBottomChromeHeight.current else 0.dp
        ),
        verticalArrangement = Arrangement.spacedBy(
            if (isLiveTv) { if (isTv) 8.dp else 6.dp } else if (isTv) 28.dp else 16.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(
            if (isLiveTv && isTv) 12.dp else if (isTv) 20.dp else 12.dp
        )
    ) {
        val sections = if (pinnedShortcutCount > 0) listOf(
            Triple("Pinned", 0, displayedOccurrences.take(pinnedShortcutCount)),
            Triple("All channels", pinnedShortcutCount, displayedOccurrences.drop(pinnedShortcutCount))
        ) else listOf(Triple("", 0, displayedOccurrences))
        for ((heading, startIndex, tiles) in sections) {
        if (heading.isNotEmpty()) item("channel-section-$heading", span = fullSpan) {
            Text(heading, color = Color.White, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(vertical = 6.dp))
        }
        gridItemsIndexed(
            items = tiles,
            key = { _, occurrence ->
                "modern-iptv-${category.type.name}-${occurrence.key}"
            }
        ) { sectionIndex, occurrence ->
            val index = startIndex + sectionIndex
            val media = occurrence.media
            var pinFeedback by remember(occurrence.key) { mutableStateOf<String?>(null) }
            LaunchedEffect(pinFeedback) {
                if (pinFeedback != null) { delay(1_600); pinFeedback = null }
            }
            val tileModifier = Modifier
                .animateItem(
                    fadeInSpec = tween(160),
                    placementSpec = null,
                    fadeOutSpec = null
                )
                .onFocusChanged {
                    if (it.hasFocus) {
                        focusedPosterIndex = index
                        lastFocusedMediaId = media.id
                        lastFocusedOccurrenceKey = occurrence.key
                    } else if (focusedPosterIndex == index && !focusMoveInProgress) {
                        focusedPosterIndex = -1
                    }
                }
                .focusRequester(
                    remember(itemFocusRequesters, focusIds[index]) {
                        itemFocusRequesters.getOrPut(focusIds[index]) { FocusRequester() }
                    }
                )

            val favorite = state.favorites.any {
                it.kind == kind && it.media.id == media.id
            }
            val favoriteAction = {
                toggleFavorite(
                    FavoriteItem(
                        kind = kind,
                        media = media,
                        categoryTitle = category.title
                    )
                )
            }
            if (isLiveTv) {
                ModernLiveChannelTile(
                    item = media,
                    availabilityProfile = profileKey,
                    onAvailabilityChanged = {
                        if (availability.filter != IptvAvailabilityFilter.ALL) {
                            collectionControlsOwnNavigation = true
                            availabilityFocusPending = true
                        }
                    },
                    onRefreshProgramme = { refreshLiveProgramme(media) },
                    categoryTitle = sourceCategoriesById[media.portalCategoryId]?.title ?: category.title,
                    subcategory = channelSubcategories[media.id],
                    xtream = state.session?.profile?.portalType == PortalType.XTREAM,
                    guideNow = guideClock.value,
                    programmeLoading = media.id == state.manualLiveGuideLoadingId &&
                        media.id in state.liveGuideLoadingIds,
                    programmeWaitingUntil = state.liveGuideWaitingUntilById[media.id]
                        ?.takeIf { media.id == state.manualLiveGuideLoadingId },
                    programmeStatusNow = guideWaitClock.value,
                    showQualityBadge = showQualityBadge,
                    isFavorite = favorite,
                    onFavorite = favoriteAction,
                    isPinned = media.id in pinnedChannelIds,
                    pinFeedback = pinFeedback,
                    onTogglePin = {
                        if (pinnedOnly && remoteNavigationActive) {
                            // The unpinned tile will leave this view. Move focus to a surviving control first.
                            focusChannelView()
                        } else {
                            lastFocusedOccurrenceKey = occurrence.key
                            lastFocusedMediaId = media.id
                            pinFeedback = if (media.id in pinnedChannelIds) "Pin removed" else "Channel pinned"
                        }
                        IptvPinPreferences.toggleChannel(
                            context, profileKey, category.id, media.id
                        )
                    },
                    onClick = {
                        focusedPosterIndex = index
                        if (playInContext != null) playInContext(media, providerPlayerQueue(matchingItems),
                            com.nikhil.niktv.model.PlaybackQueueFilter(trimmedChannelQuery, filteredSourceIds,
                                pinnedIds = if (pinnedOnly) emptyList() else pinnedChannelIds,
                                selectedOrdinal = displayedItems.take(index).count { it.id == media.id },
                                contextId = category.id,
                                fixedIds = when {
                                    pinnedOnly -> matchingItems.mapTo(mutableSetOf()) { it.id }
                                    availability.filter == IptvAvailabilityFilter.FLAGGED_ONLY -> availability.flags.keys
                                    else -> null
                                },
                                excludedIds = if (availability.filter == IptvAvailabilityFilter.HIDE_FLAGGED) availability.flags.keys else emptySet()))
                        else openItem(media)
                    },
                    modifier = tileModifier,
                    isTv = isTv,
                    compact = wideLiveCollection
                )
            } else ModernCollectionPoster(
                item = media,
                offlineDownload = state.offlineDownloads.firstOrNull { download ->
                    download.catalogType == category.type && download.media.id == media.id
                },
                offlineRevision = state.offlineDownloadRevision,
                modifier = tileModifier,
                subtitle = media.description.orEmpty(),
                trailerSeries = category.type == CatalogType.SERIES,
                onClick = {
                    if (playInContext != null) playInContext(media, providerPlayerQueue(matchingItems),
                            com.nikhil.niktv.model.PlaybackQueueFilter(trimmedChannelQuery, filteredSourceIds,
                                pinnedIds = if (trimmedChannelQuery.isBlank()) null else emptyList(),
                                selectedOrdinal = displayedItems.take(index).count { it.id == media.id },
                                contextId = category.id))
                        else openItem(media)
                },
                isFavorite = favorite,
                onFavorite = favoriteAction,
                onRequestDescriptionMetadata = {
                    focusScope.launch {
                        enrichFocusedMetadata(media, category.type)
                    }
                },
                isTv = isTv
            )
        }

        }
        if (state.loading && state.items.isEmpty()) {
            item("iptv-loading", span = fullSpan) {
                ModernCollectionLoading(
                    "Loading ${category.title}…"
                )
            }
        }

        val moreProviderChannels = state.catalogHasMore &&
            (!pinnedOnly || pinnedChannelIds.any { id -> state.items.none { it.id == id } })
        if (initialTilesPositioned && collectionProjectionReady && !(state.loading && state.items.isEmpty()) &&
            (trimmedChannelQuery.isEmpty() || hasLocalMore) &&
            (hasLocalMore || moreProviderChannels || state.catalogLoadingMore || appendPage.pending)) {
            item("iptv-load-more", span = fullSpan) {
                ModernLoadMoreButton(
                    label = "Load more",
                    loading = state.catalogLoadingMore || appendPage.pending,
                    onClick = appendPage.load
                )
            }
        }

        if (collectionProjectionReady && displayedItems.isEmpty() && !state.loading &&
            (trimmedChannelQuery.isEmpty() ||
                (!state.categoryFindSearching && !state.catalogHasMore))) {
            item("iptv-empty", span = fullSpan) {
                if (trimmedChannelQuery.isNotEmpty()) {
                    Text(
                        if (isLiveTv) "No matches in the channels checked." else "No matching titles in this collection.",
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = .68f)
                    )
                } else ModernEmptyCollection(when {
                    pinnedOnly && pinnedChannelIds.isEmpty() -> "No pinned channels in this category."
                    isLiveTv && availability.filter != IptvAvailabilityFilter.ALL ->
                        "No loaded channels match this availability filter."
                    pinnedOnly -> "No pinned channels in the loaded results."
                    else -> "Nothing to show in this provider category."
                })
            }
        }
    }
    }
}

@Composable
internal fun LiveChannelCardDesignSwitch(checked: Boolean, modifier: Modifier = Modifier, onCheckedChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    Surface(modifier.height(36.dp).onFocusChanged { focused = it.isFocused }.clip(shape)
        .toggleable(checked, interactionSource = interaction, indication = null,
            role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onCheckedChange),
        shape = shape, color = Color(0xFF181C24),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF35383F))) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Modern cards", color = Color.White, style = MaterialTheme.typography.labelLarge)
            Box(Modifier.size(28.dp, 16.dp).background(if (checked) ModernBrandAccent else Color(0xFF505660), RoundedCornerShape(8.dp))) {
                Box(Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 2.dp)
                    .size(12.dp).background(Color.White, CircleShape))
            }
        }
    }
}

@Composable
internal fun LiveChannelViewTab(label: String, active: Boolean, modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier.height(36.dp).semantics { selected = active }
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = shape,
        color = if (active || pressed) Color(0xFF303949) else Color.Transparent,
        border = if (focused) BorderStroke(2.dp, Color(0xFFE7E9EF)) else null
    ) {
        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, label, Modifier.size(18.dp), tint = Color.White)
            else Text(label, color = if (active) Color.White else SettingsMuted, style = MaterialTheme.typography.labelLarge)
        }
    }
}

internal fun modernPosterColumns(
    configuration: Configuration,
    isTv: Boolean
): Int = when {
    // TV's 960dp viewport used to force six narrow posters while retaining tablet-size text.
    // Use the same width breakpoints as tablets to preserve the artwork-to-caption proportions.
    configuration.screenWidthDp >= 1400 -> 6
    configuration.screenWidthDp >= 1100 -> 5
    configuration.screenWidthDp >= 760 -> 4
    configuration.screenWidthDp >= 430 -> 3
    else -> 2
}

internal fun modernCollectionPosterColumns(
    configuration: Configuration,
    isTv: Boolean
): Int = when {
    configuration.usesPhoneLayout(isTv) -> com.nikhil.niktv.discovery.discoveryCollectionColumns(
        configuration.screenWidthDp.toFloat(), com.nikhil.niktv.discovery.phoneDiscoveryPosterWidth(configuration.screenWidthDp))
    !isTv -> modernPosterColumns(configuration, false)
    configuration.screenWidthDp >= 1400 -> 7
    configuration.screenWidthDp >= 1100 -> 6
    configuration.screenWidthDp >= 760 -> 5
    else -> 4
}

@Composable
private fun ModernCollectionHeader(
    title: String,
    subtitle: String,
    close: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isPhone = LocalConfiguration.current.smallestScreenWidthDp < 600
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalIconButton(onClick = close) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = if (isPhone) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                    fontWeight = if (isPhone) FontWeight.Bold else FontWeight.Black,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFAFAFAF)
                )
            }
            trailingAction?.invoke()
        }
        action?.invoke()
    }
}

@Composable
internal fun FullDescriptionDialog(
    title: String,
    description: String,
    cast: List<String> = emptyList(),
    dismiss: () -> Unit
) {
    val scrollState = rememberScrollState()
    val scrollFocusRequester = remember { FocusRequester() }
    val closeFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(title) {
        withFrameNanos { }
        runCatching { closeFocusRequester.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (cast.isNotEmpty()) {
                    Text(
                        "Cast · ${cast.take(6).joinToString(", ")}",
                        color = Color(0xFFADB3BF),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(scrollState)
                    .focusRequester(scrollFocusRequester)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val step = 150
                        when (event.key) {
                            Key.DirectionDown -> {
                                if (scrollState.value >= scrollState.maxValue) false
                                else {
                                    scope.launch {
                                        scrollState.animateScrollTo(
                                            (scrollState.value + step).coerceAtMost(scrollState.maxValue)
                                        )
                                    }
                                    true
                                }
                            }
                            Key.DirectionUp -> {
                                if (scrollState.value <= 0) false
                                else {
                                    scope.launch {
                                        scrollState.animateScrollTo(
                                            (scrollState.value - step).coerceAtLeast(0)
                                        )
                                    }
                                    true
                                }
                            }
                            else -> false
                        }
                    }
            ) {
                Text(
                    description,
                    color = Color(0xFFD5D7DC),
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 24.sp
                )
            }
        },
        confirmButton = {
            NikTvSecondaryActionButton(
                onClick = dismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(closeFocusRequester)
            ) {
                Text("Close")
            }
        },
        containerColor = Color(0xFF17191F),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFD5D7DC)
    )
}

@Composable
internal fun ModernLiveChannelTile(
    item: MediaItem,
    onRefreshProgramme: () -> Unit,
    xtream: Boolean = false,
    categoryTitle: String,
    guideNow: Long,
    programmeLoading: Boolean,
    programmeWaitingUntil: Long?,
    programmeStatusNow: Long,
    showQualityBadge: Boolean,
    isFavorite: Boolean,
    onFavorite: () -> Unit,
    isPinned: Boolean,
    onTogglePin: (() -> Unit)?,
    onClick: () -> Unit,
    onClear: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isTv: Boolean,
    compact: Boolean = false,
    onFocusChange: (Boolean) -> Unit = {},
    onMenuVisibilityChange: (Boolean) -> Unit = {},
    availabilityProfile: String = "",
    onAvailabilityChanged: () -> Unit = {},
    pinFeedback: String? = null,
    modernCards: Boolean = rememberModernLiveChannelCards(),
    subcategory: LiveChannelSubcategory? = null
) {
    val availability = rememberIptvAvailability(availabilityProfile)
    val availabilityFlag = availability.flags[item.id]
    val returningTile = rememberReturningTile(onClick)

    var focused by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val isPhone = configuration.usesPhoneLayout(isTv)
    val shortWide = configuration.usesShortWideLayout(isTv)
    val shape = RoundedCornerShape(if (compact) 12.dp else if (isPhone) 14.dp else 16.dp)
    val titleStyle = if (!isPhone) modernTvTileTitleStyle().copy(fontSize = 11.sp, lineHeight = 13.sp)
        else MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 14.sp)
    val metadataStyle = if (!isPhone) modernTvTileSubtitleStyle().copy(fontSize = 9.sp, lineHeight = 11.sp)
        else MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val interactionSource = remember { MutableInteractionSource() }
    val palette = remember(item.id, item.title) {
        destinationPalette("live:${item.id}:${item.title}")
    }
    val pressed by interactionSource.collectIsPressedAsState()
    val tileScale = animateFloatAsState(
        targetValue = if (pressed) .98f else 1f,
        animationSpec = if (isTv) tween(160, easing = FastOutSlowInEasing) else
            spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium),
        label = "liveTileInteraction"
    )
    val programme = item.currentLiveProgramme(maxOf(guideNow, System.currentTimeMillis()))
    val presentation = remember(item.title, categoryTitle, xtream) {
        liveTvTilePresentation(item.title, categoryTitle, xtream)
    }
    val quality = presentation.quality
    val channelName = presentation.title
    val channelSubcategory = remember(item.title, categoryTitle, subcategory) {
        subcategory ?: LiveChannelSubcategories.classify(item, Category("source", categoryTitle, CatalogType.LIVE_TV))
    }
    val subcategoryLabel = when (channelSubcategory) {
        LiveChannelSubcategory.ENTERTAINMENT -> "Series / TV"
        LiveChannelSubcategory.DOCUMENTARIES -> "Discovery"
        LiveChannelSubcategory.KIDS -> "Cartoons"
        LiveChannelSubcategory.CRICKET -> "Cricket"
        LiveChannelSubcategory.SPORTS -> "Sports"
        else -> channelSubcategory.label
    }
    val detail = item.description?.trim()?.takeIf { description ->
        description.isNotBlank() &&
            !description.equals(categoryTitle.trim(), ignoreCase = true) &&
            !description.equals(item.title.trim(), ignoreCase = true)
    }
    val scheduleText = remember(programme?.startTimeMillis, programme?.endTimeMillis) {
        liveTileScheduleText(programme?.startTimeMillis, programme?.endTimeMillis)
    }
    val programmeProgress = remember(programme?.startTimeMillis, programme?.endTimeMillis, guideNow) {
        val start = programme?.startTimeMillis
        val end = programme?.endTimeMillis
        if (start != null && end != null && end > start) {
            ((guideNow - start).toFloat() / (end - start))
                .coerceIn(0f, 1f)
        } else null
    }
    val currentProgrammeTitle = programme?.title?.let(::liveProgrammeDisplayTitle)?.takeIf {
        !isMissingLiveProgrammeTitle(it) && !it.equals(item.title.trim(), ignoreCase = true)
    }
    val providerWaitSeconds = programmeWaitingUntil?.let { until ->
        ((until - programmeStatusNow + 999L) / 1_000L).coerceAtLeast(1L)
    }

    Box(
            modifier = modifier.then(returningTile.modifier)
                .fillMaxWidth()
                .then(
                    // Programme delivery must never change row geometry or its
                    // scroll/focus anchor. Reserve room before guide data arrives.
                    Modifier.height(((if (!modernCards) when {
                        compact && shortWide -> 76f
                        compact && !isPhone -> 80f
                        compact -> 92f
                        isPhone -> 100f
                        else -> 98f
                    } else when {
                        compact && shortWide -> 68f
                        compact && !isPhone -> 68f
                        isPhone -> 72f
                        else -> 68f
                    }) * configuration.fontScale.coerceAtLeast(1f)).dp)
                )
                .onFocusChanged {
                    focused = it.isFocused
                    onFocusChange(it.isFocused)
                }
                .remoteCombinedClickable(
                    interactionSource = interactionSource,
                    showIndication = false,
                    onClick = returningTile.open,
                    onLongClick = {
                        menuOpen = true
                        onMenuVisibilityChange(true)
                    }
                ),
        propagateMinConstraints = true
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth()
                .graphicsLayer { scaleX = tileScale.value; scaleY = tileScale.value }
                .clip(shape),
            shape = shape,
            color = Color.Transparent,
            border = BorderStroke(
                if (focused || menuOpen) if (isTv) 3.dp else 2.dp else 1.dp,
                if (focused || menuOpen) Color.White else if (availabilityFlag != null) IptvAvailabilityAmber else Color(0xFF35383F)
            )
        ) {
            Box(
                Modifier.fillMaxWidth().background(
                    Brush.horizontalGradient(
                        if (modernCards) {
                            listOf(Color(0xFF1A1D24), Color(0xFF12151B))
                        } else if (currentProgrammeTitle == null) {
                            listOf(palette.first.copy(alpha = .42f), Color(0xFF24282F), Color(0xFF171A20))
                        } else {
                            listOf(palette.first.copy(alpha = .35f), Color(0xFF202228), Color(0xFF16181D))
                        }
                    )
                )
            ) {
                if (!modernCards) Canvas(Modifier.matchParentSize()) {
                    val center = Offset(size.width * .94f, size.height * .50f)
                    drawCircle(palette.first.copy(alpha = .25f),
                        radius = size.height * .68f, center = center)
                    val accent = Color.White.copy(alpha = .09f)
                    drawCircle(accent, radius = size.height * .57f, center = center,
                        style = Stroke(width = 1.dp.toPx()))
                    drawCircle(accent, radius = size.height * .84f, center = center,
                        style = Stroke(width = 1.dp.toPx()))
                }
                if (modernCards) {
                val badges: @Composable () -> Unit = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.animation.AnimatedVisibility(pinFeedback != null,
                            enter = androidx.compose.animation.fadeIn(tween(160)),
                            exit = androidx.compose.animation.fadeOut(tween(180))) {
                            Icon(Icons.Default.Check, pinFeedback, Modifier.size(12.dp), tint = ModernBrandAccent)
                        }
                        Surface(color = Color.White.copy(alpha = .08f), shape = RoundedCornerShape(5.dp)) {
                            Text(subcategoryLabel, Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                color = Color(0xFFB9BDD0), style = metadataStyle, maxLines = 1)
                        }
                        quality?.takeIf { showQualityBadge || xtream }?.let {
                            Surface(color = Color.White.copy(alpha = .10f), shape = RoundedCornerShape(5.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = .22f))) {
                                Text(it, Modifier.padding(horizontal = if (isPhone) 6.dp else 4.dp, vertical = 1.dp),
                                    color = Color.White.copy(alpha = .85f), style = metadataStyle)
                            }
                        }
                        if (availabilityFlag != null) Icon(Icons.Default.Flag, availabilityFlag.label,
                            Modifier.size(12.dp), tint = IptvAvailabilityAmber)
                        if (isPinned) Icon(Icons.Default.PushPin, "Pinned channel", Modifier.size(12.dp), tint = ModernBrandAccent)
                    }
                }
                Column(Modifier.fillMaxSize().padding(
                    start = if (compact) 10.dp else 12.dp,
                    end = if (compact) 10.dp else 12.dp,
                    top = 4.dp,
                    // Reserve a small, fixed gap above the inset progress track.
                    bottom = if (currentProgrammeTitle != null) 10.dp else 4.dp),
                    verticalArrangement = if (currentProgrammeTitle != null) Arrangement.spacedBy(2.dp) else Arrangement.Center) {
                    if (currentProgrammeTitle != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(channelName, Modifier.weight(1f), color = Color.White.copy(alpha = .68f),
                                style = metadataStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            badges()
                        }
                        // Quality/pin indicators occupy only the channel header;
                        // the programme can wrap across the entire card width.
                        Text(currentProgrammeTitle, color = Color.White, style = titleStyle,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        // Keep the schedule next to its progress track, regardless
                        // of whether the programme occupies one or two lines.
                        Spacer(Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(5.dp).background(ModernBrandAccent, CircleShape))
                            Text(scheduleText ?: "Live", color = Color.White.copy(alpha = .72f),
                                style = metadataStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                presentation.context?.takeUnless { compact }?.let {
                                    Text(it, color = Color(0xFFB9BDD0), style = metadataStyle,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(channelName, color = Color.White, style = titleStyle,
                                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (programmeLoading) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp,
                                            color = Color.White.copy(alpha = .72f))
                                        Text(providerWaitSeconds?.let { "Waiting for provider · ${it}s" } ?: "Loading programme…",
                                            color = Color.White.copy(alpha = .68f), style = metadataStyle,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                } else detail?.let {
                                    Text(it, color = Color.White.copy(alpha = .68f), style = metadataStyle,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Box(Modifier.align(Alignment.Top)) { badges() }
                        }
                    }
                }
                } else {
                Row(
                    Modifier.fillMaxSize()
                        .align(Alignment.Center).padding(
                        start = if (compact) 10.dp else 12.dp,
                        end = if (compact) 10.dp else 12.dp,
                        top = 6.dp,
                        // Keep the track's space even while EPG is missing.
                        bottom = if (isPhone) 18.dp else 14.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        presentation.context?.takeUnless { compact || currentProgrammeTitle != null }?.let {
                            Text(
                                it,
                                color = Color(0xFFB9BDD0),
                                style = if (isTv) modernTvTileSubtitleStyle() else MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (currentProgrammeTitle != null) {
                            Text(
                                "$channelName � $subcategoryLabel",
                                color = Color.White.copy(alpha = .68f),
                                style = if (isTv) modernTvTileSubtitleStyle() else MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                currentProgrammeTitle,
                                color = Color.White,
                                style = when {
                                    isTv -> modernTvTileTitleStyle()
                                    else -> MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 16.sp)
                                },
                                fontWeight = FontWeight.SemiBold,
                                maxLines = if (compact) 1 else 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(6.dp).background(ModernBrandAccent, CircleShape))
                                Text(
                                    scheduleText?.let { "ON NOW  ·  $it" } ?: "ON NOW",
                                    color = Color.White.copy(alpha = .72f),
                                    style = if (isTv) modernTvTileSubtitleStyle() else MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.width(3.dp).height(28.dp)
                                    .background(palette.first, RoundedCornerShape(2.dp)))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        channelName,
                                        color = Color.White,
                                        style = when {
                                            isTv -> modernTvTileTitleStyle()
                                            else -> MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 16.sp)
                                        },
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (programmeLoading) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.5.dp,
                                                color = Color.White.copy(alpha = .72f)
                                            )
                                            Text(
                                                providerWaitSeconds?.let { "Waiting for provider · ${it}s" }
                                                    ?: "Loading programme…",
                                                color = Color.White.copy(alpha = .68f),
                                                style = if (isTv) modernTvTileSubtitleStyle() else MaterialTheme.typography.bodySmall,
                                                maxLines = 1
                                            )
                                        }
                                    } else detail?.let {
                                        Text(it, color = Color.White.copy(alpha = .68f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.animation.AnimatedVisibility(pinFeedback != null,
                            enter = androidx.compose.animation.fadeIn(tween(160)),
                            exit = androidx.compose.animation.fadeOut(tween(180))) {
                            Surface(color = ModernBrandAccent.copy(alpha = .20f), shape = RoundedCornerShape(6.dp)) {
                                Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = Color.White)
                                    Text(pinFeedback.orEmpty(), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                        quality?.takeIf { showQualityBadge || xtream }?.let {
                            Surface(
                                color = Color.White.copy(alpha = .10f),
                                shape = RoundedCornerShape(5.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = .22f))
                            ) {
                                Text(it, Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    color = Color.White.copy(alpha = .85f),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (availabilityFlag != null) {
                            Icon(Icons.Default.Flag, availabilityFlag.label, Modifier.size(14.dp), tint = IptvAvailabilityAmber)
                        }
                        if (isPinned) {
                            Icon(Icons.Default.PushPin, "Pinned channel", Modifier.size(16.dp),
                                tint = ModernBrandAccent)
                        }
                        }

                    }
                }
                }
                programmeProgress?.takeIf { currentProgrammeTitle != null }?.let { progress ->
                    Canvas(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = if (modernCards) 10.dp else 12.dp, end = if (modernCards) 10.dp else 12.dp,
                                bottom = if (modernCards) 4.dp else 6.dp)
                            .height(if (modernCards) 3.dp else 4.dp)
                    ) {
                        val radius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
                        drawRoundRect(Color.White.copy(alpha = .28f), cornerRadius = radius)
                        drawRoundRect(ModernBrandAccent,
                            size = androidx.compose.ui.geometry.Size(size.width * progress, size.height),
                            cornerRadius = radius)
                    }
                }
            }
        }
        ModernTileActionsMenu(
            expanded = menuOpen,
            isFavorite = isFavorite,
            dismiss = {
                menuOpen = false
                onMenuVisibilityChange(false)
            },
            toggleFavorite = onFavorite,
            clear = onClear,
            isPinned = isPinned,
            togglePin = onTogglePin,
            refreshProgramme = onRefreshProgramme,
            recommendationItem = item,
            recommendationType = CatalogType.LIVE_TV,
            availabilityFlag = availabilityFlag,
            toggleAvailability = if (availabilityProfile.isBlank()) null else ({ availability.toggle(item.id); onAvailabilityChanged() })
        )
    }
}

@Composable
private fun ModernCollectionPoster(
    item: MediaItem,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iptvResultCount: Int? = null,
    refreshIptvMatches: (() -> Unit)? = null,
    offlineDownload: OfflineMediaDownload? = null,
    offlineRevision: Long = 0L,
    isFavorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    onRequestDescriptionMetadata: (() -> Unit)? = null,
    compactLandscape: Boolean = false,
    trailerSeries: Boolean = false,
    isTv: Boolean
) {
    val returningTile = rememberReturningTile(onClick)

    var focused by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var descriptionDialogOpen by remember(item.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val offlineInfo = observedOfflineDownloadInfo(offlineDownload)
    val downloadActive = offlineInfo?.status in setOf(
        OfflineDownloadStatus.QUEUED,
        OfflineDownloadStatus.DOWNLOADING,
        OfflineDownloadStatus.PAUSED
    )
    val configuration = LocalConfiguration.current
    val isTablet = !isTv && !configuration.usesPhoneLayout(isTv)
    val remoteNavigationActive = context.usesRemoteNavigation(configuration) ||
        LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focusProgress = animateFloatAsState(
        targetValue = if (focused || menuOpen) 1f else 0f,
        animationSpec = tween(durationMillis = 170),
        label = "modernPosterProfileFocus"
    )
    val pressProgress by animateFloatAsState(
        targetValue = if (!remoteNavigationActive && pressed) 1f else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "modernPosterTouchPress"
    )
    val visualProgress =
        if (remoteNavigationActive) 0f else pressProgress
    val remoteFocusScale = animateFloatAsState(
        targetValue = if (remoteNavigationActive && (focused || menuOpen)) 1.06f else 1f,
        animationSpec = tween(durationMillis = 170),
        label = "modernCollectionRemoteFocusScale"
    )
    val focusEnvelopeScale = if (remoteNavigationActive) 1.06f else 1f
    val scale =
        1f + (
            when {
                isTv -> 0f
                isTablet -> 0.035f
                else -> 0.025f
            } * visualProgress
        )
    val shape = RoundedCornerShape(11.dp)
    val borderColor = lerp(
        Color(0xFF30343B),
        when {
            remoteNavigationActive -> Color(0xFFF2F3F5)
            focused -> Color(0xFFBFC3CA)
            else -> Color(0xFF555A63)
        },
        visualProgress
    )

    // Popup anchors must overlay the poster. A spaced Column adds a gap when
    // DropdownMenu emits its zero-height anchor and pushes every later row.
    Box(
        modifier.then(returningTile.modifier)
            .fillMaxWidth()
            .zIndex(if (remoteNavigationActive) { if (focused || menuOpen) 2f else 0f } else visualProgress)
    ) {
        /*
         * SINGLE_ACTIVATION_SURFACE_V26
         *
         * The fixed outer box owns click and focus semantics. Only its inner
         * visual surface scales, so focus and popup placement never chase
         * the animated card bounds.
         */
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (compactLandscape) 4f / 3f else 2f / 3f)
                .onFocusChanged { focused = it.isFocused }
                .remoteCombinedClickable(
                    interactionSource = interactionSource,
                    showIndication = false,
                    onClick = returningTile.open,
                    onLongClick = if (onFavorite != null) {
                        {
                            onRequestDescriptionMetadata?.invoke()
                            menuOpen = true
                        }
                    } else null
                ),
            contentAlignment = Alignment.Center
        ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(1f / focusEnvelopeScale)
                .graphicsLayer {
                    scaleX = remoteFocusScale.value
                    scaleY = scaleX
                }
                .tileFocusOutline(remoteNavigationActive, focusProgress, shape,
                    Color(0xFF30343B), if (isTv) 3.dp else 2.dp)
                .touchTileShadow(isTv = isTv,
                    elevation =
                        (
                            when {
                                isTv -> 0f
                                isTablet -> 10f
                                else -> 6f
                            } * visualProgress
                        ).dp,
                    shape = shape,
                    clip = false,
                    ambientColor =
                        if (isTv) Color(0x88000000)
                        else Color(0x55000000),
                    spotColor =
                        if (isTv) Color(0x66E50914)
                        else Color(0x22E50914)
                ),
            shape = shape,
            color = Color(0xFF202020),
            border = if (remoteNavigationActive) null else BorderStroke(
                when {
                    remoteNavigationActive && (focused || menuOpen) -> if (isTv) 3.dp else 2.dp
                    else -> 1.dp
                },
                borderColor
            )
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    // The fixed activation box owns gestures, but press feedback
                    // belongs inside the poster's rounded visual boundary.
                    .clip(shape)
                    .then(if (remoteNavigationActive) Modifier else
                        Modifier.indication(interactionSource, LocalIndication.current))
                    // Animate only the visual artwork. The Surface above owns
                    // focus and must keep fixed bounds so lazy-grid scrolling
                    // does not chase every animation frame.
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .background(Color(0xFF222222))
            ) {
                ModernPosterImage(
                    item = item,
                    context = context,
                    modifier = Modifier.fillMaxSize()
                )

                if (iptvResultCount != null && iptvResultCount > 0) {
                    Surface(
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xE521563A)
                    ) {
                        Text(
                            iptvResultCount.toString(),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.58f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.94f)
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 9.dp, end = 9.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        providerDisplayTitle(item.title, if (trailerSeries) CatalogType.SERIES else CatalogType.MOVIES),
                        color = Color.White,
                        style = when {
                            isTv -> modernTvTileTitleStyle(shadowed = true)
                            isTablet -> MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                lineHeight = 14.sp
                            )
                            else -> MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.sp,
                                lineHeight = 13.sp
                            )
                        },
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            color = Color.White.copy(alpha = 0.76f),
                            style = when {
                                isTv -> modernTvTileSubtitleStyle(shadowed = true)
                                else -> MaterialTheme.typography.labelSmall.copy(
                                    fontSize = if (isTablet) 10.sp else 9.sp,
                                    lineHeight = if (isTablet) 12.sp else 11.sp
                                )
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (downloadActive) {
                    val percent = offlineInfo?.percent?.coerceIn(0f, 100f)
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xDD111318)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Default.Downloading,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = Color.White
                            )
                            Text(
                                percent?.let { "${it.toInt()}%" } ?: "Queued",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    if (percent != null) {
                        LinearProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(6.dp),
                            color = Color(0xFFE50914),
                            trackColor = Color.Black.copy(alpha = 0.72f)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(6.dp),
                            color = Color(0xFFE50914),
                            trackColor = Color.Black.copy(alpha = 0.72f)
                        )
                    }
                }

                if (remoteNavigationActive && focused) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Color(0xFFE50914))
                    )
                }
            }
        }
        }

        onFavorite?.let { favoriteAction ->
            ModernTileActionsMenu(
                expanded = menuOpen,
                refreshMatches = refreshIptvMatches,
                trailerItem = item,
                trailerSeries = trailerSeries || item.id.startsWith("tmdb-series:"),
                onTrailerReturned = returningTile.requestFocus,
                isFavorite = isFavorite,
                dismiss = { menuOpen = false },
                toggleFavorite = favoriteAction,
                viewDescription = item.description?.takeIf(String::isNotBlank)?.let {
                    { descriptionDialogOpen = true }
                },
                clear = null
            )
        }
        item.description?.takeIf(String::isNotBlank)?.let { description ->
            if (descriptionDialogOpen) {
                FullDescriptionDialog(
                    title = item.title,
                    description = description,
                    cast = item.cast,
                    dismiss = { descriptionDialogOpen = false }
                )
            }
        }
    }
}

@Composable
internal fun ModernPosterImage(
    item: MediaItem,
    context: Context,
    modifier: Modifier
) {
    var artworkSize by remember { mutableStateOf(IntSize.Zero) }
    // Decode for the physical tile size with room for its focused enlargement.
    // Bound large previews without changing the provider's URL or artwork source.
    val artworkScale = if (artworkSize.width > 0) {
        minOf(1.1f, 780f / artworkSize.width, 1170f / artworkSize.height.coerceAtLeast(1))
    } else 1f
    val imageRequest = remember(context, item, artworkSize) {
        artworkRequest(context, item,
            kotlin.math.ceil(artworkSize.width * artworkScale).toInt(),
            kotlin.math.ceil(artworkSize.height * artworkScale).toInt())
    }
    val palette = remember(
        item.id,
        item.title
    ) {
        destinationPalette(
            "${item.id}:${item.title}"
        )
    }

    Box(
        modifier.onSizeChanged { artworkSize = it }.background(
            Brush.linearGradient(
                listOf(
                    palette.first,
                    palette.second
                )
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            item.title.take(1).uppercase(),
            color = Color.White.copy(alpha = 0.13f),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Black
        )
        if (!item.logo.isNullOrBlank() && artworkSize.width > 0 && artworkSize.height > 0) {
            AsyncImage(
                model = imageRequest,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High
            )
        }
    }
}

@Composable
private fun ModernCollectionLoading(
    label: String
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            Modifier.size(22.dp),
            strokeWidth = 2.dp
        )
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            color = Color.LightGray
        )
    }
}

@Composable
private fun ModernLoadMoreButton(
    label: String,
    loading: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val remoteNavigationActive =
        context.usesRemoteNavigation(LocalConfiguration.current)
    var focused by remember { mutableStateOf(false) }
    val focusScale by animateFloatAsState(
        targetValue = if (remoteNavigationActive && focused) 1.09f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "loadMoreFocusScale"
    )
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        NikTvPrimaryActionButton(
            onClick = onClick,
            modifier = Modifier
                .zIndex(if (focused) 1f else 0f)
                .graphicsLayer {
                    scaleX = focusScale
                    scaleY = focusScale
                }
                .onFocusChanged { focused = it.isFocused },
            // Retain focus while pagination is running. Disabling this
            // button removes it from the TV focus graph and lets focus jump
            // to the navigation rail before the new tiles are composed.
            enabled = true,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (remoteNavigationActive && focused) {
                    Color(0xFFFF2532)
                } else {
                    Color(0xFFE50914)
                },
                contentColor = Color.White
            ),
            shape = shape,
            border = if (remoteNavigationActive && focused) {
                BorderStroke(3.dp, Color.White)
            } else {
                null
            },
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 13.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (loading) "Loading…" else label,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ModernEmptyCollection(
    message: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF151515),
        border = BorderStroke(
            1.dp,
            Color(0xFF303030)
        )
    ) {
        Box(
            Modifier.padding(22.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                message,
                color = Color(0xFFAFAFAF),
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

/** Handle physical Back at the focused collection before TV key dispatch swallows it. */
private fun Modifier.collectionRemoteBack(close: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (event.key != Key.Back) false else {
        // Consume down and dismiss on up to prevent the same press reaching the parent.
        if (event.type == KeyEventType.KeyUp) close()
        true
    }
}
