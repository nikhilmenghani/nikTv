package com.nikhil.niktv.discovery

import com.nikhil.niktv.discovery.components.*

import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.*

internal data class ProviderDetailNavigation(
    val openDiscovery: (DashboardSurface) -> Unit, val navigate: (String) -> Unit,
    val favorite: (FavoriteItem) -> Unit, val playEpisode: (DiscoveryCard, Int, Int) -> Unit,
    val recent: (RecentItem) -> Unit, val watched: (WatchedSeries, MediaItem) -> Unit,
    val category: (Category) -> Unit, val section: (TmdbHomeSection) -> Unit,
    val removeRecent: (RecentItem) -> Unit, val markWatched: (WatchedSeries, MediaItem) -> Unit,
    val dismissEpisode: (WatchedSeries, MediaItem) -> Unit,
    val playProvider: (MediaItem, List<MediaItem>, PlaybackQueueFilter) -> Unit)
internal val LocalProviderDetailNavigation = staticCompositionLocalOf<ProviderDetailNavigation?> { null }
internal val LocalProviderSynopsisActions = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }
internal val LocalProviderSynopsisPanel = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

internal val LocalProviderEpisodeControls = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }
internal val LocalProviderArtworkHost = staticCompositionLocalOf<((DiscoveryCard) -> Unit)?> { null }

@Composable
internal fun ProviderDetailArtwork(card: DiscoveryCard, reduceMotion: Boolean, movie: Boolean = true) {
    Box(Modifier.fillMaxSize()) {
        DiscoveryBackdrop(card, reduceMotion, Alignment.TopCenter, shaded = false)
        if (movie) Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to Color(0x99090B10), .55f to Color(0x66090B10), 1f to Color.Transparent)))
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to Color(0x99090B10), .16f to Color(0x33090B10), .36f to Color.Transparent,
            .64f to Color.Transparent, .84f to Color(0x33090B10), 1f to Color(0x99090B10))))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color(0xD9090B10), .3f to Color.Transparent,
            .6f to Color(0x33090B10), .84f to Color(0x99090B10), 1f to Color(0xFF090B10))))
    }
}

internal val LocalProviderMoreInfo = staticCompositionLocalOf<(() -> Unit)?> { null }
internal val LocalProviderInfoFocus = staticCompositionLocalOf<FocusRequester?> { null }

