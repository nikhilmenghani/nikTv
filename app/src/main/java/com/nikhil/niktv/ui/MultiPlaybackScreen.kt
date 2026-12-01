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
        MultiPlaybackController(context.applicationContext, scope, mode, primary, environment)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val close = remember { FocusRequester() }
    val add = remember { FocusRequester() }
    val tileFocus = remember(controller) { mutableMapOf<Int, FocusRequester>() }
    val pause = remember { FocusRequester() }
    val browse = remember(controller) { MultiPlaybackBrowseState() }
    var picker by remember { mutableStateOf(false) }
    var enlarged by remember { mutableStateOf<Int?>(null) }
    var vodLarge by remember { mutableStateOf(false) }
    var swapped by remember { mutableStateOf(false) }
    val videoViews = remember(controller) { mutableMapOf<Int, PlayerView>() }
    val reported = remember(controller) { longArrayOf(-1L, -1L) }
    fun report() {
        val position = controller.primaryPosition()
        val duration = controller.primaryDuration()
        if (primary.catalogType != CatalogType.LIVE_TV && duration > 0 &&
            (position != reported[0] || duration != reported[1])) {
            reported[0] = position; reported[1] = duration
            onProgress(primary.progressKey, position, duration)
        }
    }
    fun exit() {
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
        controller.close(); onExit(position, play, preview)
    }
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> when (event) {
            Lifecycle.Event.ON_STOP -> { report(); controller.suspendPlayers() }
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
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { controller.checkMemory(); report() }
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
    val selectedFocus = tileFocus.getValue(selected.slot)
    fun returnFromPicker() { add.requestFocus(); picker = false }
    Surface(Modifier.fillMaxSize(), color = Color(0xFF090B10)) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiPlaybackAction("Single player", Icons.AutoMirrored.Filled.ArrowBack, Modifier.focusRequester(close)
                    .focusProperties { down = selectedFocus }, ::exit)
                Text(mode.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                Text("${controller.tiles.size}/${controller.maximum}", color = Color(0xFFB9BDC7), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                MultiPlaybackAction("Add channel", Icons.Default.Add, Modifier.focusRequester(add)
                    .focusProperties { down = selectedFocus }, {
                    controller.admission()?.let { controller.notice = it } ?: run { picker = true }
                })
                if (mode == MultiPlaybackMode.SPLIT) {
                    MultiPlaybackAction(if (vodLarge) "Equal panes" else "Larger movie", Icons.Default.Splitscreen, Modifier.focusProperties { down = selectedFocus }, onClick = { vodLarge = !vodLarge })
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
                                    when { enlarged != null || target == null -> if (direction.second > 0) pause.requestFocus() else add.requestFocus()
                                        target != index -> tileFocus[ordered[target].slot]?.requestFocus()
                                        direction.second > 0 -> pause.requestFocus() }
                                    true
                                } else false
                            }
                        }.then(Modifier.semantics { stateDescription = if (tile.paused) "Paused" else if (tile.hasFrame) "Playing" else "Preparing" })
                            .clickable { controller.select(tile.slot); enlarged = if (enlarged == tile.slot) null else tile.slot },
                            shape = shape, color = Color.Black,
                            border = BorderStroke(2.dp, if (focused) Color.White else if (audible) NikColors.primary else Color(0xFF343943))) {
                            Box(Modifier.fillMaxSize().clip(shape)) {
                                AndroidView(factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.multi_playback_video, null) as PlayerView).apply {
                                    useController = false; isFocusable = false; isFocusableInTouchMode = false
                                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                } }, update = { videoViews[tile.slot] = it; it.player = tile.player }, onRelease = {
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
                    val widths = ordered.map { tile -> if (enlarged != null) width else if (vodLarge && mode == MultiPlaybackMode.SPLIT && columns == 2 && ordered.size == 2)
                        ((width - gap) * if (tile.slot == 0) .66f else .34f).toInt() else cellW }
                    val children = measurables.mapIndexed { index, m -> m.measure(androidx.compose.ui.unit.Constraints.fixed(widths[index], if (enlarged != null) height else cellH)) }
                    layout(width, height) {
                        var x = 0
                        children.forEachIndexed { index, child ->
                            if (enlarged == null || enlarged == ordered[index].slot) child.placeRelative(
                                if (enlarged != null) 0 else if (vodLarge && mode == MultiPlaybackMode.SPLIT && columns == 2) x else (index % columns) * (cellW + gap),
                                if (enlarged != null) 0 else (index / columns) * (cellH + gap))
                            x += widths[index] + gap
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MultiPlaybackAction(if (selected.paused) "Play" else "Pause", if (selected.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    Modifier.focusRequester(pause).focusProperties { up = selectedFocus }, {
                        controller.togglePause(selected.slot)
                        if (selected.slot == 0) onPlaybackIntentChanged(!selected.paused)
                    })
                MultiPlaybackAction("Retry", Icons.Default.Refresh, Modifier.focusProperties { up = selectedFocus }, { controller.retry(selected.slot) })
                if (selected.slot == 0 && primary.catalogType != CatalogType.LIVE_TV) {
                    MultiPlaybackAction("Back 10 seconds", Icons.Default.Replay10, Modifier.focusProperties { up = selectedFocus }, onClick = { selected.player?.let { it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) } })
                    MultiPlaybackAction("Forward 10 seconds", Icons.Default.Forward10, Modifier.focusProperties { up = selectedFocus }, onClick = { selected.player?.let { it.seekTo((it.currentPosition + 10_000).coerceAtMost(it.duration.coerceAtLeast(it.currentPosition))) } })
                }
                MultiPlaybackAction(if (enlarged != null) "Show all" else "Enlarge", Icons.Default.Fullscreen, Modifier.focusProperties { up = selectedFocus }, onClick = {
                    selectedFocus.requestFocus(); enlarged = if (enlarged != null) null else selected.slot
                })
                if (selected.slot != 0) MultiPlaybackAction("Remove channel", Icons.Default.Close, Modifier.focusProperties { up = selectedFocus }, onClick = {
                    tileFocus[0]?.requestFocus(); controller.remove(selected.slot); enlarged = null
                })
            }
        }
    }
    if (picker) MultiPlaybackChannelPicker(environment, browse, usedIds = controller.tiles.filter { it.media.catalogType == CatalogType.LIVE_TV }.map { it.media.media.id }.toSet(),
        onDismiss = ::returnFromPicker, onSelect = { item ->
            returnFromPicker(); controller.add(item)
        })
}

@Composable
internal fun MultiPlaybackAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    com.nikhil.niktv.discovery.DiscoveryAction(label, icon, modifier = modifier, iconOnly = true, onClick = onClick)
}
