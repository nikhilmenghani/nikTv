package com.nikhil.niktv.torrent

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import com.nikhil.niktv.discovery.PortalOptionsButton
import com.nikhil.niktv.discovery.PortalOptionsMenu
import com.nikhil.niktv.ui.NikDropdownMenuItem
import com.nikhil.niktv.ui.initialFocusEntry

/** Detail-only options share the same menu surface and remote behavior as the portal. */
@Composable
internal fun TorrentSeriesDetailOptions(prefetchEnabled: Boolean, canPrefetch: Boolean,
    setPrefetch: (Boolean) -> Unit, filter: TorrentEpisodeFilter,
    setFilter: (TorrentEpisodeFilter) -> Unit, openMagnet: () -> Unit, modifier: Modifier = Modifier,
    onDescription: (() -> Unit)? = null, onWatchTrailer: (() -> Unit)? = null,
    onRefreshMetadata: (() -> Unit)? = null, onCast: (() -> Unit)? = null, onRelated: (() -> Unit)? = null,
    onDownloadSeries: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    val menuEntry = remember { FocusRequester() }
    val origin = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var restoreOrigin by remember { mutableStateOf(false) }
    fun close() {
        restoreOrigin = inputMode.inputMode == InputMode.Keyboard
        // Preserve the surviving target before removing the sheet's focus owner.
        if (restoreOrigin) runCatching { origin.requestFocus() }
        open = false
    }
    LaunchedEffect(restoreOrigin, windowFocused) {
        if (restoreOrigin && windowFocused && runCatching { origin.requestFocus() }.getOrDefault(false))
            restoreOrigin = false
    }
    Box {
        com.nikhil.niktv.ui.EpisodeToolbarIcon(Icons.Default.MoreHoriz, "Series options", open, modifier.focusRequester(origin)) {
            origin.requestFocus()
            restoreOrigin = false
            open = true
        }
        if (open) PortalOptionsMenu(true, ::close, Modifier.initialFocusEntry(menuEntry)) {
            NikDropdownMenuItem(text = { Text("Open magnet or torrent") },
                modifier = Modifier.focusRequester(menuEntry),
                leadingIcon = { Icon(Icons.Default.Link, null) },
                onClick = { restoreOrigin = false; open = false; openMagnet() })
            onDownloadSeries?.let { action -> NikDropdownMenuItem(text = { Text("Download entire series") },
                leadingIcon = { Icon(Icons.Default.Download, null) },
                onClick = { close(); action() }) }
            if (canPrefetch) NikDropdownMenuItem(
                text = { Text("Prefetch next episode · ${if (prefetchEnabled) "On" else "Off"}") },
                leadingIcon = { Icon(Icons.Default.Download, null) },
                trailingIcon = if (prefetchEnabled) ({ Icon(Icons.Default.Check, null) }) else null,
                onClick = { setPrefetch(!prefetchEnabled); close() })
            TorrentEpisodeFilter.entries.forEach { choice ->
                NikDropdownMenuItem(text = { Text(choice.label) },
                    leadingIcon = { Icon(if (choice == TorrentEpisodeFilter.DOWNLOADED) Icons.Default.DownloadDone else Icons.Default.FilterList, null) },
                    trailingIcon = if (filter == choice) ({ Icon(Icons.Default.Check, null) }) else null,
                    selected = filter == choice,
                    onClick = { setFilter(choice); close() })
            }
            onCast?.let { action -> NikDropdownMenuItem(text = { Text("Cast") },
                leadingIcon = { Icon(Icons.Default.People, null) },
                onClick = { restoreOrigin = false; open = false; action() }) }
            onRelated?.let { action -> NikDropdownMenuItem(text = { Text("Related") },
                leadingIcon = { Icon(Icons.Default.Movie, null) },
                onClick = { restoreOrigin = false; open = false; action() }) }
            onDescription?.let { action ->
                NikDropdownMenuItem(text = { Text("Description") },
                    leadingIcon = { Icon(Icons.Default.Info, null) },
                    onClick = { restoreOrigin = false; open = false; action() })
            }
            onWatchTrailer?.let { action ->
                NikDropdownMenuItem(text = { Text("Watch trailer") },
                    leadingIcon = { Icon(Icons.Default.SmartDisplay, null) },
                    onClick = { restoreOrigin = false; open = false; action() })
            }
            onRefreshMetadata?.let { action ->
                NikDropdownMenuItem(text = { Text("Refresh TMDB info") },
                    leadingIcon = { Icon(Icons.Default.Refresh, null) },
                    onClick = { close(); action() })
            }
        }
    }
}