@Composable
internal fun DetailMoreActions(modifier: Modifier = Modifier, cast: (() -> Unit)? = null, related: (() -> Unit)? = null, trailer: DiscoveryCard? = null, extrasInSheet: Boolean = false) {
    val info = LocalProviderMoreInfo.current
    val infoFocus = LocalProviderInfoFocus.current
    var expanded by remember { mutableStateOf(false) }
    val anchor = remember { FocusRequester() }
    val host = LocalView.current
    var hadMenu by remember { mutableStateOf(false) }
    var extrasHandoff by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (expanded) hadMenu = true
        else if (hadMenu) {
            hadMenu = false
            // The new sheet owns return focus. Do not leave a menu restoration
            // request pending while the user is navigating its child window.
            if (extrasHandoff) { extrasHandoff = false; return@LaunchedEffect }
            repeat(30) { withFrameNanos { }; if (host.hasWindowFocus() && runCatching { anchor.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
        }
    }
    Box {
        DiscoveryAction("More", Icons.Default.MoreHoriz, iconOnly = true,
            modifier = modifier.focusRequester(anchor).then(infoFocus?.let { Modifier.focusRequester(it) } ?: Modifier)) { expanded = true }
        SeriesActionsMenu(expanded, { expanded = false }) {
            if (trailer != null) DiscoveryTrailerAction(trailer, sheetAction = true)
            info?.let { EpisodeSortMenuItem("More info", Icons.Default.Info) {
                extrasHandoff = extrasInSheet
                expanded = false
                it()
            } }
            cast?.let { EpisodeSortMenuItem("Cast", Icons.Default.People) { extrasHandoff = extrasInSheet; expanded = false; it() } }
            related?.let { EpisodeSortMenuItem("Related", Icons.Default.Movie) { extrasHandoff = extrasInSheet; expanded = false; it() } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderDetailSynopsis(overview: String?, title: String, remoteInfo: Boolean = false,
    requester: FocusRequester = remember { FocusRequester() }, up: (() -> Unit)? = null, down: (() -> Unit)? = null,
    reduceMotion: Boolean = false, actionsInHero: Boolean = false) {
    val actions = if (actionsInHero) null else LocalProviderSynopsisActions.current
    if (overview.isNullOrBlank() && actions == null) return
    var expanded by rememberSaveable(overview) { mutableStateOf(false) }
    var showInfo by remember(overview) { mutableStateOf(false) }
    var overflowing by remember(overview) { mutableStateOf(false) }
    val host = LocalView.current
    var hadInfo by remember { mutableStateOf(false) }
    LaunchedEffect(showInfo) {
        if (showInfo) hadInfo = true
        else if (hadInfo) {
            hadInfo = false
            repeat(30) { withFrameNanos { }; if (host.hasWindowFocus() && runCatching { requester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = if (remoteInfo) 24.dp else 20.dp, vertical = 6.dp)) {
        if (!overview.isNullOrBlank()) Box(Modifier.widthIn(max = if (remoteInfo) 880.dp else androidx.compose.ui.unit.Dp.Infinity).fillMaxWidth()
            .animateContentSize(tween(if (reduceMotion) 0 else 240, easing = FastOutSlowInEasing)).clipToBounds()) {
            if (actionsInHero) InlineEpisodeDescription(overview, expanded = expanded,
                style = MaterialTheme.typography.bodyMedium) { expanded = !expanded }
            else Text(overview, color = Color(0xFFD6D6DC), style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) overflowing = it.hasVisualOverflow })
        }
        if (remoteInfo || actions != null || (!actionsInHero && (expanded || overflowing))) FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (remoteInfo && !overview.isNullOrBlank()) DiscoveryAction("More info", Icons.Default.Info,
            modifier = Modifier.heightIn(min = 48.dp).focusRequester(requester).onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                    Key.DirectionUp -> { up?.invoke(); up != null }
                    Key.DirectionDown -> { down?.invoke(); down != null }
                    else -> false
                }
            }) { showInfo = true }
        else if (!actionsInHero && (expanded || overflowing)) DiscoveryAction(if (expanded) "Read less" else "Read more",
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            modifier = Modifier.heightIn(min = 48.dp)) { expanded = !expanded }
        actions?.invoke()
        }
    }
    if (showInfo) FullDescriptionDialog(title, overview.orEmpty().ifBlank { "No description is available for this series." }) { showInfo = false }
}

/** Provider identity is never replaced by the TMDB identity used for presentation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProviderDetailHeader(item: MediaItem, type: CatalogType, app: NikTvState?,
    play: () -> Unit, close: () -> Unit, favorite: () -> Unit, isFavorite: Boolean,
    openTmdbMovie: (TrendingMovie) -> Unit, openTmdbSeries: (TrendingSeries) -> Unit,
    playRequester: FocusRequester = remember { FocusRequester() },
    backRequester: FocusRequester = remember { FocusRequester() },
    down: () -> Unit = {}, playLabel: String = "Play", playEnabled: Boolean = true,
    progressLabel: String? = null, progressFraction: Float? = null, castUp: (() -> Unit)? = null, relatedUp: (() -> Unit)? = null,
    episodeDown: (() -> Unit)? = null,
    heroUp: (() -> Unit)? = null, topDown: (() -> Unit)? = null,
    synopsisRequester: FocusRequester = remember { FocusRequester() },
    synopsisUp: (() -> Unit)? = null, synopsisDown: (() -> Unit)? = null,
    synopsisAvailable: (Boolean) -> Unit = {},
    seasonCounts: (Map<Int, Int>) -> Unit = {},
    compactSeries: Boolean = false,
    showBackButton: Boolean = true,
    showMovieOptions: Boolean = true,
    initialCard: DiscoveryCard? = null,
    discoveryDetails: DiscoveryDetails? = null,
    metadataSource: DiscoveryDataSource? = null,
    openDiscoveryDetail: ((DiscoveryCard) -> Unit)? = null,
    episodeLoadMessage: String? = null,
    tools: @Composable RowScope.() -> Unit = {},
    layout: @Composable (hero: @Composable () -> Unit, castRow: @Composable () -> Unit, supplementary: @Composable () -> Unit,
        cast: (() -> Boolean)?, related: (() -> Boolean)?) -> Unit = { hero, castRow, supplementary, _, _ ->
        Column { hero(); if (type == CatalogType.MOVIES) { supplementary(); castRow() } else { castRow(); supplementary() } }
    }) {
    val context = LocalContext.current
    val navigation = LocalProviderDetailNavigation.current
    val configuration = LocalConfiguration.current
    val profile = app?.savedProfile?.cacheKey().orEmpty()
    val defaultRepository = remember(context, profile) { DiscoveryRepository(context, providerProfile = profile) }
    val repository = metadataSource ?: defaultRepository
    var metadata by remember(profile, item.id, type) {
        mutableStateOf(DiscoveryDetails(initialCard ?: providerDetailFallback(item, type)))
    }
    var related by remember(profile, item.id, type) { mutableStateOf(emptyList<DiscoveryCard>()) }
    var relatedLoading by remember(profile, item.id, type) { mutableStateOf(false) }
    var relatedFailed by remember(profile, item.id, type) { mutableStateOf(false) }
    var loading by remember(profile, item.id, type) { mutableStateOf(true) }
    var failed by remember(profile, item.id, type) { mutableStateOf(false) }
    var retry by remember(profile, item.id, type) { mutableIntStateOf(0) }
    var actor by remember(profile, item.id, type) { mutableStateOf<DiscoveryPerson?>(null) }
    var relatedDetail by remember(profile, item.id, type) { mutableStateOf<DiscoveryCard?>(null) }
    var movieOptions by remember(profile, item.id) { mutableStateOf(false) }
    var actorOrigin by remember { mutableStateOf<FocusRequester?>(null) }
    var relatedOrigin by remember(profile, item.id, type) { mutableStateOf<FocusRequester?>(null) }
    val actorPages = rememberSaveableStateHolder()
    val host = LocalView.current
    val scope = rememberCoroutineScope()
    val castEntry = remember { FocusRequester() }
    val relatedEntry = remember { FocusRequester() }
    val reduceMotion = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    LaunchedEffect(profile, item.id, type, item.externalTmdbId, retry, discoveryDetails) {
        if (discoveryDetails != null) {
            metadata = discoveryDetails; loading = false; failed = false
            return@LaunchedEffect
        }
        loading = true; failed = false
        val request = coroutineContext
        try {
            val result = repository.providerDetails(item, type) { cached -> request.ensureActive(); metadata = cached }
            request.ensureActive(); metadata = result
        } catch (cancel: CancellationException) { throw cancel }
          catch (_: Exception) { failed = true }
        finally { if (request.isActive) loading = false }
    }
    LaunchedEffect(profile, item.id, type, metadata.card.id, metadata.card.originalLanguage, metadata.card.genres) {
        related = emptyList()
        relatedLoading = metadata.card.id > 0
        relatedFailed = false
        if (metadata.card.id > 0) {
            val request = coroutineContext
            try { val result = repository.related(metadata.card); request.ensureActive(); related = relevantDiscoveryRecommendations(metadata.card, result) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { relatedFailed = true }
            finally { if (request.isActive) relatedLoading = false }
        }
    }
    fun focus(requester: FocusRequester, fallback: () -> Unit = down) {
        if (!runCatching { requester.requestFocus() }.getOrDefault(false)) fallback()
    }
    fun restoreActor() {
        // The originating tile remains mounted under the child window. Preserve
        // its focus before closing; a later request could steal the next key.
        runCatching { actorOrigin?.requestFocus() }
        actor = null
    }
    fun dismissRelated() {
        if (actor == null) runCatching { relatedOrigin?.requestFocus() }
        relatedDetail = null
    }
    val people = metadata.cast.filter { (it.id ?: 0) > 0 }.distinctBy { it.id }
    LaunchedEffect(profile, item.id, metadata.seasonEpisodeCounts) { seasonCounts(metadata.seasonEpisodeCounts) }
    LaunchedEffect(profile, item.id, metadata.card.overview) { synopsisAvailable(!metadata.card.overview.isNullOrBlank()) }
    val television = context.isTvLikeDevice(configuration)
    val seriesDetail = type == CatalogType.SERIES
    val phone = if (seriesDetail) configuration.usesSeriesPhoneLayout(television)
        else usesDiscoveryPhoneLayout(configuration, television)
    val landscape = if (seriesDetail) configuration.screenWidthDp >= 600 || television else !phone
    val shortLandscapeSeries = seriesDetail && configuration.usesShortWideLayout(television)
    val shortWide = !seriesDetail && configuration.usesShortWideLayout(television)
    val wideSeries = seriesDetail && !phone
    val tabletSeriesOverlay = wideSeries
    var artworkHostTop by remember(item.id, type) { mutableFloatStateOf(0f) }
    var episodePanelTop by remember(item.id, type) { mutableStateOf<Float?>(null) }
    var seriesArtwork by remember(item.id, type) { mutableStateOf<String?>(null) }
    LaunchedEffect(metadata.card.backdrop, metadata.card.poster, loading, wideSeries) {
        if (wideSeries && seriesArtwork == null) {
            // A provider portrait is a fallback, not an intermediate wide hero.
            // Keep the first resolved framing for this visit instead of zooming
            // from the provider poster to a newly loaded landscape backdrop.
            seriesArtwork = metadata.card.backdrop ?: metadata.card.poster.takeIf { !loading }
        }
    }
    val externalArtworkHost = LocalProviderArtworkHost.current
    SideEffect { externalArtworkHost?.invoke(metadata.card) }
    val artworkHeight = detailDiscoveryHeroHeight(phone, television)
    val heroHeight = if (compactSeries && phone)
        (configuration.screenHeightDp * .30f).dp.coerceAtLeast(220.dp)
        else if (tabletSeriesOverlay) (configuration.screenHeightDp * .32f).dp else artworkHeight
    var compactInfoOpen by remember(item.id) { mutableStateOf(false) }
    val compactInfoRequester = remember(item.id) { FocusRequester() }
    if (compactInfoOpen) FullDescriptionDialog(metadata.card.title,
        metadata.card.overview.orEmpty().ifBlank { "No description is available for this series." }) {
        compactInfoOpen = false
        scope.launch {
            repeat(30) {
                withFrameNanos { }
                if (host.hasWindowFocus() && runCatching {
                    (if (wideSeries || compactSeries) synopsisRequester else compactInfoRequester).requestFocus()
                }.getOrDefault(false)) return@launch
            }
        }
    }
    val toolbar: @Composable () -> Unit = {
        CompositionLocalProvider(LocalMobileGlassEnabled provides true) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).onPreviewKeyEvent { event ->
                if ((wideSeries || compactSeries) && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                    if (topDown != null) { topDown(); true } else runCatching { playRequester.requestFocus() }.getOrDefault(false)
                } else false
            },
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showBackButton) DiscoveryAction("Back", Icons.AutoMirrored.Filled.ArrowBack, iconOnly = true,
                    focusHint = false,
                    modifier = Modifier.focusRequester(backRequester), onClick = close)
                Box(Modifier.weight(1f).align(Alignment.CenterVertically), contentAlignment = Alignment.Center) {
                    if (wideSeries && episodeLoadMessage != null) {
                        Surface(shape = RoundedCornerShape(16.dp), color = Color(0xDC151922)) {
                            EpisodeLoadStatus(episodeLoadMessage, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                }
                tools()
                if (type == CatalogType.MOVIES && showMovieOptions) Box {
                    DiscoveryAction("Movie options", Icons.Default.MoreHoriz, iconOnly = true) { movieOptions = true }
                    ModernTileActionsMenu(movieOptions, isFavorite, dismiss = { movieOptions = false }, toggleFavorite = favorite,
                        clear = null, trailerItem = item.copy(externalTmdbId = metadata.card.id.takeIf { it > 0 } ?: item.externalTmdbId),
                        recommendationItem = item, recommendationType = type,
                        onTrailerReturned = { runCatching { playRequester.requestFocus() }.getOrDefault(false) })
                }
            }
            if (phone) CompositionLocalProvider(LocalMobileGlassEnabled provides true) {
            }
        }
        }
    }
    val hero: @Composable () -> Unit = {
        if (shortLandscapeSeries) {
            CompositionLocalProvider(LocalMobileGlassEnabled provides false,
                LocalDiscoveryHeaderActionSizing provides true, LocalCollapsingDiscoveryActions provides false) {
                Column(Modifier.fillMaxWidth().heightIn(min = (configuration.screenHeightDp * .34f).dp.coerceIn(112.dp, 140.dp))
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DiscoveryAction("Back", Icons.AutoMirrored.Filled.ArrowBack, iconOnly = true,
                            focusHint = false,
                            modifier = Modifier.focusRequester(backRequester), onClick = close)
                        Column(Modifier.weight(1f)) {
                            Text(metadata.card.title, color = Color.White, style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (episodeLoadMessage != null) EpisodeLoadStatus(episodeLoadMessage)
                            else Text(discoveryDetailMetadata(metadata.card).joinToString(" · "),
                                color = Color.LightGray, style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        tools()
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                            Key.DirectionDown -> { down(); true }
                            Key.DirectionUp -> { if (heroUp != null) heroUp() else runCatching { backRequester.requestFocus() }; true }
                            else -> false
                        }
                    }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            DiscoveryAction(if (playLabel.startsWith("Resume ")) "Resume" else playLabel, Icons.Default.PlayArrow, selected = true, enabled = playEnabled,
                                modifier = Modifier.focusRequester(playRequester), onClick = play)
                            DiscoveryAction(if (isFavorite) "In My List" else "Add to My List",
                                if (isFavorite) Icons.Default.Check else Icons.Default.Add, iconOnly = true, onClick = favorite)
                            if (type != CatalogType.SERIES) DiscoveryTrailerAction(metadata.card, iconOnly = true)
                            LocalProviderSynopsisActions.current?.invoke()
                        }
                        LocalProviderEpisodeControls.current?.invoke()
                    }
                    progressLabel?.let { status ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(status, color = Color.LightGray, style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            progressFraction?.let { fraction -> LinearProgressIndicator(progress = { fraction },
                                modifier = Modifier.width(112.dp).height(2.dp), color = Color(0xFFE50925),
                                trackColor = Color(0xFF343842), drawStopIndicator = {}) }
                        }
                    }
                    LocalProviderSynopsisPanel.current?.invoke()
                }
            }
        } else if (!wideSeries && compactSeries) {
            DiscoveryCompactPhoneSeriesHero(metadata.card, heroHeight, reduceMotion, toolbar) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                            Key.DirectionDown -> { down(); true }
                            Key.DirectionUp -> { heroUp?.invoke(); heroUp != null }
                            else -> false
                        }
                    }) {
                    DiscoveryAction(playLabel, Icons.Default.PlayArrow, selected = true, iconOnly = true,
                        enabled = playEnabled, modifier = Modifier.focusRequester(playRequester), onClick = play)
                    DiscoveryAction(if (isFavorite) "In My List" else "Add to My List",
                        if (isFavorite) Icons.Default.Check else Icons.Default.Add, iconOnly = true, onClick = favorite)
                    LocalProviderSynopsisActions.current?.invoke()

                }
                progressLabel?.let { Text(it, color = Color.LightGray, style = MaterialTheme.typography.labelSmall) }
                progressFraction?.let { fraction -> LinearProgressIndicator(progress = { fraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp), color = Color(0xFFE50925),
                    trackColor = Color(0xFF343842), drawStopIndicator = {}) }
            }
            LocalProviderSynopsisPanel.current?.invoke()
        } else {
        Column(Modifier.fillMaxWidth().then(if (tabletSeriesOverlay || externalArtworkHost != null) Modifier else Modifier.background(Color(0xFF090B10)))) {
            Box(Modifier.fillMaxWidth()) {
            if (!phone && !tabletSeriesOverlay && externalArtworkHost == null) Box(Modifier.matchParentSize()) {
                ProviderDetailArtwork(metadata.card, reduceMotion, movie = type == CatalogType.MOVIES)
            }
            Column {
            if (!phone) toolbar()
            DiscoveryHero(metadata.card, null, heroHeight, landscape,
                compact = shortWide || (television && (wideSeries || configuration.screenHeightDp < 480)), detail = true, loading = false,
                stableSeriesHero = wideSeries,
                trailingActions = if (wideSeries) LocalProviderEpisodeControls.current else null,
                inList = isFavorite, playRequester = playRequester, infoRequester = remember { FocusRequester() },
                play = play, add = favorite, info = {}, onFocus = {},
                onDown = { if (type == CatalogType.SERIES) down() else if (related.isNotEmpty()) focus(relatedEntry) else if (people.isNotEmpty()) focus(castEntry) else down() },
                onUp = { if (wideSeries) { if (heroUp != null) { heroUp(); true } else runCatching { backRequester.requestFocus() }.getOrDefault(false) } else false },
                previous = {}, next = {}, carousel = false, index = 0, count = 0, playLabel = playLabel, playEnabled = playEnabled,
                portraitPhone = phone, phoneHeader = if (phone) toolbar else null, showTrailerAction = false, inlineCategoryActions = type == CatalogType.MOVIES, showSynopsis = !wideSeries, compactDetail = true,
                categoryActions = ({
                    val extraActions = LocalProviderSynopsisActions.current
                    if (extraActions != null) extraActions()
                    else DetailMoreActions(cast = if (people.isNotEmpty()) ({ focus(castEntry) }) else null,
                        related = if (related.isNotEmpty()) ({ focus(relatedEntry) }) else null,
                        trailer = metadata.card.takeUnless { it.adult })
                    if (!wideSeries) LocalProviderEpisodeControls.current?.invoke()
                }))
            progressLabel?.let {
                Column(Modifier.fillMaxWidth().padding(horizontal = if (phone) 20.dp else 32.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(it, color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                    progressFraction?.let { fraction -> LinearProgressIndicator(progress = { fraction },
                        modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().height(3.dp),
                        color = Color(0xFFE50925), trackColor = Color(0xFF343842), drawStopIndicator = {}) }
                }
            }
            }
            }
            // Expanded panels must not change the artwork bounds or its fade positions.
            LocalProviderSynopsisPanel.current?.let { panel ->
                Column(Modifier.fillMaxWidth().padding(horizontal = if (wideSeries) 24.dp else 20.dp)) { panel() }
            }
            Box(Modifier.fillMaxWidth().height(4.dp).padding(horizontal = 24.dp)) {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (failed) DiscoveryAction("Retry TMDB details", Icons.Default.Refresh, modifier = Modifier.padding(horizontal = 24.dp)) { retry++ }
            if (!loading && !failed && metadata.card.id <= 0) Text("TMDB details were not matched. You can still play this title.",
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
        }
        }
    }
    val castRow: @Composable () -> Unit = {
        val sheetClose = LocalSeriesExtrasClose.current
        Column(Modifier.fillMaxWidth().then(if (type == CatalogType.MOVIES) Modifier.background(Color(0xFF090B10)) else Modifier)) {
            if (people.isNotEmpty()) {
                if (type != CatalogType.SERIES) Text("Cast", Modifier.padding(start = 24.dp, top = 18.dp), color = Color.White, fontWeight = FontWeight.Bold)
                if (sheetClose != null) {
                    val targets = remember { mutableMapOf<Int, FocusRequester>() }
                    SeriesExtrasCollection(people, key = { it.id.toString() }, requester = { index, person ->
                        if (index == 0) castEntry else targets.getOrPut(person.id!!) { FocusRequester() }
                    }) { _, person, cell ->
                        val target = if (person == people.first()) castEntry else targets.getValue(person.id!!)
                        DiscoveryCastTile(person, cell) { actorOrigin = target; actor = person }
                    }
                } else LazyRow(Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) { if (sheetClose != null) focus(sheetClose) else if (castUp != null) castUp() else if (type == CatalogType.SERIES) down() else focus(if (related.isNotEmpty()) relatedEntry else playRequester); true }
                    else if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        if (sheetClose != null) false else if (type == CatalogType.SERIES) { (episodeDown ?: down)(); true } else false
                    } else false
                }, contentPadding = if (type == CatalogType.MOVIES) PaddingValues(24.dp) else PaddingValues(start = if (phone) 14.dp else 24.dp, end = if (phone) 14.dp else 24.dp,
                    top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(if (type == CatalogType.MOVIES) 16.dp else 12.dp)) {
                    itemsIndexed(people, key = { _, person -> person.id!! }) { index, person ->
                        val requester = if (index == 0) castEntry else remember(person.id) { FocusRequester() }
                        DiscoveryCastTile(person, Modifier.focusRequester(requester)) {
                            actorOrigin = requester; actor = person
                        }
                    }
                }
            }
        }
    }
    val supplementary: @Composable () -> Unit = {
        val sheetClose = LocalSeriesExtrasClose.current
        Column(Modifier.fillMaxWidth().then(if (type == CatalogType.MOVIES) Modifier.background(Color(0xFF090B10)) else Modifier)) {
            if (related.isNotEmpty()) {
                if (type != CatalogType.SERIES) Text("Related", Modifier.padding(start = if (phone) 16.dp else 24.dp, top = 4.dp), color = Color.White,
                    fontSize = if (phone) 19.sp else 16.sp, lineHeight = if (phone) 24.sp else 20.sp, fontWeight = FontWeight.SemiBold)
                if (sheetClose != null) {
                    val targets = remember { mutableMapOf<String, FocusRequester>() }
                    SeriesExtrasCollection(related, key = { it.key }, requester = { index, card ->
                        if (index == 0) relatedEntry else targets.getOrPut(card.key) { FocusRequester() }
                    }) { _, card, cell ->
                        val target = if (card == related.first()) relatedEntry else targets.getValue(card.key)
                        var alternateOpen by remember(card.key) { mutableStateOf(false) }
                        val subtitle = listOfNotNull(card.date?.take(4), card.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString(" · ")
                        SeriesRelatedPosterTile(card.title, subtitle, card.poster,
                            modifier = cell, onClick = {
                                if (openDiscoveryDetail != null) openDiscoveryDetail(card)
                                else { relatedOrigin = target; relatedDetail = card }
                            }, onLongClick = { alternateOpen = true })
                        AlternateSourceOnlyMenu(alternateOpen, card.media,
                            if (card.series) CatalogType.SERIES else CatalogType.MOVIES, dismiss = { alternateOpen = false })
                    }
                } else LazyRow(Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) { if (sheetClose != null) focus(sheetClose) else if (relatedUp != null) relatedUp() else if (type == CatalogType.SERIES) down() else focus(playRequester); true }
                    else if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) { if (sheetClose != null) false else { if (type == CatalogType.SERIES) (episodeDown ?: down)() else if (people.isNotEmpty()) focus(castEntry); true } } else false
                }, contentPadding = PaddingValues(start = if (phone) 16.dp else 24.dp, end = if (phone) 16.dp else 24.dp, top = 10.dp, bottom = if (phone) 12.dp else 4.dp), horizontalArrangement = Arrangement.spacedBy(if (phone) 10.dp else 12.dp)) {
                    itemsIndexed(related, key = { _, card -> card.key }) { index, card ->
                        val requester = remember(card.key, index == 0) { if (index == 0) relatedEntry else FocusRequester() }
                        var alternateOpen by remember(card.key) { mutableStateOf(false) }
                        Box {
                        val posterWidth = if (phone) phoneDiscoveryPosterWidth(configuration.screenWidthDp).dp
                            else if (type == CatalogType.MOVIES || shortWide) discoveryPosterWidth(configuration.screenWidthDp.toFloat(), configuration.screenHeightDp.toFloat()).dp else 112.dp
                        val subtitle = listOfNotNull(card.date?.take(4), card.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString(" · ")
                        val openRelated: () -> Unit = {
                            if (openDiscoveryDetail != null) openDiscoveryDetail(card)
                            else { relatedOrigin = requester; relatedDetail = card }
                        }
                        if (type == CatalogType.MOVIES && !phone) DiscoveryPosterTile(card.title, card.poster, subtitle, posterWidth,
                            source = DiscoveryTileSource.TMDB, reduceMotion = reduceMotion, modifier = Modifier.focusRequester(requester),
                            onClick = openRelated, onLongClick = { alternateOpen = true })
                        else DiscoveryPhoneMediaCard(card.title, card.poster, subtitle, posterWidth,
                            source = DiscoveryTileSource.TMDB,
                            wide = false, modifier = Modifier.focusRequester(requester),
                            onClick = openRelated, onLongClick = { alternateOpen = true }, onFocus = {})
                        AlternateSourceOnlyMenu(alternateOpen, card.media,
                            if (card.series) CatalogType.SERIES else CatalogType.MOVIES, dismiss = { alternateOpen = false })
                        }
                    }
                }
            } else if (type == CatalogType.SERIES) {
                var focused by remember { mutableStateOf(false) }
                Surface(Modifier.fillMaxWidth().padding(horizontal = if (phone) 14.dp else 24.dp, vertical = 8.dp)
                    .focusRequester(relatedEntry).onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) false
                        else when (event.key) {
                            Key.DirectionUp -> { if (sheetClose != null) focus(sheetClose) else relatedUp?.invoke(); true }
                            Key.DirectionDown -> { if (sheetClose != null) false else { (episodeDown ?: down)(); true } }
                            else -> false
                        }
                    }.focusable(), shape = RoundedCornerShape(10.dp), color = Color(0xFF181C24),
                    border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF454B58))) {
                    Text(when {
                        loading || relatedLoading -> "Loading recommendations…"
                        failed || relatedFailed -> "Recommendations could not be loaded. Try again later."
                        else -> "No relevant recommendations available."
                    }, Modifier.padding(20.dp), color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().then(if (shortLandscapeSeries) Modifier.clipToBounds() else Modifier)
        .then(if (tabletSeriesOverlay) Modifier.onGloballyPositioned {
            artworkHostTop = it.positionInWindow().y
        } else Modifier)) {
    if (tabletSeriesOverlay) {
        // Use Torrent's full-viewport backdrop preparation and single overlay.
        // Stacking the episode-anchored Home fade here blackened the lower rows early.
        DiscoveryBackdropArtwork(seriesArtwork, reduceMotion)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .25f to Color.Transparent, .46f to Color(0x40090B10),
            .75f to Color(0xB3090B10), 1f to Color(0xFF090B10))))
    }
    CompositionLocalProvider(LocalMobileGlassEnabled provides true,
        LocalSeriesEpisodePanelTop provides if (tabletSeriesOverlay) ({ top: Float -> episodePanelTop = top }) else null,
        LocalDetailActionGlass provides true,
        LocalSeriesTrailer provides metadata.card.takeIf { type == CatalogType.SERIES && !it.adult },
        LocalProviderMoreInfo provides metadata.card.overview?.takeIf(String::isNotBlank)?.let { { compactInfoOpen = true } },
        // Description now lives in More in every series layout. Keep the
        // existing synopsis navigation route attached to that surviving button.
        LocalProviderInfoFocus provides synopsisRequester,
        LocalSeriesArtworkGlass provides (tabletSeriesOverlay && !shortLandscapeSeries)) {
    layout(hero, castRow, supplementary,
        if (people.isEmpty()) null else ({ runCatching { castEntry.requestFocus() }.getOrDefault(false) }),
        if (type != CatalogType.SERIES && related.isEmpty()) null else ({ runCatching { relatedEntry.requestFocus() }.getOrDefault(false) }))
    }
    }
    actor?.takeIf { relatedDetail == null }?.let { person ->
        actorPages.SaveableStateProvider("actor:${person.id}") {
            DiscoveryActorDialog(person, load = repository::actorCredits, loadInfo = repository::actorInfo,
                close = ::restoreActor, reduceMotion = reduceMotion, open = {
                    if (it.key == metadata.card.key) restoreActor()
                    else if (openDiscoveryDetail != null) { actor = null; openDiscoveryDetail(it) }
                    else relatedDetail = it
                })
        }
    }
    relatedDetail?.takeIf { navigation != null && app != null }?.let { card ->
        val nav = requireNotNull(navigation)
        val providerApp = requireNotNull(app)
        Dialog(onDismissRequest = ::dismissRelated, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val vm: DiscoveryViewModel = viewModel(key = "provider-related:$profile:${item.id}:${card.key}")
            ProviderRelatedDetailRoute(profile, card, vm, close = ::dismissRelated) {
            DiscoveryPreviewScreen(providerApp, if (card.series) DashboardSurface.SERIES else DashboardSurface.MOVIES,
                selectSurface = { relatedDetail = null; close(); nav.openDiscovery(it) }, exit = { relatedDetail = null },
                navigate = { relatedDetail = null; close(); nav.navigate(it) },
                playCard = { selected -> relatedDetail = null; if (selected.series) openTmdbSeries(TrendingSeries(selected.show())) else openTmdbMovie(TrendingMovie(selected.movie())) },
                playEpisode = { selected, season, number -> relatedDetail = null; close(); nav.playEpisode(selected, season, number) },
                openRecent = nav.recent, openWatched = nav.watched,
                toggleFavorite = nav.favorite, openCategory = { relatedDetail = null; close(); nav.category(it) },
                openSection = { relatedDetail = null; close(); nav.section(it) }, removeRecent = nav.removeRecent,
                markWatched = nav.markWatched, dismissEpisode = nav.dismissEpisode, vm = vm, honorLandingNavigation = false)
            }
        }
    }
}

/** Wait for the selected detail to reach the UI before treating null as Back. The
 * initialization coroutine can complete before collectAsState publishes that detail. */
@Composable
internal fun ProviderRelatedDetailRoute(profile: String, card: DiscoveryCard, vm: DiscoveryViewModel,
    close: () -> Unit, content: @Composable () -> Unit) {
    val current by vm.state.collectAsState()
    var detailObserved by remember(vm, profile, card.key) { mutableStateOf(false) }
    val currentClose by rememberUpdatedState(close)
    LaunchedEffect(vm, profile, card.key) {
        vm.bind(profile, if (card.series) DashboardSurface.SERIES else DashboardSurface.MOVIES, emptyList())
        // The ViewModel survives dialog disposal. Reopening a credit is a new
        // root visit, not another copy of the old detail on its retained stack.
        vm.openRootDetails(card)
    }
    LaunchedEffect(vm, profile, card.key, current.detail?.key) {
        if (current.detail != null) detailObserved = true
        else if (detailObserved) currentClose()
    }
    content()
}

@Composable
internal fun ProviderMovieDetailDialog(app: NikTvState, selected: ProviderMovieDetails,
    play: () -> Unit, close: () -> Unit, favorite: (FavoriteItem) -> Unit,
    download: (MediaItem, CatalogType, MediaItem?) -> Unit,
    removeDownload: (MediaItem, CatalogType) -> Unit,
    openTmdbMovie: (TrendingMovie) -> Unit, openTmdbSeries: (TrendingSeries) -> Unit) {
    val requester = remember(selected.item.id) { FocusRequester() }
    val saved = FavoriteItem(FavoriteKind.MOVIE, selected.item, profileKey = selected.profile)
    val downloadEntry = app.offlineDownloads.firstOrNull {
        it.profileKey == selected.profile && it.catalogType == CatalogType.MOVIES && it.media.id == selected.item.id
    }
    var confirmDeletion by remember(downloadEntry) { mutableStateOf(false) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        StableTileFocusViewport {
            LazyColumn(Modifier.fillMaxSize().background(Color(0xFF090B10)).safeDrawingPadding()) {
                item {
                    ProviderDetailHeader(selected.item, CatalogType.MOVIES, app, play, close,
                        favorite = { favorite(saved) }, isFavorite = app.favorites.any { it.key == saved.key },
                        openTmdbMovie = { close(); openTmdbMovie(it) }, openTmdbSeries = { close(); openTmdbSeries(it) }, playRequester = requester,
                        tools = {
                            if (downloadEntry != null)
                                DiscoveryAction("Remove download", Icons.Default.Delete) { confirmDeletion = true }
                            else DiscoveryAction("Download", Icons.Default.Download) { download(selected.item, CatalogType.MOVIES, null) }
                        })
                }
            }
        }
        if (confirmDeletion) DeleteDownloadDialog(
            name = selected.item.title,
            onDismiss = { confirmDeletion = false },
            onConfirm = { confirmDeletion = false; removeDownload(selected.item, CatalogType.MOVIES) }
        )
        LaunchedEffect(selected.item.id) { repeat(12) { withFrameNanos { }; if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    }
}
