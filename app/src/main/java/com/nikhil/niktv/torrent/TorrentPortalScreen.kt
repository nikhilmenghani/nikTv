package com.nikhil.niktv.torrent

import androidx.compose.runtime.saveable.rememberSaveable

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.view.KeyEvent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.discovery.components.FullDescriptionDialog
import com.nikhil.niktv.discovery.components.ModernEpisodeCard
import com.nikhil.niktv.model.PlaybackProgress
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.TmdbHomeSection
import com.nikhil.niktv.model.DashboardSurface
import com.nikhil.niktv.model.tmdbCategoryPairs
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TorrentPortalScreen(model: TorrentPortalViewModel, profile: String, onProfiles: () -> Unit, onClose: () -> Unit,
    portalEntryFocus: FocusRequester? = null, seriesMetadataSource: DiscoveryDataSource? = null,
    offlineDownloads: (@Composable (close: () -> Unit) -> Unit)? = null) {
    val state by model.state.collectAsState()
    val configuration = LocalConfiguration.current
    val television = LocalContext.current.isTvLikeDevice(configuration)
    val phone = configuration.usesPhoneLayout(television)
    val easy = LocalViewerLayout.current == com.nikhil.niktv.data.ViewerLayout.EASY
    val short = configuration.usesShortWideLayout(television)
    var sourceProviderFilter by remember(state.title?.key, state.episode?.seasonNumber,
        state.episode?.episodeNumber, state.directSearchRevision) { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf(false) }
    val torrentFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { manual = false; model.openTorrentFile(uri) }
    }
    var categories by remember { mutableStateOf(false) }
    var configure by remember { mutableStateOf(false) }
    var browseMenu by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(false) }
    val modernSearch = com.nikhil.niktv.ui.SearchLayoutPreferences.rememberModern()
    val legacySearchPage = !phone && !modernSearch && searchExpanded && state.title == null
    val searchActivationState = remember { PortalSearchActivation() }
    var searchActivation by remember { mutableIntStateOf(0) }
    var searchOwnsFocus by remember { mutableStateOf(false) }
    var searchOriginSurface by remember { mutableStateOf(state.surface) }
    var presentedCard by remember(state.surface) { mutableStateOf<DiscoveryCard?>(null) }
    var feedFocused by remember { mutableStateOf(false) }
    var sourceOptions by remember { mutableStateOf<TorrentSource?>(null) }
    var libraryOptions by remember { mutableStateOf<Pair<TorrentLibraryEntry, String>?>(null) }
    var alternateOptions by remember { mutableStateOf<Pair<AlternateSourceRequest, String>?>(null) }
    val playAlternate = LocalPlayAlternateSource.current
    val searchAlternate = LocalSearchAlternateSource.current
    val searchMovieBox = LocalSearchMovieBox.current
    val portals = LocalDirectPortalActions.current
    val viewer = LocalSelectedUserProfile.current
    val viewerName = viewer?.name ?: profile
    val viewerAvatar = viewer?.avatar?.ifBlank { viewer.name.take(1).uppercase() }
        ?: profile.take(1).ifBlank { "N" }
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    val homeFocusRestorer = remember(state.surface) { NativeDiscoveryFocusRestorer() }
    fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }
    val view = LocalView.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val imeVisible = WindowInsets.isImeVisible
    val menuKeyboard = LocalSoftwareKeyboardController.current
    val menuIme = WindowInsets.ime
    val menuDensity = LocalDensity.current
    var awaitingMenu by remember { mutableStateOf(false) }
    // Visibility can flip before the final IME inset animation frame.
    if (awaitingMenu && !imeVisible && menuIme.getBottom(menuDensity) == 0) {
        LaunchedEffect(Unit) {
            awaitingMenu = false
            browseMenu = true
        }
    }
    val parking = remember { DiscoveryFocusParking() }
    val parkingRequester = remember { FocusRequester() }
    var enteringRoute by remember { mutableStateOf(false) }
    var explicitEntry by remember { mutableStateOf<String?>(null) }
    var focusedTitle by remember { mutableStateOf<String?>(null) }
    var focusedHome by remember(state.surface) { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    var bottomChrome by remember { mutableStateOf(0.dp) }
    val chromeDensity = LocalDensity.current
    var glassSource by remember { mutableStateOf<MobileGlassSource?>(null) }
    val publishGlass = remember { { source: MobileGlassSource? -> glassSource = source } }

    // The lists keep their own state across title/source/modal changes, and the
    // activity's saveable owner retains it while the player covers this screen.
    val titlesScroll = rememberLazyGridState()
    var collectionFooterFocused by remember(state.homeCollection?.key) { mutableStateOf(false) }
    val libraryScroll = rememberLazyGridState()
    val homeSavedState = rememberSaveableStateHolder()
    val episodesScroll = rememberLazyGridState()
    val episodeRail = rememberSeriesEpisodeViewport("torrent:$profile:${state.title?.key}:${state.season}", 1)
    var usingEpisodeRail by remember { mutableStateOf(false) }
    fun visibleEpisodeIndices(): List<Int> = if (usingEpisodeRail) episodeRail.list.layoutInfo.visibleItemsInfo.map { it.index }
        else episodesScroll.layoutInfo.visibleItemsInfo.map { it.index }
    fun requestEpisodeScroll(index: Int) {
        if (usingEpisodeRail) episodeRail.list.requestScrollToItem(index) else episodesScroll.requestScrollToItem(index)
    }
    suspend fun scrollEpisodeTo(index: Int) {
        if (usingEpisodeRail) episodeRail.list.scrollToItem(index) else episodesScroll.scrollToItem(index)
    }
    var presentedEpisodes by remember(state.title?.key, state.season) { mutableStateOf(state.episodes) }
    var episodeFilter by rememberSaveable(state.title?.key) { mutableStateOf(TorrentEpisodeFilter.ALL) }
    val sourcesScroll = rememberLazyListState()
    val downloadsScroll = rememberLazyListState()
    var queueOpen by rememberSaveable(state.downloadsOpen) { mutableStateOf(false) }
    val transferOpen = state.transfer != null || state.files.isNotEmpty()
    val browsingFeeds = !legacySearchPage && state.title == null && state.browsingFeeds
    val homeHeroes = remember(state.homeData.shelves, torrentCurrentDate()) { state.homeData.heroes }
    val homeHero = homeHeroes.getOrNull(state.homeData.heroIndex) ?: homeHeroes.firstOrNull()
    val reduceMotion = Settings.Global.getFloat(LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val libraryEntries = if (state.libraryPage == TorrentLibraryPage.CONTINUE_WATCHING) state.library.continueWatching else state.library.saved
    val myListSelected = state.libraryPage == TorrentLibraryPage.MY_LIST && !state.downloadsOpen
    val browseTab = state.surface.takeUnless { myListSelected }
    val routeEntry = state.returnFocus ?: explicitEntry ?: when {
        state.title?.series == true -> "season"
        state.title?.series == false -> "movie-sources"
        state.title != null -> "details-back"
        state.downloadsOpen -> "downloads-back"
        state.libraryPage != null -> "library-back"
        state.homeCollection != null -> "collection-back"
        browsingFeeds && homeHero != null -> "home:hero"
        else -> "search"
    }
    val entryPending = !transferOpen && (state.returnFocus != null || explicitEntry != null || (!view.isInTouchMode && enteringRoute))
    val entryPolicy = remember(routeEntry, entryPending) { InitialFocusEntry() }
    fun requestRouteEntry(): Boolean {
        if (searchOwnsFocus || !entryPending || !windowFocused || routeEntry == "search" && imeVisible) return false
        val targetKey = when {
            !easy && browsingFeeds && state.title == null && routeEntry.startsWith("home:") && routeEntry != "home:hero" -> "home:native"
            phone && !easy && myListSelected && routeEntry.startsWith("library:") -> "library-native"
            else -> routeEntry
        }
        val target = requesters[targetKey] ?: return false
        // onPlaced and SideEffect can still hold the previous composition's
        // pending target after a successful handoff. They must share the same
        // one-shot owner as onEnter, rather than reclaiming the old tile later.
        return entryPolicy.request {
            val success = if (targetKey == "home:native") homeFocusRestorer.restore()
                else runCatching { target.requestFocus() }.getOrDefault(false)
            traceTorrentFocus { "entry target=$targetKey success=$success explicit=$explicitEntry returning=${state.returnFocus}" }
            if (success) {
                enteringRoute = false
                explicitEntry = null
                if (state.returnFocus != null) model.focusRestored()
            }
            success
        }
    }
    fun entryModifier(key: String) = Modifier.focusRequester(requester(key)).onPlaced {
        if (entryPending && routeEntry == key) requestRouteEntry()
    }.onFocusChanged { traceTorrentFocus { "focus key=$key focused=${it.isFocused} pending=$entryPending entry=$routeEntry" } }
    fun navigate(action: () -> Unit) {
        searchOwnsFocus = false
        explicitEntry = null
        if (!view.isInTouchMode) {
            enteringRoute = true
            // The old tile is about to unmount. Retain focus in the same
            // non-navigable handoff owner used by discovery until the new
            // route's real target attaches, so Profile cannot become a fallback.
            parking.request { runCatching { parkingRequester.requestFocus() }.getOrDefault(false) }
        }
        action()
    }
    fun handoff(key: String, action: () -> Unit) {
        traceTorrentFocus { "handoff target=$key touch=${view.isInTouchMode}" }
        searchOwnsFocus = false
        if (!view.isInTouchMode) {
            explicitEntry = key
            enteringRoute = true
            parking.request { runCatching { parkingRequester.requestFocus() }.getOrDefault(false) }
        }
        action()
    }
    if (state.downloadsOpen && queueOpen && offlineDownloads != null) {
        val close = { handoff("download-queue") {
            model.focusRestored()
            queueOpen = false
        } }
        BackHandler(onBack = close)
        Box(Modifier.fillMaxSize().navigationBarsPadding()) { offlineDownloads(close) }
        return
    }
    fun finishSearch(collapse: Boolean = true) {
        searchOwnsFocus = false
        // A visible touch editor keeps ownership after the IME closes.
        // Parking focus here races the user's next tap with header restoration.
        if (!view.isInTouchMode) {
            explicitEntry = "search"
            enteringRoute = true
            parking.request { runCatching { parkingRequester.requestFocus() }.getOrDefault(false) }
        }
        if (collapse) searchExpanded = false
    }
    fun back() {
        if (state.title == null && (searchExpanded || state.query.isNotBlank())) {
            finishSearch()
            if (state.query.isNotBlank()) {
                if (state.homeCollection != null || state.libraryPage != null || state.downloadsOpen) model.query("")
                else model.cancelSearch(searchOriginSurface)
            }
        }
        else navigate { if (!model.back()) onClose() }
    }
    fun search() {
        if (!searchExpanded) searchOriginSurface = state.surface
        if (!searchExpanded && !phone && !modernSearch) model.beginSearchPage()
        searchExpanded = true; searchActivation++
    }
    fun editSearch() {
        // Explicit editing supersedes restoration to the result that opened
        // details, including a result which is still outside the lazy viewport.
        searchOwnsFocus = true
        enteringRoute = false
        explicitEntry = null
        model.focusRestored()
    }
    fun openRoot(surface: DashboardSurface) {
        searchOwnsFocus = false
        searchOriginSurface = surface
        searchExpanded = false
        if (surface == DashboardSurface.HOME) model.home() else model.type(surface == DashboardSurface.SERIES)
    }
    fun openMyList() {
        searchOwnsFocus = false
        searchExpanded = false
        model.openLibraryPage(TorrentLibraryPage.MY_LIST, "my-list-tab")
    }
    fun closeCategories() {
        runCatching { requester("tmdb-categories").requestFocus() }
        categories = false
    }
    LaunchedEffect(state.notice) {
        state.notice?.let { snackbar.showSnackbar(it, duration = SnackbarDuration.Short); model.dismissNotice() }
    }
    BackHandler(onBack = ::back)
    BackHandler(awaitingMenu) { awaitingMenu = false }
    var resultOptions by rememberSaveable(state.query, state.surface, stateSaver = TmdbBrowseOptionsSaver) {
        mutableStateOf(com.nikhil.niktv.model.TmdbBrowseOptions())
    }
    val browseOptions = if (state.homeCollection != null) state.collectionOptions else resultOptions
    val displayedTitles = remember(state.titles, state.homeCollection, browseOptions) {
        if (state.homeCollection?.browseSpec()?.localOnly == false) state.titles
        else state.titles.browse(browseOptions)
    }
    val titleIds = remember(displayedTitles) { displayedTitles.map { it.key } }
    val titleFocusKeys = remember(titleIds) { titleIds.map { "title:$it" } }
    val collectionAppend = key(state.homeCollection?.key ?: state.query, browseOptions) {
        rememberCollectionPagination(titleIds, state.loading != null, titlesScroll, requesters,
            model::loadMoreHome, itemOffset = 0, focusKeys = titleFocusKeys,
            mayTransferFocus = { collectionFooterFocused }, preserveAnchorIdentity = true)
    }
    // Prefetch from the collection viewport just like the other TMDB grids.
    // This is deliberately separate from the explicit footer handoff: appending
    // in the background must never move focus or reveal a different tile.
    PrefetchCatalogPage(
        scope = "torrent-collection:${state.homeCollection?.key}:$browseOptions",
        ids = titleIds,
        enabled = state.title == null && state.homeCollection != null && state.playing == null &&
            !state.downloadsOpen && state.libraryPage == null && state.directSources == null && !transferOpen &&
            state.collectionHasMore && state.error == null && !collectionAppend.pending,
        loading = state.loading != null, grid = titlesScroll, loadMore = model::loadMoreHome,
        itemOffset = 0)
    val searchResults = state.titles.takeIf { state.homeCollection == null }
    LaunchedEffect(state.homeCollection?.key, searchResults, browseOptions) {
        // A collection appends pages to the same grid. Only a new destination
        // or a replacement set of search results should reset its scroll.
        if (state.title == null && state.returnFocus == null) titlesScroll.requestScrollToItem(0)
    }
    LaunchedEffect(state.season) { requestEpisodeScroll(0) }
    LaunchedEffect(state.directSearchRevision) {
        if (state.directSearchRevision > 0) sourcesScroll.requestScrollToItem(0)
    }
    LaunchedEffect(state.title?.key, state.episode?.seasonNumber, state.episode?.episodeNumber) {
        if (state.returnFocus == null) sourcesScroll.requestScrollToItem(0)
    }
    LaunchedEffect(state.returnFocus, explicitEntry, state.loading, state.playing, transferOpen, presentedEpisodes, usingEpisodeRail) {
        val key = state.returnFocus ?: explicitEntry ?: return@LaunchedEffect
        if (state.playing != null || state.loading != null || transferOpen) return@LaunchedEffect
        // A lazy origin below the first viewport must be composed before focus
        // can return. The preserved list normally already owns this position.
        val index = when {
            key.startsWith("source:") -> (if (state.title == null) state.directSources else state.sources)?.filteredByProvider(sourceProviderFilter)?.indexOfFirst { "source:${it.key}" == key }
                ?.takeIf { it >= 0 }?.plus(if (state.title == null) 0 else if (state.title?.series == false || phone) 1 else 0) ?: -1
            key.startsWith("episode:") -> presentedEpisodes.indexOfFirst { "episode:${it.seasonNumber}:${it.episodeNumber}" == key }
            key.startsWith("title:") -> displayedTitles.indexOfFirst { "title:${it.key}" == key }
            key.startsWith("library:") -> libraryEntries.indexOfFirst { "library:${state.libraryPage?.name}:${it.key}" == key }
                .let { if (it >= 0 && phone && !easy && myListSelected) it + 2 else it }
            key.startsWith("download:") -> state.downloads.indexOfFirst { "download:${it.key}" == key }
            else -> -1
        }
        if (index >= 0) when {
            key.startsWith("source:") && sourcesScroll.layoutInfo.visibleItemsInfo.none { it.index == index } -> sourcesScroll.scrollToItem(index)
            key.startsWith("episode:") && index !in visibleEpisodeIndices() -> scrollEpisodeTo(index)
            key.startsWith("title:") && titlesScroll.layoutInfo.visibleItemsInfo.none { it.index == index } -> titlesScroll.scrollToItem(index)
            key.startsWith("library:") && libraryScroll.layoutInfo.visibleItemsInfo.none { it.index == index } -> libraryScroll.scrollToItem(index)
            key.startsWith("download:") && downloadsScroll.layoutInfo.visibleItemsInfo.none { it.index == index } -> downloadsScroll.scrollToItem(index)
        }
    }
    // Attachment-driven requests run before drawing. They complement onEnter
    // when the requested lazy item has just become visible after restoration.
    SideEffect {
        if (view.isInTouchMode) enteringRoute = false
        requestRouteEntry()
    }
    LaunchedEffect(windowFocused, imeVisible, entryPending, routeEntry) {
        if (windowFocused && !imeVisible) requestRouteEntry()
    }

    val headerContent: @Composable () -> Unit = {
        val searchButton: @Composable () -> Unit = {
            DiscoveryAction("Search", Icons.Default.Search, iconOnly = true, focusHint = false,
                modifier = entryModifier("search"),
                onClick = { if (phone && searchExpanded) model.search() else search() })
        }
        val tools: @Composable (Modifier) -> Unit = { menuModifier ->
            Box {
                PortalOptionsButton("Torrent options", menuModifier.then(entryModifier("tmdb-categories")).then(entryModifier("downloads")).then(entryModifier("manual")),
                    selected = browseMenu) {
                    if (imeVisible || menuIme.getBottom(menuDensity) > 0) {
                        awaitingMenu = true
                        menuKeyboard?.hide()
                    } else browseMenu = true
                }
                PortalOptionsMenu(browseMenu, { browseMenu = false }) {
                    NikDropdownMenuItem(text = { Text("Open magnet or torrent") }, leadingIcon = { Icon(Icons.Default.Link, null) },
                        onClick = { browseMenu = false; manual = true })
                    NikDropdownMenuItem(text = { Text("Search titles (TMDB)") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = if (!state.advancedSearch) ({ Icon(Icons.Default.Check, null) }) else null,
                        onClick = { browseMenu = false; model.advancedSearch(false); search() })
                    NikDropdownMenuItem(text = { Text("Search torrent websites") },
                        leadingIcon = { Icon(Icons.Default.ManageSearch, null) },
                        trailingIcon = if (state.advancedSearch) ({ Icon(Icons.Default.Check, null) }) else null,
                        onClick = { browseMenu = false; model.advancedSearch(true); search() })
                    NikDropdownMenuItem(text = { Text("TMDB categories") }, leadingIcon = { Icon(Icons.Default.Category, null) },
                        onClick = { browseMenu = false; categories = true })
                    NikDropdownMenuItem(text = { Text("Torrent downloads") }, leadingIcon = { Icon(Icons.Default.Download, null) },
                        onClick = { browseMenu = false; navigate(model::openDownloads) })
                }
            }
        }
        Box(Modifier.onFocusChanged { if (it.hasFocus) feedFocused = false }) {
            if (phone) PortalPhoneHeader {
                DiscoveryAction("Switch profile: $viewerName", visualLabel = viewerAvatar,
                    containerColor = viewer?.let { Color(it.color) } ?: MaterialTheme.colorScheme.primary,
                    horizontalPadding = 0.dp,
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "Switch profile: $viewerName" },
                    onClick = onProfiles)
                // Keep the second Back in the header while the keyboard is still detaching.
                // A stable callback also avoids restarting the editor when the query changes.
                val closeSearch by rememberUpdatedState { back() }
                val closeInlineSearch = remember { { closeSearch() } }
                CompositionLocalProvider(LocalInlineSearchClose provides if (searchExpanded) closeInlineSearch else null) {
                    TorrentTextField(state.query, model::query, if (state.advancedSearch) "Torrent websites" else when (state.surface) {
                            DashboardSurface.MOVIES -> "Search movies"
                            DashboardSurface.SERIES -> "Search series"
                            else -> "Movies or series"
                        },
                        Modifier.weight(1f).layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) {
                                if (searchExpanded) placeable.placeRelative(0, 0)
                            }
                        }, keyboardType = KeyboardType.Text, activationRequest = searchActivation,
                        editFinished = { finishSearch(collapse = false) }, editRequested = ::editSearch,
                        activationState = searchActivationState, submit = model::search)
                }
                searchButton()
                tools(Modifier)
            } else PortalWideNavigation(profile, onProfiles, ::back,
                items = listOf(
                    PortalMenuItem("Home", Icons.Default.Home, browseTab == DashboardSurface.HOME) { openRoot(DashboardSurface.HOME) },
                    PortalMenuItem("Movies", Icons.Default.Movie, browseTab == DashboardSurface.MOVIES) { openRoot(DashboardSurface.MOVIES) },
                    PortalMenuItem("Series", Icons.Default.Tv, browseTab == DashboardSurface.SERIES) { openRoot(DashboardSurface.SERIES) },
                    PortalMenuItem("My List", Icons.Default.VideoLibrary, myListSelected,
                        entryModifier("my-list-tab").focusProperties { if (myListSelected) down = requester("library-back") }, ::openMyList)),
                backModifier = if (state.title != null) entryModifier("details-back") else Modifier,
                searchModifier = entryModifier("search"), searchOpen = searchExpanded && state.title == null,
                openSearch = { if (state.title != null) { model.home(); search() } else if (searchExpanded) model.search() else search() },
                closeSearch = {
                    searchOwnsFocus = false; searchExpanded = false
                    if (state.homeCollection != null || state.libraryPage != null || state.downloadsOpen) model.query("")
                    else model.cancelSearch(searchOriginSurface)
                }, query = { fieldModifier ->
                    TorrentTextField(state.query, model::query, if (state.advancedSearch) "Search torrent websites" else when (state.surface) {
                        DashboardSurface.MOVIES -> "Search movies"; DashboardSurface.SERIES -> "Search series"; else -> "Search movies or series"
                    }, fieldModifier, KeyboardType.Text, activationRequest = searchActivation,
                        editFinished = { searchOwnsFocus = false }, editRequested = ::editSearch, compact = true,
                        activationState = searchActivationState, submit = model::search)
                }, options = tools)
        }
    }
    // The same header crosses feed/search slots without replacing its editor
    // or focus targets when an inline query changes the content route.
    val currentHeader by rememberUpdatedState(headerContent)
    val header = remember { movableContentOf { currentHeader() } }
    CompositionLocalProvider(LocalPublishMobileGlassSource provides publishGlass,
        LocalPhoneBottomChromeHeight provides bottomChrome,
        LocalMobileGlassArtwork provides glassSource?.artwork,
        LocalMobileGlassBounds provides (glassSource?.bounds ?: androidx.compose.ui.geometry.Rect.Zero),
        LocalMobileGlassMovingBounds provides glassSource?.movingBounds,
        LocalMobileGlassFit provides (glassSource?.fit ?: false),
        LocalMobileGlassTopAligned provides (glassSource?.topAligned ?: false),
        LocalMobileGlassFillWidth provides (glassSource?.fillWidth ?: false)) {
    var movieArtwork by remember(state.title?.key) { mutableStateOf<DiscoveryCard?>(null) }
    Box(Modifier.fillMaxSize()) {
    if (!phone && state.title?.series == false) {
        ProviderDetailArtwork(movieArtwork ?: requireNotNull(state.title), reduceMotion)
    }
    Box(Modifier.size(1.dp).focusRequester(parkingRequester)
        .focusProperties { canFocus = parking.canFocus }
        .onFocusChanged { parking.focusChanged(it.isFocused) }.focusTarget()
        .clearAndSetSemantics { hideFromAccessibility() })
    Column(Modifier.fillMaxSize().then(if (state.title?.series == true) Modifier.statusBarsPadding().navigationBarsPadding().imePadding() else Modifier.safeDrawingPadding()).focusProperties {
        onEnter = {
            if (!searchOwnsFocus && entryPending && !requestRouteEntry()) cancelFocusChange()
        }
    }.focusGroup()) {
        if (!phone && state.title?.series != true && !browsingFeeds) header()
        val phoneDetails = phone && state.title != null
        Column(Modifier.weight(1f).fillMaxWidth()
            .padding(top = if (phone && state.title == null && !browsingFeeds && (easy || !myListSelected)) 64.dp else 0.dp)
            .padding(horizontal = if (state.title != null || (phone && !easy && myListSelected) || (browsingFeeds && state.title == null)) 0.dp
            else if (phone) 16.dp else if (short) 12.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (browsingFeeds && !searchExpanded && !phoneDetails) 0.dp else if (short) 6.dp else 10.dp)) {
            if (state.title == null) {
                if (legacySearchPage && state.query.isBlank()) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopStart) {
                        Text("Search movies or series", style = MaterialTheme.typography.titleMedium, color = Color.LightGray)
                    }
                } else if (state.downloadsOpen) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TorrentButton("Back", Icons.AutoMirrored.Filled.ArrowBack, Modifier.size(40.dp).then(entryModifier("downloads-back")),
                            iconOnly = true, onClick = ::back)
                        Text("Torrent downloads", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (offlineDownloads != null) TorrentButton("Manage queue", Icons.Default.Download,
                            Modifier.height(44.dp).then(entryModifier("download-queue")), iconOnly = phone, onClick = {
                                model.focusRestored()
                                navigate { queueOpen = true }
                            })
                    }
                    if (state.downloads.isEmpty() && state.fileDownloads.isEmpty()) Text("No torrent files yet. Touch and hold a source to download it for later.",
                        fontSize = 13.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = .65f))
                    state.loading?.let { TorrentLoading(it) }
                    state.error?.let { TorrentError(it, model::openDownloads) }
                    LazyColumn(Modifier.weight(1f), state = downloadsScroll, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = if (phone) bottomChrome + 16.dp else 16.dp)) {
                        items(state.downloads, key = { it.key }) { download ->
                            val info = state.downloadInfo[download.key]
                            val complete = info?.status == OfflineDownloadStatus.COMPLETE
                            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF20232E)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        download.media.logo?.let { AsyncImage(it, null, Modifier.size(64.dp, 80.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop) }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(download.series?.title ?: download.media.title, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (download.series != null) Text(download.media.title, fontSize = 12.sp, lineHeight = 16.sp, color = Color.LightGray)
                                            Text(info?.status?.name?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Checking download…", fontSize = 12.sp, lineHeight = 16.sp, color = Color.LightGray)
                                            info?.let { progress ->
                                                Text("${torrentSize(progress.bytesDownloaded)} / ${torrentSize(progress.totalBytes ?: 0L)} · ${progress.percent?.toInt() ?: 0}%",
                                                    fontSize = 12.sp, lineHeight = 16.sp, color = Color.LightGray)
                                                if (progress.status == OfflineDownloadStatus.DOWNLOADING && progress.seeders != null) Text(
                                                    "${torrentSize(progress.bytesPerSecond ?: 0L)}/s · ${progress.seeders} seeders · ${progress.leechers ?: 0} leechers",
                                                    fontSize = 12.sp, lineHeight = 16.sp, color = Color.LightGray)
                                            }
                                            info?.percent?.let { percent ->
                                                if (!complete) LinearProgressIndicator(progress = { (percent / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                            }
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                                        val request = download.requestId
                                        val status = info?.status
                                        if (request.startsWith(TorrentOfflineDownloads.PREFIX) && status != null && !complete && status != OfflineDownloadStatus.MISSING) {
                                            val resume = status == OfflineDownloadStatus.PAUSED || status == OfflineDownloadStatus.FAILED
                                            TorrentButton(if (resume) "Resume" else "Pause", if (resume) Icons.Default.PlayArrow else Icons.Default.Pause,
                                                Modifier.height(44.dp).then(entryModifier("download:${download.key}")), onClick = { model.controlTransfer(request, resume) })
                                        }
                                        if (complete) {
                                            TorrentButton("Play download", Icons.Default.PlayArrow, Modifier.size(44.dp).then(entryModifier("download:${download.key}")),
                                                iconOnly = true, enabled = complete, onClick = { navigate { model.playDownload(download) } })
                                        }
                                        val redownload = com.nikhil.niktv.ui.LocalRedownloadOffline.current
                                        var downloadOptions by remember { mutableStateOf(false) }
                                        val moreFocus = remember { FocusRequester() }
                                        fun closeDownloadOptions() { downloadOptions = false; runCatching { moreFocus.requestFocus() } }
                                        TorrentButton("Download options", Icons.Default.MoreVert, Modifier.size(44.dp).focusRequester(moreFocus), iconOnly = true,
                                            onClick = { downloadOptions = true })
                                        TileActionsDropdown(downloadOptions, ::closeDownloadOptions) {
                                            redownload?.let { action -> NikDropdownMenuItem(text = { Text("Redownload") }, onClick = { closeDownloadOptions(); action(download) }) }
                                            NikDropdownMenuItem(text = { Text("Delete download") }, onClick = {
                                                closeDownloadOptions()
                                                runCatching { requester("downloads-back").requestFocus() }; model.removeDownload(download)
                                            })
                                        }
                                        if (complete) TorrentButton("Share download", Icons.Default.Share, Modifier.size(44.dp), iconOnly = true,
                                            enabled = complete, onClick = { model.shareDownload(download) })
                                    }
                                }
                            }
                        }
                        items(state.fileDownloads, key = { "file:${it.id}" }) { file ->
                            val complete = file.state == "complete"
                            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF20232E)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(Icons.Default.Description, null, Modifier.size(28.dp), tint = Color.LightGray)
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(file.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                            Text(file.error ?: "${file.state.replaceFirstChar(Char::uppercase)} · ${torrentSize(file.bytes)} / ${torrentSize(file.sizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                                            if (!complete && file.state == "downloading") Text(
                                                "${(file.bytes.toDouble() * 100 / file.sizeBytes).toInt().coerceIn(0, 99)}% · ${torrentSize(file.bytesPerSecond)}/s · ${file.seeders} seeders · ${file.leechers} leechers",
                                                style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                                            if (!complete && file.state != "failed") LinearProgressIndicator(
                                                progress = { (file.bytes.toDouble() / file.sizeBytes).toFloat().coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                                        if (!complete && file.state != "cancelled") {
                                            val resume = file.state in setOf("paused", "stopped", "failed")
                                            TorrentButton(if (resume) "Resume" else "Pause", if (resume) Icons.Default.PlayArrow else Icons.Default.Pause,
                                                Modifier.height(44.dp), onClick = { model.controlTransfer(TorrentOfflineDownloads.PREFIX + file.id, resume) })
                                        }
                                        if (complete) {
                                            TorrentButton("Open file", Icons.Default.OpenInNew, Modifier.size(44.dp), iconOnly = true,
                                                enabled = complete, onClick = { model.openFileDownload(file) })
                                            TorrentButton("Share file", Icons.Default.Share, Modifier.size(44.dp), iconOnly = true,
                                                enabled = complete, onClick = { model.shareFileDownload(file) })
                                        }
                                        TorrentButton("Delete file", Icons.Default.Delete, Modifier.size(44.dp), iconOnly = true,
                                            onClick = { runCatching { requester("downloads-back").requestFocus() }; model.removeFileDownload(file) })
                                    }
                                }
                            }
                        }
                    }
                } else if (state.libraryPage != null) {
                    if (phone && !easy && myListSelected) {
                        TorrentPhoneLibrary(libraryEntries, reduceMotion, ::requester,
                            open = { entry, origin ->
                                navigate {
                                    val card = entry.card
                                    if (card == null) model.resumeLibrary(entry, origin) else model.open(card, origin)
                                }
                            },
                            options = { entry, origin -> libraryOptions = entry to origin })
                    } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TorrentButton("Back", Icons.AutoMirrored.Filled.ArrowBack,
                            Modifier.size(40.dp).then(entryModifier("library-back")), iconOnly = true, onClick = ::back)
                        Text(if (state.libraryPage == TorrentLibraryPage.CONTINUE_WATCHING) "Continue Watching" else "My List",
                            style = MaterialTheme.typography.titleMedium)
                    }
                    if (libraryEntries.isEmpty()) Text(
                        if (myListSelected) "Use + on a title to add it to My List." else "No titles here yet.",
                        color = Color.White.copy(alpha = .65f), fontSize = 13.sp)
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val columns = when {
                            easy -> 1
                            phone -> 2
                            short -> kotlin.math.ceil(((maxWidth + 10.dp) /
                                ((maxHeight - 16.dp).coerceAtLeast(72.dp) * 2f / 3f + 10.dp)).toDouble()).toInt().coerceIn(4, 12)
                            else -> 7
                        }
                        LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().focusRestorer(), state = libraryScroll,
                            contentPadding = PaddingValues(top = 4.dp, bottom = if (phone) bottomChrome + 16.dp else 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(libraryEntries, key = { it.key }) { entry ->
                                val key = "library:${state.libraryPage?.name}:${entry.key}"
                                BoxWithConstraints(Modifier.fillMaxWidth()) {
                                    if (easy) EasyBrowseTile(EasyBrowseEntry(key, entry.title, Icons.Default.PlayArrow,
                                        entry.subtitle, opensList = myListSelected, progress = entry.progress,
                                        status = entry.episodeBadge(), artwork = entry.card?.media),
                                        open = {
                                            val card = entry.card
                                            navigate { if (!myListSelected || card == null) model.resumeLibrary(entry, key) else model.open(card, key) }
                                        }, modifier = entryModifier(key), onHold = { libraryOptions = entry to key })
                                    else TorrentLibraryPoster(entry.title, entry.poster ?: entry.backdrop, entry.subtitle, maxWidth,
                                        modifier = entryModifier(key), progress = if (state.libraryPage == TorrentLibraryPage.CONTINUE_WATCHING) entry.progress else null,
                                        badge = entry.episodeBadge(), onLongClick = { libraryOptions = entry to key }, onClick = {
                                            val card = entry.card
                                            navigate { if (state.libraryPage == TorrentLibraryPage.CONTINUE_WATCHING || card == null)
                                                model.resumeLibrary(entry, key) else model.open(card, key) }
                                        })
                                }
                            }
                        }
                    }
                    }
                } else if (state.advancedSearch && state.directSources != null) {
                    val results = requireNotNull(state.directSources)
                    Text("Torrent websites · ${torrentSearchScope(state.surface).label}",
                        color = Color.LightGray, style = MaterialTheme.typography.labelMedium)
                    if (results.pending.isNotEmpty()) TorrentLoading("Searching ${results.pending.joinToString(" · ")}")
                    else Text(if (results.results.isEmpty()) "No torrents found."
                        else "${results.results.size} torrents · Search finished",
                        color = Color.LightGray, style = MaterialTheme.typography.labelMedium)
                    state.error?.let { TorrentError(it, model::search) }
                    TorrentProviderFilter(results, sourceProviderFilter, { selected ->
                        sourceProviderFilter = selected
                        sourcesScroll.requestScrollToItem(0)
                    })
                    LazyColumn(Modifier.weight(1f).focusRestorer(), state = sourcesScroll,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = if (phone) bottomChrome + 16.dp else 20.dp)) {
                        items(results.filteredByProvider(sourceProviderFilter), key = { it.key }) { source ->
                            TorrentListCard(source.title,
                                listOfNotNull(source.kind.label, source.quality, source.sizeLabel,
                                    source.availabilityLabel, source.provider).joinToString(" · "),
                                entryModifier("source:${source.key}"),
                                actionIcon = if (source.playable) Icons.Default.PlayArrow else Icons.Default.Download,
                                onClick = { if (source.playable) model.source(source) else model.download(source) },
                                onLongClick = { sourceOptions = source })
                        }
                        if (sourceProviderFilter == null && results.errors.isNotEmpty()) item("direct-errors") {
                            Text(results.errors.entries.joinToString("\n") { torrentProviderMessage(it.key, it.value) },
                                color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                        }
                        if (results.finished) item("direct-search-again") {
                            TorrentButton("Search again", Icons.Default.Refresh, Modifier.height(40.dp), onClick = model::search)
                        }
                    }
                } else if (browsingFeeds) {
                    homeSavedState.SaveableStateProvider("torrent-home:${state.surface}") {
                    val latestNavigate by rememberUpdatedState<(() -> Unit) -> Unit>(::navigate)
                    val actions = remember(model) { TorrentHomeActions(
                        openTitle = { card, key -> latestNavigate { model.open(card, key) } },
                        openCollection = { target, key -> latestNavigate { model.homeCollection(target, key) } },
                        hero = model::homeHero, shelf = model::homeShelf, genres = model::homeGenres,
                        providers = model::homeProviders, genreArtwork = model::homeGenreArtwork,
                        toggleSaved = model::toggleSaved,
                        resumeLibrary = { entry, key -> latestNavigate { model.resumeLibrary(entry, key) } },
                        libraryPage = { page, key -> latestNavigate { model.openLibraryPage(page, key) } },
                        libraryOptions = { entry, key -> libraryOptions = entry to key },
                        titleOptions = { card, key -> alternateOptions = torrentAlternateRequest(card) to key }) }
                    TorrentHomeContent(state.homeData, state.library, actions,
                        TorrentHomeFocus(::entryModifier, ::requester,
                            placed = { key -> if (entryPending && routeEntry == key) requestRouteEntry() },
                            focused = { focusedHome = it; feedFocused = true }, handoff = ::handoff),
                        state.returnFocus ?: explicitEntry, Modifier.weight(1f),
                        configuration = state.discoveryConfiguration, series = state.surface == DashboardSurface.SERIES,
                        showLibrary = state.surface == DashboardSurface.HOME, displayed = presentedCard,
                        presentation = { presentedCard = it }, contentFocused = feedFocused,
                        popup = browseMenu || categories || configure || manual || libraryOptions != null || sourceOptions != null || alternateOptions != null,
                        nativeFocusRestorer = homeFocusRestorer, carousel = homeHeroes,
                        header = header.takeUnless { phone },
                        reduceMotion = reduceMotion)
                    }
                } else {
                state.homeCollection?.let { collection ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        TorrentButton("Back", Icons.AutoMirrored.Filled.ArrowBack,
                            Modifier.size(40.dp).then(entryModifier("collection-back")), iconOnly = true, onClick = ::back)
                        Column(Modifier.weight(1f)) {
                            Text(collection.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(browseOptions.sort.label, style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                        }
                        CollectionBrowseControls(browseOptions, model::configureCollection, compact = true,
                            localOnly = collection.browseSpec().localOnly, more = state.collectionHasMore,
                            fixedLanguage = collection.browseSpec().fixedLanguage)
                    }
                }
                if (state.homeCollection == null && !state.advancedSearch) {
                    CollectionBrowseControls(browseOptions,
                        apply = { if (state.homeCollection != null) model.configureCollection(it) else resultOptions = it },
                        modifier = Modifier.padding(vertical = 4.dp),
                        localOnly = state.homeCollection?.browseSpec()?.localOnly ?: true,
                        more = state.collectionHasMore,
                        fixedLanguage = state.homeCollection?.browseSpec()?.fixedLanguage,
                        mixed = state.homeCollection == null && state.surface == DashboardSurface.HOME)
                }
                val pagingCollection = state.homeCollection != null && state.collectionPage > 0
                if (state.loading != null && !transferOpen && !pagingCollection) TorrentLoading(state.loading!!)
                if (!transferOpen && !pagingCollection) state.error?.let {
                    TorrentError(it, if (state.homeCollection != null) model::retryHomeCollection else model::search)
                }
                if (displayedTitles.isEmpty() && pagingCollection) Box(Modifier.heightIn(min = 40.dp)) {
                    Text(when {
                        state.error != null -> "Could not load more titles. Retry below."
                        state.loading != null -> "Checking more titles…"
                        browseOptions.active -> "No titles match these filters."
                        else -> "No titles found."
                    }, color = Color.White.copy(alpha = .7f))
                } else if (displayedTitles.isEmpty() && state.loading == null && state.error == null) Text(
                    if (state.advancedSearch) "Enter a query to search torrent websites." else if (browseOptions.active)
                        "No titles match these filters." else "No titles found. Try another title or year.", color = Color.White.copy(alpha = .7f))
                // Keep page-loading status visible without changing the grid's
                // measured viewport when a new batch starts or completes.
                if (state.homeCollection != null) Box(Modifier.fillMaxWidth().height(4.dp)) {
                    if (pagingCollection && state.loading != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val posterWidth = nativePosterGeometry(configuration.screenWidthDp.toFloat(),
                    configuration.screenHeightDp.toFloat(), LocalDensity.current.fontScale, phone).width.dp.coerceAtMost(maxWidth)
                val posterColumns = discoveryCollectionColumns(maxWidth.value, posterWidth.value,
                    horizontalPadding = 0f, gap = 10f)
                val skeletonWidth = posterWidth.coerceAtMost((maxWidth - 10.dp * (posterColumns - 1)) / posterColumns)
                val skeletonWidthPx = with(LocalDensity.current) { skeletonWidth.roundToPx() }
                LazyVerticalGrid(if (easy) GridCells.Fixed(1) else GridCells.FixedSize(posterWidth), Modifier.fillMaxSize().focusRestorer(), state = titlesScroll,
                    contentPadding = PaddingValues(top = 4.dp, bottom = if (phone) bottomChrome + 20.dp else if (short) 12.dp else 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.titles.isEmpty() && state.loading != null) {
                        items(2, key = { "titles-loading:$it" }, span = { GridItemSpan(maxLineSpan) }) {
                            key(skeletonWidthPx) {
                                androidx.compose.ui.viewinterop.AndroidView(
                                    factory = { DiscoveryRowSkeleton(it, skeletonWidthPx) },
                                    modifier = Modifier.fillMaxWidth().height(skeletonWidth * 1.5f)
                                        .semantics { contentDescription = "Loading titles" })
                            }
                        }
                    }
                    items(displayedTitles, key = { it.key }) { card ->
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val subtitle = listOfNotNull(if (card.series) "Series" else "Movie", card.date?.take(4)).joinToString(" · ")
                            val open = { navigate { model.open(card) } }
                            val focused = { focusedTitle = card.key }
                            val modifier = entryModifier("title:${card.key}")
                            val options = { alternateOptions = torrentAlternateRequest(card) to "title:${card.key}" }
                            if (easy) EasyBrowseTile(EasyBrowseEntry(card.key, card.title, Icons.Default.PlayArrow,
                                subtitle, opensList = true, artwork = card.media), open,
                                modifier.onFocusChanged { if (it.isFocused) focused() }, options)
                            else DiscoveryPosterTile(card.title, card.poster, subtitle, width = maxWidth,
                                modifier = modifier, reduceMotion = true, onFocus = focused, onClick = open, onLongClick = options,
                                source = DiscoveryTileSource.TMDB, titleMaxLines = 2, subtitleMaxLines = 1)
                        }
                    }
                    if (state.homeCollection != null && (state.collectionHasMore || state.loading != null || state.error != null || collectionAppend.pending || collectionFooterFocused)) item(span = { GridItemSpan(maxLineSpan) }, key = "collection-more") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val label = when {
                                state.loading != null -> "Loading more…"
                                state.error != null -> "Retry load more"
                                state.collectionHasMore -> "Load more"
                                else -> "No more titles"
                            }
                            TorrentButton(label, Icons.Default.ExpandMore,
                                Modifier.size(164.dp, 40.dp).onFocusChanged { collectionFooterFocused = it.hasFocus },
                                onClick = { if (state.collectionHasMore || state.error != null) collectionAppend.load() })
                            Text(state.error.orEmpty(), style = MaterialTheme.typography.bodySmall,
                                minLines = 2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
                }
                }
            } else {
                val title = requireNotNull(state.title)
                val showingEpisodes = title.series
                val inList = state.library.isSaved(title)
                val toggleSaved = { model.toggleSaved(title) }
                val openMagnet = { manual = true }
                val downloadEntireSeries = if (title.series) rememberSeriesDownloadAction(title.media, torrentCard = title) else null
                var seriesExtras by remember(title.key) { mutableStateOf<String?>(null) }
                var seriesDescriptionOpen by remember(title.key) { mutableStateOf(false) }
                var seriesTrailerOpen by remember(title.key) { mutableStateOf(false) }
                val trailerContext = LocalContext.current
                val seriesTrailerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    handoff("series-options") { }
                }
                val detailOptions: @Composable () -> Unit = {
                    TorrentSeriesDetailOptions(state.prefetchEnabled, LocalViewingOwner.current != null,
                        model::prefetch, episodeFilter, { episodeFilter = it }, openMagnet,
                        entryModifier("series-options"),
                        onDescription = if (title.overview.isNullOrBlank()) null else ({ seriesDescriptionOpen = true }),
                        onWatchTrailer = if (title.adult) null else ({ seriesTrailerOpen = true }),
                        onRefreshMetadata = model::refreshEpisodeMetadata,
                        onCast = { seriesExtras = "Cast" }, onRelated = { seriesExtras = "Related" },
                        onDownloadSeries = downloadEntireSeries)
                }
                seriesExtras?.let { kind -> TorrentSeriesExtras(title, kind, requester("series-options"),
                    close = { handoff("series-options") { seriesExtras = null } },
                    metadataSource = seriesMetadataSource,
                    open = { related -> seriesExtras = null; navigate { model.openRelated(related) } }) }
                if (seriesDescriptionOpen && !title.overview.isNullOrBlank()) FullDescriptionDialog(title.title, title.overview) {
                    handoff("series-options") { seriesDescriptionOpen = false }
                }
                if (seriesTrailerOpen) TrailerDialog(title.media, title.series,
                    launch = { key -> seriesTrailerLauncher.launch(android.content.Intent(trailerContext,
                        com.nikhil.niktv.TrailerPlayerActivity::class.java).putExtra("video_key", key).putExtra("title", title.title)) },
                    dismiss = { handoff("series-options") { seriesTrailerOpen = false } })
                if (showingEpisodes) {
                    val phone = configuration.usesSeriesPhoneLayout(television)
                    var episodeQuery by rememberSaveable(title.key, state.season) { mutableStateOf("") }
                    var episodeSearchOpen by rememberSaveable(title.key, state.season) { mutableStateOf(false) }
                    var episodeEditing by remember { mutableStateOf(false) }
                    var newestFirst by rememberSaveable(title.key) { mutableStateOf(true) }
                    val (regularList, setListView) = rememberSeriesEpisodeListView(defaultListView = phone)
                    var easyList by rememberSaveable { mutableStateOf(true) }
                    val listView = if (easy) easyList else regularList
                    val posterRow = !phone && !listView
                    val episodeColumns = if (listView && !easy) seriesEpisodeListColumns(configuration.smallestScreenWidthDp, configuration.screenWidthDp, television) else 1
                    SideEffect { usingEpisodeRail = !listView }
                    val episodeFontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val keyboard = LocalSoftwareKeyboardController.current
                    val controlScope = rememberCoroutineScope()
                    val searchFocus = requester("episode-search")
                    val inputFocus = requester("episode-search-input")
                    val sortFocus = requester("episode-sort")
                    val layoutFocus = requester("episode-layout")
                    val downloads = remember(state.downloads, state.downloadInfo, title.key) {
                        state.downloads.filter { it.media.externalTmdbId == title.id &&
                            state.downloadInfo[it.key]?.status == OfflineDownloadStatus.COMPLETE }
                            .mapNotNull { row -> row.media.seasonNumber?.let { season ->
                                row.media.episodeNumber?.let { season to it } } }.toSet()
                    }
                    val episodes = remember(state.episodes, episodeQuery, newestFirst, episodeFilter, downloads) {
                        torrentVisibleEpisodes(state.episodes, episodeQuery, newestFirst, episodeFilter, downloads)
                    }
                    SideEffect { presentedEpisodes = episodes }
                    val currentEpisodes by rememberUpdatedState(episodes)
                    var focusedEpisode by rememberSaveable(title.key, state.season) { mutableStateOf<Pair<Int, Int>?>(null) }
                    LaunchedEffect(title.key, state.season, state.playing != null, transferOpen) {
                        if (state.playing != null || transferOpen) {
                            model.visibleEpisodes(emptyList())
                            return@LaunchedEffect
                        }
                        try {
                            snapshotFlow {
                                visibleEpisodeIndices().mapNotNull { currentEpisodes.getOrNull(it) }
                            }.distinctUntilChangedBy { visible -> visible.map { it.seasonNumber to it.episodeNumber } }
                                .collect { model.visibleEpisodes(it) }
                        } finally { model.visibleEpisodes(emptyList()) }
                    }
                    fun focusEpisode(episode: TmdbEpisode) {
                        val position = episodes.indexOfFirst { it.seasonNumber == episode.seasonNumber && it.episodeNumber == episode.episodeNumber }
                        handoff("episode:${episode.seasonNumber}:${episode.episodeNumber}") {
                            if (position >= 0) requestEpisodeScroll(position)
                        }
                    }
                    fun closeEpisodeSearch() {
                        runCatching { searchFocus.requestFocus() }
                        episodeSearchOpen = false; episodeEditing = false; keyboard?.hide()
                    }
                    BackHandler(episodeSearchOpen, ::closeEpisodeSearch)
                    SeriesSearchKeyboardDismiss(episodeSearchOpen && episodeEditing, ::closeEpisodeSearch)
                    LaunchedEffect(episodeSearchOpen) {
                        if (episodeSearchOpen) repeat(12) {
                            withFrameNanos { }
                            if (runCatching { inputFocus.requestFocus() }.getOrDefault(false)) {
                                if (episodeEditing) keyboard?.show()
                                return@LaunchedEffect
                            }
                        }
                    }
                    val lastWatched = state.library.continueWatching.firstOrNull { it.tmdbId == title.id && it.series }
                    fun enterEpisodes() {
                        val selected = focusedEpisode ?: lastWatched?.tmdbEpisode?.let { it.seasonNumber to it.episodeNumber }
                        (episodes.firstOrNull { (it.seasonNumber to it.episodeNumber) == selected } ?: episodes.firstOrNull())?.let(::focusEpisode)
                    }
                    val primaryEpisode = lastWatched?.tmdbEpisode?.let { saved ->
                        state.episodes.firstOrNull { it.seasonNumber == saved.seasonNumber && it.episodeNumber == saved.episodeNumber }
                            ?: saved
                    } ?: state.episode ?: (if (newestFirst) state.episodes.maxByOrNull { it.episodeNumber }
                        else state.episodes.minByOrNull { it.episodeNumber })
                    val resumeProgress = lastWatched?.let { PlaybackProgress("torrent-resume", it.positionMillis, it.durationMillis, it.updatedAt) }
                    TorrentSeriesDetailLayout(title, inList, toggleSaved,
                        playLabel = if (lastWatched != null) "Resume" else if (newestFirst) "Play latest" else "Start series",
                        canPlay = primaryEpisode != null, play = { primaryEpisode?.let { model.episode(it) } }, close = ::back,
                        progressLabel = lastWatched?.let { saved ->
                            listOfNotNull(saved.season?.let { season -> saved.episode?.let { "S$season · Episode $it" } },
                                episodeRemainingLabel(resumeProgress)).joinToString(" · ")
                        }, progressFraction = lastWatched?.progress,
                        back = requester("details-back"), playFocus = requester("series-play"),
                        focusEpisodes = ::enterEpisodes, ready = { requestRouteEntry() },
                        options = detailOptions, posterRow = posterRow,
                        loading = state.loading != null && episodes.isEmpty(),
                        refreshing = state.episodeMetadataLoading || state.loading != null,
                        metadataSource = seriesMetadataSource,
                        openRelated = { related -> navigate { model.openRelated(related) } }, toolbar = {
                        SeriesEpisodeToolbar(
                            season = { Box(entryModifier("season")) {
                                SeriesSeasonDropdown(state.seasons, state.season, requester("season"),
                                    choose = { if (it != state.season) model.season(it) })
                            } },
                            count = seriesEpisodeCountLabel(episodes.size, false,
                                episodeQuery.isNotBlank() || episodeFilter != TorrentEpisodeFilter.ALL),
                            compact = phone, inline = !phone, posterRowLayout = !phone, newestFirst = newestFirst,
                            onNewestFirst = { newestFirst = it; requestEpisodeScroll(0) },
                            listView = listView, onListView = {
                                val anchor = visibleEpisodeIndices().firstOrNull() ?: 0
                                if (it) episodesScroll.requestScrollToItem(anchor) else episodeRail.list.requestScrollToItem(anchor)
                                if (easy) easyList = it else setListView(it)
                            },
                            searchOpen = episodeSearchOpen,
                            onSearch = { if (episodeSearchOpen) closeEpisodeSearch()
                                else { episodeEditing = true; episodeSearchOpen = true } },
                            searchRequester = searchFocus, sortRequester = sortFocus, layoutRequester = layoutFocus,
                            onSortApplied = { episodes.firstOrNull()?.let(::focusEpisode) },
                            onGoToEpisode = { number -> state.episodes.firstOrNull { it.episodeNumber == number }?.let { episode ->
                                episodeQuery = ""; episodeFilter = TorrentEpisodeFilter.ALL
                                handoff("episode:${episode.seasonNumber}:${episode.episodeNumber}") { }
                            } },
                            onLastWatched = lastWatched?.tmdbEpisode?.let { episode -> {
                                episodeQuery = ""; episodeFilter = TorrentEpisodeFilter.ALL
                                handoff("episode:${episode.seasonNumber}:${episode.episodeNumber}") {
                                    if (episode.seasonNumber != state.season) model.season(episode.seasonNumber)
                                }
                            } },
                            beforeAction = { episodeEditing = false; keyboard?.hide() },
                            searchField = {
                                SeriesEpisodeSearchField(episodeQuery,
                                    { episodeQuery = it; requestEpisodeScroll(0) }, ::closeEpisodeSearch,
                                    modifier = Modifier.focusRequester(inputFocus), readOnly = !episodeEditing,
                                    activate = { episodeEditing = true; controlScope.launch {
                                        withFrameNanos { }; inputFocus.requestFocus(); keyboard?.show()
                                    } }, clear = { episodeQuery = ""; requestEpisodeScroll(0) },
                                    options = KeyboardOptions(imeAction = ImeAction.Search),
                                    actions = KeyboardActions(onSearch = { episodeEditing = false; keyboard?.hide() }))
                            }, modifier = Modifier.onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && episodes.isNotEmpty()) {
                                    episodeEditing = false; keyboard?.hide(); enterEpisodes(); true
                                } else false
                            })
                    }) {
                        state.nextStatus?.let { Text(it, color = Color.White.copy(alpha = .55f), fontSize = 11.sp, lineHeight = 14.sp) }
                        if (state.loading != null && episodes.isEmpty() && phone) Text("Loading episodes…")
                        state.error?.let { TorrentError(it) { state.season?.let(model::season) } }
                        if (episodes.isEmpty() && state.loading == null && state.error == null) Text(
                            if (episodeQuery.isNotBlank() || episodeFilter != TorrentEpisodeFilter.ALL) "No episodes match your filters."
                            else "No episodes available for this season.")
                        var railTarget by remember(title.key, state.season) { mutableStateOf<Pair<Int, Int>?>(null) }
                        fun moveRail(index: Int): Boolean {
                            val target = episodes.getOrNull(index) ?: return false
                            railTarget = target.seasonNumber to target.episodeNumber
                            episodeRail.focusEpisode(index, reduceMotion) {
                                runCatching { requester("episode:${target.seasonNumber}:${target.episodeNumber}").requestFocus() }.getOrDefault(false)
                            }
                            return true
                        }
                        val episodeCard: @Composable (Int, TmdbEpisode, Modifier) -> Unit = { index, episode, cell ->
                                val key = "episode:${episode.seasonNumber}:${episode.episodeNumber}"
                                val open = { model.episode(episode) }
                                val episodeModifier = cell.then(entryModifier(key)).onFocusChanged {
                                    if (it.isFocused) focusedEpisode = episode.seasonNumber to episode.episodeNumber
                                }.onPreviewKeyEvent { event ->
                                    if (!listView && event.type == KeyEventType.KeyDown) {
                                        val cursor = if (episodeRail.motion.isMoving) episodes.indexOfFirst {
                                            (it.seasonNumber to it.episodeNumber) == railTarget
                                        }.takeIf { it >= 0 } ?: index else index
                                        return@onPreviewKeyEvent when (event.key) {
                                            Key.DirectionLeft -> if (cursor > 0) moveRail(cursor - 1) else {
                                                episodeRail.motion.cancel(); runCatching { requester("season").requestFocus() }.getOrDefault(false)
                                            }
                                            Key.DirectionRight -> if (cursor < episodes.lastIndex) moveRail(cursor + 1) else {
                                                episodeRail.motion.cancel(); runCatching { sortFocus.requestFocus() }.getOrDefault(false)
                                            }
                                            Key.DirectionUp, Key.Menu -> { episodeRail.motion.cancel(); runCatching { sortFocus.requestFocus() }.getOrDefault(false) }
                                            Key.DirectionDown -> true
                                            else -> false
                                        }
                                    }
                                    if (event.type != KeyEventType.KeyDown) false else {
                                        val target = when {
                                            event.key == Key.DirectionLeft && (if (posterRow) index == 0 else index % episodeColumns == 0) -> "season"
                                            event.key == Key.DirectionRight && (if (posterRow) index == episodes.lastIndex else index % episodeColumns == episodeColumns - 1 || index == episodes.lastIndex) -> "episode-sort"
                                            event.key == Key.DirectionUp && posterRow -> "episode-sort"
                                            event.key == Key.DirectionUp && index < episodeColumns -> if (index == 0) "season" else "episode-sort"
                                            else -> null
                                        }
                                        target?.let { runCatching { requester(it).requestFocus() }.getOrDefault(false) } ?: false
                                    }
                                }
                                val saved = state.library.continueWatching.firstOrNull {
                                    it.tmdbId == title.id && it.series && it.season == episode.seasonNumber && it.episode == episode.episodeNumber
                                }
                                TorrentEpisodeCard(title, episode, saved, listView, wide = !phone, compactList = listView && episodeColumns > 1,
                                    modifier = episodeModifier,
                                    onClick = open, onOptionsRequest = { alternateOptions = torrentAlternateRequest(title, episode) to key })
                        }
                        if (!listView) SeriesEpisodeRow(episodes, episodeRail,
                            key = { "${it.seasonNumber}:${it.episodeNumber}" }, phone = phone,
                            modifier = Modifier.weight(1f).fillMaxWidth(), content = episodeCard)
                        else StableEpisodeGrid(episodes, episodeColumns, episodesScroll,
                            key = { "${it.seasonNumber}:${it.episodeNumber}" },
                            requester = { requester("episode:${it.seasonNumber}:${it.episodeNumber}") },
                            preferredHeight = if (phone || episodeColumns == 1) null else 78.dp * episodeFontScale,
                            minimumHeight = (if (television) 60.dp else 64.dp) * episodeFontScale, fitRows = !phone && episodeColumns > 1,
                            verticalGap = if (phone) 16.dp else if (episodeColumns == 1) (if (configuration.usesShortWideLayout(television)) 4.dp else 8.dp) else null,
                            contentPadding = if (!phone && episodeColumns == 1) PaddingValues(end = 6.dp) else null,
                            modifier = Modifier.weight(1f).focusRestorer()) { index, episode, cell ->
                                episodeCard(index, episode, if (phone) cell.padding(start = 10.dp, end = 16.dp) else cell)
                            }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).focusRestorer(), state = sourcesScroll,
                        contentPadding = PaddingValues(bottom = 20.dp)) {
                        item("movie-details") {
                            TorrentMovieDetails(title, inList, toggleSaved, ::back,
                                showBack = phone, artworkHost = if (phone) null else ({ card -> movieArtwork = card }),
                                playFocus = requester("movie-sources"), backFocus = requester("details-back"),
                                magnetFocus = requester("manual"), openMagnet = openMagnet,
                                openRelated = { related -> navigate { model.openRelated(related) } },
                                sources = model::showTorrentSources)
                        }
                    }
                }
            }
        }
    }
        if (phone && state.title == null) Column(Modifier.align(Alignment.BottomCenter)
            .onSizeChanged { bottomChrome = with(chromeDensity) { it.height.toDp() } }) {
            val preferred = displayedTitles.firstOrNull { it.key == focusedTitle } ?: displayedTitles.firstOrNull()
            TorrentPhoneDock(browseTab, myListSelected, { openRoot(DashboardSurface.HOME) },
                { openRoot(if (it) DashboardSurface.SERIES else DashboardSurface.MOVIES) }, ::openMyList, portalEntryFocus,
                if (state.downloadsOpen) requester("downloads-back")
                else if (state.libraryPage != null) requester("library-back")
                else if (browsingFeeds) requester("home:native")
                else preferred?.let { requester("title:${it.key}") }, requester("home:dock"), entryModifier("my-list-tab"))
        }
    if (phone && state.title == null) Box(Modifier.align(Alignment.TopCenter)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { header() }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
    }
    if (state.title != null && state.sources != null && state.sourcesOpen && !transferOpen && state.playing == null) {
        TorrentTitleSourcesSheet(state, close = {
            val target = state.episode?.let { "episode:${it.seasonNumber}:${it.episodeNumber}" } ?: "movie-sources"
            handoff(target, model::dismissTorrentSources)
        }, refresh = model::torrentSources, choose = model::source, select = model::selectTorrentSource,
            stop = model::stopTorrentSourceSearch, options = { sourceOptions = it },
            sourceModifier = { entryModifier("source:${it.key}") })
    }
    if (transferOpen) TorrentPreparationDialog(state, model::cancelTransfer, model::retryTransfer, model::file)
    if (categories) TorrentCategoriesDialog(state.surface, state.homeCollection?.section, ::closeCategories,
        customize = { categories = false; configure = true }) { section ->
        closeCategories()
        navigate { model.homeCollection(TorrentHomeCollection("section:${section.name}", section.title,
            section.series, section = section), "tmdb-categories") }
    }
    if (configure) TorrentConfigurationDialog(state.surface, state.discoveryConfiguration,
        close = { runCatching { requester("tmdb-categories").requestFocus() }; configure = false },
        save = { value -> runCatching { requester("tmdb-categories").requestFocus() }; configure = false; model.configureDiscovery(value) })
    sourceOptions?.let { source ->
        fun close() { runCatching { requester("source:${source.key}").requestFocus() }; sourceOptions = null }
        val request = torrentAlternateRequest(source, state.title, state.episode, state.series)
        val sources = if (source.kind.media) sourceTileMenuActions(request, ::close) else emptyList()
        val reset = LocalResetTileSources.current
        val manage = buildList {
            if (source.addon?.url == null) add(TileMenuAction("magnet", "Copy magnet link", Icons.Default.ContentCopy) { close(); model.copyMagnet(source) })
            if (request != null && reset != null) add(TileMenuAction("reset", "Reset this tile", Icons.Default.RestartAlt) { close(); reset(request) })
        }
        CategorizedTileActionSheet(source.title, listOfNotNull(
            TileMenuAction("play", if (source.kind.media) "Play" else "Choose file to play", Icons.Default.PlayArrow,
                enabled = source.playable) { close(); model.source(source) },
            tileMenuGroup("sources", "Play from another source", Icons.Default.AltRoute, sources),
            tileMenuGroup("downloads", "Downloads", Icons.Default.Download, listOf(
                TileMenuAction("download", "Download for later", Icons.Default.Download) { close(); model.download(source) })),
            tileMenuGroup("manage", "Manage tile", Icons.Default.Tune, manage)), ::close)
    }

    libraryOptions?.let { (entry, origin) ->
        val card = entry.card
        val saved = state.library.saved.any { it.key == entry.key }
        fun close() {
            val target = when {
                phone && !easy && myListSelected && origin != "library-back" -> "library-native"
                phone && browsingFeeds && origin.startsWith("home:") && origin != "home:hero" -> "home:native"
                else -> origin
            }
            if (target == "home:native") homeFocusRestorer.restorePreservingViewport()
            else runCatching { requester(target).requestFocus() }
            libraryOptions = null
        }
        fun remove(fromSaved: Boolean, action: () -> Unit) {
            val inSaved = origin.startsWith("library:MY_LIST:")
            if (inSaved != fromSaved) { close(); action(); return }
            val entries = if (fromSaved) state.library.saved else state.library.continueWatching
            val index = entries.indexOfFirst { it.key == entry.key }
            val next = entries.getOrNull(index + 1) ?: entries.getOrNull(index - 1)
            val destination = next?.let { origin.removeSuffix(entry.key) + it.key }
                ?: if (origin.startsWith("library:")) "library-back"
                else if (homeHero != null) "home:hero" else "search"
            handoff(destination) { libraryOptions = null; action() }
        }
        val request = torrentAlternateRequest(entry)
        val sources = sourceTileMenuActions(request, ::close).toMutableList()
        if (entry.card != null) sources.add(1.coerceAtMost(sources.size),
            TileMenuAction("torrents", "Torrent files", Icons.Default.Search) { close(); model.searchTorrents(request) })
        val reset = LocalResetTileSources.current
        val prefetch = LocalEpisodePrefetchActions.current?.invoke(request)
        val details = buildList {
            if (card != null) add(TileMenuAction("details", "Open details", Icons.Default.Info) { close(); navigate { model.openLibraryDetails(entry, origin) } })
            if (card != null && !card.adult) add(TileMenuAction("trailer", "Watch trailer", Icons.Default.SmartDisplay,
                custom = { modifier -> DiscoveryTrailerAction(card, modifier = modifier, sheetAction = true) }))
        }
        val library = listOf(TileMenuAction("favorite", if (saved) "Remove from My List" else "Add to My List", Icons.Default.FavoriteBorder) {
            if (saved) remove(true) { model.removeSaved(entry) } else { model.toggleSaved(entry); close() }
        })
        val manage = buildList {
            reset?.let { action -> add(TileMenuAction("reset", "Reset this tile", Icons.Default.RestartAlt) { close(); action(request) }) }
            if (state.library.continueWatching.any { it.key == entry.key }) add(
                TileMenuAction("remove-progress", "Remove from Continue Watching", Icons.Default.Delete) { remove(false) { model.removeContinueWatching(entry) } })
        }
        CategorizedTileActionSheet(entry.title, listOfNotNull(
            tileMenuGroup("sources", "Play from another source", Icons.Default.AltRoute, sources),
            tileMenuGroup("downloads", "Downloads", Icons.Default.Download, prefetchTileMenuActions(prefetch, ::close)),
            tileMenuGroup("details", "Details & discover", Icons.Default.Info, details),
            tileMenuGroup("library", "My List & progress", Icons.Default.FavoriteBorder, library),
            tileMenuGroup("manage", "Manage tile", Icons.Default.Tune, manage)), ::close)
    }

    val batchQueue = state.title?.takeIf { it.series }?.let { rememberSeriesDownloadQueue(it.media, torrentCard = it) }
    val batchActions = rememberEpisodeDownloadMenuActions(alternateOptions?.first?.item?.copy(
        seasonNumber = alternateOptions?.first?.season, episodeNumber = alternateOptions?.first?.episode), batchQueue) { alternateOptions = null }
    alternateOptions?.let { (request, origin) ->
        val selectedEpisode = torrentEpisodeForRequest(state.title, state.episodes, request)
        fun close() {
            val target = if (browsingFeeds && origin.startsWith("home:") && origin != "home:hero") "home:native" else origin
            if (target == "home:native") homeFocusRestorer.restorePreservingViewport()
            else runCatching { requester(target).requestFocus() }
            alternateOptions = null
        }
        val reset = com.nikhil.niktv.ui.LocalResetTileSources.current
        val label = (request.series?.title ?: request.item.title) + selectedEpisode?.let {
            " - S${it.seasonNumber}:E${it.episodeNumber}"
        }.orEmpty()
        TorrentEpisodeTileActions(title = label, batchDownloads = batchActions,
                request = request, dismiss = ::close,
                playAlternate = playAlternate?.let { play -> ({ close(); play(request) }) },
                searchAlternate = searchAlternate?.let { search -> ({ close(); search(request) }) },
                searchMovieBox = searchMovieBox?.let { search -> ({ close(); search(request) }) },
                searchTorrents = { close(); model.searchTorrents(request) },
                refreshMetadata = selectedEpisode?.let { episode -> ({ close(); model.refreshEpisodeMetadata(episode) }) },
                download = selectedEpisode?.let { episode -> ({ close(); model.downloadEpisode(episode) }) }
                    ?: if (request.type == CatalogType.MOVIES) ({ close(); model.downloadMovie(request) }) else null,
                reset = reset?.let { action -> ({ close(); action(request) }) })
    }
    if (manual) TorrentOpenDialog(close = {
        if (state.title?.series == true) handoff("series-options") { manual = false }
        else manual = false
    },
        browse = { torrentFilePicker.launch(arrayOf("*/*")) },
        open = { source -> manual = false; model.manual(source) })
}

