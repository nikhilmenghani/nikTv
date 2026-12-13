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
import com.nikhil.niktv.ui.*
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
    batchDownloads: List<TileMenuAction> = emptyList(),
    request: AlternateSourceRequest? = null, dismiss: () -> Unit = {}, title: String? = null) {
    val prefetch = request?.let { LocalEpisodePrefetchActions.current?.invoke(it) }
    val sources = buildList {
        searchAlternate?.let { action -> add(TileMenuAction("servers", "Alternate servers", Icons.Default.ManageSearch, invoke = action)) }
        add(TileMenuAction("torrents", "Torrent files", Icons.Default.Search, invoke = searchTorrents))
        searchMovieBox?.let { action -> add(TileMenuAction("moviebox", "MovieBox", Icons.Default.Search, invoke = action)) }
        playAlternate?.let { action -> add(TileMenuAction("autoplay", "Play best available", Icons.Default.PlayArrow, invoke = action)) }
    }
    val downloads = batchDownloads + prefetchTileMenuActions(prefetch, dismiss) + listOfNotNull(download?.let { action ->
        TileMenuAction("download", "Download for later", Icons.Default.Download, invoke = action)
    })
    val manage = listOfNotNull(
        refreshMetadata?.let { TileMenuAction("metadata", "Refresh TMDB info", Icons.Default.Refresh, invoke = it) },
        reset?.let { TileMenuAction("reset", "Reset this tile", Icons.Default.RestartAlt, invoke = it) })
    CategorizedTileActionSheet(title, listOfNotNull(
        tileMenuGroup("sources", "Play from another source", Icons.Default.AltRoute, sources),
        tileMenuGroup("downloads", "Downloads", Icons.Default.Download, downloads),
        tileMenuGroup("manage", "Manage tile", Icons.Default.Tune, manage)), dismiss)
}
