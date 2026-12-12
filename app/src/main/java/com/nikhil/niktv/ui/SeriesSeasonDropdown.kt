package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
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
            title = "Choose season", initialFocus = if (selected != null || seasons.isNotEmpty()) selectedEntry else null) {
            val choices = remember(seasons, selected) { (seasons + listOfNotNull(selected)).distinct().sorted() }
            choices.forEach { season -> key(season) {
                EpisodeSortMenuItem("Season $season", Icons.Default.Tv, selected = season == selected,
                    modifier = if (season == (selected ?: choices.first())) Modifier.focusRequester(selectedEntry) else Modifier) {
                    expanded = false
                    runCatching { requester.requestFocus() }
                    choose(season)
                    restore()
                }
            } }
            refresh?.let { action ->
                HorizontalDivider()
                EpisodeSortMenuItem("Refresh seasons", Icons.Default.Refresh) { expanded = false; action(); restore() }
            }
        }
    }
}

@Composable
internal fun SeriesActionsMenu(expanded: Boolean, dismiss: () -> Unit, content: @Composable () -> Unit) {
    TileActionsDropdown(expanded, dismiss, content)
}
