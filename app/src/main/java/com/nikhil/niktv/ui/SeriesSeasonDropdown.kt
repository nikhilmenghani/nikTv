package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Shared season UI; callers own loading, metadata and playback. */
@Composable
internal fun SeriesSeasonDropdown(seasons: List<Int>, selected: Int?, requester: FocusRequester,
    choose: (Int) -> Unit, refresh: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    val selectedEntry = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val host = LocalView.current
    val television = rememberPlayerTvDevice()
    val inputMode = LocalInputModeManager.current
    fun open() {
        // Prepare the surviving origin in the parent window before the popup
        // switches input ownership. Doing this in the popup focuses Back first.
        if (television || inputMode.inputMode == InputMode.Keyboard) requester.requestFocus()
        expanded = true
    }
    fun restore() {
        if (!television && inputMode.inputMode != InputMode.Keyboard) return
        scope.launch { repeat(30) {
        withFrameNanos { }
        if (host.hasWindowFocus() && runCatching { requester.requestFocus() }.getOrDefault(false)) return@launch
    } } }
    Box {
        if (com.nikhil.niktv.discovery.LocalDetailActionGlass.current) {
            CompositionLocalProvider(com.nikhil.niktv.discovery.LocalCollapsingDiscoveryActions provides false) {
                com.nikhil.niktv.discovery.DiscoveryAction(selected?.let { "Season $it" } ?: "Choose season",
                    Icons.Default.ExpandMore, modifier = Modifier.focusRequester(requester)) { open() }
            }
        } else {
        NikTvSecondaryActionButton({ open() }, Modifier.focusRequester(requester)) {
            Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(selected?.let { "Season $it" } ?: "Choose season", style = MaterialTheme.typography.labelMedium)
        }
        }
        NikMenuSheet(expanded,
            { expanded = false; restore() },
            title = "Choose season", initialFocus = if (selected != null || seasons.isNotEmpty()) selectedEntry else null,
            scrollContent = false) {
            val choices = remember(seasons, selected) { (seasons + listOfNotNull(selected)).distinct().sorted() }
            SeasonChoiceGrid(choices, selected) { season, cell ->
                EpisodeSortMenuItem("Season $season", Icons.Default.Tv, selected = season == selected,
                    modifier = cell.then(if (season == (selected ?: choices.first())) Modifier.focusRequester(selectedEntry) else Modifier)) {
                    expanded = false
                    runCatching { requester.requestFocus() }
                    choose(season)
                    restore()
                }
            }
            refresh?.let { action ->
                Spacer(Modifier.height(4.dp))
                EpisodeSortMenuGroup {
                    EpisodeSortMenuItem("Refresh seasons", Icons.Default.Refresh) { expanded = false; action(); restore() }
                }
            }
        }
    }
}

@Composable
internal fun SeriesActionsMenu(expanded: Boolean, dismiss: () -> Unit, content: @Composable () -> Unit) {
    TileActionsDropdown(expanded, dismiss, content)

}

/** Balanced rows keep long season lists compact without changing selection or entry focus. */
@Composable
internal fun SeasonChoiceGrid(choices: List<Int>, selected: Int?,
    item: @Composable (Int, Modifier) -> Unit) {
    if (choices.isEmpty()) return
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (choices.size < 6) 1 else
            ((maxWidth.value + 8f) / (156f * fontScale.coerceAtLeast(1f) + 8f)).toInt().coerceIn(1, 3)
        val sizes = sheetActionRowSizes(choices.size, columns)
        val rows = remember(choices, sizes) {
            var offset = 0
            sizes.map { size -> choices.subList(offset, offset + size).also { offset += size } }
        }
        val initialRow = rows.indexOfFirst { selected in it }.coerceAtLeast(0)
        val list = rememberLazyListState(initialFirstVisibleItemIndex = initialRow)
        val width = (maxWidth - 4.dp - 8.dp * (sizes.first() - 1)) / sizes.first()
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = (config.screenHeightDp * .56f).dp),
            state = list, contentPadding = PaddingValues(2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.first() }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.CenterHorizontally)) {
                    row.forEach { season ->
                        key(season) {
                            CompositionLocalProvider(LocalTileActionWidth provides width) { item(season, Modifier.width(width)) }
                        }
                    }
                }
            }
        }
    }
}
