package com.nikhil.niktv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

internal data class EpisodePrefetchActions(val paused: Boolean, val cancelled: Boolean,
    val pauseOrResume: () -> Unit, val cancel: () -> Unit, val redownload: (() -> Unit)? = null)

internal val LocalEpisodePrefetchActions = staticCompositionLocalOf<((AlternateSourceRequest) -> EpisodePrefetchActions?)?> { null }

@Composable
internal fun EpisodePrefetchMenuActions(actions: EpisodePrefetchActions, dismiss: () -> Unit,
    sheetActions: Boolean = false, entry: FocusRequester? = null) {
    val resume = actions.paused || actions.cancelled
    val label = if (resume) "Resume next-episode download" else "Pause next-episode download"
    val icon = if (resume) Icons.Default.PlayArrow else Icons.Default.Pause
    if (sheetActions) {
        TileSheetAction(label, icon, entry?.let { Modifier.focusRequester(it) } ?: Modifier) { dismiss(); actions.pauseOrResume() }
        if (!actions.cancelled) TileSheetAction("Cancel next-episode download", Icons.Default.Close) { dismiss(); actions.cancel() }
        actions.redownload?.let { action -> TileSheetAction("Redownload next episode", Icons.Default.Refresh) { dismiss(); action() } }
    } else {
        NikDropdownMenuItem({ Text(label) }, { dismiss(); actions.pauseOrResume() }, leadingIcon = { Icon(icon, null) })
        if (!actions.cancelled) NikDropdownMenuItem({ Text("Cancel next-episode download") }, { dismiss(); actions.cancel() },
            leadingIcon = { Icon(Icons.Default.Close, null) })
        actions.redownload?.let { action -> NikDropdownMenuItem({ Text("Redownload next episode") }, { dismiss(); action() },
            leadingIcon = { Icon(Icons.Default.Refresh, null) }) }
    }
}
