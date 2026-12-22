package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun Modifier.seriesEpisodeToolbarInsets(phone: Boolean): Modifier =
    if (phone) background(Color(0xFF090B10)).padding(horizontal = 14.dp, vertical = 10.dp) else this

/** One toolbar for both provider and TMDB episodes. Search stays local to the loaded season. */
@Composable
internal fun SeriesEpisodeToolbar(
    season: @Composable () -> Unit,
    count: String,
    compact: Boolean,
    inline: Boolean = false,
    withinPanel: Boolean = false,
    posterRowLayout: Boolean = false,
    newestFirst: Boolean,
    onNewestFirst: (Boolean) -> Unit,
    listView: Boolean,
    onListView: (Boolean) -> Unit,
    searchOpen: Boolean,
    onSearch: () -> Unit,
    searchField: @Composable () -> Unit,
    searchRequester: FocusRequester,
    sortRequester: FocusRequester,
    layoutRequester: FocusRequester,
    onSortApplied: (() -> Unit)? = null,
    beforeAction: () -> Unit = {},
    modifier: Modifier = Modifier,
    onGoToEpisode: ((Int) -> Unit)? = null,
    onLastWatched: (() -> Unit)? = null,
    loadMessage: String? = null,
) {
    var sortOpen by remember { mutableStateOf(false) }
    var jumpOpen by remember { mutableStateOf(false) }
    var pendingJump by remember { mutableStateOf<Int?>(null) }
    var hadJump by remember { mutableStateOf(false) }
    val selectedSort = remember { FocusRequester() }
    val host = LocalView.current
    var hadSortPopup by remember { mutableStateOf(false) }
    var sortSelected by remember { mutableStateOf(false) }
    var lastWatchedSelected by remember { mutableStateOf(false) }
    val currentLastWatched by rememberUpdatedState(onLastWatched)
    val currentSortApplied by rememberUpdatedState(onSortApplied)
    fun dismissSort() { sortOpen = false }
    LaunchedEffect(sortOpen) {
        if (sortOpen) {
            hadSortPopup = true
            sortSelected = false
        } else if (hadSortPopup) {
            hadSortPopup = false
            repeat(30) {
                withFrameNanos { }
                if (host.hasWindowFocus()) {
                    if (jumpOpen) return@LaunchedEffect
                    if (lastWatchedSelected) {
                        lastWatchedSelected = false
                        currentLastWatched?.invoke()
                        return@LaunchedEffect
                    }
                    if (sortSelected && currentSortApplied != null) {
                        sortSelected = false
                        currentSortApplied?.invoke()
                        return@LaunchedEffect
                    }
                    if (runCatching { sortRequester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                }
            }
        }
    }
    fun selectLayout(value: Boolean) {
        // The sort menu already returns focus when its window closes.
        if (value != listView) { beforeAction(); onListView(value) }
    }
    val controlSize = com.nikhil.niktv.discovery.detailActionSize()
    val searchWidth by animateDpAsState(if (searchOpen && !compact) 220.dp + controlSize + 8.dp else controlSize,
        tween(220, easing = FastOutSlowInEasing), label = "episodeSearchWidth")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(if (inline) Modifier else Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(if (inline) Modifier else Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (!inline && !withinPanel) Box(Modifier.width(3.dp).height(48.dp).padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primary) {}
                }
                Box(Modifier.padding(start = if (inline || withinPanel) 0.dp else 10.dp).heightIn(min = controlSize), contentAlignment = Alignment.CenterStart) { season() }
                if (withinPanel) Text(count, Modifier.padding(start = 12.dp), color = Color(0xFF9CA3AF), style = MaterialTheme.typography.labelSmall)
            }
            Box(Modifier.width(searchWidth).height(controlSize).clip(RoundedCornerShape(if (com.nikhil.niktv.discovery.LocalDetailActionGlass.current) 10.dp else 12.dp))) {
                if (searchOpen && !compact) Box(Modifier.fillMaxSize().padding(end = controlSize + 8.dp)) { searchField() }
                // Keep this focus target mounted while the editor opens/closes.
                // Removing the focused editor must never fall back to page Back.
                Box(Modifier.align(Alignment.CenterEnd)) {
                    EpisodeToolbarIcon(Icons.Default.Search, "Search episodes", searchOpen,
                        Modifier.focusRequester(searchRequester), onSearch)
                }
            }
            Box {
                EpisodeToolbarIcon(Icons.AutoMirrored.Filled.Sort,
                    "Episode options", sortOpen,
                    Modifier.focusRequester(sortRequester).focusRequester(layoutRequester)) { beforeAction(); sortOpen = true }
                NikMenuSheet(sortOpen,
                    ::dismissSort,
                    title = "Episode options", initialFocus = selectedSort) {
                    EpisodeSortMenuGroup {
                    listOf(true to "Latest first", false to "Earliest first").forEach { (descending, label) ->
                        EpisodeSortMenuItem(label, if (descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                            selected = newestFirst == descending,
                            modifier = if (newestFirst == descending) Modifier.focusRequester(selectedSort) else Modifier,
                            onClick = { sortSelected = true; onNewestFirst(descending); dismissSort() })
                    }
                    }
                    if (onGoToEpisode != null || onLastWatched != null) {
                    Spacer(Modifier.height(6.dp))
                    EpisodeSortMenuGroup {
                    if (onGoToEpisode != null) EpisodeSortMenuItem("Go to episode…", Icons.Default.FormatListNumbered,
                        onClick = { jumpOpen = true; dismissSort() })
                    if (onLastWatched != null) EpisodeSortMenuItem("Last watched episode", Icons.Default.History,
                        onClick = { beforeAction(); lastWatchedSelected = true; dismissSort() })
                    }
                    }
                    run {
                        Spacer(Modifier.height(6.dp))
                        EpisodeSortMenuGroup {
                        listOf(true to "List view", false to if (posterRowLayout) "Poster row" else "Grid view").forEach { (list, label) ->
                            EpisodeSortMenuItem(label, if (list) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                                selected = listView == list,
                                onClick = { selectLayout(list); dismissSort() })
                        }
                        }
                    }
                }
            }
        }
        if (!inline && !withinPanel) {
            val inset = Modifier.padding(start = 13.dp)
            if (loadMessage != null) EpisodeLoadStatus(loadMessage, inset)
            else Text(count, inset, color = Color(0xFF9CA3AF), style = MaterialTheme.typography.labelSmall)
        }
        AnimatedVisibility(searchOpen && compact,
            enter = expandVertically(tween(220)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(220)) + fadeOut(tween(120))) {
            Box(Modifier.fillMaxWidth().height(48.dp)) { searchField() }
        }
    }
    if (jumpOpen) EpisodeNumberDialog(onGo = { pendingJump = it; jumpOpen = false },
        dismiss = { jumpOpen = false })
    LaunchedEffect(jumpOpen, pendingJump) {
        if (jumpOpen) hadJump = true
        else if (hadJump) repeat(30) {
            withFrameNanos { }
            if (host.hasWindowFocus()) {
                val number = pendingJump
                pendingJump = null
                hadJump = false
                if (number != null) onGoToEpisode?.invoke(number)
                else runCatching { sortRequester.requestFocus() }
                return@LaunchedEffect
            }
        }
    }
}

@Composable
internal fun EpisodeSortMenuGroup(scrollable: Boolean = false, content: @Composable () -> Unit) {
    NikPopupSurface(Modifier.fillMaxWidth()) {
        ProvideTextStyle(MaterialTheme.typography.bodySmall) {
            AdaptiveSheetActions(Modifier.padding(vertical = 2.dp)
                .then(if (scrollable) Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()) else Modifier), content = content)
        }
    }
}

