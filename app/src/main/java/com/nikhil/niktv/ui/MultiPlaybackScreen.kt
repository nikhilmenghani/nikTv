package com.nikhil.niktv.ui

import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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
    controlsTimeoutSeconds: Int = 3,
    onExitToLibrary: (() -> Unit)? = null,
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
    // Memory recovery can move audio and control ownership back to the primary
    // stream. The full-window picture must always follow that same slot.
    var maximized by remember(controller) { mutableStateOf(false) }
    val enlarged = controller.selected.takeIf { maximized }
    var paneRatio by remember { mutableFloatStateOf(primary.savedCombination?.ratio?.coerceIn(.25f, .75f) ?: .5f) }
    var replacing by remember { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    val change = remember { FocusRequester() }
    val queueClose = remember { FocusRequester() }
    val currentQueueItem = remember { FocusRequester() }
    var swapped by remember { mutableStateOf(primary.savedCombination?.swapped ?: false) }
    val videoViews = remember(controller) { mutableMapOf<Int, PlayerView>() }
    // A bookmark is an explicit snapshot. Playback progress is reported separately.
    val savedId = remember(controller) { primary.savedCombination?.id ?: java.util.UUID.randomUUID().toString() }
    fun saveCombination() {
        if (controller.tiles.size < 2) return
        val snapshot = com.nikhil.niktv.model.SavedPlaybackCombination(savedId, controller.tiles.map { tile ->
            com.nikhil.niktv.model.SavedPlaybackPane(tile.media.media, tile.media.catalogType, tile.media.series,
                if (tile.media.catalogType == CatalogType.LIVE_TV) 0 else tile.player?.currentPosition?.coerceAtLeast(0) ?: tile.position,
                tile.player?.duration?.coerceAtLeast(0) ?: tile.duration)
        }, paneRatio, swapped, controller.tiles.indexOfFirst { it.slot == controller.selected }.coerceAtLeast(0))
        val owner = controller.tiles.first().media
        scope.launch(kotlinx.coroutines.NonCancellable) {
            try { environment.saveCombination(snapshot, owner); controller.notice = "Saved to My List." }
            catch (_: Exception) { controller.notice = "Could not save this combination. Please try again." }
        }
    }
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
        report()
        // A group opened from My List has no underlying single player to resume.
        if (onExitToLibrary != null) {
            controller.close()
            onExitToLibrary()
            return
        }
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
            Lifecycle.Event.ON_STOP -> { report(); controller.suspendPlayers() }
            Lifecycle.Event.ON_START -> controller.resume()
            else -> Unit
        } }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) controller.resume()
        onDispose { report(); lifecycle.removeObserver(observer); controller.close() }
    }
    LaunchedEffect(controller) {
        while (true) {
            delay(5_000)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { controller.checkMemory(); report() }
        }
    }
    val slots = controller.tiles.map { it.slot }
    tileFocus.keys.retainAll(slots.toSet())
    slots.forEach { slot ->
        tileFocus[slot] = remember(slot) { tileFocus[slot] ?: FocusRequester() }
    }
    // The toolbar survives selection changes. Its callbacks must read the active
    // player at the time of the action, including after swapping two panes.
    val selected by remember(controller) {
        derivedStateOf { controller.tiles.firstOrNull { it.slot == controller.selected } ?: controller.tiles.first() }
    }
    // Added live panes initially carry only a catalogue item. Keep the immutable
    // initiating viewer until the portal supplies an explicit playback owner.
    val owner = rememberPlayerGestureOwner(selected.media.takeIf { it.userScope != null } ?: primary)
    val swipes by rememberPlayerSwipeControls(owner)
    val pinch by rememberPinchToZoomEnabled(owner)
    val seekSeconds = swipes.seekSeconds
    val fullscreen = if (enlarged != null || slots.size == 1) {
        remember(selected, selected.media.playbackAttemptId, owner) { MultiPlaybackFullscreen() }
    } else null
    LaunchedEffect(pinch, fullscreen) { if (!pinch) fullscreen?.resetZoom() }
    val savedSize = rememberVideoResizeMode(
        if (mode == MultiPlaybackMode.LIVE_GRID && enlarged == null) VideoResizeMode.FILL else VideoResizeMode.FIT
    )
    val (profiles, savedPicture) = rememberVideoAppearanceProfiles(useSchedule = true)
    val selectedFocus = tileFocus.getValue(selected.slot)
    val canSeek = selected.player?.let { it.isCurrentMediaItemSeekable && it.duration > 0 } == true &&
        (selected.media.catalogType != CatalogType.LIVE_TV || selected.media.allowLiveWindowSeeking)
    val bottomEntry = if (canSeek) seek else pause
    fun returnFromPicker() { if (replacing) change.requestFocus() else if (controller.tiles.size < controller.maximum) add.requestFocus() else close.requestFocus(); picker = false }
    var controlsVisible by remember(controller) { mutableStateOf(true) }
    // Introduce the grid once. Selection, control visibility and player retries
    // must not put the names back over the video.
    val gridOpen = slots.size > 1
    var introducingPanes by remember(controller, gridOpen) { mutableStateOf(gridOpen) }
    LaunchedEffect(controller, gridOpen) {
        if (gridOpen) {
            delay(2_000)
            introducingPanes = false
        }
    }
    // The first label and the header occupy the same space. Complete the fade
    // before mounting the header, without recomposing the grid on each frame.
    val labelAlpha = key(controller, gridOpen) {
        animateFloatAsState(if (introducingPanes) 1f else 0f, tween(200), label = "Pane labels")
    }
    val showingLabels by remember(labelAlpha) { derivedStateOf { labelAlpha.value > 0f } }
    var interaction by remember(controller) { mutableIntStateOf(0) }
    var touching by remember { mutableStateOf(false) }
    val menuOpen = picker || queueOpen || paneSettings || fullscreen?.menuOpen == true
    val previewing = fullscreen?.menuOpen == true
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val accessibility = LocalAccessibilityManager.current
    val actionScroll = rememberScrollState()
    fun togglePause() {
        controller.togglePause(selected.slot)
        if (selected.slot == 0) onPlaybackIntentChanged(!selected.paused)
    }
    fun chooseMedia() {
        controlsVisible = true
        interaction++
        if (selected.media.catalogType == CatalogType.LIVE_TV) { replacing = true; picker = true }
        else queueOpen = true
    }
    fun hideControls() {
        introducingPanes = false
        // Hand focus to the playing pane before removing the button that owns it.
        tileFocus.getValue(selected.slot).requestFocus()
        controlsVisible = false
    }
    fun toggleFullScreen() {
        if (!maximized) {
            maximized = true
            hideControls()
        } else {
            tileFocus.getValue(selected.slot).requestFocus()
            maximized = false
            controller.onGridRestored()
            controlsVisible = true
            interaction++
        }
    }
    BackHandler(!menuOpen) {
        if (enlarged != null) toggleFullScreen() else exit()
    }
    LaunchedEffect(controlsVisible, controlsTimeoutSeconds, interaction, touching, windowFocused,
        menuOpen, selected.slot, selected.paused, selected.hasFrame, selected.error, controller.notice) {
        if (!controlsVisible || controlsTimeoutSeconds == PLAYER_CONTROLS_TIMEOUT_INFINITE ||
            touching || !windowFocused || menuOpen || selected.paused || !selected.hasFrame || selected.error != null
        ) return@LaunchedEffect
        val timeout = controlsTimeoutSeconds.coerceIn(1, 30) * 1_000L
        delay(accessibility?.calculateRecommendedTimeoutMillis(timeout, containsIcons = true,
            containsText = true, containsControls = true) ?: timeout)
        hideControls()
    }
    LaunchedEffect(controller.notice) {
        if (controller.notice == null) return@LaunchedEffect
        delay(4_000)
        controller.notice = null
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)
        .initialFocusEntry(close, enabled = playerUsesDirectionalInput(), fallback = selectedFocus)
        .pointerInput(Unit) {
            // Observe gestures without consuming the slider, scrolling row or video taps.
            try {
                awaitPointerEventScope {
                    while (true) touching = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                }
            } finally { touching = false }
        }
        .onPreviewKeyEvent { event ->
            interaction++
            if (!controlsVisible && event.type == KeyEventType.KeyDown &&
                event.key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)) {
                controlsVisible = true
                true
            } else false
        }) {
        val ordered = if (mode == MultiPlaybackMode.SPLIT && swapped) controller.tiles.reversed() else controller.tiles.toList()
        val stacked = maxHeight > maxWidth
        val panes = remember(constraints, ordered.size, paneRatio) {
            multiPlaybackPanes(constraints.maxWidth, constraints.maxHeight, ordered.size, paneRatio)
        }
        // Video always owns the whole window. Showing controls never changes the
        // player sizes or detaches a decoder, even when one pane is enlarged.
        Layout(modifier = Modifier.fillMaxSize(), content = {
            ordered.forEachIndexed { index, tile -> key(tile.slot) {
                val requester = tileFocus.getValue(tile.slot)
                var focused by remember { mutableStateOf(false) }
                val audible = tile.slot == controller.selected
                val full = fullscreen?.takeIf { audible }
                val remoteFocus = actionFocusVisible(focused)
                val border = when {
                    !controlsVisible -> null
                    remoteFocus -> BorderStroke(2.dp, Color.White)
                    audible && ordered.size > 1 -> BorderStroke(2.dp, NikColors.primary)
                    else -> null
                }
                Surface(Modifier.fillMaxSize().focusRequester(requester)
                    .focusProperties { canFocus = enlarged == null || enlarged == tile.slot }
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused && controller.selected != tile.slot) controller.select(tile.slot)
                    }.onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || !controlsVisible) return@onPreviewKeyEvent false
                        val (dx, dy) = when (event.key) {
                            Key.DirectionLeft -> -1 to 0
                            Key.DirectionRight -> 1 to 0
                            Key.DirectionUp -> 0 to -1
                            Key.DirectionDown -> 0 to 1
                            else -> return@onPreviewKeyEvent false
                        }
                        val target = if (enlarged == null) multiPlaybackMove(panes, index, dx, dy) else null
                        when {
                            // An outward press goes straight to this pane's controls. Moving
                            // through other panes to reach them would change the audio source.
                            target != null -> tileFocus[ordered[target].slot]?.requestFocus()
                            dx != 0 -> pause.requestFocus()
                            dy > 0 -> bottomEntry.requestFocus()
                            enlarged == null && ordered.size < controller.maximum -> add.requestFocus()
                            else -> close.requestFocus()
                        }
                        true
                    }.semantics {
                        stateDescription = if (tile.paused) "Paused" else if (tile.hasFrame) "Playing" else "Preparing"
                    }.clickable(interactionSource = null, indication = null,
                        onClickLabel = when {
                            !audible -> "Select channel"
                            !controlsVisible -> "Show controls"
                            enlarged == null && ordered.size > 1 -> "Enlarge"
                            else -> "Hide controls"
                        }) {
                        when {
                            !audible || !controlsVisible -> {
                                if (!audible) controller.select(tile.slot)
                                controlsVisible = true
                                interaction++
                            }
                            ordered.size > 1 && enlarged == null -> toggleFullScreen()
                            else -> hideControls()
                        }
                    }, color = Color.Black, border = border) {
                    Box(Modifier.fillMaxSize()) {
                        AndroidView(factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.multi_playback_video, null) as PlayerView).apply {
                            useController = false; isFocusable = false; isFocusableInTouchMode = false
                            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        } }, update = {
                            videoViews[tile.slot] = it
                            if (it.player !== tile.player) it.player = tile.player
                            val zoom = full?.takeIf { pinch && !it.previewingSize }
                            val sizing = full?.size(savedSize) ?: tile.gridSize
                            it.applyVideoSizing(sizing, zoom?.scale ?: 1f, zoom?.pan ?: Offset.Zero)
                            it.subtitleView?.applySubtitleAppearance(tile.subtitleAppearance)
                        }, onRelease = {
                            if (videoViews[tile.slot] === it) videoViews.remove(tile.slot)
                            it.player = null
                        }, modifier = Modifier.fillMaxSize())
                        if (full != null) VideoAppearanceOverlay(full.picture(savedPicture))
                        // Keep a stable accessible name even after the visual label fades.
                        Spacer(Modifier.matchParentSize().semantics { contentDescription = tile.media.media.title })
                        if (showingLabels && controlsVisible && !previewing && enlarged == null) {
                            val firstRow = panes[index].top == 0
                            val topRight = firstRow && panes[index].right == this@BoxWithConstraints.constraints.maxWidth
                            val endInset = when {
                                !topRight -> 12.dp
                                mode == MultiPlaybackMode.SPLIT -> 180.dp
                                ordered.size < controller.maximum -> 124.dp
                                else -> 68.dp
                            }
                            val belowButtons = firstRow && (stacked || this@BoxWithConstraints.maxWidth < 600.dp)
                            val insets = WindowInsets.displayCutout.only(if (firstRow)
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal else WindowInsetsSides.Horizontal)
                            Text(tile.media.media.title, color = Color.White, style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.TopStart).clearAndSetSemantics {}
                                    .windowInsetsPadding(insets)
                                    .padding(top = if (belowButtons) 68.dp else if (firstRow) 18.dp else 10.dp,
                                        start = if (index == 0 && !belowButtons) 68.dp else 12.dp,
                                        end = if (belowButtons) 12.dp else endInset)
                                    .graphicsLayer { alpha = labelAlpha.value }
                                    .background(Color.Black.copy(alpha = .76f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                        val atBottom = enlarged != null || panes[index].bottom == this@BoxWithConstraints.constraints.maxHeight
                        MultiPlaybackCountdown(tile, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp,
                            bottom = if (controlsVisible && atBottom) { if (canSeek) 112.dp else 64.dp } else 8.dp))
                        if (tile.loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = NikColors.primary)
                        tile.error?.let { Text(it, Modifier.align(Alignment.Center).padding(24.dp), color = Color.White,
                            style = MaterialTheme.typography.bodySmall) }
                    }
                }
            } }
        }) { measurables, size ->
            val children = measurables.mapIndexed { index, child ->
                val pane = panes[index]
                child.measure(if (enlarged == ordered[index].slot) size else Constraints.fixed(pane.width, pane.height))
            }
            layout(size.maxWidth, size.maxHeight) {
                children.forEachIndexed { index, child ->
                    if (enlarged == null) child.place(panes[index].left, panes[index].top)
                    else if (enlarged == ordered[index].slot) child.place(0, 0)
                }
            }
        }
        if (fullscreen != null && !menuOpen) {
            MultiPlaybackGestures(selected, fullscreen, swipes, pinch, browse,
                otherLiveIds = ordered.filter { it !== selected && it.media.catalogType == CatalogType.LIVE_TV }
                    .map { it.media.media.id }.toSet(),
                canSeek = canSeek, onTap = { if (controlsVisible) hideControls() else controlsVisible = true },
                onPause = ::togglePause, onReveal = { controlsVisible = true }, onList = ::chooseMedia,
                onChange = { item -> report(); controller.replace(selected.slot, item) })
        }
        if (controlsVisible) {
            // Keep the actual return targets mounted, but clear the picture behind
            // the undimmed player overlays while the viewer judges the preview.
            val chrome = if (previewing) Modifier.alpha(0f) else Modifier
            Row(chrome.fillMaxWidth().align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .85f), Color.Transparent)))
                    .displayCutoutPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val backLabel = when {
                    enlarged != null -> "Back to grid"
                    onExitToLibrary != null -> "Back to My List"
                    else -> "Single player"
                }
                MultiPlaybackAction(backLabel,
                    Icons.AutoMirrored.Filled.ArrowBack, Modifier.focusRequester(close)
                        .focusProperties { down = selectedFocus }, { if (enlarged != null) toggleFullScreen() else exit() })
                Box(Modifier.weight(1f)) {
                    if (!showingLabels) MultiPlaybackHeader(selected)
                }
                MultiPlaybackAction("Hide controls", Icons.Default.VisibilityOff, Modifier.focusProperties { down = selectedFocus }, ::hideControls)
                if (enlarged == null && ordered.size < controller.maximum) MultiPlaybackAction("Add channel", Icons.Default.Add, Modifier.focusRequester(add)
                    .focusProperties { down = selectedFocus }, {
                    controller.admission()?.let { controller.notice = it } ?: run { replacing = false; picker = true }
                })
                if (enlarged == null && mode == MultiPlaybackMode.SPLIT && ordered.size > 1) {
                    MultiPlaybackAction(if (paneRatio != .5f) "Equal panes" else "Larger movie", Icons.Default.Splitscreen, Modifier.focusProperties { down = selectedFocus }, onClick = { paneRatio = if (paneRatio == .5f) .65f else .5f })
                    MultiPlaybackAction("Swap sides", Icons.Default.SwapHoriz, Modifier.focusProperties { down = selectedFocus }, onClick = { swapped = !swapped })
                }
            }
            Column(chrome.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .94f))))
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (canSeek) MultiPlaybackSeekBar(selected, selectedFocus, pause, seek, seekSeconds, fullscreen?.offline)
                Row(Modifier.fillMaxWidth().horizontalScroll(actionScroll), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    MultiPlaybackAction(if (selected.paused) "Play" else "Pause", if (selected.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        Modifier.focusRequester(pause).focusProperties { up = if (canSeek) seek else selectedFocus }, ::togglePause)
                    MultiPlaybackAction("Choose media", Icons.Default.VideoLibrary,
                        Modifier.focusRequester(change).focusProperties { up = selectedFocus }, ::chooseMedia)
                    selected.media.previousEpisode?.let { item -> MultiPlaybackAction("Previous episode", Icons.Default.SkipPrevious,
                        Modifier.focusProperties { up = selectedFocus }, { report(); controller.replace(selected.slot, item) }) }
                    selected.media.nextEpisode?.let { item -> MultiPlaybackAction("Next episode", Icons.Default.SkipNext,
                        Modifier.focusProperties { up = selectedFocus }, { report(); controller.replace(selected.slot, item) }) }
                    if (ordered.size > 1) MultiPlaybackAction(if (enlarged != null) "Show all" else "Enlarge",
                        if (enlarged != null) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        Modifier.focusProperties { up = selectedFocus }, ::toggleFullScreen)
                    if (fullscreen == null) {
                        val fill = ordered.any { it.gridSize != VideoResizeMode.FILL }
                        MultiPlaybackAction(if (fill) "Fill all panes" else "Fit all videos",
                            if (fill) Icons.Default.ZoomOutMap else Icons.Default.FitScreen,
                            Modifier.focusProperties { up = selectedFocus }) {
                            controller.sizeGrid(if (fill) VideoResizeMode.FILL else VideoResizeMode.FIT)
                        }
                    } else {
                        val fit = fullscreen.size(savedSize) == VideoResizeMode.FIT
                        MultiPlaybackAction(if (fit) "Zoom to fill" else "Fit video",
                            if (fit) Icons.Default.ZoomOutMap else Icons.Default.FitScreen,
                            Modifier.focusProperties { up = selectedFocus }) {
                            fullscreen.quickFit(if (fit) VideoResizeMode.FILL else VideoResizeMode.FIT)
                        }
                        fullscreen.Actions(selectedFocus, owner, savedSize, savedPicture)
                    }
                    if (controller.tiles.size > 1 && enlarged == null) {
                        val delta = selectedPaneResizeDelta(slots, selected.slot, swapped, stacked)
                        MultiPlaybackAction("Shrink selected pane", Icons.Default.Remove, Modifier.focusProperties { up = selectedFocus },
                            { paneRatio = (paneRatio - delta).coerceIn(.25f, .75f) })
                        MultiPlaybackAction("Grow selected pane", Icons.Default.Add, Modifier.focusProperties { up = selectedFocus },
                            { paneRatio = (paneRatio + delta).coerceIn(.25f, .75f) })
                    }
                    if (controller.tiles.size > 1) MultiPlaybackAction("Save combination", Icons.Default.Bookmark,
                        Modifier.focusProperties { up = selectedFocus }, { saveCombination() })
                    MultiPlaybackAction("Pane settings", Icons.Default.Settings, Modifier.focusRequester(settings).focusProperties { up = selectedFocus }, { paneSettings = true })
                    if (selected.media.catalogType == CatalogType.LIVE_TV) MultiPlaybackAction("Go live", Icons.Default.LiveTv,
                        Modifier.focusProperties { up = selectedFocus }, { selected.player?.seekToDefaultPosition() })
                    MultiPlaybackAction("Retry", Icons.Default.Refresh, Modifier.focusProperties { up = selectedFocus }, { controller.retry(selected.slot) })
                    if (canSeek) {
                        MultiPlaybackAction("Back $seekSeconds seconds", Icons.Default.FastRewind, Modifier.focusProperties { up = selectedFocus }, onClick = { selected.player?.let { it.seekTo((it.currentPosition - seekSeconds * 1000L).coerceAtLeast(0)) } })
                        MultiPlaybackAction("Forward $seekSeconds seconds", Icons.Default.FastForward, Modifier.focusProperties { up = selectedFocus }, onClick = { selected.player?.let { it.seekTo((it.currentPosition + seekSeconds * 1000L).coerceAtMost(it.duration.coerceAtLeast(it.currentPosition))) } })
                    }
                    if (selected.slot != 0) MultiPlaybackAction("Remove channel", Icons.Default.Close, Modifier.focusProperties { up = selectedFocus }, onClick = {
                        pause.requestFocus(); controller.remove(selected.slot); maximized = false
                    })
                }
            }
        }
        controller.notice?.let {
            Text(it, Modifier.align(Alignment.Center).padding(16.dp)
                .background(Color.Black.copy(alpha = .9f), RoundedCornerShape(10.dp)).padding(12.dp),
                color = Color.White, style = MaterialTheme.typography.bodySmall)
        }
    }
    fullscreen?.Overlays(owner, savedSize, profiles, savedPicture)
    if (paneSettings) MultiPlaybackSettings(selected, onMute = { controller.toggleMute(selected.slot) },
        onRestart = { controller.restart(selected.slot) }, showGridSizing = fullscreen == null) {
        settings.requestFocus()
        paneSettings = false
    }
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
                item { SheetTitleRow("Media list", { change.requestFocus(); queueOpen = false },
                    Modifier.focusRequester(queueClose), "Close media list") }
                items(selected.media.episodeQueue.size) { index ->
                    val item = selected.media.episodeQueue[index]
                    com.nikhil.niktv.discovery.DiscoveryAction(item.title, Icons.Default.PlayArrow, modifier = Modifier.fillMaxWidth().then(if (index == currentIndex) Modifier.focusRequester(currentQueueItem) else Modifier), onClick = { report(); change.requestFocus(); queueOpen = false; controller.replace(selected.slot, item) })
                }
            }
        }
    }
}

@Composable
private fun MultiPlaybackHeader(tile: MultiPlaybackTile) {
    Row(Modifier.background(Color.Black.copy(alpha = .76f), RoundedCornerShape(10.dp))
        .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(if (tile.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
            if (tile.muted) "Muted" else "Audio selected", Modifier.size(16.dp), tint = Color.White)
        Text(tile.media.media.title, color = Color.White, style = MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                .clearAndSetSemantics { contentDescription = "Selected: ${tile.media.media.title}" })
        if (tile.paused) Icon(Icons.Default.Pause, "Paused", Modifier.size(16.dp), tint = Color.White)
        else if (tile.media.catalogType == CatalogType.LIVE_TV && tile.error == null) {
            Spacer(Modifier.size(7.dp).background(NikColors.primary, androidx.compose.foundation.shape.CircleShape))
            Text("LIVE", color = Color.White, style = MaterialTheme.typography.labelSmall)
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