/** Filters public TMDB collections locally; it never fetches every category. */
@Composable private fun TorrentCategoriesDialog(surface: DashboardSurface, selected: TmdbHomeSection?, close: () -> Unit,
    customize: () -> Unit, open: (TmdbHomeSection) -> Unit) {
    var filter by remember { mutableStateOf("") }
    var series by remember { mutableStateOf<Boolean?>(null) }
    val sections = TmdbHomeSection.entries.filter {
        (series == null || it.series == series) && it.title.contains(filter.trim(), ignoreCase = true)
    }
    val initial = remember { selected ?: TmdbHomeSection.entries.first() }
    val initialFocus = remember { FocusRequester() }
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = TmdbHomeSection.entries.indexOf(initial))
    val keyboardVisible = WindowInsets.isImeVisible
    NikContentSheet(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false), sheetMaxWidth = 680.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp),
            contentAlignment = Alignment.BottomCenter) {
            Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().height((maxHeight * if (keyboardVisible) 1f else .86f).coerceAtMost(600.dp))
                .initialFocusEntry(initialFocus),
            color = Color.Transparent,
            contentColor = Color.White) {
                Column(Modifier.padding(if (keyboardVisible) 8.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(if (keyboardVisible) 6.dp else 8.dp)) {
                    if (!keyboardVisible) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("TMDB categories", Modifier.weight(1f), fontSize = 18.sp, lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold)
                        TorrentButton("Close", Icons.Default.Close, Modifier.size(36.dp), iconOnly = true, onClick = close)
                    }
                    if (!keyboardVisible) TorrentButton("Customize ${surface.displayTitle()}", Icons.Default.Tune,
                        Modifier.fillMaxWidth().height(42.dp), onClick = customize)
                    TorrentTextField(filter, { filter = it }, "Filter category names", Modifier.fillMaxWidth()) {}
                    if (!keyboardVisible) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(null to "All", false to "Movies", true to "Series").forEach { (value, label) ->
                            TorrentButton(label, null, Modifier.weight(1f).height(36.dp), primary = series == value,
                                onClick = { series = value })
                        }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll,
                        verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 4.dp)) {
                        items(sections, key = { it.name }) { section ->
                            var focused by remember { mutableStateOf(false) }
                            Surface(onClick = { open(section) }, modifier = Modifier.fillMaxWidth()
                                .then(if (section == initial) Modifier.focusRequester(initialFocus) else Modifier)
                                .onFocusChanged { focused = it.isFocused }, shape = RoundedCornerShape(10.dp),
                                color = if (focused) Color(0xFF303A49) else if (section == selected) Color.White.copy(alpha = .12f) else Color.White.copy(alpha = .055f),
                                border = BorderStroke(2.dp, if (focused) Color.White else Color.Transparent)) {
                                Row(Modifier.heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(if (section.series) Icons.Default.Tv else Icons.Default.Movie, null,
                                        Modifier.size(18.dp), tint = Color.White.copy(alpha = .7f))
                                    Text(section.title, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 17.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (section == selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                                }
                            }
                        }
                        if (sections.isEmpty()) item { Text("No matching categories", fontSize = 13.sp,
                            color = Color.White.copy(alpha = .65f), modifier = Modifier.padding(vertical = 8.dp)) }
                    }
                }
            }
        }
    }
}

