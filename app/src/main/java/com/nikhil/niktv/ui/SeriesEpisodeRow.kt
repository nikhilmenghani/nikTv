package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.tween

/** One independently scrolling rail; watch status never changes a card's bounds. */
@Composable
internal fun <T> SeriesEpisodeRow(
    items: List<T>, state: SeriesEpisodeViewportState, key: (T) -> String,
    modifier: Modifier = Modifier, tail: (@Composable () -> Unit)? = null,
    animateNewItems: Boolean = false,
    phone: Boolean = false,
    content: @Composable (Int, T, Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val cardHeight = seriesEpisodePosterHeight(maxHeight)
        val cardWidth = if (phone) 170.dp else cardHeight * (2f / 3f)
        com.nikhil.niktv.discovery.DiscoveryVerticalFocusViewport(state.motion) {
            LazyRow(Modifier.fillMaxSize(), state = state.list,
                contentPadding = if (phone) PaddingValues(horizontal = 24.dp, vertical = 10.dp) else PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(if (phone) 14.dp else 10.dp)) {
                itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
                    content(index, item, Modifier.width(cardWidth)
                        .then(if (phone) Modifier.padding(vertical = 4.dp) else Modifier.height(cardHeight).padding(vertical = SeriesEpisodePosterContentInset))
                        .then(if (animateNewItems) Modifier.animateItem(fadeInSpec = tween(180), placementSpec = null, fadeOutSpec = null) else Modifier))
                }
                if (tail != null) item("episode-row-tail") {
                    Box(if (phone) Modifier.width(200.dp).heightIn(min = 200.dp) else Modifier.width(cardWidth).height(cardHeight)) { tail() }
                }
            }
        }
    }
}

internal fun seriesEpisodePosterHeight(available: Dp): Dp = (available - 8.dp).coerceIn(0.dp, 264.dp)
internal val SeriesEpisodePosterContentInset = 6.dp
