package com.nikhil.niktv.ui

import com.nikhil.niktv.sports.openSports
import com.nikhil.niktv.sports.openPlayfy
import com.nikhil.niktv.torrent.openTorrents
import com.nikhil.niktv.torrent.openTorrentDownload

import com.nikhil.niktv.discovery.components.LocalRefreshProviderCategories
import com.nikhil.niktv.discovery.DiscoveryScreenHost

import android.Manifest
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
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.compose.ui.input.pointer.positionChange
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
import kotlinx.coroutines.withTimeoutOrNull

internal val NikColors = darkColorScheme(
    primary = Color(0xFFE50914), onPrimary = Color.White,
    primaryContainer = Color(0xFF7F1016), onPrimaryContainer = Color.White,
    secondary = Color(0xFFE50914), onSecondary = Color.White,
    secondaryContainer = Color(0xFF3A1518), onSecondaryContainer = Color.White,
    background = Color(0xFF090909), onBackground = Color.White,
    surface = Color(0xFF141414), onSurface = Color.White,
    surfaceVariant = Color(0xFF262626), onSurfaceVariant = Color(0xFFD1D1D1),
    outline = Color(0xFF666666)
)
internal val XtreamColors = NikColors
internal val visibleCatalogTypes = listOf(CatalogType.LIVE_TV, CatalogType.MOVIES, CatalogType.SERIES)
internal val menuActivationKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

internal enum class MobileSettingsPage(val title: String, val icon: ImageVector) {
    APPEARANCE("Appearance", Icons.Default.Palette),
    PLAYBACK("Playback", Icons.Default.PlayCircle),
    CONTENT("Content", Icons.Default.VideoLibrary),
    ACCOUNT("Account", Icons.Default.ManageAccounts)
}

internal val LocalMobileSettingsPage = compositionLocalOf<MobileSettingsPage?> { null }

internal fun settingsPageFor(title: String): MobileSettingsPage = when (title) {
    "Mobile controls", "Picture and video appearance", "Display and screen" ->
        MobileSettingsPage.APPEARANCE
    "Default media player", "Player controls", "Series" ->
        MobileSettingsPage.PLAYBACK
    "Category Filters", "Catalog cache" -> MobileSettingsPage.CONTENT
    else -> MobileSettingsPage.ACCOUNT
}

internal fun Context.isTvLikeDevice(configuration: Configuration): Boolean =
    configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
internal val visibleSearchTypes = listOf(SearchContentType.LIVE_TV, SearchContentType.SERIES, SearchContentType.MOVIES)

internal fun formatOfflineBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) { value /= 1024.0; unit++ }
    return if (value >= 100.0) "${value.toInt()} ${units[unit]}" else "%.1f %s".format(value, units[unit])
}

internal fun com.nikhil.niktv.data.OfflineDownloadInfo.progressLabel(): String {
    val percentage = percent?.let { "${it.toInt()}%" }
    val size = totalBytes?.let { "${formatOfflineBytes(bytesDownloaded)} / ${formatOfflineBytes(it)}" }
        ?: formatOfflineBytes(bytesDownloaded)
    return listOfNotNull("Downloading", percentage, size).joinToString(" · ")
}

internal fun UpdateDownloadState.updateInfoOrNull(): UpdateInfo? = when (this) {
    is UpdateDownloadState.Queued -> UpdateInfo(version, downloadUrl)
    is UpdateDownloadState.Downloading -> UpdateInfo(version, downloadUrl, totalBytes = totalBytes)
    is UpdateDownloadState.Paused -> UpdateInfo(version, downloadUrl, totalBytes = totalBytes)
    is UpdateDownloadState.Ready -> UpdateInfo(version, downloadUrl)
    is UpdateDownloadState.Installing -> UpdateInfo(version, downloadUrl)
    is UpdateDownloadState.InstallerLaunched -> UpdateInfo(version, downloadUrl)
    is UpdateDownloadState.Failed -> UpdateInfo(version, downloadUrl)
    UpdateDownloadState.Idle -> null
}

internal fun uniformSegmentShape(index: Int, count: Int): RoundedCornerShape = when (index) {
    0 -> RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)
    count - 1 -> RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
    else -> RoundedCornerShape(0.dp)
}

internal val LocalRemoteFocusColor = staticCompositionLocalOf { Color(0xFFFFB3B8) }
internal val LocalRemoteFocusShape = staticCompositionLocalOf<Shape> { CircleShape }
internal val LocalRemoteFocusMargin = staticCompositionLocalOf { 0.dp }

@Composable
internal fun Modifier.remoteFocusFrame(
    shape: Shape = LocalRemoteFocusShape.current,
    drawBorder: Boolean = true
): Modifier {
    var focused by remember { mutableStateOf(false) }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { LocalRemoteFocusMargin.current.toPx() }
    var focusSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isTv = context.isTvLikeDevice(configuration)
    val focusColor = LocalRemoteFocusColor.current
    val showFocus = actionFocusVisible(focused && drawBorder)
    /*
     * FIRE_TV_STABLE_FOCUS_V13
     *
     * Lazy containers already keep D-pad focus visible on TV. Re-running
     * bringIntoView() and drawing a large glow for every focus hop makes
     * Fire TV navigation look like the entire viewport is bouncing/flashing.
     *
     * TV therefore gets a crisp, local border/background only.
     * Every device uses a border-only focus treatment; tablets still scroll
     * focused controls into view without adding a colored shadow.
     */
    return this
        .then(if (margin > 0f) Modifier.onSizeChanged { focusSize = it } else Modifier)
        .bringIntoViewRequester(bringIntoViewRequester)
        .onFocusChanged {
            focused = it.isFocused

            if (it.isFocused && (!isTv || margin > 0f)) {
                scope.launch {
                    bringIntoViewRequester.bringIntoView(
                        if (margin > 0f && focusSize.height > 0) androidx.compose.ui.geometry.Rect(
                            0f, -margin, focusSize.width.toFloat(), focusSize.height + margin
                        ) else null
                    )
                }
            }
        }
        .then(
            if (showFocus) {
                Modifier
                    .border(
                        2.dp,
                        focusColor,
                        shape
                    )
            } else {
                Modifier
            }
        )
}

