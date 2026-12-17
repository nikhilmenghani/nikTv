package com.nikhil.niktv.discovery

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.nikhil.niktv.ui.*
import coil3.compose.AsyncImage

/** Same posters, grid navigation and search control as the existing full collections. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WatchProviderCollection(provider: WatchProvider, region: String, series: Boolean,
    row: WatchProviderRow, load: (Boolean) -> Unit, refresh: () -> Unit, close: () -> Unit,
    metadataActive: Boolean, open: (DiscoveryCard, FocusRequester) -> Unit,
    focusRegistry: MutableMap<String, FocusRequester>? = null, cancel: () -> Unit = {}, controls: (@Composable () -> Unit)? = null,
    refreshLabel: String = "Refresh provider titles", browseControls: (@Composable (() -> Unit, Boolean) -> Unit)? = null, queryKey: Any? = null, scopeLimited: Boolean = false, sourceCount: Int = row.cards.size) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val phone = usesDiscoveryPhoneLayout(configuration, context.isTvLikeDevice(configuration))
    val remote = context.isTvLikeDevice(configuration) || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val host = LocalView.current
    val reduceMotion = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var entered by rememberSaveable { mutableStateOf(false) }
    val libraryEntry = LocalLibraryBodyEntry.current
    val initialNavigation = remember(libraryEntry) { libraryEntry?.navigationSequence }
    val shown = remember(row.cards, query) { row.cards.filter { it.title.contains(query.trim(), ignoreCase = true) } }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val coordinator = remember(scope) { DiscoveryScrollCoordinator(scope) }
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    val footer = remember { FocusRequester() }
    var footerFocused by remember { mutableStateOf(false) }
    var requestedIds by remember { mutableStateOf(emptyList<String>()) }
    var anchorIndex by remember { mutableIntStateOf(0) }
    var anchorOffset by remember { mutableIntStateOf(0) }
    var requestedPage by remember { mutableIntStateOf(-1) }
    var focusNew by remember { mutableStateOf(false) }
    val currentLoad by rememberUpdatedState(load)
    fun request(more: Boolean, explicit: Boolean) {
        requestedIds = shown.map { it.key }; requestedPage = if (more) row.page + 1 else 1
        anchorIndex = grid.firstVisibleItemIndex; anchorOffset = grid.firstVisibleItemScrollOffset
        focusNew = explicit || footerFocused
        currentLoad(more)
    }
    LaunchedEffect(metadataActive) { if (metadataActive) { currentLoad(false) } else cancel() }
    DisposableEffect(Unit) { onDispose { cancel() } }
    DisposableEffect(coordinator) { onDispose { coordinator.cancel() } }
    LaunchedEffect(query, queryKey) {
        focusNew = false; requestedPage = -1; requestedIds = emptyList()
        coordinator.cancel(); grid.scrollToItem(0); selected = null
    }
    PrefetchCatalogPage("provider:$provider:$queryKey", shown.map { it.key },
        enabled = metadataActive && query.isBlank() && row.more && row.error == null,
        loading = row.loading, grid = grid, loadMore = { request(true, false) })
    LaunchedEffect(grid, focusNew, requestedIds, shown) {
        if (!focusNew || shown.map { it.key } != requestedIds) return@LaunchedEffect
        var wasScrolling = false
        snapshotFlow { Triple(grid.isScrollInProgress, grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset) }
            .collect { (scrolling, index, offset) ->
                if (scrolling || wasScrolling) { anchorIndex = index; anchorOffset = offset }
                wasScrolling = scrolling
            }
    }
    LaunchedEffect(requestedPage, row.page, row.loading, row.error, focusNew) {
        if (focusNew && requestedPage >= 0 && !row.loading && (row.page >= requestedPage || row.error != null)) {
            coordinator.cancel()
            val index = firstNewCollectionItemIndex(requestedIds, shown.map { it.key })
            val anchorId = requestedIds.getOrNull(anchorIndex)
            val retained = shown.indexOfFirst { it.key == anchorId }.takeIf { it >= 0 } ?: anchorIndex
            grid.scrollToItem(retained, anchorOffset)
            if (row.error == null && index >= 0 && remote && footerFocused) {
                withFrameNanos { }
                if (grid.layoutInfo.visibleItemsInfo.none { it.index == index })
                    grid.scrollToItem(index, -(grid.layoutInfo.viewportSize.height * 2 / 3))
                selected = shown[index].key
                repeat(30) { withFrameNanos { }; if (runCatching { requesters[shown[index].key]?.requestFocus() ?: false }.getOrDefault(false)) { focusNew = false; return@LaunchedEffect } }
            }
            focusNew = false
        }
    }
    LaunchedEffect(row.cards.isNotEmpty(), metadataActive, remote) {
        if (!entered && metadataActive && row.cards.isNotEmpty()) {
            grid.scrollToItem(0)
            if (!remote) entered = true
            else repeat(30) {
                if (entered) return@LaunchedEffect
                withFrameNanos { }
                // A delayed first page must not pull focus out of a menu the viewer entered.
                if (entered || libraryEntry?.navigationSequence != initialNavigation) {
                    entered = true
                    return@LaunchedEffect
                }
                if (host.hasWindowFocus() && runCatching { requesters[row.cards.first().key]?.requestFocus() ?: false }.getOrDefault(false)) {
                    entered = true; return@LaunchedEffect
                }
            }
        }
    }
    BackHandler(onBack = close)
    DiscoveryVerticalFocusViewport(coordinator) {
        Column(Modifier.fillMaxSize().background(Color(0xFF090B10))) {
            @Composable fun HeaderActions() {
                controls?.invoke()
                browseControls?.invoke({ entered = true }, true)
                DiscoveryCollectionSearch(query, { query = it }, compact = phone, onActivate = { entered = true })
                DiscoveryAction(refreshLabel, Icons.Default.Refresh, iconOnly = true) {
                    coordinator.cancel(); selected = null; refresh()
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    provider.logo?.let { AsyncImage(it, null, Modifier.size(32.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(provider.name, color = Color.White, style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("${if (series) "Series" else "Movies"} · $region", color = Color.LightGray,
                            style = MaterialTheme.typography.labelMedium, maxLines = 2)
                    }
                    if (!phone) HeaderActions()
                }
                if (phone) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) { HeaderActions() }
            }
            val appliedOptions = queryKey as? com.nikhil.niktv.model.TmdbBrowseOptions
            Text(buildList {
                add(if (query.isBlank() && scopeLimited && appliedOptions?.active == true)
                    "${row.cards.size} matches in $sourceCount loaded titles" else if (query.isBlank()) "${row.cards.size} titles loaded" else "${shown.size} matches in ${row.cards.size} loaded titles")
                if (appliedOptions?.active == true) {
                    add(appliedOptions.sort.label)
                    if (appliedOptions.filterCount > 0) add("${appliedOptions.filterCount} ${if (appliedOptions.filterCount == 1) "filter" else "filters"}")
                }
                if (scopeLimited && appliedOptions?.active == true) add("Loaded titles only")
                if (row.more) add("More load as you scroll")
            }.joinToString(" · "), color = Color.LightGray, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 32.dp))
            // Reserve progress space so tile positions do not shift on each page request.
            Box(Modifier.fillMaxWidth().height(4.dp)) { if (row.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val posterWidth = nativePosterGeometry(configuration.screenWidthDp.toFloat(),
                    configuration.screenHeightDp.toFloat(), LocalDensity.current.fontScale, phone).width.dp.coerceAtMost(maxWidth)
                val columns = discoveryCollectionColumns(maxWidth.value, posterWidth.value)
                LazyVerticalGrid(GridCells.FixedSize(posterWidth), state = grid,
                    modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                        val index = shown.indexOfFirst { it.key == selected }
                        val delta = when (event.key) { Key.DirectionUp -> -columns; Key.DirectionDown -> columns; Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                        val target = if (!remote || event.type != KeyEventType.KeyDown || delta == 0) null else discoveryGridTarget(index, delta, columns, shown.size)
                        if (target == null) false else {
                            selected = shown[target].key
                            coordinator.moveGrid(grid, target, columns, index / columns != target / columns, reduceMotion) {
                                runCatching { requesters[shown[target].key]?.requestFocus() ?: false }.getOrDefault(false)
                            }; true
                        }
                    }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shown, key = { it.key }) { card ->
                        val requester = remember(card.key) { FocusRequester().also { requesters[card.key] = it; focusRegistry?.set(card.key, it) } }
                        DisposableEffect(card.key) { onDispose { requesters.remove(card.key); if (focusRegistry?.get(card.key) === requester) focusRegistry?.remove(card.key) } }
                        BoxWithConstraints {
                            DiscoveryPosterTile(card.title, card.poster, card.date?.take(4).orEmpty(), maxWidth,
                                modifier = Modifier.focusRequester(requester), reduceMotion = reduceMotion,
                                focusVerticalInset = discoveryPosterFocusInset(maxWidth.value).dp, source = DiscoveryTileSource.TMDB,
                                onFocus = { selected = card.key }, onClick = { selected = card.key; open(card, requester) })
                        }
                    }
                    item(key = "provider-page-footer", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (shown.isEmpty() && !row.loading) Text(if (row.error != null) "Could not load titles" else if (query.isNotBlank()) "No matching loaded titles" else if (appliedOptions?.active == true) "No titles match these filters" else "No released titles available", color = Color.LightGray)
                            if (row.more || row.loading || row.error != null || focusNew || footerFocused) DiscoveryAction(
                                if (row.loading) "Loading…" else if (row.error != null) "Retry titles" else if (row.more) "Load more titles" else "No more titles",
                                modifier = Modifier.widthIn(min = 180.dp).focusRequester(footer).onFocusChanged {
                                    footerFocused = it.hasFocus
                                    if (it.hasFocus && row.loading && requestedPage >= 0) focusNew = true
                                }) { if (!row.loading && (row.more || row.error != null)) request(row.page > 0, true) }
                        }
                    }
                }
            }
        }
    }
}