@Composable private fun TorrentConfigurationDialog(surface: DashboardSurface, initial: TorrentDiscoveryConfiguration,
    close: () -> Unit, save: (TorrentDiscoveryConfiguration) -> Unit) {
    var sections by remember { mutableStateOf(initial.sections) }
    var genreMarkets by remember { mutableStateOf(if (initial.genres) initial.genreMarkets else emptySet()) }
    var providers by remember { mutableStateOf(initial.providers) }
    val pairs = remember(surface) { tmdbCategoryPairs(surface) }
    val closeFocus = remember { FocusRequester() }
    NikContentSheet(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false), sheetMaxWidth = 680.dp) {
        Surface(Modifier.padding(16.dp).widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight()
            .initialFocusEntry(closeFocus),
            color = Color.Transparent,
            contentColor = Color.White) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${surface.displayTitle()} · Torrent categories", fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("Only this Torrent screen is affected.", fontSize = 12.sp, color = Color.LightGray)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.weight(1f))
                    Text("Hollywood", Modifier.width(72.dp), fontSize = 10.sp, color = Color.LightGray)
                    Text("Bollywood", Modifier.width(72.dp), fontSize = 10.sp, color = Color.LightGray)
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(pairs, key = { it.hollywood.name }) { pair ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(pair.title + if (surface == DashboardSurface.HOME) { if (pair.hollywood.series) " · Series" else " · Movies" } else "",
                                Modifier.weight(1f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            listOf(pair.hollywood, pair.bollywood).forEach { section ->
                                TorrentConfigurationToggle(section.title, section in sections, Modifier.width(72.dp)) {
                                    sections = if (section in sections) sections - section else sections + section
                                }
                            }
                        }
                    }
                    item { HorizontalDivider(Modifier.padding(vertical = 5.dp)) }
                    items(GenreMarket.entries, key = { "genres:${it.name}" }) { market ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(market.heading, Modifier.weight(1f), fontSize = 13.sp)
                            TorrentConfigurationToggle(market.heading, market in genreMarkets, Modifier.width(72.dp)) {
                                genreMarkets = if (market in genreMarkets) genreMarkets - market else genreMarkets + market
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Providers", Modifier.weight(1f), fontSize = 13.sp)
                            TorrentConfigurationToggle("Providers", providers, Modifier.width(72.dp)) { providers = !providers }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TorrentButton("Clear", Icons.Default.ClearAll, Modifier.weight(1f).height(40.dp)) { sections = emptyList(); genreMarkets = emptySet(); providers = false }
                    TorrentButton("Cancel", Icons.Default.Close, Modifier.weight(1f).height(40.dp).focusRequester(closeFocus), onClick = close)
                    TorrentButton("Apply", Icons.Default.Check, Modifier.weight(1f).height(40.dp), primary = true) {
                        save(TorrentDiscoveryConfiguration(sections, genres = genreMarkets.isNotEmpty(), providers = providers, genreMarkets = genreMarkets))
                    }
                }
            }
        }
    }
}

