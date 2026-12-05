package com.nikhil.niktv.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.delay

internal data class CollectionPagination(val pending: Boolean, val load: () -> Unit)

/** Keep the footer alive until its replacement tile has accepted focus. */
@Composable
internal fun rememberCollectionPagination(
    ids: List<String>,
    loading: Boolean,
    grid: LazyGridState,
    requesters: MutableMap<String, FocusRequester>,
    loadMore: () -> Unit,
    itemOffset: Int = 1,
    focusKeys: List<String> = ids,
    mayTransferFocus: () -> Boolean = { true },
    preserveAnchorIdentity: Boolean = false
): CollectionPagination {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode
    val directional = context.isTvLikeDevice(config) || inputMode == androidx.compose.ui.input.InputMode.Keyboard
    val currentDirectional by rememberUpdatedState(directional)
    val currentMayTransfer by rememberUpdatedState(mayTransferFocus)
    var transferFocus by remember { mutableStateOf(false) }
    var startIds by remember { mutableStateOf<List<String>?>(null) }
    var observedLoading by remember { mutableStateOf(false) }
    var anchorIndex by remember { mutableIntStateOf(0) }
    var anchorOffset by remember { mutableIntStateOf(0) }
    var anchorId by remember { mutableStateOf<String?>(null) }
    // Follow deliberate browsing while the old page is still visible. Stop
    // observing before a new batch can make LazyGrid follow its footer key.
    LaunchedEffect(grid, startIds, ids) {
        if (startIds == null || ids != startIds) return@LaunchedEffect
        var wasScrolling = false
        snapshotFlow { Triple(grid.isScrollInProgress, grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset) }
            .collect { (scrolling, index, offset) ->
                // A footer shrinking during retry is a measure-time clamp, not
                // deliberate browsing. Do not turn that clamp into the anchor.
                if (scrolling || wasScrolling) {
                    anchorIndex = index; anchorOffset = offset
                    anchorId = if (preserveAnchorIdentity) ids.getOrNull(index - itemOffset) else null
                }
                wasScrolling = scrolling
            }
    }
    LaunchedEffect(ids, loading, startIds) {
        val previous = startIds ?: return@LaunchedEffect
        if (loading) {
            observedLoading = true
            return@LaunchedEffect
        }
        if (ids == previous && !observedLoading) {
            // Give an asynchronously dispatched request time to enter loading.
            // A no-op/rejected request must not leave the footer busy forever.
            delay(250L)
        }
        val target = firstNewCollectionItemIndex(previous, ids)
        if (target >= 0) {
            // Lazy layouts otherwise follow the footer's stable key as it moves.
            val retained = anchorId?.let(ids::indexOf)?.takeIf { it >= 0 }?.plus(itemOffset) ?: anchorIndex
            grid.scrollToItem(retained, anchorOffset)
            withFrameNanos { }
            if (!transferFocus || !currentDirectional || !currentMayTransfer()) {
                startIds = null
                observedLoading = false
                return@LaunchedEffect
            }
            val gridIndex = target + itemOffset
            if (grid.layoutInfo.visibleItemsInfo.none { it.index == gridIndex }) {
                // Reveal only as much as needed if a partial final row put the
                // new tile below the old footer; never align it at the top.
                val height = grid.layoutInfo.viewportSize.height
                grid.scrollToItem(gridIndex, -(height * 2 / 3))
            }
            val focusKey = appendedFocusRequesterKey(previous, ids, focusKeys) ?: ids[target]
            val requester = requesters.getOrPut(focusKey) { FocusRequester() }
            for (attempt in 0 until 6) {
                withFrameNanos { }
                if (runCatching { requester.requestFocus() }.getOrDefault(false)) break
                delay(50L)
            }
        }
        startIds = null
        observedLoading = false
    }
    return CollectionPagination(startIds != null) {
        if (!loading && startIds == null) {
            anchorIndex = grid.firstVisibleItemIndex
            anchorOffset = grid.firstVisibleItemScrollOffset
            anchorId = if (preserveAnchorIdentity) ids.getOrNull(anchorIndex - itemOffset) else null
            observedLoading = false
            transferFocus = directional && mayTransferFocus()
            startIds = ids.toList()
            loadMore()
        }
    }
}

internal data class ReturningTile(val modifier: Modifier, val open: () -> Unit,
    val requestFocus: () -> Boolean = { false })

@Composable
internal fun rememberReturningTile(open: () -> Unit): ReturningTile {
    var returning by rememberSaveable { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (returning) {
            for (attempt in 0 until 6) {
                withFrameNanos { }
                if (runCatching { requester.requestFocus() }.getOrDefault(false)) break
                delay(50L)
            }
            returning = false
        }
    }
    return ReturningTile(Modifier.focusRequester(requester), open = {
        returning = true
        open()
    }, requestFocus = { runCatching { requester.requestFocus() }.getOrDefault(false) })
}

/** An unchanged/duplicate terminal page has no new focus destination. */
internal fun firstNewCollectionItemIndex(previous: List<String>, current: List<String>): Int {
    val existing = previous.toHashSet()
    return current.indexOfFirst { it !in existing }
}

internal fun appendedFocusIndex(previous: List<String>, current: List<String>): Int {
    val existing = previous.toSet()
    val firstNew = current.indexOfFirst { it !in existing }
    return if (firstNew >= 0) firstNew else current.lastIndex
}

internal fun appendedFocusRequesterKey(previous: List<String>, current: List<String>, focusKeys: List<String>): String? =
    focusKeys.getOrNull(appendedFocusIndex(previous, current))

/** Fetch once per loaded batch; a failure leaves the explicit retry available. */
@Composable
internal fun PrefetchCatalogPage(
    scope: String,
    ids: List<String>,
    enabled: Boolean,
    loading: Boolean,
    grid: LazyGridState,
    loadMore: () -> Unit,
    towardsStart: Boolean = false,
    itemOffset: Int = 0
) {
    var requestedBatch by remember(scope) { mutableStateOf<List<String>?>(null) }
    val latestLoad by rememberUpdatedState(loadMore)
    LaunchedEffect(scope, ids, enabled, loading, towardsStart, itemOffset) {
        if (!enabled || loading || ids.isEmpty() || requestedBatch == ids) return@LaunchedEffect
        snapshotFlow {
            val visible = grid.layoutInfo.visibleItemsInfo.map { it.index - itemOffset }
                .filter { it in ids.indices }
            visible.firstOrNull() to visible.lastOrNull()
        }.collect { (first, last) ->
            if (shouldPrefetchCatalogPage(ids.size, first, last, towardsStart) && requestedBatch != ids) {
                requestedBatch = ids.toList()
                latestLoad()
            }
        }
    }
}

/** One viewport ahead, bounded to avoid fetching the whole catalogue on a short page. */
internal fun shouldPrefetchCatalogPage(count: Int, first: Int?, last: Int?, towardsStart: Boolean = false): Boolean {
    if (count <= 0 || first == null || last == null || first !in 0 until count || last !in first until count) return false
    val lead = (last - first + 1).coerceIn(10, 24)
    return if (towardsStart) first < lead else last >= count - lead
}
