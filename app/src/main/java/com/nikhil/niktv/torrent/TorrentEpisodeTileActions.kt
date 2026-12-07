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
import com.nikhil.niktv.ui.initialFocusEntry

/** Same action targets for touch and remote; merely focusing an action never invokes it. */
@Composable
internal fun TorrentEpisodeTileActions(playAlternate: (() -> Unit)?, searchTorrents: () -> Unit,
    refreshMetadata: (() -> Unit)? = null, download: (() -> Unit)? = null, reset: (() -> Unit)? = null,
    searchAlternate: (() -> Unit)? = null) {
    val entry = remember { FocusRequester() }
    Column(Modifier.initialFocusEntry(entry), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        playAlternate?.let { action ->
            TileSheetAction("Play from another source", Icons.Default.AltRoute,
                modifier = Modifier.focusRequester(entry),
                supportingText = "Automatically choose the best quality, or choose manually", onClick = action)
        }
        searchAlternate?.let { action ->
            TileSheetAction("Search alternate sources", Icons.Default.ManageSearch,
                modifier = if (playAlternate == null) Modifier.focusRequester(entry) else Modifier, onClick = action)
        }
        TileSheetAction("Search torrent files", Icons.Default.Search,
            modifier = if (playAlternate == null && searchAlternate == null) Modifier.focusRequester(entry) else Modifier,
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