@Composable private fun TorrentConfigurationToggle(label: String, selected: Boolean, modifier: Modifier, change: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(onClick = change, modifier = modifier.height(40.dp).onFocusChanged { focused = it.isFocused }
        .semantics { contentDescription = label; this.selected = selected }, shape = RoundedCornerShape(8.dp),
        color = if (selected) Color(0x663D3E45) else Color.White.copy(alpha = .04f),
        border = BorderStroke(2.dp, if (focused) Color.White else Color.Transparent)) {
        Box(contentAlignment = Alignment.Center) { Icon(if (selected) Icons.Default.Check else Icons.Default.Remove, null, Modifier.size(19.dp)) }
    }
}

@Composable private fun TorrentPhoneLibrary(entries: List<TorrentLibraryEntry>,
    reduceMotion: Boolean, requester: (String) -> FocusRequester,
    open: (TorrentLibraryEntry, String) -> Unit, options: (TorrentLibraryEntry, String) -> Unit) {
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val index = entries.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    val entry = entries.getOrNull(index)
    fun move(delta: Int) {
        if (entries.isNotEmpty()) selectedKey = entries[Math.floorMod(index + delta, entries.size)].key
    }
    val rows = remember(entries, open, options) {
        listOf(false, true).mapNotNull { series ->
            entries.filter { it.series == series }.takeIf { it.isNotEmpty() }?.let { saved ->
                NativeDiscoveryRow(if (series) "saved-series" else "saved-movies", if (series) "Series" else "Movies",
                    saved.map { value ->
                        val origin = "library:MY_LIST:${value.key}"
                        NativeDiscoveryItem(origin, value.title, value.subtitle, value.poster ?: value.backdrop,
                            onClick = { open(value, origin) }, onLongClick = { options(value, origin) },
                            source = DiscoveryTileSource.TMDB)
                    })
            }
        }.ifEmpty { listOf(NativeDiscoveryRow("saved-empty", "Use + on a title to add it to My List.", emptyList())) }
    }
    TorrentPhoneFeed(rows, entry?.card, inList = true,
        bodyFocus = requester("library-native"), playFocus = requester("library-back"),
        open = { entry?.let { open(it, "library-back") } },
        save = { entry?.let { options(it, "library-back") } },
        previous = { move(-1) }, next = { move(1) }, index = index, count = entries.size,
        popup = false, reduceMotion = reduceMotion)
}

