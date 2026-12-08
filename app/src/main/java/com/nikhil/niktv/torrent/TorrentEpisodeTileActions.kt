package com.nikhil.niktv.torrent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.ui.TileSheetAction
import com.nikhil.niktv.ui.AdaptiveSheetActions
import com.nikhil.niktv.ui.AlternateSourceRequest
import com.nikhil.niktv.ui.LocalEpisodePrefetchActions
import com.nikhil.niktv.ui.EpisodePrefetchMenuActions
import com.nikhil.niktv.ui.initialFocusEntry

/** Same action targets for touch and remote; merely focusing an action never invokes it. */
@Composable
internal fun TorrentEpisodeTileActions(playAlternate: (() -> Unit)?, searchTorrents: () -> Unit,
    refreshMetadata: (() -> Unit)? = null, download: (() -> Unit)? = null, reset: (() -> Unit)? = null,
    searchAlternate: (() -> Unit)? = null, searchMovieBox: (() -> Unit)? = null,
    request: AlternateSourceRequest? = null, dismiss: () -> Unit = {}) {
    val resolvePrefetch = LocalEpisodePrefetchActions.current
    val prefetch = request?.let { resolvePrefetch?.invoke(it) }
    val entry = remember { FocusRequester() }
    AdaptiveSheetActions(Modifier.initialFocusEntry(entry)) {
        prefetch?.let { EpisodePrefetchMenuActions(it, dismiss, sheetActions = true, entry = entry) }
        playAlternate?.let { action ->
            TileSheetAction("Play from another source", Icons.Default.AltRoute,
                modifier = if (prefetch == null) Modifier.focusRequester(entry) else Modifier,
                supportingText = "Automatically choose the best quality, or choose manually", onClick = action)
        }
        searchAlternate?.let { action ->
            TileSheetAction("Search alternate sources", Icons.Default.ManageSearch,
                modifier = if (prefetch == null && playAlternate == null) Modifier.focusRequester(entry) else Modifier, onClick = action)
        }
        searchMovieBox?.let { action ->
            TileSheetAction("Search MovieBox", Icons.Default.ManageSearch,
                modifier = if (prefetch == null && playAlternate == null && searchAlternate == null) Modifier.focusRequester(entry) else Modifier,
                onClick = action)
        }
        TileSheetAction("Search torrent files", Icons.Default.Search,
            modifier = if (prefetch == null && playAlternate == null && searchAlternate == null && searchMovieBox == null) Modifier.focusRequester(entry) else Modifier,
            supportingText = "Skip server lookup and choose a torrent", onClick = searchTorrents)
        download?.let { action ->
            TileSheetAction("Download for later", Icons.Default.Download,
                supportingText = "Choose a server and quality, or download using a torrent", onClick = action)
        }
        refreshMetadata?.let { action ->
            TileSheetAction("Refresh TMDB info", Icons.Default.Refresh,
                supportingText = "Refresh this episode's title, description and artwork", onClick = action)
        }
        reset?.let { action ->
            TileSheetAction("Reset this tile", Icons.Default.RestartAlt,
                supportingText = "Refresh sources. Watch progress and My List stay saved.", onClick = action)
        }
    }
}
