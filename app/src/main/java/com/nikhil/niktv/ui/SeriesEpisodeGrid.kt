package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.animation.core.tween

/** One viewport contract for a keyed rail/list or a keyed grid. Row coordinates
 * stay compatible with the existing D-pad, paging and rotation policies. */
@Stable
internal class SeriesEpisodeViewportState(val list: LazyListState, val grid: LazyGridState?, val columns: Int,
    val motion: com.nikhil.niktv.discovery.DiscoveryScrollCoordinator) {
    var bodyCount by mutableIntStateOf(0)
    var hasTail by mutableStateOf(false)
    val firstVisibleItemIndex: Int get() = grid?.let { g ->
        g.layoutInfo.visibleItemsInfo.firstOrNull { it.index == g.firstVisibleItemIndex }?.row?.coerceAtLeast(0)
            ?: (g.firstVisibleItemIndex / columns)
    } ?: list.firstVisibleItemIndex
    val firstVisibleItemScrollOffset get() = grid?.firstVisibleItemScrollOffset ?: list.firstVisibleItemScrollOffset
    val isScrollInProgress get() = grid?.isScrollInProgress ?: list.isScrollInProgress
    val layoutInfo: SeriesEpisodeViewportLayout get() = grid?.layoutInfo?.let { info ->
        SeriesEpisodeViewportLayout(info.visibleItemsInfo.filter { it.row >= 0 }.groupBy { it.row }.map { (row, cells) ->
            SeriesEpisodeViewportItem(row, cells.minOf { it.offset.y }, cells.maxOf { it.size.height })
        }.sortedBy { it.index }, info.viewportStartOffset, info.viewportEndOffset,
            info.beforeContentPadding, info.afterContentPadding, (bodyCount + columns - 1) / columns + if (hasTail) 1 else 0)
    } ?: list.layoutInfo.let { info -> SeriesEpisodeViewportLayout(info.visibleItemsInfo.map {
        SeriesEpisodeViewportItem(it.index, it.offset, it.size)
    }, info.viewportStartOffset, info.viewportEndOffset, info.beforeContentPadding, info.afterContentPadding, info.totalItemsCount) }
    suspend fun scrollToItem(row: Int, offset: Int = 0) {
        if (grid != null) grid.scrollToItem((row * columns).coerceAtMost((grid.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)), offset)
        else list.scrollToItem(row, offset)
    }
    fun focusEpisode(index: Int, reduceMotion: Boolean, focus: () -> Boolean): kotlinx.coroutines.Job =
        if (grid != null) motion.moveGrid(grid, index, columns, alignRow = false, reduceMotion = reduceMotion, focus = focus)
        else motion.move(list, index, reduceMotion, revealOnly = true, focus = focus)
}
internal data class SeriesEpisodeViewportItem(val index: Int, val offset: Int, val size: Int)
internal data class SeriesEpisodeViewportLayout(val visibleItemsInfo: List<SeriesEpisodeViewportItem>,
    val viewportStartOffset: Int, val viewportEndOffset: Int, val beforeContentPadding: Int,
    val afterContentPadding: Int, val totalItemsCount: Int)