@Composable private fun TorrentPhoneDock(browseTab: DashboardSurface?, myListSelected: Boolean,
    openHome: () -> Unit, select: (Boolean) -> Unit, openMyList: () -> Unit,
    portalEntryFocus: FocusRequester?, contentFocus: FocusRequester?, homeFocus: FocusRequester, myListModifier: Modifier) {
    val portalTrigger = portalEntryFocus ?: remember { FocusRequester() }
    val keyboardVisible = WindowInsets.isImeVisible
    DiscoveryPhoneBottomNavigation(
        selected = if (myListSelected) DiscoveryPhoneDestination.LIBRARY else browseTab?.phoneTab(),
        select = { destination ->
            when (destination) {
                DiscoveryPhoneDestination.HOME -> openHome()
                DiscoveryPhoneDestination.MOVIES -> select(false)
                DiscoveryPhoneDestination.SERIES -> select(true)
                DiscoveryPhoneDestination.LIBRARY -> openMyList()
                else -> Unit
            }
        },
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, if (keyboardVisible) 0 else placeable.height) {
                if (!keyboardVisible) placeable.placeRelative(0, 0)
            }
        },
        showLiveTv = false, portalTrigger = portalTrigger
    ) { destination ->
        Modifier.then(when (destination) {
            DiscoveryPhoneDestination.HOME -> Modifier.focusRequester(homeFocus)
            DiscoveryPhoneDestination.LIBRARY -> myListModifier
            else -> Modifier
        }).onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key in listOf(Key.DirectionUp, Key.DirectionDown) && contentFocus != null)
                runCatching { contentFocus.requestFocus() }.getOrDefault(false)
            else false
        }
    }
}