// TV_SAFE_TOUCH_SHADOW_V80
// Remote focus must never install a zero-elevation shadow/graphics layer.
// Touch devices keep the existing press/focus shadow treatment.
internal fun Modifier.touchTileShadow(
    isTv: Boolean,
    elevation: Dp,
    shape: Shape,
    clip: Boolean = false,
    ambientColor: Color = Color.Black,
    spotColor: Color = Color.Black
): Modifier =
    if (isTv) {
        this
    } else {
        shadow(
            elevation = elevation,
            shape = shape,
            clip = clip,
            ambientColor = ambientColor,
            spotColor = spotColor
        )
    }

internal fun String.isRedundantTvTileSubtitle(): Boolean {
    val value = trim()
    return value.equals("Movie", ignoreCase = true) ||
        value.equals("Movies", ignoreCase = true) ||
        value.equals("Series", ignoreCase = true) ||
        value.equals("Live TV", ignoreCase = true) ||
        value.startsWith("IPTV ·", ignoreCase = true)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.remoteCombinedClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    showIndication: Boolean = true
): Modifier {
    val scope = rememberCoroutineScope()
    // Cards with their own focus border never use the platform indication.
    // Avoid device-feature/preference lookups on every focus recomposition.
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val localIndication = LocalIndication.current
    val remoteNavigationActive = showIndication && context.usesRemoteNavigation(configuration)
    val fallbackInteractionSource = remember { MutableInteractionSource() }
    val resolvedInteractionSource = interactionSource ?: fallbackInteractionSource
    var keyIsDown by remember { mutableStateOf(false) }
    var longPressReached by remember { mutableStateOf(false) }
    var longPressJob by remember { mutableStateOf<Job?>(null) }

    return this
        .onPreviewKeyEvent { event ->
            if (!enabled) return@onPreviewKeyEvent false
            if (event.key !in menuActivationKeys) return@onPreviewKeyEvent false
            when (event.type) {
                KeyEventType.KeyDown -> {
                    if (!keyIsDown) {
                        keyIsDown = true
                        longPressReached = false
                        longPressJob?.cancel()
                        longPressJob = scope.launch {
                            delay(android.view.ViewConfiguration.getLongPressTimeout().toLong())
                            longPressReached = true
                        }
                    }
                    true
                }
                KeyEventType.KeyUp -> {
                    val activate = keyIsDown && !event.nativeKeyEvent.isCanceled
                    val invokeLongClick = activate && longPressReached && onLongClick != null
                    longPressJob?.cancel()
                    longPressJob = null
                    keyIsDown = false
                    longPressReached = false
                    if (activate) {
                        if (invokeLongClick) onLongClick?.invoke() else onClick()
                    }
                    true
                }
                else -> false
            }
        }
        .then(
            Modifier.combinedClickable(
                interactionSource = resolvedInteractionSource,
                // TV cards draw their own shape-aware focus border. The
                // platform indication is rectangular and leaks beyond
                // rounded poster corners while focused.
                indication = if (remoteNavigationActive || !showIndication) null else localIndication,
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick
            )
        )
}
internal fun String.withoutConfigurationQuotes(): String = trim().let { value ->
    if (value.length >= 2 && ((value.first() == '"' && value.last() == '"') ||
            (value.first() == '\'' && value.last() == '\''))) value.substring(1, value.length - 1).trim()
    else value
}

