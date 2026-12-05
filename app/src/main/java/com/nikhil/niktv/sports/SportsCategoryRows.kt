package com.nikhil.niktv.sports

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal data class SportsEventSection(val title: String, val events: List<SportsEvent>)

/** Unified events retain their provider identity even when they cover the same match. */
internal fun sportsProviderEventSections(events: List<SportsEvent>): List<SportsEventSection> =
    SportsCatalogueSource.entries.mapNotNull { source ->
        events.filter { sportsOrigin(it.catalogue, it.slug) == source }.takeIf { it.isNotEmpty() }
            ?.let { SportsEventSection(source.label(), it) }
    }

internal fun sportsEventSections(events: List<SportsEvent>, filters: List<SportsEventFilter>, sport: String = "All sports"): List<SportsEventSection> {
    if (sport !in setOf("All sports", "All")) return listOf(SportsEventSection(sport, events.filter {
        it.sport.equals(sport, true) || it.eventName.equals(sport, true) || it.teamA.equals(sport, true) || it.teamB.equals(sport, true)
    })).filter { it.events.isNotEmpty() }
    val titles = (listOf("All sports") + filters.map { it.title } + events.map { it.sport })
        .filter { it.isNotBlank() && !it.equals("All", true) }.distinctBy { it.lowercase() }
    return titles.map { title -> SportsEventSection(title, if (title == "All sports") events else events.filter {
        it.sport.equals(title, true) || it.eventName.equals(title, true) || it.teamA.equals(title, true) || it.teamB.equals(title, true)
    }) }.filter { it.events.isNotEmpty() }
}

internal fun sportsEventFilterChoices(events: List<SportsEvent>, filters: List<SportsEventFilter>, selected: String): List<String> =
    (listOf("All sports", selected) + filters.map { it.title } + events.map { it.sport })
        .map(String::trim).filter { it.isNotEmpty() && !it.equals("All", true) }
        .distinctBy { it.lowercase(java.util.Locale.ROOT) }

internal data class SportsRowSection<T>(val title: String, val items: List<T>)

@Composable
internal fun SportsEventRows(sections: List<SportsEventSection>, modifier: Modifier, phone: Boolean,
    above: FocusRequester, entry: FocusRequester, requester: (String) -> FocusRequester,
    tile: @Composable (SportsEvent, String, Modifier) -> Unit) {
    if (!phone) {
        SportsBrowseRows(sections.map { SportsRowSection(it.title, it.events) }, modifier,
            phone, above, entry, requester, { it.slug }, tile)
        return
    }
    // Each card is a lazy item, so all phone results are reachable by vertical scrolling.
    val first = sections.firstOrNull()?.let { section ->
        section.events.firstOrNull()?.let { "${section.title}:${it.slug}" }
    }
    LazyColumn(modifier.fillMaxWidth().focusRequester(entry).focusGroup(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        sections.forEach { section ->
            item(key = "heading:${section.title}") {
                Text(section.title, color = Color.White, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            }
            items(section.events, key = { "event:${section.title}:${it.slug}" }) { event ->
                val rowKey = "${section.title}:${event.slug}"
                tile(event, rowKey, Modifier.fillMaxWidth().focusRequester(requester(rowKey)).focusProperties {
                    if (rowKey == first) up = above
                })
            }
        }
    }
}

/** Same viewport and remote movement for event, channel and category rails. */
@Composable
internal fun <T> SportsBrowseRows(sections: List<SportsRowSection<T>>, modifier: Modifier, phone: Boolean,
    above: FocusRequester, entry: FocusRequester, requester: (String) -> FocusRequester, key: (T) -> String,
    tile: @Composable (T, String, Modifier) -> Unit) {
    val configuration = LocalConfiguration.current
    val tileWidth = sportsBrowseTileWidth(phone, configuration.screenHeightDp)
    val vertical = rememberLazyListState()
    val entryRow by remember { derivedStateOf { vertical.firstVisibleItemIndex } }
    val horizontalStates = remember { mutableMapOf<String, LazyListState>() }
    val scope = rememberCoroutineScope()
    val coordinator = remember(scope) { com.nikhil.niktv.discovery.DiscoveryScrollCoordinator(scope) }
    var sideways by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(coordinator) { onDispose { sideways?.cancel(); coordinator.cancel() } }
    fun focus(row: Int, index: Int, verticalMove: Boolean) {
        sideways?.cancel()
        if (row < 0) { coordinator.cancel(); runCatching { above.requestFocus() }; return }
        val section = sections.getOrNull(row) ?: return
        val target = index.coerceIn(0, section.items.lastIndex)
        val horizontal = horizontalStates.getOrPut(section.title) { LazyListState() }
        val transfer: suspend () -> Boolean = {
            val item = horizontal.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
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
            runCatching { requester("${section.title}:${key(section.items[target])}").requestFocus() }.getOrDefault(false)
        }
        if (verticalMove) coordinator.move(vertical, row, reduceMotion = false, focus = transfer)
        else { coordinator.cancel(); sideways = scope.launch { coordinator.withAutomaticRevealSuppressed { transfer() } } }
    }
    com.nikhil.niktv.discovery.DiscoveryVerticalFocusViewport(coordinator) {
        LazyColumn(modifier.fillMaxWidth(), state = vertical, verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
            itemsIndexed(sections, key = { _, section -> section.title }) { row, section ->
                val savedState = rememberLazyListState()
                val horizontal = horizontalStates.getOrPut(section.title) { savedState }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(section.title, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    LazyRow(Modifier.fillMaxWidth().then(if (row == entryRow) Modifier.focusRequester(entry) else Modifier).focusGroup(), state = horizontal,
                        horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) {
                        itemsIndexed(section.items, key = { _, item -> key(item) }) { index, item ->
                            val tileModifier = Modifier.width(tileWidth)
                                .focusRequester(requester("${section.title}:${key(item)}"))
                                .onPreviewKeyEvent {
                                    if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                                        Key.DirectionUp -> { focus(row - 1, index, true); true }
                                        Key.DirectionDown -> { focus(row + 1, index, true); true }
                                        Key.DirectionLeft -> { if (index > 0) focus(row, index - 1, false); true }
                                        Key.DirectionRight -> { if (index < section.items.lastIndex) focus(row, index + 1, false); true }
                                        else -> false
                                    }
                                }
                            tile(item, "${section.title}:${key(item)}", tileModifier)
                        }
                    }
                }
            }
        }
    }
}

/** Landscape phones use the same rows with proportions suited to their shorter viewport. */
internal fun sportsBrowseTileWidth(phone: Boolean, heightDp: Int) = when {
    phone -> 220.dp
    heightDp < 480 -> 208.dp
    else -> 248.dp
}