@Composable private fun TorrentMovieDetails(card: DiscoveryCard, inList: Boolean, save: () -> Unit,
    back: () -> Unit, showBack: Boolean, playFocus: FocusRequester, backFocus: FocusRequester, magnetFocus: FocusRequester,
    openMagnet: () -> Unit, openRelated: (DiscoveryCard) -> Unit, artworkHost: ((DiscoveryCard) -> Unit)? = null, sources: () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { DiscoveryRepository(context.applicationContext) }
    val metadata = remember(repository, card) {
        object : DiscoveryDataSource by repository {
            override suspend fun providerDetails(item: com.nikhil.niktv.model.MediaItem, type: CatalogType,
                stale: (DiscoveryDetails) -> Unit): DiscoveryDetails = repository.details(card, stale)
        }
    }
    CompositionLocalProvider(LocalProviderArtworkHost provides artworkHost) {
    ProviderDetailHeader(card.media, CatalogType.MOVIES, app = null,
        play = sources, close = back, favorite = save, isFavorite = inList,
        openTmdbMovie = { openRelated(it.tmdb.discovery()) },
        openTmdbSeries = { openRelated(it.tmdb.discovery()) },
        playRequester = playFocus, backRequester = backFocus,
        playLabel = "Sources", metadataSource = metadata,
        showBackButton = showBack, showMovieOptions = false, initialCard = card,
        openDiscoveryDetail = { if (it.torrentPublished()) openRelated(it) },
        tools = { DiscoveryAction("Open magnet", Icons.Default.Link, iconOnly = true,
            modifier = Modifier.focusRequester(magnetFocus), onClick = openMagnet) })
    }
}