/** Save episode coordinates, never layout-specific row coordinates, across mode/rotation changes. */
@Composable
internal fun rememberSeriesEpisodeViewport(identity: String, columns: Int): SeriesEpisodeViewportState {
    val scope = rememberCoroutineScope()
    var anchors by rememberSaveable { mutableStateOf(mapOf<String, List<Int>>()) }
    val state = key(identity, columns) {
        val saved = anchors[identity]
        val row = seriesEpisodeViewportIndex(saved?.getOrNull(0) ?: 0, columns)
        val list = rememberLazyListState(row, saved?.getOrNull(1) ?: 0)
        val grid = if (columns > 1) rememberLazyGridState(row * columns, saved?.getOrNull(1) ?: 0) else null
        remember(list, grid, columns) { SeriesEpisodeViewportState(list, grid, columns,
            com.nikhil.niktv.discovery.DiscoveryScrollCoordinator(scope)) }
    }
    DisposableEffect(state) { onDispose { state.motion.cancel() } }
    LaunchedEffect(identity, columns, state) {
        snapshotFlow { Triple(state.isScrollInProgress, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }
            .distinctUntilChanged().collect { (moving, row, offset) ->
                if (!moving) anchors = anchors + (identity to listOf(row * columns, offset))
            }
    }
    return state
}

/** Each episode owns its lazy key. Pairing episodes inside keyed lazy rows
 * reparents every card when a new episode is inserted at the beginning. */
@Composable
internal fun <T> SeriesEpisodeGrid(
    items: List<T>, columns: Int, state: SeriesEpisodeViewportState, key: (T) -> String,
    modifier: Modifier = Modifier, tail: (@Composable () -> Unit)? = null,
    fitRows: Boolean = false,
    animateNewItems: Boolean = false,
    content: @Composable (Int, T, Modifier) -> Unit,
) {
    SideEffect { state.bodyCount = items.size; state.hasTail = tail != null }
    BoxWithConstraints(modifier) {
        val compactTv = fitRows && LocalContext.current.isTvLikeDevice(LocalConfiguration.current)
        val minimumRowHeight = if (compactTv) 60.dp else 64.dp
        val gap = if (compactTv) 6.dp else 10.dp
        val verticalInset = if (compactTv) 2.dp else 4.dp
        val density = LocalDensity.current
        val scale = density.fontScale.coerceAtLeast(1f)
        val rowHeight = if (fitRows) with(density) { fittedEpisodeRowHeight(maxHeight.roundToPx(),
            (78.dp * scale).roundToPx(), (minimumRowHeight * scale).roundToPx(), gap.roundToPx(), verticalInset.roundToPx()).toDp() } else null
        com.nikhil.niktv.discovery.DiscoveryVerticalFocusViewport(state.motion) {
            if (state.grid != null) LazyVerticalGrid(columns = GridCells.Fixed(columns), state = state.grid,
                modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 4.dp, vertical = verticalInset),
                verticalArrangement = Arrangement.spacedBy(gap), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
                    content(index, item, Modifier.fillMaxWidth()
                        .then(if (animateNewItems) Modifier.animateItem(fadeInSpec = tween(180), placementSpec = null, fadeOutSpec = null) else Modifier)
                        .then(if (rowHeight != null) Modifier.height(rowHeight) else Modifier))
                }
                if (tail != null) item("episode-grid-tail", span = { GridItemSpan(maxLineSpan) }) { tail() }
            } else LazyColumn(Modifier.fillMaxSize(), state = state.list,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = verticalInset), verticalArrangement = Arrangement.spacedBy(gap)) {
                itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
                    content(index, item, Modifier.fillMaxWidth()
                        .then(if (animateNewItems) Modifier.animateItem(fadeInSpec = tween(180), placementSpec = null, fadeOutSpec = null) else Modifier)
                        .then(if (rowHeight != null) Modifier.height(rowHeight) else Modifier))
                }
                if (tail != null) item("episode-grid-tail") { tail() }
            }
        }
    }
}

/** Ordinary D-pad moves reveal only the necessary row, never re-anchor it at the top. */
internal suspend fun SeriesEpisodeViewportState.revealSeriesEpisodeRow(target: Int) {
    val viewport = layoutInfo
    val first = viewport.visibleItemsInfo.firstOrNull() ?: return scrollToItem(target)
    val fullRows = viewport.visibleItemsInfo.filter {
        it.offset >= viewport.viewportStartOffset + viewport.beforeContentPadding &&
            it.offset + it.size <= viewport.viewportEndOffset - viewport.afterContentPadding
    }
    val count = fullRows.size.coerceAtLeast(1)
    if (fullRows.any { it.index == target }) return
    val anchor = seriesEpisodeRevealAnchor(target, first.index, count)
    scrollToItem(anchor)
}

internal fun seriesEpisodeRevealAnchor(target: Int, first: Int, visibleRows: Int): Int =
    if (target < first) target.coerceAtLeast(0) else (target - visibleRows.coerceAtLeast(1) + 1).coerceAtLeast(first)

internal fun seriesEpisodeListColumns(smallestWidth: Int, width: Int, television: Boolean) =
    if (width >= 840 && (television || smallestWidth >= 600)) 2 else 1

internal fun seriesEpisodeGridColumns(shortWindow: Boolean) = if (shortWindow) 6 else 5
internal fun seriesEpisodeViewportIndex(index: Int, columns: Int) = index.coerceAtLeast(0) / columns.coerceAtLeast(1)
internal fun seriesEpisodeLastVisible(row: Int, columns: Int, count: Int) =
    if (row < 0 || count == 0) -1 else minOf((row + 1) * columns - 1, count - 1)

/** Null exits to the toolbar; edges stay put and incomplete final rows remain reachable. */
internal fun seriesEpisodeGridMove(index: Int, count: Int, columns: Int, dx: Int = 0, dy: Int = 0): Int? {
    if (count <= 0) return null
    if (dy < 0) return (index - columns).takeIf { it >= 0 }
    if (dy > 0) return if ((index / columns + 1) * columns >= count) index else minOf(index + columns, count - 1)
    if (dx < 0) return if (index % columns == 0) null else index - 1
    if (dx > 0) return if (index % columns == columns - 1 || index == count - 1) null else index + 1
    return index
}
