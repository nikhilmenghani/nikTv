package com.nikhil.niktv.ui

import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.PlayerView
import com.nikhil.niktv.R
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.PlayingMedia
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Video is rendered inside texture-backed, clipped tiles; focus belongs to Compose controls. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun MultiPlaybackScreen(primary: PlayingMedia, mode: MultiPlaybackMode, environment: MultiPlaybackEnvironment,
    onProgress: (String, Long, Long) -> Unit, onPlaybackIntentChanged: (Boolean) -> Unit = {},
    onPrimaryChanged: (PlayingMedia) -> Unit = {},
    onExit: (Long, Boolean, android.graphics.Bitmap?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(context, view) {
        val bars = context.findActivity()?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    val controller = remember(primary.playbackAttemptId, mode, environment) {
        MultiPlaybackController(context.applicationContext, scope, mode, primary, environment) { old, position, duration ->
            if (old.catalogType != CatalogType.LIVE_TV && duration > 0) {
                environment.reportProgress?.invoke(old, position, duration) ?: onProgress(old.progressKey, position, duration)
            }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val close = remember { FocusRequester() }
    val add = remember { FocusRequester() }
    val tileFocus = remember(controller) { mutableMapOf<Int, FocusRequester>() }
    val pause = remember { FocusRequester() }
    val settings = remember { FocusRequester() }
    val seek = remember { FocusRequester() }
    var paneSettings by remember { mutableStateOf(false) }
    val browse = remember(controller) { MultiPlaybackBrowseState() }
    var picker by remember { mutableStateOf(false) }
    var enlarged by remember { mutableStateOf<Int?>(null) }
    var paneRatio by remember { mutableFloatStateOf(primary.savedCombination?.ratio?.coerceIn(.25f, .75f) ?: .5f) }
    var replacing by remember { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    val change = remember { FocusRequester() }
    val queueClose = remember { FocusRequester() }
    val currentQueueItem = remember { FocusRequester() }
    var swapped by remember { mutableStateOf(primary.savedCombination?.swapped ?: false) }
    val videoViews = remember(controller) { mutableMapOf<Int, PlayerView>() }
    var savedId by remember(controller) { mutableStateOf(primary.savedCombination?.id) }
    val snapshotTime = remember(controller) { longArrayOf(0L) }
    fun persistCombination(force: Boolean = false) {
        val id = savedId ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - snapshotTime[0] < 30_000L) return
        if (controller.tiles.size < 2) return
        snapshotTime[0] = now
        val snapshot = com.nikhil.niktv.model.SavedPlaybackCombination(id, controller.tiles.map { tile ->
            com.nikhil.niktv.model.SavedPlaybackPane(tile.media.media, tile.media.catalogType, tile.media.series,
                if (tile.media.catalogType == CatalogType.LIVE_TV) 0 else tile.player?.currentPosition?.coerceAtLeast(0) ?: tile.position,
                tile.player?.duration?.coerceAtLeast(0) ?: tile.duration)
        }, paneRatio, swapped, controller.tiles.indexOfFirst { it.slot == controller.selected }.coerceAtLeast(0))
        val owner = controller.tiles.first().media
        scope.launch(kotlinx.coroutines.NonCancellable) {
            try { environment.saveCombination(snapshot, owner); if (force) controller.notice = "Saved to My List." }
            catch (_: Exception) { controller.notice = "Could not save this combination. Please try again." }
        }
    }
    val latestPersist by rememberUpdatedState<(Boolean) -> Unit> { persistCombination(it) }
    LaunchedEffect(controller.tiles.map { it.media.media.id }) { latestPersist(true) }
    val reported = remember(controller) { mutableMapOf<Int, Triple<String, Long, Long>>() }
    fun report() {
        reported.keys.retainAll(controller.tiles.map { it.slot }.toSet())
        for (tile in controller.tiles) {
            if (tile.media.catalogType == CatalogType.LIVE_TV) continue
            val position = tile.player?.currentPosition?.coerceAtLeast(0) ?: tile.position
            val duration = tile.player?.duration?.coerceAtLeast(0) ?: tile.duration
            val sample = Triple(tile.media.progressKey, position, duration)
            if (duration > 0 && reported[tile.slot] != sample) {
                environment.reportProgress?.invoke(tile.media, position, duration)
                    ?: onProgress(tile.media.progressKey, position, duration)
                reported[tile.slot] = sample
            }
        }
    }
    fun exit() {
        persistCombination(force = true)
        report()
        val position = controller.primaryPosition()
        val play = !controller.tiles.first().paused
        val texture = videoViews[0]?.videoSurfaceView as? android.view.TextureView
        val preview = if (!play && controller.tiles.first().hasFrame && texture?.isAvailable == true) {
            val scale = minOf(1.0, 1280.0 / maxOf(texture.width, texture.height))
            try { texture.getBitmap((texture.width * scale).toInt().coerceAtLeast(1), (texture.height * scale).toInt().coerceAtLeast(1)) }
            catch (_: OutOfMemoryError) { null }
        } else null
        if (com.nikhil.niktv.BuildConfig.DEBUG) android.util.Log.i("NikTvMultiPlayback", "return play=$play preview=${preview != null} primaryFrame=${controller.tiles.first().hasFrame} texture=${texture?.isAvailable}")
        onPrimaryChanged(controller.tiles.first().media)
        controller.close(); onExit(position, play, preview)
    }
    for (tile in controller.tiles) androidx.compose.runtime.key(tile.slot) {
        TrackDownloadPlayback(tile.media)
    }
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> when (event) {
            Lifecycle.Event.ON_STOP -> { latestPersist(true); report(); controller.suspendPlayers() }
            Lifecycle.Event.ON_START -> controller.resume()
            else -> Unit
        } }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) controller.resume()
        onDispose { report(); lifecycle.removeObserver(observer); controller.close() }
    }
    LaunchedEffect(controller) {
        withFrameNanos { }
        close.requestFocus()
        while (true) {
            delay(5_000)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { controller.checkMemory(); report(); latestPersist(false) }
        }
    }
    BackHandler(!picker) {
        if (enlarged != null) { enlarged = null; tileFocus[controller.selected]?.requestFocus() } else exit()
    }
    val shape = NikDesign.episodeShape
    val slots = controller.tiles.map { it.slot }
    tileFocus.keys.retainAll(slots.toSet())
    slots.forEach { slot ->
        tileFocus[slot] = remember(slot) { tileFocus[slot] ?: FocusRequester() }
    }
    val selected = controller.tiles.firstOrNull { it.slot == controller.selected } ?: controller.tiles.first()
    val seekSeconds = rememberPlayerSwipeControls(rememberPlayerGestureOwner(selected.media)).value.seekSeconds
    val selectedFocus = tileFocus.getValue(selected.slot)
    val canSeek = selected.player?.let { it.isCurrentMediaItemSeekable && it.duration > 0 } == true &&
        (selected.media.catalogType != CatalogType.LIVE_TV || selected.media.allowLiveWindowSeeking)
    val bottomEntry = if (canSeek) seek else pause
    fun returnFromPicker() { if (replacing) change.requestFocus() else if (controller.tiles.size < controller.maximum) add.requestFocus() else close.requestFocus(); picker = false }
    Surface(Modifier.fillMaxSize(), color = Color(0xFF090B10)) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiPlaybackAction("Single player", Icons.AutoMirrored.Filled.ArrowBack, Modifier.focusRequester(close)
                    .focusProperties { down = selectedFocus }, ::exit)
                Text(mode.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                Text("${controller.tiles.size}/${controller.maximum}", color = Color(0xFFB9BDC7), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                if (controller.tiles.size < controller.maximum) MultiPlaybackAction("Add channel", Icons.Default.Add, Modifier.focusRequester(add)
                    .focusProperties { down = selectedFocus }, {
                    controller.admission()?.let { controller.notice = it } ?: run { replacing = false; picker = true }
                })
                if (mode == MultiPlaybackMode.SPLIT) {
                    MultiPlaybackAction(if (paneRatio != .5f) "Equal panes" else "Larger movie", Icons.Default.Splitscreen, Modifier.focusProperties { down = selectedFocus }, onClick = { paneRatio = if (paneRatio == .5f) .65f else .5f })
                    MultiPlaybackAction("Swap sides", Icons.Default.SwapHoriz, Modifier.focusProperties { down = selectedFocus }, onClick = { swapped = !swapped })
                }
            }
            controller.notice?.let { Text(it, color = Color(0xFFFFBE87), style = MaterialTheme.typography.bodySmall, maxLines = 2) }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val ordered = if (mode == MultiPlaybackMode.SPLIT && swapped) controller.tiles.reversed() else controller.tiles.toList()
                val columns = if (mode == MultiPlaybackMode.LIVE_GRID && ordered.size > 2) 2 else if (maxWidth > maxHeight) ordered.size.coerceAtMost(2) else 1
                val rows = (ordered.size + columns - 1) / columns
                // Keep every tile mounted when enlarging one; switching layouts never resolves links.
                androidx.compose.ui.layout.Layout(content = {
                    ordered.forEachIndexed { index, tile -> key(tile.slot) {
                        val requester = tileFocus.getValue(tile.slot)
                        var focused by remember { mutableStateOf(false) }
                        val audible = tile.slot == controller.selected
                        Surface(Modifier.fillMaxSize().focusRequester(requester).focusProperties { canFocus = enlarged == null || enlarged == tile.slot }.onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) controller.select(tile.slot)
                        }.onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else {
                                val direction = when (event.key) {
                                    Key.DirectionLeft -> -1 to 0; Key.DirectionRight -> 1 to 0
                                    Key.DirectionUp -> 0 to -1; Key.DirectionDown -> 0 to 1
                                    else -> null
                                }
                                if (direction != null) {
                                    val target = multiPlaybackMove(index, ordered.size, columns, direction.first, direction.second)
                                    when { enlarged != null || target == null -> if (direction.second > 0) bottomEntry.requestFocus() else if (controller.tiles.size < controller.maximum) add.requestFocus() else close.requestFocus()
                                        target != index -> tileFocus[ordered[target].slot]?.requestFocus()
                                        direction.second > 0 -> bottomEntry.requestFocus() }
                                    true
                                } else false
                            }
                        }.then(Modifier.semantics { stateDescription = if (tile.paused) "Paused" else if (tile.hasFrame) "Playing" else "Preparing" })
                            .clickable { controller.select(tile.slot) },
                            shape = shape, color = Color.Black,
                            border = BorderStroke(2.dp, if (focused) Color.White else if (audible) NikColors.primary else Color(0xFF343943))) {
                            Box(Modifier.fillMaxSize().clip(shape)) {
                                AndroidView(factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.multi_playback_video, null) as PlayerView).apply {
                                    useController = false; isFocusable = false; isFocusableInTouchMode = false
                                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                } }, update = { videoViews[tile.slot] = it; it.player = tile.player; it.resizeMode = tile.resizeMode; it.subtitleView?.applySubtitleAppearance(tile.subtitleAppearance) }, onRelease = {
                                    if (videoViews[tile.slot] === it) videoViews.remove(tile.slot)
                                    it.player = null
                                }, modifier = Modifier.fillMaxSize())
                                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = .65f)).padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (audible) Icon(Icons.Default.VolumeUp, "Audio selected", Modifier.size(16.dp), tint = NikColors.primary)
                                    Text(tile.media.media.title, color = Color.White, style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (tile.paused) Icon(Icons.Default.Pause, "Paused", Modifier.size(16.dp), tint = Color.White)
                                }
                                MultiPlaybackCountdown(tile, Modifier.align(Alignment.BottomEnd).padding(8.dp))
                                if (tile.loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = NikColors.primary)
                                tile.error?.let { Text(it, Modifier.align(Alignment.Center).padding(24.dp), color = Color.White,
                                    style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    } }
                }) { measurables, constraints ->
                    val gap = 8.dp.roundToPx()
                    val width = constraints.maxWidth; val height = constraints.maxHeight
                    val cellW = ((width - gap * (columns - 1)) / columns).coerceAtLeast(1)
                    val cellH = ((height - gap * (rows - 1)) / rows).coerceAtLeast(1)
                    val firstWidth = ((width - gap) * paneRatio).toInt().coerceAtLeast(1)
                    val firstHeight = ((height - gap) * paneRatio).toInt().coerceAtLeast(1)
                    val widths = ordered.mapIndexed { index, _ -> when {
                        enlarged != null -> width
                        columns == 2 -> if (index % 2 == 0) firstWidth else (width - gap - firstWidth).coerceAtLeast(1)
                        else -> cellW
                    } }
                    val heights = ordered.mapIndexed { index, _ -> when {
                        enlarged != null -> height
                        columns == 1 && rows == 2 -> if (index == 0) firstHeight else (height - gap - firstHeight).coerceAtLeast(1)
                        else -> cellH
                    } }
                    val children = measurables.mapIndexed { index, m -> m.measure(androidx.compose.ui.unit.Constraints.fixed(widths[index], heights[index])) }
                    layout(width, height) {
                        children.forEachIndexed { index, child ->
                            if (enlarged == null || enlarged == ordered[index].slot) child.placeRelative(
                                if (enlarged != null || columns == 1 || index % 2 == 0) 0 else firstWidth + gap,
                                if (enlarged != null) 0 else if (columns == 1 && rows == 2 && index == 1) firstHeight + gap else (index / columns) * (cellH + gap))
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
                if (selected.media.catalogType == CatalogType.LIVE_TV && !selected.media.allowLiveWindowSeeking)
                    Text("LIVE", color = Color.White, style = MaterialTheme.typography.labelMedium)
                else MultiPlaybackSeekBar(selected, selectedFocus, pause, seek)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiPlaybackAction(if (selected.paused) "Play" else "Pause", if (selected.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    Modifier.focusRequester(pause).focusProperties { up = if (canSeek) seek else selectedFocus }, {
                        controller.togglePause(selected.slot)
                        if (selected.slot == 0) onPlaybackIntentChanged(!selected.paused)
                    })
                MultiPlaybackAction("Choose media", Icons.Default.VideoLibrary, Modifier.focusRequester(change).focusProperties { up = selectedFocus }, {
                    if (selected.media.catalogType == CatalogType.LIVE_TV) { replacing = true; picker = true }
                    else queueOpen = true
                })
                selected.media.previousEpisode?.let { item -> MultiPlaybackAction("Previous episode", Icons.Default.SkipPrevious,
                    Modifier.focusProperties { up = selectedFocus }, { report(); controller.replace(selected.slot, item) }) }
                selected.media.nextEpisode?.let { item -> MultiPlaybackAction("Next episode", Icons.Default.SkipNext,
                    Modifier.focusProperties { up = selectedFocus }, { report(); controller.replace(selected.slot, item) }) }
                MultiPlaybackAction("Shrink selected pane", Icons.Default.Remove, Modifier.focusProperties { up = selectedFocus }, { paneRatio = (paneRatio - selectedPaneResizeDelta(controller.tiles.map { it.slot }, selected.slot, swapped)).coerceIn(.25f, .75f) })
                MultiPlaybackAction("Grow selected pane", Icons.Default.Add, Modifier.focusProperties { up = selectedFocus }, { paneRatio = (paneRatio + selectedPaneResizeDelta(controller.tiles.map { it.slot }, selected.slot, swapped)).coerceIn(.25f, .75f) })
                if (controller.tiles.size > 1) MultiPlaybackAction("Save combination", Icons.Default.Bookmark,
                    Modifier.focusProperties { up = selectedFocus }, { savedId = savedId ?: java.util.UUID.randomUUID().toString(); persistCombination(force = true) })
                MultiPlaybackAction("Pane settings", Icons.Default.Settings, Modifier.focusRequester(settings).focusProperties { up = selectedFocus }, { paneSettings = true })
                if (selected.media.catalogType == CatalogType.LIVE_TV) MultiPlaybackAction("Go live", Icons.Default.LiveTv,
                    Modifier.focusProperties { up = selectedFocus }, { selected.player?.seekToDefaultPosition() })
                MultiPlaybackAction("Retry", Icons.Default.Refresh, Modifier.focusProperties { up = selectedFocus }, { controller.retry(selected.slot) })
                if (canSeek) {
                    MultiPlaybackAction("Back $seekSeconds seconds", Icons.Default.FastRewind, Modifier.focusProperties { up = selectedFocus }, onClick = { selected.player?.let { it.seekTo((it.currentPosition - seekSeconds * 1000L).coerceAtLeast(0)) } })
                    MultiPlaybackAction("Forward $seekSeconds seconds", Icons.Default.FastForward, Modifier.focusProperties { up = selectedFocus }, onClick = { selected.player?.let { it.seekTo((it.currentPosition + seekSeconds * 1000L).coerceAtMost(it.duration.coerceAtLeast(it.currentPosition))) } })
                }
                MultiPlaybackAction(if (enlarged != null) "Show all" else "Enlarge", Icons.Default.Fullscreen, Modifier.focusProperties { up = selectedFocus }, onClick = {
                    selectedFocus.requestFocus(); enlarged = if (enlarged != null) null else selected.slot
                })
                if (selected.slot != 0) MultiPlaybackAction("Remove channel", Icons.Default.Close, Modifier.focusProperties { up = selectedFocus }, onClick = {
                    pause.requestFocus(); controller.remove(selected.slot); enlarged = null
                })
            }
        }
    }
    if (paneSettings) MultiPlaybackSettings(selected, onMute = { controller.toggleMute(selected.slot) }, onRestart = { controller.restart(selected.slot) }) { settings.requestFocus(); paneSettings = false }
    if (picker) MultiPlaybackChannelPicker(environment, browse, initialItem = selected.media.media.takeIf { replacing }, usedIds = controller.tiles.filter { it.media.catalogType == CatalogType.LIVE_TV && (!replacing || it.slot != selected.slot) }.map { it.media.media.id }.toSet(),
        onDismiss = ::returnFromPicker, onSelect = { item ->
            if (replacing) { returnFromPicker(); controller.replace(selected.slot, item) }
            else {
                if (controller.tiles.size + 1 >= controller.maximum) selectedFocus.requestFocus() else if (controller.tiles.size < controller.maximum) add.requestFocus() else close.requestFocus()
                picker = false; controller.add(item)
            }
        })
    if (queueOpen) NikContentSheet(onDismissRequest = { change.requestFocus(); queueOpen = false }) {
        val currentIndex = selected.media.episodeQueue.indexOfFirst { it.id == selected.media.media.id }
        val queueState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex + 1).coerceAtLeast(0))
        LaunchedEffect(Unit) {
            withFrameNanos { }
            if (currentIndex >= 0) currentQueueItem.requestFocus() else queueClose.requestFocus()
        }
        NikPopupSurface(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(12.dp), state = queueState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { MultiPlaybackAction("Close media list", Icons.Default.Close, Modifier.focusRequester(queueClose), onClick = { change.requestFocus(); queueOpen = false }) }
                items(selected.media.episodeQueue.size) { index ->
                    val item = selected.media.episodeQueue[index]
                    com.nikhil.niktv.discovery.DiscoveryAction(item.title, Icons.Default.PlayArrow, modifier = Modifier.fillMaxWidth().then(if (index == currentIndex) Modifier.focusRequester(currentQueueItem) else Modifier), onClick = { report(); change.requestFocus(); queueOpen = false; controller.replace(selected.slot, item) })
                }
            }
        }
    }
}

@Composable
internal fun MultiPlaybackAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    com.nikhil.niktv.discovery.DiscoveryAction(label, icon, modifier = modifier, iconOnly = true, onClick = onClick)
}

/** Per-pane observation only: rendering a countdown never selects a window or requests focus. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun MultiPlaybackCountdown(tile: MultiPlaybackTile, modifier: Modifier = Modifier) {
    val player = tile.player
    val eligible = tile.media.catalogType == CatalogType.SERIES && tile.media.nextEpisode != null &&
        !tile.loading && tile.error == null
    var countdown by remember(player, tile.media.playbackAttemptId, eligible) { mutableStateOf<Int?>(null) }
    LaunchedEffect(player, tile.media.playbackAttemptId, eligible) {
        if (player == null || !eligible) return@LaunchedEffect
        while (true) {
            countdown = upNextRemainingSeconds(player.currentPosition, player.duration, enabled = true)
            delay(200L)
        }
    }
    countdown?.let { PlayerUpNextCountdown(it, modifier.semantics(mergeDescendants = true) {}) }
}