@Composable private fun TorrentLoading(label: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(label, color = Color.White.copy(alpha = .75f), style = MaterialTheme.typography.bodySmall)
    }
}
@Composable private fun TorrentError(text: String, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        TorrentButton("Retry", Icons.Default.Refresh, Modifier.height(38.dp), onClick = retry)
    }
}

@Composable private fun TorrentListCard(title: String, detail: String, modifier: Modifier = Modifier,
    artwork: String? = null, uniform: Boolean = false, onLongClick: (() -> Unit)? = null,
    actionIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.PlayArrow,
    transferSource: String? = null, onClick: () -> Unit) {
    val download = observedMediaDownloadBadge(source = transferSource)
    var focused by remember { mutableStateOf(false) }
    Surface(modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
        .remoteCombinedClickable(onClick = onClick, onLongClick = onLongClick,
            interactionSource = remember { MutableInteractionSource() }, showIndication = false), shape = RoundedCornerShape(12.dp),
        color = if (focused) Color(0xFF303A49) else Color.White.copy(alpha = .055f),
        border = BorderStroke(if (focused) 2.dp else 1.dp, Color.White.copy(alpha = if (focused) .95f else .15f))) {
        Row(Modifier.heightIn(min = if (uniform) 64.dp else 0.dp).padding(if (uniform) 8.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (artwork != null) AsyncImage(artwork, null, Modifier.size(width = if (uniform) 80.dp else 104.dp, height = if (uniform) 45.dp else 58.dp)
                .clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
                    minLines = if (uniform || transferSource != null) 2 else 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail.isNotBlank() || uniform) Text(listOfNotNull(download?.label, detail.takeIf { it.isNotBlank() }).joinToString(" · "), fontSize = 11.sp, lineHeight = 14.sp,
                    color = if (download != null) Color(0xFFAAE8D8) else Color.White.copy(alpha = .65f),
                    minLines = if (transferSource != null) 2 else 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(actionIcon, null, Modifier.size(20.dp), tint = Color.White.copy(alpha = .7f))
        }
    }
}

@Composable private fun TorrentButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier = Modifier,
    primary: Boolean = false, enabled: Boolean = true, iconOnly: Boolean = false, onClick: () -> Unit) {
    if (iconOnly) DiscoveryAction(label, icon, iconOnly = true, modifier = modifier, enabled = enabled, focusHint = label !in setOf("Back", "Search"), onClick = onClick)
    else NikTvActionButton(label, onClick,
        modifier.width((label.length * 7 + if (icon != null) 42 else 24).coerceIn(88, 180).dp), primary, icon, enabled)
}

/** D-pad focus is read-only. Touch or OK activates the editor and IME together. */
@Composable internal fun TorrentTextField(value: String, change: (String) -> Unit, label: String, modifier: Modifier,
    submit: () -> Unit) = TorrentTextField(value, change, label, modifier, KeyboardType.Text, submit = submit)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)