@Composable
internal fun EpisodeSortMenuItem(label: String, icon: ImageVector, selected: Boolean = false,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    NikDropdownMenuItem(
        text = { Text(label, color = Color.White, style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
        leadingIcon = { Icon(if (selected) Icons.Default.Check else icon, null, tint = if (selected) SheetStyle.accent else Color.White, modifier = Modifier.size(18.dp)) },
        selected = selected,
        modifier = modifier.semantics { this.selected = selected },
        onClick = onClick)
}

@Composable
internal fun EpisodeToolbarIcon(icon: ImageVector, label: String, active: Boolean,
    modifier: Modifier = Modifier, click: () -> Unit) {
    if (com.nikhil.niktv.discovery.LocalDetailActionGlass.current) {
        com.nikhil.niktv.discovery.DiscoveryAction(label, icon, iconOnly = true,
            modifier = modifier.size(com.nikhil.niktv.discovery.detailActionSize()).semantics { contentDescription = label; selected = active }, onClick = click)
        return
    }
    NikTvSecondaryActionButton(click,
        modifier.size(com.nikhil.niktv.discovery.detailActionSize()).semantics { contentDescription = label; selected = active },
        contentPadding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize().then(if (active) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)) else Modifier), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = if (active) MaterialTheme.colorScheme.primary else Color.White)
        }
    }
}

