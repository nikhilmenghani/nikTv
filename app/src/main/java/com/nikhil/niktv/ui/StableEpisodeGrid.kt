package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.discovery.DiscoveryScrollCoordinator
import com.nikhil.niktv.discovery.DiscoveryVerticalFocusViewport
import kotlin.math.roundToInt

/** Fit complete rows in the actual viewport, including space for focus chrome. */
internal fun fittedEpisodeRowHeight(viewport: Int, preferred: Int, minimum: Int, gap: Int, inset: Int): Int {
    val available = (viewport - inset * 2).coerceAtLeast(1)
    val rows = ((available + gap).toFloat() / (preferred + gap).coerceAtLeast(1)).roundToInt()
        .coerceAtLeast(1).coerceAtMost(((available + gap) / (minimum + gap).coerceAtLeast(1)).coerceAtLeast(1))
    return ((available - gap * (rows - 1)) / rows).coerceAtLeast(1)
}

/** Logical vertical neighbours remain in their column even before the next row
 * is composed. One scroll owner reveals the destination without spatial focus
 * search choosing an unrelated card in the currently visible row. */
@Composable
internal fun <T> StableEpisodeGrid(items: List<T>, columns: Int, state: LazyGridState,
    key: (T) -> String, requester: (T) -> FocusRequester,
    preferredHeight: Dp?, minimumHeight: Dp = 64.dp, fitRows: Boolean,
    modifier: Modifier = Modifier, verticalGap: Dp? = null, contentPadding: PaddingValues? = null, content: @Composable (Int, T, Modifier) -> Unit) {
    val scope = rememberCoroutineScope()
    val motion = remember(state) { DiscoveryScrollCoordinator(scope) }
    var pendingKey by remember(state) { mutableStateOf<String?>(null) }
    DisposableEffect(motion) { onDispose { motion.cancel() } }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val compactTv = fitRows && LocalContext.current.isTvLikeDevice(LocalConfiguration.current)
        val gap = verticalGap ?: if (preferredHeight == null) 16.dp else if (compactTv) 6.dp else 10.dp
        val inset = if (compactTv) 2.dp else 4.dp
        val height = preferredHeight?.let { preferred ->
            if (!fitRows) preferred else with(density) {
                fittedEpisodeRowHeight(maxHeight.roundToPx(), preferred.roundToPx(),
                    minimumHeight.roundToPx(), gap.roundToPx(), inset.roundToPx()).toDp()
            }
        }
        val cells: LazyGridScope.() -> Unit = {
                itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
                    val cell = Modifier.fillMaxWidth().then(if (height != null) Modifier.height(height) else Modifier)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false
                            else {
                                val origin = if (motion.isMoving) items.indexOfFirst { key(it) == pendingKey }.takeIf { it >= 0 } ?: index else index
                                val target = when {
                                    event.key == Key.DirectionDown -> seriesEpisodeGridMove(origin, items.size, columns, dy = 1)
                                    event.key == Key.DirectionUp && origin >= columns -> seriesEpisodeGridMove(origin, items.size, columns, dy = -1)
                                    else -> null
                                }
                                if (target == null) { pendingKey = null; motion.cancel(); return@onPreviewKeyEvent false }
                                pendingKey = key(items[target])
                                if (target != origin) motion.moveGrid(state, target, columns, alignRow = false,
                                    reduceMotion = false, focus = {
                                        runCatching { requester(items[target]).requestFocus() }.getOrDefault(false)
                                    })
                                true
                            }
                        }
                    content(index, item, cell)
                }
        }
        DiscoveryVerticalFocusViewport(motion) {
            LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(), state = state,
                verticalArrangement = Arrangement.spacedBy(gap), horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = contentPadding ?: PaddingValues(horizontal = 4.dp, vertical = inset), content = cells)
        }
    }
}
