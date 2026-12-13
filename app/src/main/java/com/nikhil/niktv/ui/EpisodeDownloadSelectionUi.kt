package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import com.nikhil.niktv.data.EpisodeDownloadSelection
import com.nikhil.niktv.data.parseEpisodeDownloadSelection
import com.nikhil.niktv.model.MediaItem

/** Keep this mounted with the page/card, including after its action menu closes. */
@Composable
internal fun rememberEpisodeDownloadMenuActions(episode: MediaItem?,
    queue: ((EpisodeDownloadSelection?) -> Unit)?, dismiss: () -> Unit): List<TileMenuAction> {
    var choosing by remember { mutableStateOf<MediaItem?>(null) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    choosing?.let { target ->
        val entry = remember { FocusRequester() }
        val actionHeight = with(LocalDensity.current) { maxOf(48.dp, 20.sp.toDp() + 20.dp) }
        val confirm: () -> Unit = {
            runCatching { parseEpisodeDownloadSelection(requireNotNull(target.seasonNumber), query) }
                .onSuccess { selection -> queue?.invoke(selection); choosing = null }
                .onFailure { error = it.message }
        }
        NikContentSheet(onDismissRequest = { choosing = null }) {
            Column(Modifier.fillMaxWidth().padding(16.dp).initialFocusEntry(entry),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Download selected episodes", style = MaterialTheme.typography.titleMedium)
                Text("Season ${target.seasonNumber} · For example 23-27,29,30", style = MaterialTheme.typography.bodyMedium)
                com.nikhil.niktv.discovery.PortalSearchField(query, { query = it; error = null },
                    "Episode numbers and ranges", Modifier.fillMaxWidth().focusRequester(entry),
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Text, submit = confirm)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth().height(actionHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NikTvActionButton("Download", confirm, Modifier.weight(1f).fillMaxHeight(), primary = true)
                    NikTvSecondaryActionButton(onClick = { choosing = null }, modifier = Modifier.weight(1f).fillMaxHeight()) { Text("Cancel") }
                }
            }
        }
    }
    val season = episode?.seasonNumber ?: return emptyList()
    val number = episode.episodeNumber ?: return emptyList()
    if (queue == null || number <= 0) return emptyList()
    return listOf(
        TileMenuAction("download-remaining", "Download from this episode onward", Icons.Default.PlaylistAdd) {
            queue(EpisodeDownloadSelection(season, fromEpisode = number)); dismiss()
        },
        TileMenuAction("download-selection", "Download selected episodes", Icons.Default.Download) {
            choosing = episode; query = number.toString(); error = null; dismiss()
        })
}
