package com.nikhil.niktv.sports

import androidx.activity.compose.BackHandler
import com.nikhil.niktv.ui.remoteCombinedClickable
import androidx.compose.material.icons.filled.Download
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nikhil.niktv.discovery.DiscoveryAction
import com.nikhil.niktv.ui.initialFocusEntry
import com.nikhil.niktv.ui.remoteFocusFrame
import com.nikhil.niktv.ui.NikTvSecondaryActionButton
import com.nikhil.niktv.ui.isTvLikeDevice
import com.nikhil.niktv.ui.usesShortWideLayout
import com.nikhil.niktv.data.RemoteCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CricketHighlightsScreen(onClose: () -> Unit, selectTab: (SportsTab) -> Unit,
    vm: CricketHighlightsViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val preferences = remember(context) { CricketBrowsePreferences(context) }
    LaunchedEffect(RemoteCredentials.values) {
        val defaults = preferences.read()
        vm.selectAppVersion(defaults.version)
        vm.selectRegion(defaults.region)
        if (state.playing == null && state.preparingId == null) vm.refresh()
    }
    val scope = rememberCoroutineScope()
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(65_537)
                        var count = 0
                        while (count < buffer.size) {
                            val read = input.read(buffer, count, buffer.size - count)
                            if (read < 0) break
                            count += read
                        }
                        buffer.copyOf(count)
                    }
                        ?: throw IllegalArgumentException("Empty configuration")
                    require(bytes.size <= 65_536)
                    RemoteCredentials.saveLocalCricketConfiguration(context, bytes.toString(Charsets.UTF_8))
                }
                vm.refresh()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { vm.configurationFailed() }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) vm.refreshIfStale()
            if (event == Lifecycle.Event.ON_STOP) vm.cancelPreparation()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); vm.cancelPreparation() }
    }
    BackHandler(state.playing != null || state.preparingId != null || state.selected != null) { vm.stopPlayback() }
    val browseState = rememberSaveableStateHolder()
    BackHandler(state.collectionId != null && state.playing == null && state.selected == null) { vm.selectCollection(null) }
    val playing = state.playing
    val save = highlightDownloadAction(state)
    CompositionLocalProvider(LocalHighlightDownload provides save) {
    if (playing != null) {
        SportsPlayer(playing, state.selected?.title.orEmpty(), vm::stopPlayback,
            saveHighlight = { state.selected?.let(save) }, sourceAttemptId = state.attempt, onRetryFresh = vm::retryPlayback,
            onTerminalFailure = { vm.playbackFailed(state.attempt) })
    } else browseState.SaveableStateProvider("cricket-browse") { CricketHighlightsContent(state, onClose, selectTab, vm::refresh, vm::play, vm::retryPlayback, vm::stopPlayback,
        importConfiguration = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
        selectCollection = vm::selectCollection, loadMore = vm::loadMore,
        selectRegion = { region -> preferences.setRegion(region); vm.selectRegion(region) },
        selectAppVersion = { version -> preferences.setVersion(version); vm.selectAppVersion(version) }) }
    }
}