/** Changing focus never fetches a season; selection uses the existing provider/TMDB callback. */
@Composable
internal fun SeriesSeasonSidebar(seasons: List<Int>, selected: Int?, counts: Map<Int, String>,
    requester: FocusRequester, select: (Int) -> Unit, right: () -> Unit, up: () -> Unit,
    modifier: Modifier = Modifier, horizontal: Boolean = false) {
    val ordered = remember(seasons, selected) { (seasons + listOfNotNull(selected)).filter { it >= 0 }.distinct().sorted() }
    // The external entry requester belongs to the selected season. Mount that
    // item immediately, even when a saved season is far below the first page.
    val list = rememberLazyListState(initialFirstVisibleItemIndex = ordered.indexOf(selected).coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    val choices = remember { mutableMapOf<Int, FocusRequester>() }
    var move by remember { mutableStateOf<Job?>(null) }
    var requestedSeason by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(ordered, horizontal) { onDispose { move?.cancel() } }
    fun focusChoice(index: Int): Boolean {
        if (index !in ordered.indices) return true
        val season = ordered[index]
        requestedSeason = season
        move?.cancel()
        val viewport = list.layoutInfo
        val visible = viewport.visibleItemsInfo.firstOrNull { it.index == index }
        if (visible != null && visible.offset >= viewport.viewportStartOffset && visible.offset + visible.size <= viewport.viewportEndOffset &&
            runCatching { choices[season]?.requestFocus() == true }.getOrDefault(false)) return true
        move = scope.launch {
            list.scrollToItem(index)
            repeat(20) { withFrameNanos { }; if (runCatching { choices[season]?.requestFocus() == true }.getOrDefault(false)) return@launch }
        }
        return true
    }
    fun leave(action: () -> Unit): Boolean { move?.cancel(); requestedSeason = null; action(); return true }
    val density = LocalDensity.current
    var rowHeight by remember(density.fontScale) { mutableIntStateOf(0) }
    val tile: @Composable (Int, Int) -> Unit = { index, season ->
            NikTvSecondaryActionButton({ move?.cancel(); select(season) },
                (if (horizontal) Modifier.width(156.dp) else Modifier.fillMaxWidth())
                    .onSizeChanged { rowHeight = maxOf(rowHeight, it.height) }
                    .then(if (season == selected || selected == null && index == 0) Modifier.focusRequester(requester) else Modifier)
                    .focusRequester(remember(season) { choices.getOrPut(season) { FocusRequester() } })
                    .onFocusChanged { if (it.isFocused) requestedSeason = season }
                    .semantics { this.selected = season == selected }
                    .onPreviewKeyEvent { event ->
                        val cursor = ordered.indexOf(requestedSeason).takeIf { it >= 0 } ?: index
                        if (event.type != KeyEventType.KeyDown) false else if (horizontal) when (event.key) {
                            Key.DirectionUp -> leave(up)
                            Key.DirectionDown -> leave(right)
                            Key.DirectionLeft -> focusChoice(cursor - 1)
                            Key.DirectionRight -> focusChoice(cursor + 1)
                            else -> false
                        } else when (event.key) {
                            Key.DirectionRight -> leave(right)
                            Key.DirectionUp -> if (cursor == 0) leave(up) else focusChoice(cursor - 1)
                            Key.DirectionDown -> focusChoice(cursor + 1)
                            Key.DirectionLeft -> true
                            else -> false
                        }
                    }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    Text("Season $season", color = if (season == selected) MaterialTheme.colorScheme.primary else Color.White,
                        style = MaterialTheme.typography.labelLarge)
                    Text(counts[season] ?: "Not loaded", color = Color(0xFF9CA3AF), style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
    }
    if (horizontal) {
        BoxWithConstraints(modifier) {
        val slots = ((maxWidth + 8.dp) / (156.dp + 8.dp)).toInt().coerceAtLeast(1)
        LaunchedEffect(selected, ordered, slots) {
            val index = ordered.indexOf(selected)
            if (index >= 0) list.scrollToItem((index - slots + 1).coerceAtLeast(0))
        }
        LazyRow(Modifier.fillMaxWidth(), state = list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(ordered, key = { _, season -> season }) { index, season -> tile(index, season) }
        }
        }
    } else {
        var visibleHeight by remember { mutableIntStateOf(0) }
        var sidebarFocused by remember { mutableStateOf(false) }
        var alignedSelection by remember { mutableStateOf<Int?>(null) }
        val gap = with(density) { 8.dp.roundToPx() }
        val visibleSlots by remember(gap) { derivedStateOf {
            if (rowHeight <= 0) 1 else ((visibleHeight + gap) / (rowHeight + gap)).coerceAtLeast(1)
        } }
        val ready by remember { derivedStateOf { visibleHeight > 0 && rowHeight > 0 } }
        BoxWithConstraints(modifier.onFocusChanged { sidebarFocused = it.hasFocus }.focusGroup()
            .onGloballyPositioned { visibleHeight = it.boundsInWindow().height.roundToInt() }) {
        // Show the selected season with preceding seasons, rather than putting
        // the last season alone at the top. Account for clipping by the outer page.
        LaunchedEffect(selected, ordered, rowHeight, visibleSlots, ready) {
            if (!ready || (sidebarFocused && alignedSelection == selected) || list.isScrollInProgress) return@LaunchedEffect
            val index = ordered.indexOf(selected)
            if (index >= 0) {
                list.scrollToItem((index - visibleSlots + 1).coerceAtLeast(0))
                alignedSelection = selected
            }
        }
        val rowsHeight = rowHeight * visibleSlots + gap * (visibleSlots - 1)
        val tail = (maxHeight - with(density) { rowsHeight.toDp() }).coerceAtLeast(0.dp)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = tail),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(ordered, key = { _, season -> season }) { index, season -> tile(index, season) }
        }
        }
    }
}

/** A real 44dp input, rather than shrinking Material's 56dp text-field decoration. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SeriesEpisodeSearchField(value: String, change: (String) -> Unit, close: () -> Unit,
    modifier: Modifier = Modifier, readOnly: Boolean = false,
    options: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default,
    placeholder: String = "Search episodes…", closeLabel: String = "Close episode search",
    clear: (() -> Unit)? = null, activate: (() -> Unit)? = null) {
    var focused by remember { mutableStateOf(false) }
    var editorFocused by remember { mutableStateOf(false) }
    val editor = remember { FocusRequester() }
    val trailing = remember { FocusRequester() }
    val directional = playerUsesDirectionalInput()
    Surface(Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(12.dp), color = Color(0xFF171B23),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF454B58))) {
        BasicTextField(value, change, modifier.fillMaxSize().focusRequester(editor).onFocusChanged { focused = it.hasFocus; editorFocused = it.isFocused }
            // Fire TV's floating keyboard need not publish IME insets. Consume
            // its Back sequence before the IME can move focus to another control.
            .onPreInterceptKeyBeforeSoftKeyboard { event ->
                if (editorFocused && event.key == Key.Back) {
                    if (event.type == KeyEventType.KeyUp) close()
                    true
                } else false
            }
            .onPreviewKeyEvent {
                if (readOnly && editorFocused && it.key == Key.DirectionRight) {
                    if (it.type == KeyEventType.KeyDown) trailing.requestFocus()
                    true
                } else if (readOnly && editorFocused && activate != null && it.type == KeyEventType.KeyUp &&
                    it.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) { activate(); true } else false
            },
            readOnly = readOnly, singleLine = true, textStyle = MaterialTheme.typography.bodySmall.copy(color = Color.White),
            cursorBrush = SolidColor(Color.White), keyboardOptions = options, keyboardActions = actions,
            decorationBox = { input ->
                Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = Color(0xFFB9BDC7))
                    Box(Modifier.weight(1f).then(if (readOnly && activate != null) Modifier.pointerInput(activate) {
                        detectTapGestures(onTap = { activate() })
                    } else Modifier)) {
                        if (value.isEmpty()) Text(placeholder, color = Color(0xFF9CA3AF), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        input()
                    }
                    val clearAction = clear?.takeIf { value.isNotEmpty() }
                    IconButton({
                        if (clearAction == null) close() else {
                            if (directional && !editorFocused) editor.requestFocus()
                            clearAction()
                        }
                    }, Modifier.size(32.dp).focusRequester(trailing).focusProperties { left = editor }) {
                        if (clearAction != null) Icon(Icons.Default.Backspace, "Clear episode search", Modifier.size(18.dp))
                        else Icon(Icons.Default.Close, closeLabel, Modifier.size(18.dp))
                    }
                }
            })
        }
}
