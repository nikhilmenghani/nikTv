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
            val initial = choices.indexOf(selected).coerceAtLeast(0)
            val list = rememberLazyListState(initialFirstVisibleItemIndex = initial)
            if (choices.isNotEmpty()) LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .56f).dp),
                state = list, contentPadding = PaddingValues(2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(choices, key = { it }) { season ->
                    EpisodeSortMenuItem("Season $season", Icons.Default.Tv, selected = season == selected,
                        modifier = if (season == (selected ?: choices.first())) Modifier.focusRequester(selectedEntry) else Modifier) {
                        expanded = false
                        runCatching { requester.requestFocus() }
                        choose(season)
                        restore()
                    }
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