internal tailrec fun android.content.Context.findHostActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun NikTvApp(vm: NikTvViewModel = viewModel()) {
    LanPlaybackHost(vm) { AccountProfileGate(vm) { checking -> NikTvAuthenticatedApp(vm, checking) } }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NikTvAuthenticatedApp(vm: NikTvViewModel, checkingForRequiredUpdate: Boolean = false) {
    val openUserProfiles = LocalOpenUserProfiles.current
    var metadataLookup by remember { mutableStateOf<Pair<MediaItem, CatalogType>?>(null) }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalMultiPlaybackEnvironment provides remember(vm) { MultiPlaybackEnvironment(
            vm::multiPlaybackCategories, vm::multiPlaybackChannels, vm::resolveMultiPlaybackChannel, vm::resolveMultiPlaybackMedia, vm::saveMultiPlaybackCombination, { item, position, duration -> vm.savePlaybackProgress(item, item.progressKey, position, duration) }) },
        LocalOpenProviderMetadataLookup provides { item, type -> metadataLookup = item to type },
        LocalPlayAlternateSource provides vm::playAlternateSourceAutomatically,
        LocalSearchAlternateSource provides vm::searchAlternateSources,
                LocalRedownloadOffline provides vm::redownloadOffline,
        LocalSearchMovieBox provides if (com.nikhil.niktv.data.movieBoxSigningKey().isNotBlank()) vm::searchMovieBoxSources else null,
        LocalResetTileSources provides vm::resetTileSources,
        LocalRefreshProviderCategories provides { type -> vm.refreshProviderCategories(type) },
        com.nikhil.niktv.discovery.LocalOpenDiscovery provides vm::openDiscovery,
        com.nikhil.niktv.discovery.LocalOpenDiscoveryExperiment provides vm::openHomeExperiment,
        com.nikhil.niktv.discovery.LocalOpenPreviousHome provides vm::openPreviousHome,
        com.nikhil.niktv.discovery.LocalOpenPreviousDiscovery provides vm::openPreviousDiscovery,
        com.nikhil.niktv.discovery.LocalOpenDiscoveryExperimentSurface provides vm::openDiscoveryExperiment,
        com.nikhil.niktv.discovery.LocalOpenWatchProviders provides vm::openWatchProviders,
        com.nikhil.niktv.discovery.LocalPlayDiscoveryEpisode provides vm::openDiscoveryEpisode,
        com.nikhil.niktv.discovery.LocalDownloadDiscoveryEpisode provides vm::downloadDiscoveryEpisode,
        LocalChooseIptvMovieVersion provides { movie -> vm.chooseTmdbMovieVersion(com.nikhil.niktv.data.TrendingMovie(movie)) },
        com.nikhil.niktv.discovery.LocalRefreshDiscoveryMatches provides vm::refreshDiscoveryMatches,
        com.nikhil.niktv.discovery.LocalOpenDiscoverySeries provides { vm.openSeriesFromHome(it) },
        com.nikhil.niktv.discovery.LocalOpenProviderDiscovery provides vm::openDiscoveryProviderDetails,
        com.nikhil.niktv.discovery.LocalConfigureProviderDiscovery provides vm::openCategoryManager,
        com.nikhil.niktv.discovery.LocalFetchVisibleLiveProgrammes provides vm::fetchVisibleLiveProgrammes,
        com.nikhil.niktv.discovery.LocalPlayProviderDiscovery provides vm::playDiscoveryProvider,
        com.nikhil.niktv.discovery.LocalDownloadProviderDiscovery provides { type, item -> vm.downloadForOffline(item, type, null) },
        com.nikhil.niktv.discovery.LocalProviderDiscoveryPageLoader provides vm::loadDiscoveryCategoryPage,
        com.nikhil.niktv.discovery.LocalProviderDetailNavigation provides com.nikhil.niktv.discovery.ProviderDetailNavigation(
            openDiscovery = vm::openDiscovery,
            navigate = { label -> when (label) {
                "Home" -> vm.openHome(); "Home 2" -> vm.openHomeExperiment(); "Previous Home" -> vm.openPreviousHome(); "Live TV" -> vm.openCatalogType(CatalogType.LIVE_TV)
                "Previous Movies" -> vm.openPreviousDiscovery(DashboardSurface.MOVIES)
                "Previous Series" -> vm.openPreviousDiscovery(DashboardSurface.SERIES)
                "Movies" -> vm.openDiscovery(DashboardSurface.MOVIES); "Series" -> vm.openDiscovery(DashboardSurface.SERIES)
                "My List" -> vm.openFavorites(); "Offline" -> vm.openOfflineDownloads(); "Search" -> vm.openSearch()
                "Settings" -> vm.openSettings(); "Profile" -> openUserProfiles()
            } }, favorite = { vm.toggleFavorite(it) }, playEpisode = vm::openDiscoveryEpisode,
            recent = vm::openRecent, watched = vm::openWatchedEpisode, category = vm::openModernIptvCategory,
            section = vm::openModernTmdbSection, removeRecent = vm::removeRecent,
            markWatched = vm::markEpisodeWatched, dismissEpisode = vm::dismissWatchedEpisode, playProvider = vm::openMediaInContext),
        LocalMarkUnwatched provides vm::markUnwatched,
        LocalShowRecommendations provides vm::showRecommendationsOnHome,
        LocalRecommendationTypeFor provides vm::recommendationTypeFor) {
        NikTvAppContent(vm, checkingForRequiredUpdate)
        metadataLookup?.let { (item, type) ->
            ProviderMetadataLookupDialog(item, type, confirm = { card -> vm.confirmProviderTmdb(item, type, card) },
                close = { metadataLookup = null })
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun NikTvAppContent(vm: NikTvViewModel, checkingForRequiredUpdate: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(vm, lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            vm.setDashboardVisible(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        vm.setDashboardVisible(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            lifecycle.removeObserver(observer)
            vm.setDashboardVisible(false)
        }
    }
    val openAccount = LocalOpenAccountScreen.current
    val openUserProfiles = LocalOpenUserProfiles.current
    val closeProfileDownloads = LocalCloseProfileDownloads.current
    val closeAccountSettings = LocalCloseAccountSettings.current
    val pairingInvite = com.nikhil.niktv.data.PairingInvites.pending
    LaunchedEffect(pairingInvite) {
        if (pairingInvite != null) vm.openSettings()
    }
    val catalogStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val orientationMode by rememberUiOrientationMode()

    val state by vm.state.collectAsStateWithLifecycle()
    val downloadSnapshot by OfflineDownloadSnapshots.state.collectAsStateWithLifecycle()
    val downloadInfos = downloadSnapshot.forViewer(LocalViewingOwner.current)
    // One owner restores browsing orientation when the player closes.
    ApplyUiOrientation(orientationMode, playingVideo = state.nowPlaying != null)
    ApplyAppBrightness()

    var confirmPlayerDownloadRemoval by remember { mutableStateOf(false) }
    val pendingUpdate by AppUpdates.pendingUpdate.collectAsStateWithLifecycle()
    val updateDownloadState by AppUpdates.downloadState.collectAsStateWithLifecycle()
    val deviceEnforcement by AppUpdates.updateEnforcementEnabled.collectAsStateWithLifecycle()
    val updateEnforcementEnabled = LocalManagedUpdateEnforcement.current ?: deviceEnforcement
    val appContext = LocalContext.current
    val onScreenDpadEnabled by rememberOnScreenDpadEnabled()
    val appConfiguration = LocalConfiguration.current
    val hostActivity = remember(appContext) {
        appContext.findHostActivity()
    }
    val shouldKeepScreenAwake =
        !state.keepAwakeOnlyDuringPlayback ||
            state.nowPlaying != null

    /*
     * APP_KEEP_AWAKE_OWNER_V17
     *
     * Default: keep NikTV awake while the app is open.
     * Optional setting: only keep awake during playback.
     * This is the sole FLAG_KEEP_SCREEN_ON owner.
     */
    DisposableEffect(hostActivity, shouldKeepScreenAwake) {
        if (shouldKeepScreenAwake) {
            hostActivity?.window?.addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        } else {
            hostActivity?.window?.clearFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        onDispose {
            hostActivity?.window?.clearFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
    }

    val playbackActive = state.nowPlaying != null
    val requiredUpdate = pendingUpdate ?: updateDownloadState.updateInfoOrNull()
    // Skip only the startup wait. A known required update always takes priority.
    var skippedCheck by rememberSaveable(checkingForRequiredUpdate) { mutableStateOf(false) }
    val waitingForCheck = checkingForRequiredUpdate && !skippedCheck && requiredUpdate == null
    val profileColors = if (state.savedProfile?.portalType == PortalType.XTREAM) XtreamColors else NikColors
    val directPortalOwner = LocalViewingOwner.current
    val viewerLayout by rememberViewerLayout(directPortalOwner)
    val hiddenPortals by remember(directPortalOwner) { com.nikhil.niktv.data.ProfilePortalAccess.observe(appContext, directPortalOwner) }
        .collectAsStateWithLifecycle(setOf(com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS, com.nikhil.niktv.data.ProfilePortalAccess.FLIXQUEST_LIVE))
    LaunchedEffect(hiddenPortals, state.session?.profile, state.settingsOpen) {
        if (!state.settingsOpen && state.session?.profile?.let {
            com.nikhil.niktv.data.ProfilePortalAccess.key(it) in hiddenPortals
        } == true) openUserProfiles()
    }
    val accessiblePortals = state.profiles.filter { com.nikhil.niktv.data.ProfilePortalAccess.key(it) !in hiddenPortals }
    val directPortalScope = rememberCoroutineScope()
    val portalHostView = androidx.compose.ui.platform.LocalView.current
    val directPortals = accessiblePortals.map { portal ->
        com.nikhil.niktv.discovery.DirectPortalAction(portal.displayName,
            if (portal.portalType == PortalType.STALKER) androidx.compose.material.icons.Icons.Default.Tv else androidx.compose.material.icons.Icons.Default.Key,
            selected = portal.cacheKey() == state.savedProfile?.cacheKey(), id = portal.cacheKey(), open = {
                if (portal.cacheKey() != state.savedProfile?.cacheKey()) vm.switchProfile(portal)
            })
    } + listOfNotNull(com.nikhil.niktv.sports.flixQuestLivePortalAction(appContext, hiddenPortals, directPortalScope),
        com.nikhil.niktv.discovery.DirectPortalAction("Sports", androidx.compose.material.icons.Icons.Default.SportsCricket, id = "sports", opensNewWindow = true, open = {
        val restoreFocus = !portalHostView.isInTouchMode
        directPortalScope.launch {
            directPortalOwner?.let { owner ->
                com.nikhil.niktv.data.UserSyncStore.get(appContext).rememberDestination(owner,
                    com.nikhil.niktv.data.ViewerDestination(com.nikhil.niktv.data.ViewerDestinationKind.SPORTS))
            }
            appContext.openSports(focusPortal = restoreFocus)
        }
    }).takeIf { com.nikhil.niktv.data.ProfilePortalAccess.sportsAllowed(hiddenPortals) },
        com.nikhil.niktv.discovery.DirectPortalAction("Torrents", androidx.compose.material.icons.Icons.Default.Download,
            id = "torrents", opensNewWindow = true, open = {
                val restoreFocus = !portalHostView.isInTouchMode
                directPortalScope.launch {
                    directPortalOwner?.let { owner ->
                        com.nikhil.niktv.data.UserSyncStore.get(appContext).rememberDestination(owner,
                            com.nikhil.niktv.data.ViewerDestination(com.nikhil.niktv.data.ViewerDestinationKind.TORRENTS))
                    }
                    appContext.openTorrents(focusPortal = restoreFocus)
                }
            }).takeIf { com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS !in hiddenPortals })
    CompositionLocalProvider(com.nikhil.niktv.data.ProfilePortalAccess.LocalBlockedTabs provides state.blockedTabs,
        LocalDiagnosticCollector provides vm,
        com.nikhil.niktv.discovery.LocalShortcutPicker provides remember(directPortalOwner, state.session?.profile) {
            state.session?.profile?.let { com.nikhil.niktv.discovery.ShortcutPicker(com.nikhil.niktv.data.ProfilePortalAccess.key(it)) }
        },
        com.nikhil.niktv.discovery.LocalDirectPortalActions provides directPortals,
        LocalViewerLayout provides viewerLayout, LocalUpNextEpisodeTitle provides remember(vm) { vm::observeUpNextEpisodeTitle }) {
    MaterialTheme(colorScheme = profileColors) {
        com.nikhil.niktv.discovery.MediaShortcutSheet()
        state.portalQualityPicker?.let { PortalQualityDialog(it, vm::closePortalQuality, vm::choosePortalQuality) }
        if (state.profileSwitcherOpen) ModernProfileSwitchDialog(accessiblePortals, state.savedProfile,
            close = vm::closeProfileSwitcher, select = vm::switchProfile,
            openChooser = { vm.closeProfileSwitcher(); openUserProfiles() },
            openOffline = vm::openOfflineDownloads)
        ParentalPinPrompt(vm)
        Surface(Modifier.fillMaxSize()) {
          if (updateEnforcementEnabled && !playbackActive && !(state.session == null && state.settingsOpen) && (waitingForCheck || requiredUpdate != null)) {
            MandatoryNikTvUpdateScreen(
                checking = waitingForCheck,
                onSkipCheck = { skippedCheck = true },
                update = requiredUpdate,
                downloadState = updateDownloadState,
                enforcementEnabled = updateEnforcementEnabled,
                setEnforcementEnabled = AppUpdates::setUpdateEnforcementEnabled
            )
          } else {
           Box(Modifier.fillMaxSize()) {
            when {
                /*
                 * ALL_CONTENT_FULLSCREEN_PLAYER_V25
                 *
                 * Home, Live TV, Movies and Series remain browse dashboards.
                 * Playback itself has one owner: PlayerScreen. Channels,
                 * movies and episodes are browsed from the in-player queue.
                 */
                state.nowPlaying != null -> {
                  val playback = state.nowPlaying!!
                  val profileKey = playback.profileKey.takeIf { it.isNotBlank() } ?: state.session?.profile?.cacheKey()
                      ?: state.savedProfile?.cacheKey().orEmpty()
                  val channelCategoryId = state.nowPlaying?.media?.portalCategoryId
                      ?.takeIf { it.isNotBlank() } ?: state.selectedCategory?.id.orEmpty()
                  val channelCategoryTitle = state.rawCategoriesByType[CatalogType.LIVE_TV]
                      ?.firstOrNull { it.id == channelCategoryId }?.title
                      ?: state.selectedCategory?.takeIf { it.id == channelCategoryId }?.title.orEmpty()
                  val queuePins = rememberIptvPins(profileKey)
                  val pinnedQueueIds = queuePins.pinnedChannelOrder(channelCategoryId)
                  val queueFavoriteKind = when (playback.catalogType) {
                      CatalogType.LIVE_TV, CatalogType.RADIO -> FavoriteKind.CHANNEL
                      CatalogType.SERIES -> FavoriteKind.EPISODE
                      else -> if (playback.series != null || playback.media.episodeNumber != null)
                          FavoriteKind.EPISODE else FavoriteKind.MOVIE
                  }
                  PlayerScreen(
                    media = playback,
                    onVideoFrameRendered = { vm.observeLivePlayback(playback, failed = false) },
                    onTerminalPlaybackFailure = { vm.observeLivePlayback(playback, failed = true) },
                    onBack = vm::closePlayer,
                    onRetry = { vm.retryPlayback(it, playback) },
                    onRestartDecoderSession = { vm.restartPlaybackDecoderSession(it, playback) },
                    onReauthenticate = if (playback.offlinePlayback || playback.externalPlayback || playback.alternateSource != null) null else
                        { position -> vm.reauthenticatePlayback(position, playback) },
                    reauthenticating = state.reauthenticating,
                    onRetryAlternateDecoder = { position -> vm.retryPlaybackWithAlternateDecoder(position, playback) },
                    onPlaybackAuthorizationFailure = { position -> vm.retryPlaybackAfterAuthorizationFailure(position, playback) },
                    onPlayPrevious = vm::playPreviousEpisode,
                    onPlayNext = vm::playNextEpisode,
                    onProgress = { key, position, duration -> vm.savePlaybackProgress(playback, key, position, duration) },
                    onChooseAlternateSource = when {
                        playback.alternateSource != null -> { position, positionReader -> vm.openPlayingAlternateSources(position, playback, positionReader) }
                        playback.portalQuality?.variants?.size?.let { it > 1 } == true -> { position, positionReader -> vm.openPortalQuality(position, playback, positionReader) }
                        else -> null
                    },
                    alternateSourceChooserOpen = state.alternateSources?.minimized == false || state.portalQualityPicker != null,
                    onPlaybackIntentChanged = { vm.setPlaybackIntent(playback.playbackAttemptId, it) },
                    onDownload = {
                        val present = state.offlineDownloads.any { download ->
                            playerOfflineEntryMatches(download, playback) &&
                                downloadInfos[download.key]?.status !in
                                    setOf(OfflineDownloadStatus.FAILED, OfflineDownloadStatus.MISSING)
                        }
                        if (present) confirmPlayerDownloadRemoval = true else vm.downloadNowPlaying()
                    },
                    offlineDownloadPresent = state.offlineDownloads.any { download ->
                        playerOfflineEntryMatches(download, playback) &&
                            downloadInfos[download.key]?.status == OfflineDownloadStatus.COMPLETE
                    },
                    offlineDownloadInProgress = state.offlineDownloads.firstOrNull { download ->
                        playerOfflineEntryMatches(download, playback)
                    }?.let { observedOfflineDownloadInfo(it)?.status }
                        ?.let { it == OfflineDownloadStatus.DOWNLOADING || it == OfflineDownloadStatus.QUEUED } == true,
                    offlineDownloadProgress = state.offlineDownloads.firstOrNull { download ->
                        playerOfflineEntryMatches(download, playback)
                    }?.let { observedOfflineDownloadInfo(it) }
                        ?.takeIf { it.status == OfflineDownloadStatus.DOWNLOADING || it.status == OfflineDownloadStatus.QUEUED }
                        ?.percent?.div(100f),
                    offlineDownloadProgressText = state.offlineDownloads.firstOrNull { download ->
                        playerOfflineEntryMatches(download, playback)
                    }?.let { observedOfflineDownloadInfo(it) }
                        ?.takeIf { it.status == OfflineDownloadStatus.DOWNLOADING || it.status == OfflineDownloadStatus.QUEUED }
                        ?.progressLabel(),
                    onPlayItem = vm::openMedia,
                    onPlayQueueItem = vm::openMediaFromQueue,
                    pinnedQueueIds = playback.queueFilter?.pinnedIds ?: pinnedQueueIds,
                    queueFavoriteIds = state.favorites
                        .asSequence()
                        .filter { it.kind == queueFavoriteKind && (it.profileKey == profileKey || it.profileKey.isBlank()) }
                        .map { it.media.id }
                        .toSet(),
                    onToggleQueueFavorite = { item ->
                        vm.toggleFavorite(
                            FavoriteItem(queueFavoriteKind, item, series = playback.series,
                                profileKey = profileKey,
                                categoryTitle = if (queueFavoriteKind == FavoriteKind.CHANNEL) channelCategoryTitle else null)
                        )
                    },
                    onToggleQueuePin = { item ->
                        val categoryId = item.portalCategoryId?.takeIf { it.isNotBlank() }
                            ?: channelCategoryId
                        if (categoryId.isNotBlank()) {
                            IptvPinPreferences.toggleChannel(
                                appContext, profileKey, categoryId, item.id
                            )
                        }
                    },
                    onRefreshQueueProgramme = vm::refreshLiveProgramme,
                    onVisibleQueueChannels = vm::enrichPlayerLiveGuides,
                    liveQueueCategoryTitle = channelCategoryTitle,
                    liveQueueXtream = state.session?.profile?.portalType == PortalType.XTREAM,
                    queueHasMore = state.playbackQueueHasMore,
                    queueLoadingMore = state.playbackQueueLoadingMore,
                    onLoadMoreQueue = vm::loadMorePlaybackQueue,
                    controlsTimeoutSeconds = state.playerControlsTimeoutSeconds,
                    onControlsTimeoutChanged = vm::setPlayerControlsTimeoutSeconds,
                    playbackEngine = state.playbackEngine,
                    onPlaybackEngineChanged = vm::setPlaybackEngine,
                    startFullscreen = true
                )
                }

                state.restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.profileLoadProgress != null -> ProfileLoadingScreen(
                    profileName = state.savedProfile?.displayName,
                    message = state.profileLoadMessage,
                    progress = state.profileLoadProgress ?: 0f
                )
                state.session == null && state.settingsOpen -> ModernSettingsScreen(
                    state = state,
                    closeSettings = { vm.closeSettings(); closeAccountSettings() },
                    reauthenticate = vm::reauthenticate,
                    editProfile = vm::editProfile,
                    addProfile = vm::addProfile,
                    exportBackup = vm::exportBackup,
                    importBackup = vm::importBackup,
                    importBackupContent = vm::importBackupContent,
                    switchProfile = vm::switchProfile,
                    removeProfile = vm::removeProfile,
                    setPreconfiguredProfileEnabled = vm::setPreconfiguredProfileEnabled,
                    logout = vm::logout,
                    setCacheIntervalMinutes = vm::setCacheIntervalMinutes,
                    setInitialCatalogItems = vm::setInitialCatalogItems,
                    setPlayerControlsTimeoutSeconds = vm::setPlayerControlsTimeoutSeconds,
                    setKeepAwakeOnlyDuringPlayback = vm::setKeepAwakeOnlyDuringPlayback,
                    setAutomaticReauthentication = vm::setAutomaticReauthentication,
                    setPlaybackEngine = vm::setPlaybackEngine,
                    setSeriesStartSeason = vm::setSeriesStartSeason,
                    setBrowseLayout = vm::setBrowseLayout,
                    openCategoryManager = vm::openCategoryManager
                )
                state.profileEditorOpen -> PortalConnectionEditor(state.savedProfile, state.loading,
                    vm::connect, { vm.cancelProfileEditor(); vm.openAccountSettings(state.savedProfile) }, vm::importBackup)
                state.session == null && !state.offlineDownloadsOpen -> {
                    LaunchedEffect(Unit) { openUserProfiles() }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                else -> catalogStateHolder.SaveableStateProvider(state.savedProfile?.cacheKey().orEmpty()) { DiscoveryScreenHost(
                    state = state,
                    selectType = vm::openCatalogType,
                    openGlobalSearch = vm::openGlobalSearch,
                    selectCategory = vm::loadCategory,
                    play = { vm.openCatalogDetails(it) },
                    playInContext = { item, queue, filter -> vm.openCatalogDetails(item, queue, filter) },
                    openTrendingMovie = vm::openTrendingMovie,
                    selectTmdbMovieMatch = vm::selectTmdbMovieMatch,
                    closeTmdbMovieMatches = vm::closeTmdbMovieMatches,
                    openTrendingSeries = vm::openTrendingSeries,
                    selectTmdbSeriesMatch = vm::selectTmdbSeriesMatch,
                    closeTmdbSeriesMatches = vm::closeTmdbSeriesMatches,
                    closeSeries = vm::closeSeries,
                    refreshCatalog = vm::refreshCatalog,
                    openFavorites = vm::openFavorites,
                    closeFavorites = vm::closeFavorites,
                    openHome = vm::openHome,
                    openRecent = vm::openRecent,
                    openSeriesFromHome = vm::openSeriesFromHome,
                    removeRecent = vm::removeRecent,
                    dismissRecommendation = vm::dismissRecommendation,
                    dismissWatchedEpisode = vm::dismissWatchedEpisode,
                    markEpisodeWatched = vm::markEpisodeWatched,
                    clearRecent = vm::clearRecent,
                    openFavorite = { favorite -> if (favorite.combination == null && favorite.kind == FavoriteKind.MOVIE && favorite.source != FavoriteSource.TMDB) vm.openProviderMovieDetails(favorite.media) else vm.openFavorite(favorite) },
                    toggleFavorite = vm::toggleFavorite,
                    toggleFavoriteEntry = { vm.toggleFavorite(it) },
                    openSettings = vm::openSettings,
                    closeSettings = { vm.closeSettings(); closeAccountSettings() },
                    reauthenticate = vm::reauthenticate,
                    editProfile = vm::editProfile,
                    logout = vm::logout,
                    setCacheIntervalMinutes = vm::setCacheIntervalMinutes
                    ,setInitialCatalogItems = vm::setInitialCatalogItems
                    ,setPlayerControlsTimeoutSeconds = vm::setPlayerControlsTimeoutSeconds
                    ,setKeepAwakeOnlyDuringPlayback = vm::setKeepAwakeOnlyDuringPlayback
                    ,setAutomaticReauthentication = vm::setAutomaticReauthentication
                    ,setPlaybackEngine = vm::setPlaybackEngine
                    ,setSeriesStartSeason = vm::setSeriesStartSeason
                    ,loadSeriesSeason = vm::loadSeriesSeason
                    ,setUseTmdbEpisodeMetadata = vm::setUseTmdbEpisodeMetadata
                    ,refreshTmdbEpisodeCache = vm::forceRefreshTmdbEpisodeCache
                    ,refreshEpisodeTmdb = vm::refreshEpisodeTmdb
                    ,visibleEpisodeMetadata = vm::visibleSeriesEpisodes
                    ,dismissEpisodeTmdbRefresh = vm::dismissEpisodeTmdbRefresh
                    ,downloadForOffline = vm::downloadForOffline
                    ,removeOfflineDownload = vm::removeOfflineDownload
                    ,removeOfflineEntry = vm::removeOfflineEntry
                    ,removeAllOfflineDownloads = vm::removeAllOfflineDownloads
                    ,toggleSeriesWatch = vm::toggleSeriesWatch
                    ,openWatchedEpisode = vm::openWatchedEpisode
                    ,setBrowseLayout = vm::setBrowseLayout
                    ,openSearch = vm::openSearch
                    ,closeSearch = vm::closeSearch
                    ,setSearchType = vm::setSearchType
                    ,setSearchQuery = vm::setSearchQuery
                    ,searchEditingChanged = vm::setSearchInputEditing
                    ,search = vm::search
                    ,cancelSearch = vm::cancelSearch
                    ,useRecentSearch = vm::useRecentSearch
                    ,deleteRecentSearch = vm::deleteRecentSearch
                    ,openSearchResult = { item -> if ((item.searchResultType ?: state.searchType) == SearchContentType.MOVIES) vm.openProviderMovieDetails(item) else vm.openSearchResult(item) }
                    ,loadMoreSearch = vm::loadMoreSearch
                    ,loadMoreCatalog = vm::loadMoreCatalog
                    ,loadMoreEpisodes = vm::loadMoreEpisodes
                    ,goToSeriesEpisode = vm::goToSeriesEpisode
                    ,cancelEpisodeDestination = vm::cancelEpisodeDestination
                    ,setSearchCategory = vm::setSearchCategory
                    ,addProfile = vm::addProfile
                    ,exportBackup = vm::exportBackup
                    ,importBackup = vm::importBackup
                    ,importBackupContent = vm::importBackupContent
                    ,openProfileSwitcher = openUserProfiles
                    ,switchProfile = vm::switchProfile
                    ,removeProfile = vm::removeProfile
                    ,setPreconfiguredProfileEnabled = vm::setPreconfiguredProfileEnabled
                    ,openCategoryManager = vm::openCategoryManager
                    ,removeCategoryFilter = vm::removeCategoryFilter
                    ,setTmdbSections = vm::setTmdbSections
                    ,resetScreenConfiguration = vm::resetScreenConfiguration
                    ,openModernTmdbSection = vm::openModernTmdbSection
                    ,openModernIptvCategory = vm::openModernIptvCategory
                    ,closeModernSection = vm::closeModernSection
                    ,loadMoreModernTmdbSection = vm::loadMoreModernTmdbSection
                    ,configureTmdbBrowse = vm::configureModernTmdbBrowse
                    ,enrichFocusedCatalogMetadata = vm::enrichFocusedCatalogMetadata
                    ,enrichVisibleLiveGuides = vm::enrichVisibleLiveGuides
                    ,refreshLiveProgramme = vm::refreshLiveProgramme
                    ,refreshTmdbMatches = vm::refreshTmdbMatches
                    ,findChannelsInCategory = vm::findChannelsInCategory
                    ,cancelCategoryFind = vm::cancelCategoryFind
                    ,openOfflineDownloads = vm::openOfflineDownloads
                    ,closeOfflineDownloads = closeProfileDownloads ?: vm::closeOfflineDownloads
                    ,playOfflineDownload = { download ->
                        if (download.profileKey == com.nikhil.niktv.torrent.TORRENT_OFFLINE_PROFILE)
                            appContext.openTorrentDownload(download.key)
                        else vm.playOfflineDownload(download)
                    }
                    ,playRecording = vm::playRecording
                    ,playProviderMovie = vm::playProviderMovieDetails
                    ,closeProviderMovie = vm::closeProviderMovieDetails
                    ,playEasyTitle = vm::openMedia
                    ,openEasyFavorite = vm::openFavorite
                    ,openEasySearchResult = vm::openSearchResult
                )
            }
            }
            if (state.categoryManagerOpen) {
                CategoryManagerDialog(
                    state = state,
                    close = vm::closeCategoryManager,
                    applyFilters = vm::applyCategoryFilters,
                    refresh = { vm.refreshProviderCategories(state.categoryManagerType) }
                )
            }
            if (confirmPlayerDownloadRemoval) {
                AlertDialog(
                    onDismissRequest = { confirmPlayerDownloadRemoval = false },
                    title = { Text("Remove offline download?") },
                    text = { Text("Cancel or delete “${state.nowPlaying?.media?.title.orEmpty()}” from offline downloads?") },
                    dismissButton = { NikTvTextActionButton(onClick = { confirmPlayerDownloadRemoval = false }) { Text("Keep") } },
                    confirmButton = { NikTvPrimaryActionButton(onClick = { confirmPlayerDownloadRemoval = false; vm.downloadNowPlaying() }) { Text("Remove") } }
                )
            }
            if (state.feedRefreshing) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.88f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            state.feedRefreshMessage,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        LinearProgressIndicator(Modifier.widthIn(min = 260.dp, max = 520.dp))
                        Text(
                            "Loading your selected sections",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.LightGray
                        )
                    }
                }
            }
            if (state.loading && state.profileLoadProgress == null) {
                if (state.session == null) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .42f)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    // Connected screens remain interactive while a portal or
                    // catalog request runs. A full-screen overlay made a slow
                    // request look like a frozen app and intercepted actions.
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.TopCenter)
                    )
                }
            }
            state.tmdbIptvLookupMiss?.takeIf { it.profileKey == (state.session?.profile ?: state.savedProfile)?.cacheKey() }?.let { miss ->
                val actionFocus = remember(miss) { FocusRequester() }
                LaunchedEffect(miss) { withFrameNanos { }; runCatching { actionFocus.requestFocus() } }
                AlertDialog(
                    onDismissRequest = vm::dismissTmdbIptvLookupMiss,
                    title = { Text("Not found on IPTV") },
                    text = { Text("No IPTV matches were found for \"${(miss.request.series ?: miss.request.item).title}\". You can look for another source to play in NikTV.") },
                    confirmButton = {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NikTvPrimaryActionButton(onClick = vm::findAlternateSourcesAfterIptvMiss,
                                modifier = Modifier.fillMaxWidth().focusRequester(actionFocus)) {
                                Icon(Icons.Default.AltRoute, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Find alternate sources")
                            }
                            NikTvSecondaryActionButton(onClick = vm::dismissTmdbIptvLookupMiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
                        }
                    })
            }
            state.alternateEpisodeTransition?.let { AlternateEpisodeProgress(vm, it) }
            state.error?.let { error ->
                val diagnosticsText by rememberPortalDiagnosticsText(error, vm.portalDiagnosticsRetryAtMillis(error))
                val authorizationExpired = error.isAuthorizationFailureText()
                var showDiagnostics by remember(error) { mutableStateOf(!authorizationExpired) }
                val reauthenticateRequester = remember(error) { FocusRequester() }
                val diagnosticsCloseRequester = remember(error) { FocusRequester() }
                val copyReport = diagnosticCopyAction(diagnosticsText, "Portal")
                Dialog(
                    onDismissRequest = vm::dismissError,
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Surface(
                        modifier = Modifier.padding(horizontal = 20.dp).widthIn(max = 620.dp).fillMaxWidth()
                            .initialFocusEntry(if (authorizationExpired) reauthenticateRequester else diagnosticsCloseRequester),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                        tonalElevation = 2.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(Modifier.size(48.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    if (authorizationExpired) "Session expired" else "Portal diagnostics",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (authorizationExpired) {
                                Text("The portal rejected the saved authorization token even though the HTTP request completed. Your profile credentials are still saved; request a fresh session to continue.")
                                if (!showDiagnostics) NikTvTextActionButton(onClick = {
                                    reauthenticateRequester.requestFocus()
                                    showDiagnostics = true
                                }) { Icon(Icons.Default.Info, null); Spacer(Modifier.width(8.dp)); Text("Show diagnostics") }
                            }
                            if (showDiagnostics) SelectionContainer {
                                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                                    Text(diagnosticsText, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            PortalDiagnosticsActions(authorizationExpired, state.reauthenticating, true,
                                reauthenticateRequester, diagnosticsCloseRequester,
                                close = vm::dismissError, reauthenticate = vm::reauthenticate,
                                copy = copyReport)
                            ErrorRecovery(error, "Portal", includeCopy = false)
                        }
                    }
                }
            }
            state.backupMessage?.let { message ->
                AlertDialog(
                    onDismissRequest = vm::dismissBackupMessage,
                    confirmButton = { NikTvPrimaryActionButton(onClick = vm::dismissBackupMessage) { Text("OK") } },
                    title = { Text("NikTV backup") },
                    text = { Column {
                        Text(message)
                        if (message.startsWith("Could not")) CopyErrorDiagnostics(message, "Backup")
                    } }
                )
            }
            state.alternateSources?.let { sources -> AlternateSourceDialog(sources, vm::minimizeAlternateSources,
                vm::findAlternateSources, vm::chooseAlternateStream, vm::preferAlternateSeriesServer,
                vm::chooseAlternateSourcesManually, select = vm::selectAlternateSource, reopen = vm::reopenAlternateSources, pauseSearch = vm::toggleAlternateSearchPause, cancelSearch = vm::cancelAlternateSearch,
                searchMovieBox = vm::searchMovieBox, chooseMovieBox = vm::chooseMovieBoxTitle,
                closeMovieBox = vm::closeMovieBoxSearch, reset = { vm.resetTileSources(sources.request) }) }
            if (
                onScreenDpadEnabled &&
                appConfiguration.smallestScreenWidthDp < 600 &&
                !appContext.isTvLikeDevice(appConfiguration)
            ) {
                MovableOnScreenDpad(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(16.dp)
                )
            }
           }
          }
        }
    }
    }
}
