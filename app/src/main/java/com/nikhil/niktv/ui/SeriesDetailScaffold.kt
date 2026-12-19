package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay

/** Allows the shared artwork host to anchor its fade to the actual episode panel. */
internal val LocalSeriesEpisodePanelTop = staticCompositionLocalOf<((Float) -> Unit)?> { null }

/** Fixed hero and toolbar geometry; only the supplied episode viewport scrolls. */
@Composable
internal fun SeriesDetailScaffold(header: @Composable () -> Unit, episodes: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        header()
        Box(Modifier.weight(1f).fillMaxWidth()) { episodes() }
    }
}

@Composable
internal fun SeriesEpisodePagingError(message: String, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, Modifier.weight(1f), color = Color(0xFFD0D3DC), style = MaterialTheme.typography.labelSmall,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        NikTvTextActionButton(onClick = retry) { Text("Retry") }
    }
}

internal fun NikTvState.episodeLoadMessage(seriesId: String): String? {
    val key = (session?.profile ?: savedProfile)?.cacheKey() ?: return null
    val refreshing = "$key|$seriesId" in refreshingEpisodeSeries
    return when {
        items.isEmpty() && (loading || refreshing) -> "Loading episodes…"
        refreshing -> "Checking for new episodes…"
        episodeLoadingMore -> "Loading more episodes…"
        else -> null
    }
}

/** Inline status fits the existing count or metadata line and never takes remote focus. */
@Composable
internal fun EpisodeLoadStatus(message: String, modifier: Modifier = Modifier, lines: Int = 1) {
    Row(modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp).clearAndSetSemantics {}, strokeWidth = 2.dp,
            color = NikColors.primary, trackColor = Color.White.copy(alpha = .22f))
        Text(message, style = MaterialTheme.typography.labelMedium, lineHeight = MaterialTheme.typography.labelSmall.lineHeight, color = Color.White,
            maxLines = lines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Overlay progress never changes the episode viewport's height or owns focus. */
@Composable
internal fun SeriesEpisodeRefreshProgress(visible: Boolean, modifier: Modifier = Modifier) {
    val opacity by animateFloatAsState(if (visible) 1f else 0f, tween(160), label = "episodeRefreshProgress")
    Box(modifier.fillMaxWidth().height(3.dp).graphicsLayer { alpha = opacity }) {
        if (visible || opacity > 0f) LinearProgressIndicator(
            Modifier.fillMaxSize().semantics { contentDescription = "Updating IPTV episodes" },
            color = MaterialTheme.colorScheme.primary, trackColor = Color.White.copy(alpha = .08f))
    }
}

/** The toolbar stays fixed while the episode viewport scrolls inside one surface. */
@Composable
internal fun SeriesEpisodePanel(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    loading: Boolean = false,
    loadingColumns: Int = 2,
    posterRow: Boolean = false,
    toolbar: (@Composable () -> Unit)?,
    refreshing: Boolean = false,
    episodes: @Composable () -> Unit,
) {
    val reportTop = LocalSeriesEpisodePanelTop.current
    val television = LocalContext.current.isTvLikeDevice(LocalConfiguration.current)
    Surface(modifier.then(if (reportTop != null) Modifier.onGloballyPositioned {
        reportTop(it.positionInWindow().y)
    } else Modifier), shape = RoundedCornerShape(14.dp), color = Color.Transparent) {
        Column(Modifier.fillMaxSize()) {
            if (toolbar != null) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) { toolbar() }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(start = 8.dp, end = 8.dp,
                top = if (television) 4.dp else 8.dp, bottom = 8.dp)) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (loading) 0f else 1f }) { episodes() }
                if (loading) Column(Modifier.fillMaxSize().padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(if (posterRow) 1 else 3) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(loadingColumns.coerceIn(1, 6)) {
                                Surface(Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(10.dp),
                                    color = Color(0xBB161B23), border = BorderStroke(1.dp, Color.White.copy(alpha = .08f))) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.Center) {
                                        Surface(Modifier.fillMaxWidth(.7f).height(10.dp), color = Color.White.copy(alpha = .10f), shape = RoundedCornerShape(4.dp)) {}
                                        Spacer(Modifier.height(8.dp))
                                        Surface(Modifier.fillMaxWidth(.45f).height(7.dp), color = Color.White.copy(alpha = .06f), shape = RoundedCornerShape(4.dp)) {}
                                    }
                                }
                            }
                        }
                    }
                }
                SeriesEpisodeRefreshProgress(refreshing, Modifier.align(Alignment.TopCenter))
            }
        }
    }
}

/** IME consumes the first Back; collapse its search field on that same dismissal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeriesSearchKeyboardDismiss(editing: Boolean, close: () -> Unit) {
    val visible = WindowInsets.isImeVisible
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val view = androidx.compose.ui.platform.LocalView.current
    var shown by remember(editing) { mutableStateOf(false) }
    var editingWindowLost by remember(editing) { mutableStateOf(false) }
    val currentClose by rememberUpdatedState(close)
    LaunchedEffect(editing, visible, windowFocused) {
        if (!editing) return@LaunchedEffect
        if (visible) shown = true
        else if (shown || (windowFocused && editingWindowLost)) {
            // The IME can briefly report hidden (even with zero insets) while
            // reopening. A visibility reversal or explicit exit cancels this
            // effect. Back, X and floating keyboard returns stay immediate.
            if (shown) delay(120)
            shown = false
            editingWindowLost = false
            currentClose()
        } else if (!windowFocused && view.onCheckIsTextEditor()) {
            // Fire TV's floating keyboard may never publish IME insets. Its
            // window handoff still identifies dismissal of this active editor.
            editingWindowLost = true
        }
    }
}
