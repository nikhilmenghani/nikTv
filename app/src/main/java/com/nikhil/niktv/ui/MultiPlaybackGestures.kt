package com.nikhil.niktv.ui

import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.data.PlayerSwipeControls
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlayingMedia
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Use only the queue we already have. A gesture must never start a catalogue walk. */
internal fun MultiPlaybackBrowseState.neighbours(media: PlayingMedia, otherLiveIds: Set<String>): Pair<MediaItem?, MediaItem?> {
    if (media.offlinePlayback) return null to null
    val live = media.catalogType == CatalogType.LIVE_TV
    val current = media.media
    val items = if (live && media.episodeQueue.isEmpty()) {
        val category = current.portalCategoryId ?: pages.entries.firstOrNull { page ->
            page.value.items.any { it.id == current.id }
        }?.key?.first
        pages.entries.filter { it.key.first == category }.sortedBy { it.key.second }.flatMap { it.value.items }
    } else media.episodeQueue
    val queue = providerPlayerQueue(items).filterNot { live && it.id in otherLiveIds }
    val index = queue.indexOfFirst { it.id == current.id }
    fun adjacent(explicit: MediaItem?, delta: Int) =
        explicit?.takeUnless { it.id == current.id || live && it.id in otherLiveIds }
            ?: if (index >= 0) queue.getOrNull(index + delta) else null
    return adjacent(media.previousEpisode, -1) to adjacent(media.nextEpisode, 1)
}

/** A single touch target above the video and below the controls. Never installed on a grid. */
@Composable
internal fun BoxScope.MultiPlaybackGestures(
    tile: MultiPlaybackTile, fullscreen: MultiPlaybackFullscreen, controls: PlayerSwipeControls, pinch: Boolean,
    browse: MultiPlaybackBrowseState, otherLiveIds: Set<String>, canSeek: Boolean,
    onTap: () -> Unit, onPause: () -> Unit, onReveal: () -> Unit, onList: () -> Unit, onChange: (MediaItem) -> Unit
) {
    val context = LocalContext.current
    val media = tile.media
    val player = tile.player
    val levels by rememberPlayerLevels(media.playbackAttemptId)
    val feedback = fullscreen.offline
    val tap by rememberUpdatedState(onTap)
    val pause by rememberUpdatedState(onPause)
    val reveal by rememberUpdatedState(onReveal)
    val list by rememberUpdatedState(onList)
    val change by rememberUpdatedState(onChange)
    val neighbours = remember(media, otherLiveIds, browse.pages.size) { browse.neighbours(media, otherLiveIds) }
    val hasList = media.catalogType == CatalogType.LIVE_TV || media.episodeQueue.isNotEmpty()
    Spacer(Modifier.matchParentSize().pointerInput(fullscreen, player, controls, pinch, canSeek, neighbours) {
        coroutineScope {
            var pending: Job? = null
            var lastTap = 0L
            var lastRight = false
            val step = controls.seekSeconds * 1000L
            val timeout = viewConfiguration.doubleTapTimeoutMillis
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val start = down.position
                val width = size.width
                val height = size.height.coerceAtLeast(1)
                val reserved = start.y < 48.dp.toPx()
                val brightness = controls.brightness && start.x <= width * .25f
                val volume = controls.volume && start.x >= width * .75f
                val queue = controls.channels && hasList && mediaListStart(start.x, start.y, width, height)
                val offlineSeek = media.offlinePlayback && canSeek && player != null
                var initialLevel: Float? = null
                var moved = false
                var multiple = false
                var openList = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) {
                            levels.clear()
                            break
                        }
                        event.changes.forEach { it.consume() }
                        val finger = event.changes.first()
                        val delta = finger.position - start
                        multiple = multiple || event.changes.size > 1
                        if (multiple || delta.getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            pending?.cancel()
                        }
                        if (multiple) {
                            feedback.cancel()
                            if (pinch && !reserved && event.changes.count { it.pressed && it.previousPressed } >= 2) {
                                fullscreen.transform(event.calculateZoom(), event.calculatePan(), size)
                            }
                            if (event.changes.none { it.pressed }) break
                            continue
                        }
                        if (reserved) {
                            if (!finger.pressed) break
                            continue
                        }
                        if (moved) {
                            when {
                                pinch && fullscreen.scale > 1f ->
                                    fullscreen.transform(1f, finger.position - finger.previousPosition, size)
                                initialLevel == null && offlineSeek && !openList &&
                                    feedback.drag(player.currentPosition, player.duration, delta.x, delta.y, width, density, step) -> reveal()
                                queue && -delta.y > maxOf(40.dp.toPx(), abs(delta.x)) -> openList = true
                                (brightness || volume) && (initialLevel != null ||
                                    abs(delta.y) > maxOf(24.dp.toPx(), abs(delta.x))) -> {
                                    val initial = initialLevel ?: context.playerLevel(brightness).also { initialLevel = it }
                                    val level = (initial - delta.y / height).coerceIn(0f, 1f)
                                    context.applyPlayerLevel(brightness, level)
                                    levels.show(brightness, level)
                                }
                            }
                        }
                        if (finger.pressed) continue
                        if (feedback.finish { player?.seekTo(it) }) break
                        if (openList && -delta.y > 40.dp.toPx()) list()
                        if (moved) break
                        if (media.offlinePlayback) feedback.ripple(start.x, start.y)
                        val right = start.x >= width / 2f
                        val next = if (right) neighbours.second else neighbours.first
                        val double = pending?.isActive == true && right == lastRight && finger.uptimeMillis - lastTap in 1..timeout
                        pending?.cancel()
                        when {
                            media.offlinePlayback && offlineTapSide(start.x, width) == 0 -> pause()
                            !offlineSeek && next == null -> tap()
                            double && offlineSeek -> {
                                reveal()
                                val target = player.currentPosition + if (right) step else -step
                                player.seekTo(target.coerceIn(0L, player.duration.coerceAtLeast(0)))
                            }
                            double -> next?.let { change(it) }
                            else -> {
                                lastRight = right
                                lastTap = finger.uptimeMillis
                                pending = launch { delay(timeout); tap() }
                            }
                        }
                        break
                    }
                } finally {
                    feedback.cancel()
                }
            }
        }
    })
    feedback.Overlay()
    levels.event?.let { event ->
        PlayerLevelFeedback(event.brightness, event.level, compact = true,
            modifier = Modifier.align(if (event.brightness) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 12.dp))
    }
}