@Composable
internal fun CricketHighlightsContent(state: CricketHighlightsState, onClose: () -> Unit,
    selectTab: (SportsTab) -> Unit, refresh: () -> Unit, play: (String) -> Unit,
    retryPlayback: () -> Unit = {}, dismissPlayback: () -> Unit = {}, importConfiguration: () -> Unit = {},
    selectCollection: (Int?) -> Unit = {}, loadMore: () -> Unit = {}, selectRegion: (String) -> Unit = {}, selectAppVersion: (String) -> Unit = {}) {
    val compact = sportsPhoneLayout()
    val configuration = LocalConfiguration.current
    val gridMinWidth = if (compact) 160 else if (configuration.usesShortWideLayout(LocalContext.current.isTvLikeDevice(configuration))) 240 else 280
    val tabFocus = remember { SportsTab.entries.associateWith { FocusRequester() } }
    val header = tabFocus.getValue(SportsTab.HIGHLIGHTS)
    val entry = remember { FocusRequester() }
    var versionOpen by remember { mutableStateOf(false) }
    var regionOpen by remember { mutableStateOf(false) }
    val search = remember { FocusRequester() }
    val more = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    val scroll = rememberLazyGridState()
    var query by rememberSaveable { mutableStateOf("") }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var lastFocusKey by rememberSaveable { mutableStateOf<String?>(null) }
    var previousCollection by rememberSaveable { mutableStateOf(state.collectionId) }
    var previousCatalogue by rememberSaveable { mutableStateOf("${state.region}:${state.appVersion}") }
    LaunchedEffect(state.collectionId, state.region, state.appVersion) {
        val catalogue = "${state.region}:${state.appVersion}"
        if (previousCollection != state.collectionId || previousCatalogue != catalogue) {
            query = ""; lastFocusKey = null
            if (previousCatalogue != catalogue) searchVisible = false
            scroll.scrollToItem(0); previousCollection = state.collectionId; previousCatalogue = catalogue
        }
    }
    BackHandler(searchVisible && state.selected == null) { searchVisible = false; query = "" }
    val scopeFocus = remember { FocusRequester() }
    val scopes = remember(state.sections) { (listOf("All highlights") + state.sections.map { it.title }).distinct() }
    var selectedScope by rememberSaveable(searchVisible, state.collectionId) { mutableStateOf(scopes.first()) }
    val activeScope = selectedScope.takeIf { searchVisible && it in scopes } ?: scopes.first()
    val visible = remember(state.videos, query) { state.videos.filter { it.title.contains(query.trim(), true) } }
    val sections = remember(state.sections, state.videos, query, activeScope) {
        state.sections.ifEmpty { listOf(CricketVideoSection(null, "Featured highlights", state.videos)) }
            .filter { activeScope == scopes.first() || it.title == activeScope }
            .map { section -> section.copy(videos = section.videos.filter { it.title.contains(query.trim(), true) }) }
            .filter { it.videos.isNotEmpty() }
    }
    // Choose entry once. A tile receiving focus must not schedule another initial-focus request.
    val hub = LocalSportsHub.current
    val sourceEntry = remember(hub?.selected, hub?.available) { hub?.takeIf { it.pendingFocus }?.selectedSourceTabFocus() }
    val contentUp = hub.selectedSourceTabFocus() ?: header
    val initial = sourceEntry ?: remember {
        // Validate only the saved entry point. Scanning the entire catalogue on
        // every D-pad movement adds work even though the result is ignored.
        val validFocus = lastFocusKey != null && if (state.collectionId == null)
            sections.any { row -> row.videos.any { "${row.id}:${it.id}" == lastFocusKey } }
        else visible.any { "grid:${it.id}" == lastFocusKey }
        lastFocusKey?.takeIf { validFocus }?.let { requesters.getOrPut(it) { FocusRequester() } } ?: header
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF090B10)).windowInsetsPadding(WindowInsets.safeDrawing)
        .initialFocusEntry(initial, enabled = !searchVisible, entryHandled = searchVisible)) {
        val title = state.collections.firstOrNull { it.id == state.collectionId }?.title ?: "Cricbuzz highlights"
        val headerActions = buildList {
            if (hub?.unified != true) add(SportsHeaderAction("Categories", Icons.Default.Category) { selectTab(SportsTab.CATEGORIES) })
            if (state.configured) add(SportsHeaderAction("Search highlights", Icons.Default.Search, searchVisible) {
                searchVisible = !searchVisible; if (!searchVisible) query = ""
            })
            add(SportsHeaderAction("Refresh highlights", Icons.Default.Refresh, onClick = refresh))
            add(SportsHeaderAction("Version: ${state.appVersion}", Icons.Default.Category) { versionOpen = true })
            add(SportsHeaderAction("Region: ${if (state.region == "IN") "India" else "Canada"}", Icons.Default.Category) { regionOpen = true })
            add(SportsHeaderAction("Cricbuzz configuration", Icons.Default.Key, onClick = importConfiguration))
        }
        SportsHeader(title, { if (state.collectionId != null) selectCollection(null) else onClose() },
            headerActions, backFocus, menuFocus, downFocus = entry, sourceUpFocus = if (compact) menuFocus else header,
            menuItems = sportsNavigationTabs().map { tab ->
                com.nikhil.niktv.discovery.PortalMenuItem(tab.hubTitle(SportsCatalogueSource.CRICFY), tab.navigationIcon, tab == SportsTab.HIGHLIGHTS,
                    Modifier.focusRequester(tabFocus.getValue(tab)).onPreviewKeyEvent {
                        // No video row owns entry while loading or on an empty result.
                        // Let Compose reach Retry/Import instead of throwing on an unattached requester.
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown)
                            runCatching { (hub.selectedSourceTabFocus() ?: entry).requestFocus() }.getOrDefault(false)
                        else false
                    }) { selectTab(tab) }
            }, query = query, setQuery = { query = it }, searchFocus = search,
            closeSearch = { searchVisible = false; query = "" }, searchPlaceholder = "Find a team or video")
      Column(Modifier.weight(1f).padding(horizontal = if (compact) 14.dp else 24.dp).padding(top = 10.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!compact && state.collectionId != null) Text(title, color = Color.White,
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!state.configured) {
            SportsEmpty("Connect Cricbuzz", "Import your Cricbuzz API configuration to load videos directly.")
            NikTvSecondaryActionButton(importConfiguration) { Text("Import Cricbuzz configuration") }
        }
        if (state.loading) SportsLoading("Loading cricket videos")
        if (state.selected == null) state.error?.let { SportsFailure(it, refresh) }
        if (state.configured) {
            if (compact && searchVisible) com.nikhil.niktv.discovery.PortalSearchField(query, { query = it },
                "Find a team or video", Modifier.fillMaxWidth().focusRequester(search),
                androidx.compose.ui.text.input.KeyboardType.Text, activationRequest = 1, submit = {})
            if (searchVisible && state.collectionId == null) com.nikhil.niktv.discovery.components.PortalSearchScopes(
                scopes, activeScope, selectedFocus = scopeFocus) { selectedScope = it }
            if (state.collectionId == null) {
                if (!state.loading && state.error == null && sections.isEmpty()) SportsEmpty("No matching videos", "Try another team or refresh the catalogue.")
                key(state.region, state.appVersion) { CricketVideoRows(sections, state.preparingId, Modifier.weight(1f), compact,
                    if (searchVisible) scopeFocus else if (compact) menuFocus else contentUp, entry, requesters,
                    onFocused = { lastFocusKey = it }, selectCollection = selectCollection, play = play) }
            } else {
                if (!state.loading && state.error == null && visible.isEmpty()) SportsEmpty("No matching videos", "Try another team or refresh this category.")
                SportsGrid(visible, { it.id }, scroll, gridMinWidth, Modifier.weight(1f),
                    if (searchVisible) search else if (compact) menuFocus else contentUp,
                    below = more.takeIf { state.hasMore }, entry = entry,
                    requester = { index -> requesters.getOrPut("grid:${visible[index].id}") { FocusRequester() } }) { video, _, modifier ->
                    CricketHighlightTile(video, state.preparingId == video.id, modifier.onFocusChanged {
                        if (it.isFocused) lastFocusKey = "grid:${video.id}"
                    }, state.preparingId == null, compact) { lastFocusKey = "grid:${video.id}"; play(video.id) }
                }
                if (state.hasMore) NikTvSecondaryActionButton(loadMore, modifier = Modifier.focusRequester(more), enabled = !state.loadingMore) {
                    Text(if (state.loadingMore) "Loading more videos…" else "Load more videos")
                }
            }
        }
      }
      if (compact) SportsBottomNavigation(SportsTab.HIGHLIGHTS, selectTab, tabFocus,
          content = entry.takeIf { state.configured && (visible.isNotEmpty() || sections.isNotEmpty()) })
    }
    fun closeFilter() { runCatching { menuFocus.requestFocus() }; versionOpen = false; regionOpen = false }
    if (versionOpen) SportsBrowseChoiceDialog("Cricbuzz version", state.appVersion,
        listOf("16.11.01", "6.16.04"), { closeFilter(); selectAppVersion(it) }, ::closeFilter)
    if (regionOpen) SportsBrowseChoiceDialog("Cricbuzz region", if (state.region == "IN") "India" else "Canada",
        listOf("Canada", "India"), { closeFilter(); selectRegion(if (it == "India") "IN" else "CA") }, ::closeFilter)
    if (state.selected != null && state.error != null) AlertDialog(onDismissRequest = dismissPlayback,
        containerColor = SportsSurface, title = { Text("Highlight unavailable") }, text = { Column {
            Text(state.error)
            com.nikhil.niktv.ui.ErrorRecovery(state.error, "Highlight playback")
        } },
        confirmButton = { TextButton(onClick = retryPlayback) { Text("Refresh and retry") } },
        dismissButton = { TextButton(onClick = dismissPlayback) { Text("Back to highlights") } })
}

