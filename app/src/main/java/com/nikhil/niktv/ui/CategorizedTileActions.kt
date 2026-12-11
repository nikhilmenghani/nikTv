package com.nikhil.niktv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

/** Groups organize callers; only leaf actions appear in the menu and run on activation. */
internal data class TileMenuAction(val id: String, val label: String, val icon: ImageVector,
    val children: List<TileMenuAction> = emptyList(), val enabled: Boolean = true,
    val custom: (@Composable (Modifier) -> Unit)? = null,
    val invoke: () -> Unit = {})

internal fun tileMenuGroup(id: String, label: String, icon: ImageVector,
    actions: List<TileMenuAction>): TileMenuAction? =
    actions.takeIf { it.isNotEmpty() }?.let { TileMenuAction(id, label, icon, children = it) }

/** Preserve caller order, availability and callbacks without exposing submenu navigation. */
internal fun flatTileMenuActions(actions: List<TileMenuAction>): List<TileMenuAction> = buildList {
    fun append(nodes: List<TileMenuAction>, parentEnabled: Boolean) {
        for (action in nodes) {
            val enabled = parentEnabled && action.enabled
            if (action.children.isNotEmpty()) append(action.children, enabled)
            else add(action.copy(enabled = enabled, label = when (action.id) {
                "servers" -> "Search from another source"
                "moviebox" -> "Search MovieBox"
                "autoplay" -> "Play from another source"
                "torrents" -> "Search torrent files"
                else -> action.label
            }))
        }
    }
    append(actions, true)
}

/** Prefer manual server search over autoplay when entering a source-capable menu. */
internal fun initialFlatTileMenuAction(actions: List<TileMenuAction>): TileMenuAction? =
    actions.firstOrNull { it.enabled && it.id == "servers" }
        ?: actions.firstOrNull { it.enabled && it.custom == null }
        ?: actions.firstOrNull { it.enabled }

@Composable
internal fun sourceTileMenuActions(request: AlternateSourceRequest?, dismiss: () -> Unit): List<TileMenuAction> {
    val search = LocalSearchAlternateSource.current
    val movieBox = LocalSearchMovieBox.current
    val play = LocalPlayAlternateSource.current
    return buildList {
        if (request != null) {
            search?.let { add(TileMenuAction("servers", "Search from another source", Icons.Default.ManageSearch) { dismiss(); it(request) }) }
            movieBox?.let { add(TileMenuAction("moviebox", "Search MovieBox", Icons.Default.Search) { dismiss(); it(request) }) }
            play?.let { add(TileMenuAction("autoplay", "Play from another source", Icons.Default.PlayArrow) { dismiss(); it(request) }) }
        }
    }
}

internal fun prefetchTileMenuActions(actions: EpisodePrefetchActions?, dismiss: () -> Unit): List<TileMenuAction> = buildList {
    actions?.let {
        add(TileMenuAction("prefetch-toggle", if (it.paused || it.cancelled) "Resume next-episode download" else "Pause next-episode download",
            if (it.paused || it.cancelled) Icons.Default.PlayArrow else Icons.Default.Pause) { dismiss(); it.pauseOrResume() })
        if (!it.cancelled) add(TileMenuAction("prefetch-cancel", "Cancel next-episode download", Icons.Default.Close) { dismiss(); it.cancel() })
        it.redownload?.let { action -> add(TileMenuAction("prefetch-redownload", "Redownload next episode", Icons.Default.Refresh) { dismiss(); action() }) }
    }
}

@Composable
internal fun CategorizedTileActionSheet(title: String? = null, actions: List<TileMenuAction>, close: () -> Unit) {
    val flatActions = flatTileMenuActions(actions)
    val entry = initialFlatTileMenuAction(flatActions)
    TileActionSheet(title?.takeIf { it.isNotBlank() } ?: "Choose an action", close) {
        for (action in flatActions) key(action.id) {
            if (action.custom != null && action.enabled) {
                val modifier = if (action === entry) Modifier.preferredTileMenuAction() else Modifier
                action.custom.invoke(modifier)
            } else {
                TileSheetAction(action.label, action.icon, enabled = action.enabled,
                    preferredEntry = action === entry, onClick = action.invoke)
            }
        }
    }
}
