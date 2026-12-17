@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.nikhil.niktv.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun CategoryManagerDialog(state: NikTvState, close: () -> Unit,
    applyFilters: (Map<CatalogType, List<String>>) -> Unit, refresh: (() -> Unit)? = null) {
    val type = state.categoryManagerType
    val profile = state.savedProfile?.cacheKey()
    val raw = state.rawCategoriesByType[type].orEmpty().ifEmpty {
        state.browseCachesByType[type]?.categories.orEmpty().ifEmpty { if (state.selectedType == type) state.categories else emptyList() }
    }
    val saved = state.categoryFilters["$profile|${type.name}"]
    var draft by rememberSaveable(profile, type) { mutableStateOf<List<String>?>(null) }
    val defaults = raw.map { it.id }
    val selected = categoryPickerSelection(draft, saved, defaults)
    var arranging by remember { mutableStateOf(false) }
    var query by rememberSaveable(profile, type) { mutableStateOf("") }
    val filtered = remember(raw, query) {
        if (query.isBlank()) raw else raw.filter { it.title.matchesTitleKeywords(query.trim()) }
            .sortedByDescending { it.title.titleKeywordScore(query.trim()) }
    }
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val television = LocalContext.current.isTvLikeDevice(configuration)
    val compact = configuration.usesPhoneLayout(television)
    val panelWidth = if (compact) configuration.screenWidthDp else minOf((configuration.screenWidthDp * .97f).toInt(), 1280)
    val columns = categoryPickerColumns(panelWidth - 24, density.fontScale)
    val inlineTools = (panelWidth - 24) / density.fontScale.coerceAtLeast(1f) >= 720
    val accent = MaterialTheme.colorScheme.primary
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = filtered.indexOfFirst { it.id in selected }.coerceAtLeast(0))
    val search = remember { FocusRequester() }
    val clearQuery = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
    val arrangeFocus = remember { FocusRequester() }
    val save = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    val subcategoriesFocus = remember { FocusRequester() }
    var subcategoriesOpen by remember { mutableStateOf(false) }
    val bulk = remember { FocusRequester() }
    val clear = remember { FocusRequester() }
    val retainedRequesters = remember(profile, type) { mutableMapOf<String, FocusRequester>() }
    val requesters = remember(retainedRequesters, raw) {
        raw.forEach { retainedRequesters.getOrPut(it.id) { FocusRequester() } }
        retainedRequesters
    }
    var lastFocused by rememberSaveable(profile, type) { mutableStateOf<String?>(null) }
    var focusJob by remember { mutableStateOf<Job?>(null) }
    // Choose once. A catalogue arriving late must not override navigation in the sheet.
    val initialTarget = remember(profile, type) {
        val first = filtered.firstOrNull { it.id in selected } ?: filtered.firstOrNull()
        first?.let { requesters[it.id] } ?: cancel
    }
    var editing by remember { mutableStateOf(false) }
    var refreshRequested by remember { mutableStateOf(false) }
    val refreshing = (profile to type) in state.categoryRefreshes
    var searchFocused by remember { mutableStateOf(false) }
    LaunchedEffect(editing) {
        if (editing) {
            focusJob?.cancel()
            repeat(2) { withFrameNanos { } }
            if (runCatching { search.requestFocus() }.getOrDefault(false)) keyboard?.show()
        }
    }
    fun focusCategory(index: Int) {
        val item = filtered.getOrNull(index) ?: return
        focusJob?.cancel()
        focusJob = scope.launch {
            if (grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.scrollToItem(index)
            repeat(12) {
                withFrameNanos { }
                if (runCatching { requesters[item.id]?.requestFocus() == true }.getOrDefault(false)) return@launch
            }
        }
    }
    fun enterGrid() {
        if (filtered.isEmpty()) save.requestFocus()
        else focusCategory(filtered.indexOfFirst { it.id == lastFocused }.takeIf { it >= 0 } ?: 0)
    }
    val footerUp = Modifier.onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown || it.key != Key.DirectionUp) false else {
            if (filtered.isEmpty()) search.requestFocus() else enterGrid()
            true
        }
    }
    var previousQuery by remember(profile, type) { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (previousQuery == query) return@LaunchedEffect
        previousQuery = query
        focusJob?.cancel()
        if (filtered.isNotEmpty()) grid.scrollToItem(0)
    }
    DisposableEffect(Unit) { onDispose { focusJob?.cancel() } }
    BackHandler(editing) { editing = false; keyboard?.hide(); search.requestFocus() }

    NikContentSheet(onDismissRequest = { if (editing) { editing = false; keyboard?.hide() } else close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = !editing),
        // This is an editor with a long independently scrolling grid. A downward
        // list fling must not hand off to sheet dismissal and discard its draft.
        sheetMaxWidth = 1280.dp) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            onDispose { window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_UNSPECIFIED) }
        }
        Surface(modifier = Modifier.fillMaxSize(),
            color = Color.Transparent,
            contentColor = Color.White) {
            Column(Modifier.fillMaxSize().initialFocusEntry(initialTarget, enabled = playerUsesDirectionalInput())
                .then(if (!television) Modifier.safeDrawingPadding() else Modifier).imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("IPTV ${type.title} categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("${raw.count { it.id in selected }} selected · " +
                            if (query.isBlank()) "${raw.size} available" else "${filtered.size} results",
                            style = MaterialTheme.typography.labelMedium, color = Color(0xFFB6BAC5))
                    }
                    refresh?.let { reload ->
                        IconButton(onClick = { if (!refreshing) { refreshRequested = true; reload() } },
                            modifier = Modifier.size(48.dp).focusRequester(refreshFocus)
                                .semantics { if (refreshing) { disabled(); contentDescription = "Refreshing categories" } }
                                .remoteFocusFrame(RoundedCornerShape(12.dp))) {
                            if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.Refresh, "Refresh categories")
                        }
                    }
                    if (type == CatalogType.LIVE_TV) NikTvSecondaryActionButton({ subcategoriesOpen = true },
                        Modifier.size(48.dp).focusRequester(subcategoriesFocus), contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Default.AccountTree, "Choose channel subcategories")
                    }
                    NikTvSecondaryActionButton({ arranging = true }, Modifier.size(48.dp).focusRequester(arrangeFocus), enabled = selected.size > 1,
                        contentPadding = PaddingValues(0.dp)) { Icon(Icons.Default.SwapVert, "Arrange categories") }
                }
                if (refreshRequested && !refreshing) state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                // Focusing search with a remote does not summon the keyboard until Select.
                val searchField: @Composable () -> Unit = {
                    val aboveSearch = when {
                        refresh != null -> refreshFocus
                        type == CatalogType.LIVE_TV -> subcategoriesFocus
                        selected.size > 1 -> arrangeFocus
                        else -> null
                    }
                    val rightOfSearch = when {
                        query.isNotEmpty() -> clearQuery
                        filtered.isNotEmpty() -> bulk
                        else -> null
                    }
                    Surface(modifier = Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            focusJob?.cancel()
                            editing = true
                        }
                    }, shape = RoundedCornerShape(12.dp), color = Color(0xFF1B1E26),
                        border = BorderStroke(if (searchFocused) 2.dp else 1.dp, if (searchFocused) Color.White else Color(0xFF353944))) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = Color.LightGray)
                            BasicTextField(query, { query = it }, singleLine = true, readOnly = television && !editing,
                                modifier = Modifier.weight(1f).focusRequester(search)
                                    .onFocusChanged { searchFocused = it.isFocused; if (!it.isFocused) { editing = false; keyboard?.hide() } }
                                    .focusProperties {
                                        up = aboveSearch ?: FocusRequester.Cancel
                                        right = rightOfSearch ?: FocusRequester.Cancel
                                    }
                                    .onPreviewKeyEvent { event ->
                                        when {
                                            !editing && event.key in listOf(Key.DirectionUp, Key.DirectionRight) -> {
                                                // A read-only editor still consumes arrows for cursor movement.
                                                if (event.type == KeyEventType.KeyDown) {
                                                    (if (event.key == Key.DirectionUp) aboveSearch else rightOfSearch)?.requestFocus()
                                                }
                                                true
                                            }
                                            event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && !editing -> {
                                                if (inlineTools || filtered.isEmpty()) enterGrid() else bulk.requestFocus(); true
                                            }
                                            event.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter) && !editing -> {
                                                if (event.type == KeyEventType.KeyUp) editing = true; true
                                            }
                                            else -> false
                                        }
                                    },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White), cursorBrush = SolidColor(accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, showKeyboardOnFocus = false),
                                keyboardActions = KeyboardActions(onDone = { editing = false; keyboard?.hide(); enterGrid() }),
                                decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search categories", color = Color(0xFFA7ABB5)); inner() } })
                            if (query.isNotEmpty()) IconButton(onClick = {
                                if (!searchFocused && !view.isInTouchMode) search.requestFocus()
                                query = ""
                            }, modifier = Modifier.size(40.dp).focusRequester(clearQuery).focusProperties {
                                left = search
                                right = if (filtered.isEmpty()) FocusRequester.Cancel else bulk
                            }) { Icon(Icons.Default.Close, "Clear search") }
                        }
                    }
                }
                val bulkActions: @Composable () -> Unit = {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NikTvSecondaryActionButton(onClick = { draft = (selected + filtered.map { it.id }).toList() }, enabled = filtered.isNotEmpty(),
                            modifier = Modifier.weight(1f).focusRequester(bulk).focusProperties {
                                up = search; left = if (query.isNotEmpty()) clearQuery else search; right = clear
                            }
                                .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) { enterGrid(); true } else false }) {
                            Icon(Icons.Default.DoneAll, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(if (query.isBlank()) "Select all" else "Select results", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }
                        NikTvSecondaryActionButton(onClick = { draft = (selected - filtered.map { it.id }.toSet()).toList() }, enabled = filtered.isNotEmpty(),
                            modifier = Modifier.weight(1f).focusRequester(clear).focusProperties { up = search; left = bulk }
                                .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) { enterGrid(); true } else false }) {
                            Icon(Icons.Default.RemoveDone, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (query.isBlank()) "Clear all" else "Clear results", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                // Keep toolbar membership/layout independent of transient IME insets.
                // Only the grid resizes when the keyboard appears or disappears.
                if (inlineTools) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { searchField() }
                        Box(Modifier.weight(1f)) { bulkActions() }
                    }
                } else {
                    searchField()
                    bulkActions()
                }
                HorizontalDivider(color = Color.White.copy(alpha = .10f))
                if (filtered.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(if (raw.isEmpty()) "Categories are not available yet. Reopen after the profile has loaded." else "No matching categories",
                        color = Color.LightGray)
                } else CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (television) 40.dp else 48.dp) {
                StableTileFocusViewport {
                    LazyVerticalGrid(GridCells.Fixed(columns), state = grid, modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(filtered, key = { _, item -> item.id }) { index, category ->
                            val checked = category.id in selected
                            ContentChoiceTile(category.title, checked, Modifier.fillMaxWidth()
                                    .focusRequester(requesters.getValue(category.id))
                                    .semantics { this.selected = checked }
                                    .onFocusChanged { if (it.isFocused) lastFocused = category.id }
                                    .onPreviewKeyEvent { event ->
                                        val direction = when (event.key) { Key.DirectionUp -> CategoryPickerDirection.UP; Key.DirectionDown -> CategoryPickerDirection.DOWN
                                            Key.DirectionLeft -> CategoryPickerDirection.LEFT; Key.DirectionRight -> CategoryPickerDirection.RIGHT; else -> null }
                                        if (event.type != KeyEventType.KeyDown || direction == null) false else {
                                            val destination = categoryPickerDestination(index, filtered.size, columns, direction)
                                            if (destination != null) focusCategory(destination)
                                            else if (direction == CategoryPickerDirection.UP) search.requestFocus() else save.requestFocus()
                                            true
                                        }
                                    }) {
                                draft = (if (checked) selected - category.id else selected + category.id).toList()
                            }
                        }
                    }
                }
                }
                HorizontalDivider(color = Color.White.copy(alpha = .10f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NikTvSecondaryActionButton(onClick = close, modifier = Modifier.weight(1f).focusRequester(cancel).focusProperties { right = save }
                        .then(footerUp)) { Text("Cancel") }
                    NikTvPrimaryActionButton(onClick = { applyFilters(mapOf(type to selected.toList())); close() },
                        modifier = Modifier.weight(1f).focusRequester(save).focusProperties { left = cancel }
                            .then(footerUp)) {
                        Icon(Icons.Default.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Save")
                    }
                }
            }
        }
    }
    if (arranging && profile != null) CategoryOrderDialog(profile, type, raw.filter { it.id in selected }) { arranging = false }
    if (subcategoriesOpen && profile != null) {
        val groups = remember(raw) {
            LiveChannelSubcategories.configurationGroups(raw)
        }
        com.nikhil.niktv.discovery.components.LiveChannelSubcategoryDialog(profile, groups, groups.firstOrNull(),
            close = { subcategoriesFocus.requestFocus(); subcategoriesOpen = false })
    }
}