@Composable
private fun CricketVideoRows(sections: List<CricketVideoSection>, preparingId: String?, modifier: Modifier,
    compact: Boolean, header: FocusRequester, entry: FocusRequester, requesters: MutableMap<String, FocusRequester>,
    onFocused: (String) -> Unit, selectCollection: (Int?) -> Unit, play: (String) -> Unit) {
    if (compact) {
        val firstKey = sections.firstOrNull()?.let { section -> section.videos.firstOrNull()?.let { "${section.id}:${it.id}" } }
        LazyColumn(modifier.fillMaxWidth().focusRequester(entry).focusGroup(),
            contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            sections.forEach { section ->
                item(key = "heading:${section.id}") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(section.title, color = Color.White, fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleMedium)
                        if (section.id != null && section.hasMore) DiscoveryAction("View all ${section.title}", Icons.Default.ChevronRight,
                            visualLabel = "View all", onClick = { selectCollection(section.id) })
                    }
                }
                items(section.videos, key = { "${section.id}:${it.id}" }) { video ->
                    val key = "${section.id}:${video.id}"
                    CricketHighlightTile(video, preparingId == video.id, Modifier.fillMaxWidth()
                        .focusRequester(remember(key) { requesters.getOrPut(key) { FocusRequester() } })
                        .onFocusChanged { if (it.isFocused) onFocused(key) }
                        .focusProperties { if (key == firstKey) up = header }, preparingId == null, true) {
                        onFocused(key); play(video.id)
                    }
                }
            }
        }
        return
    }
    val configuration = LocalConfiguration.current
    val tileWidth = sportsBrowseTileWidth(compact, configuration.screenHeightDp)
    val vertical = rememberLazyListState()
    val entryRow by remember { derivedStateOf { vertical.firstVisibleItemIndex } }
    val rowStates = remember { mutableMapOf<Int?, LazyListState>() }
    val scope = rememberCoroutineScope()
    val coordinator = remember(scope) { com.nikhil.niktv.discovery.DiscoveryScrollCoordinator(scope) }
    var sideways by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(coordinator) { onDispose { sideways?.cancel(); coordinator.cancel() } }
    fun focus(row: Int, index: Int, verticalMove: Boolean) {
        sideways?.cancel()
        if (row < 0) { coordinator.cancel(); runCatching { header.requestFocus() }; return }
        val section = sections.getOrNull(row) ?: return
        val target = index.coerceIn(0, section.videos.lastIndex)
        val horizontal = rowStates.getOrPut(section.id) { LazyListState() }
        val transfer: suspend () -> Boolean = {
            val item = horizontal.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            // Do not align every visible tile to the leading edge on Left/Right.
            if (item == null) horizontal.scrollToItem(target)
            withFrameNanos { }
            val visible = horizontal.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            if (visible != null) {
                val layout = horizontal.layoutInfo
                val distance = com.nikhil.niktv.ui.tileFocusScrollDistance(
                    visible.offset.toFloat() - layout.beforeContentPadding,
                    visible.size.toFloat() + layout.beforeContentPadding + layout.afterContentPadding,
                    layout.viewportEndOffset.toFloat())
                if (distance != 0f) horizontal.scroll { scrollBy(distance) }
            }
            runCatching { requesters.getOrPut("${section.id}:${section.videos[target].id}") { FocusRequester() }.requestFocus() }.getOrDefault(false)
        }
        if (verticalMove) coordinator.move(vertical, row, reduceMotion = false, focus = transfer)
        else {
            coordinator.cancel()
            sideways = scope.launch { coordinator.withAutomaticRevealSuppressed { transfer() } }
        }
    }
    com.nikhil.niktv.discovery.DiscoveryVerticalFocusViewport(coordinator) {
    LazyColumn(modifier.fillMaxWidth().onFocusChanged {
        if (!it.hasFocus) { sideways?.cancel(); coordinator.cancel() }
    }.focusGroup(), state = vertical, verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 18.dp)) {
        itemsIndexed(sections, key = { _, row -> row.id?.toString() ?: "featured" }) { rowIndex, section ->
            val restored = rememberLazyListState()
            val horizontal = rowStates.getOrPut(section.id) { restored }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(section.title, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (section.id != null && section.hasMore) DiscoveryAction("View all ${section.title}", Icons.Default.ChevronRight,
                        visualLabel = "View all", modifier = Modifier.semantics { contentDescription = "View all ${section.title}" },
                        onClick = { selectCollection(section.id) })
                }
                // Enter the visible row's videos, even when row zero is unmounted; skip View all.
                LazyRow(Modifier.fillMaxWidth()
                    .then(if (rowIndex == entryRow) Modifier.focusRequester(entry) else Modifier).focusGroup(), state = horizontal,
                    horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(4.dp)) {
                    itemsIndexed(section.videos, key = { _, video -> video.id }) { index, video ->
                        val key = "${section.id}:${video.id}"
                        val tileModifier = Modifier.width(tileWidth)
                            .focusRequester(remember(requesters, key) { requesters.getOrPut(key) { FocusRequester() } })
                            .onFocusChanged { if (it.isFocused) onFocused(key) }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                                    Key.DirectionRight -> { if (index < section.videos.lastIndex) focus(rowIndex, index + 1, false); true }
                                    Key.DirectionLeft -> { if (index > 0) focus(rowIndex, index - 1, false); true }
                                    Key.DirectionDown -> { focus(rowIndex + 1, index, true); true }
                                    Key.DirectionUp -> { focus(rowIndex - 1, index, true); true }
                                    else -> false
                                }
                            }
                        CricketHighlightTile(video, preparingId == video.id, tileModifier, preparingId == null, compact) {
                            onFocused(key); play(video.id)
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun CricketHighlightTile(video: CricketHighlight, preparing: Boolean, modifier: Modifier,
    enabled: Boolean, compact: Boolean, play: () -> Unit) {
    val save = LocalHighlightDownload.current
    var options by remember(video.id) { mutableStateOf(false) }
    val menu = if (enabled && save != null) ({ options = true }) else null
    if (options && save != null) com.nikhil.niktv.ui.TileActionSheet(video.title, { options = false }) {
        com.nikhil.niktv.ui.TileSheetAction("Play", Icons.Default.PlayArrow) { options = false; play() }
        com.nikhil.niktv.ui.TileSheetAction("Download for later", Icons.Default.Download) {
            options = false
            save(video)
        }
    }
    if (compact) {
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        Surface(modifier = modifier.remoteFocusFrame(shape).remoteCombinedClickable(play, menu, enabled),
            shape = shape, color = SportsSurface, contentColor = Color.White,
            border = BorderStroke(1.dp, Color.White.copy(alpha = .15f))) {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    AsyncImage(video.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (video.duration.isNotBlank()) Surface(Modifier.align(Alignment.TopEnd).padding(8.dp),
                        color = Color(0xAA000000), shape = androidx.compose.foundation.shape.RoundedCornerShape(5.dp)) {
                        Text(video.duration, Modifier.padding(horizontal = 5.dp, vertical = 3.dp), color = Color.White,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    if (preparing) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), strokeWidth = 2.dp)
                }
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(video.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Cricbuzz · Highlights", style = MaterialTheme.typography.bodySmall, color = SportsMuted)
                }
            }
        }
        return
    }
    BoxWithConstraints(modifier) {
        com.nikhil.niktv.discovery.DiscoveryPosterTile(video.title, video.image, "Cricbuzz · Highlights", maxWidth,
            aspect = 16f / 10f, reduceMotion = true, titleMaxLines = 2, subtitleMaxLines = 1,
            modifier = Modifier.focusProperties { canFocus = enabled }, onClick = { if (enabled) play() }, onLongClick = menu, overlay = {
                if (video.duration.isNotBlank()) Surface(Modifier.align(Alignment.TopEnd).padding(8.dp),
                    color = Color(0xAA000000), shape = androidx.compose.foundation.shape.RoundedCornerShape(5.dp)) {
                    Text(video.duration, Modifier.padding(horizontal = 5.dp, vertical = 3.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
                if (preparing) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), strokeWidth = 2.dp)
            })
    }
}
