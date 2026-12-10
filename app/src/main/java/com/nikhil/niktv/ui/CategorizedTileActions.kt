package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Stable identities describe navigation; callbacks only run on an explicit leaf activation. */
internal data class TileMenuAction(val id: String, val label: String, val icon: ImageVector,
    val children: List<TileMenuAction> = emptyList(), val enabled: Boolean = true,
    val custom: (@Composable (Modifier) -> Unit)? = null,
    val invoke: () -> Unit = {})

internal fun tileMenuGroup(id: String, label: String, icon: ImageVector,
    actions: List<TileMenuAction>): TileMenuAction? =
    actions.takeIf { it.isNotEmpty() }?.let { TileMenuAction(id, label, icon, children = it) }

internal fun tileMenuPage(actions: List<TileMenuAction>, path: List<String>): List<TileMenuAction> {
    var page = actions
    for (id in path) page = page.firstOrNull { it.id == id }?.children ?: return emptyList()
    return page
}

@Composable
internal fun sourceTileMenuActions(request: AlternateSourceRequest?, dismiss: () -> Unit): List<TileMenuAction> {
    val search = LocalSearchAlternateSource.current
    val movieBox = LocalSearchMovieBox.current
    val play = LocalPlayAlternateSource.current
    return buildList {
        if (request != null) {
            search?.let { add(TileMenuAction("servers", "Alternate servers", Icons.Default.ManageSearch) { dismiss(); it(request) }) }
            movieBox?.let { add(TileMenuAction("moviebox", "MovieBox", Icons.Default.Search) { dismiss(); it(request) }) }
            play?.let { add(TileMenuAction("autoplay", "Play best available", Icons.Default.PlayArrow) { dismiss(); it(request) }) }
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
    var path by remember { mutableStateOf(emptyList<String>()) }
    var returningTo by remember { mutableStateOf<String?>(null) }
    val targets = remember { mutableMapOf<String, FocusRequester>() }
    fun target(id: String) = targets.getOrPut(id) { FocusRequester() }
    fun back() {
        if (path.isEmpty()) close()
        else { returningTo = path.last(); path = path.dropLast(1) }
    }
    val page = tileMenuPage(actions, path)
    val directional = playerUsesDirectionalInput()
    val entry = page.firstOrNull { it.id == returningTo && it.enabled }
        ?: page.firstOrNull { path.isEmpty() && it.id == "sources" && it.enabled }
        ?: page.firstOrNull { it.enabled }
    val backTarget = remember { FocusRequester() }
    val entryTarget = entry?.let { target(it.id) } ?: backTarget
    val breadcrumb = buildList {
        add("Tile options")
        var level = actions
        for (id in path) {
            val node = level.firstOrNull { it.id == id } ?: break
            add(node.label); level = node.children
        }
    }.joinToString(" › ")
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val wide = rememberPlayerTvDevice() || config.screenWidthDp >= config.screenHeightDp || config.smallestScreenWidthDp >= 600
    // Keep the sheet's top edge stable when entering a smaller submenu.
    fun largest(nodes: List<TileMenuAction>): Int = maxOf(nodes.size, nodes.maxOfOrNull { largest(it.children) } ?: 0)
    val rows = (largest(actions) + (if (wide) 1 else 0)) / (if (wide) 2 else 1)
    val height = (96f + rows * (56f * density.fontScale.coerceAtLeast(1f))).dp
        .coerceAtMost(config.screenHeightDp.dp * .9f)
    TileOptionsSheet(::back, maxHeightFraction = 1f, sheetMaxWidth = actionOptionsSheetWidth(), scrollContent = false) {
        Column(Modifier.fillMaxWidth().height(height), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (path.isNotEmpty()) NikTvSecondaryActionButton(::back,
                    Modifier.size(44.dp).focusRequester(backTarget), contentPadding = PaddingValues(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to tile options")
                }
                Column(Modifier.weight(1f)) {
                    Text(breadcrumb, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    if (!title.isNullOrBlank()) Text(title, color = Color(0xFFADB5C5),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                TileSheetCloseButton(close)
            }
            HorizontalDivider(color = Color(0xFF343945))
            key(path) {
                AdaptiveSheetActions(Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .initialFocusEntry(entryTarget, enabled = directional), maxColumns = 2) {
                    for (action in page) key(action.id) {
                        if (action.custom != null) action.custom.invoke(Modifier.focusRequester(target(action.id)))
                        else TileSheetAction(action.label, action.icon,
                            Modifier.focusRequester(target(action.id)), enabled = action.enabled) {
                            if (action.children.isNotEmpty()) { returningTo = null; path = path + action.id }
                            else action.invoke()
                        }
                    }
                }
            }
        }
    }
}