@Composable internal fun TorrentTextField(value: String, change: (String) -> Unit, label: String, modifier: Modifier,
    keyboardType: KeyboardType, activationRequest: Int = 0, editFinished: () -> Unit = {},
    editRequested: () -> Unit = {}, compact: Boolean = false, activationState: PortalSearchActivation? = null, submit: () -> Unit) =
    PortalSearchField(value, change, label, modifier, keyboardType, activationRequest, editFinished, editRequested, compact, activationState, submit)

internal fun torrentSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    bytes > 0 -> "${bytes / 1024} KB"
    else -> "0 KB"
}


/** Same entry on touch and D-pad; opening the dialog never activates the keyboard. */
@Composable
internal fun TorrentOpenDialog(close: () -> Unit, browse: () -> Unit, open: (String) -> Unit) {
    var source by remember { mutableStateOf("") }
    val browseFocus = remember { FocusRequester() }
    NikContentSheet(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false), sheetMaxWidth = 920.dp) {
        Surface(Modifier.fillMaxWidth()
            .initialFocusEntry(browseFocus, entryHandled = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Touch),
            color = Color.Transparent,
            contentColor = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Open torrent", style = MaterialTheme.typography.titleMedium)
                Text("Browse a downloaded .torrent file, or paste a magnet link or torrent URL.",
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .7f))
                TorrentButton("Browse file", Icons.Default.FolderOpen,
                    Modifier.fillMaxWidth().height(44.dp).focusRequester(browseFocus), onClick = browse)
                androidx.compose.material3.OutlinedTextField(
                    value = source, onValueChange = { source = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Magnet or torrent URL") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = {
                        if (source.isNotBlank()) open(source)
                    }),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.White, unfocusedBorderColor = Color(0xFF454B58),
                        cursorColor = Color.White, focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                    shape = RoundedCornerShape(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TorrentButton("Cancel", null, Modifier.height(42.dp), onClick = close)
                    TorrentButton("Open", Icons.Default.PlayArrow, Modifier.height(42.dp), primary = true,
                        enabled = source.isNotBlank()) { open(source) }
                }
            }
        }
    }
}
