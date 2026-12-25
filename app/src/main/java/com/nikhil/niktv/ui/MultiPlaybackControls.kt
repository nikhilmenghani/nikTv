package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import kotlinx.coroutines.delay

/** These controls operate on one existing player; no resolver, decoder or authentication calls. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun MultiPlaybackSeekBar(tile: MultiPlaybackTile, up: FocusRequester, down: FocusRequester, requester: FocusRequester,
    seekSeconds: Int = 10, feedback: OfflineGestureFeedback? = null) {
    val player = tile.player ?: return
    var position by remember(player) { mutableFloatStateOf(player.currentPosition.toFloat()) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var dragging by remember(player) { mutableStateOf(false) }
    LaunchedEffect(player) { while (true) {
        duration = player.duration.coerceAtLeast(0)
        if (!dragging) position = player.currentPosition.toFloat().coerceAtLeast(0f)
        delay(200)
    } }
    if (duration <= 0 || !player.isCurrentMediaItemSeekable ||
        tile.media.catalogType == com.nikhil.niktv.model.CatalogType.LIVE_TV && !tile.media.allowLiveWindowSeeking) return
    Slider(value = (feedback?.preview?.toFloat() ?: position).coerceIn(0f, duration.toFloat()), valueRange = 0f..duration.toFloat(),
        onValueChange = { dragging = true; position = it }, onValueChangeFinished = {
            player.seekTo(position.toLong()); dragging = false
        }, modifier = Modifier.fillMaxWidth().focusRequester(requester).semantics { contentDescription = "Seek selected pane" }.focusProperties { this.up = up; this.down = down }
            .onPreviewKeyEvent { event ->
                if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) false
                else {
                    if (event.type == KeyEventType.KeyDown) {
                        dragging = true
                        val step = seekSeconds * 1000L
                        position = (position + if (event.key == Key.DirectionRight) step else -step).coerceIn(0f, duration.toFloat())
                    } else if (event.type == KeyEventType.KeyUp) { player.seekTo(position.toLong()); dragging = false }
                    true
                }
            })
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun MultiPlaybackSettings(tile: MultiPlaybackTile, onMute: (() -> Unit)? = null, onRestart: (() -> Unit)? = null,
    showGridSizing: Boolean = true, onDismiss: () -> Unit) {
    val player = tile.player
    val close = remember { FocusRequester() }
    val speed = remember { FocusRequester() }
    val captions = remember { FocusRequester() }
    var speedOpen by remember { mutableStateOf(false) }
    var playbackSpeed by remember(player) { mutableFloatStateOf(player?.playbackParameters?.speed ?: 1f) }
    var captionsOpen by remember { mutableStateOf(false) }
    var tracks by remember(player) { mutableStateOf(player?.currentTracks) }
    LaunchedEffect(player) { while (true) { tracks = player?.currentTracks; delay(500) } }
    NikContentSheet(onDismissRequest = onDismiss) {
        NikPopupSurface(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            LazyColumn(Modifier.padding(12.dp).playerChoiceFocusEntry(close), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { SheetTitleRow(tile.media.media.title, onDismiss, Modifier.focusRequester(close), "Close pane settings") }
                item { com.nikhil.niktv.discovery.DiscoveryAction("Playback speed", Icons.Default.Speed,
                    modifier = Modifier.fillMaxWidth().focusRequester(speed), onClick = { speedOpen = true }) }
                item { com.nikhil.niktv.discovery.DiscoveryAction("Captions", Icons.Default.Subtitles,
                    modifier = Modifier.fillMaxWidth().focusRequester(captions), onClick = { captionsOpen = true }) }
                if (showGridSizing) item { com.nikhil.niktv.discovery.DiscoveryAction("Video fit: ${tile.gridSize.label}",
                    Icons.Default.AspectRatio, modifier = Modifier.fillMaxWidth(), onClick = {
                        tile.gridSize = tile.gridSize.next()
                    }) }
                if (onMute != null) item { com.nikhil.niktv.discovery.DiscoveryAction(if (tile.muted) "Unmute selected pane" else "Mute selected pane",
                    if (tile.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, modifier = Modifier.fillMaxWidth(), onClick = onMute) }
                if (onRestart != null && tile.media.catalogType != com.nikhil.niktv.model.CatalogType.LIVE_TV) item {
                    com.nikhil.niktv.discovery.DiscoveryAction("Restart media", Icons.Default.RestartAlt, modifier = Modifier.fillMaxWidth(), onClick = onRestart)
                }
                item { Text("Audio tracks", color = Color.White, style = MaterialTheme.typography.labelLarge) }
                val audio = tracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_AUDIO }
                if (audio.isEmpty()) item { Text("No selectable audio tracks yet.", color = Color.LightGray) }
                audio.forEach { group -> for (index in 0 until group.length) if (group.isTrackSupported(index)) item {
                    val format = group.getTrackFormat(index)
                    com.nikhil.niktv.discovery.DiscoveryAction(
                        (if (group.isTrackSelected(index)) "Selected: " else "") + (format.label ?: format.language ?: "Audio ${index + 1}"),
                        Icons.Default.Audiotrack, modifier = Modifier.fillMaxWidth(), onClick = {
                            player?.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_AUDIO).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(index))).build()
                        })
                } }
                item { Text("${tile.decoder.ifBlank { "Decoder preparing" }} | ${player?.videoFormat?.width ?: 0} x ${player?.videoFormat?.height ?: 0}",
                    color = Color.LightGray, style = MaterialTheme.typography.bodySmall) }
            }
        }
    if (speedOpen) PlaybackSpeedOverlay(playbackSpeed, { playbackSpeed = it; player?.setPlaybackSpeed(it) }, {
        speed.requestFocus(); speedOpen = false
    })
    if (captionsOpen) {
        val groups = tracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_TEXT }
        val options = groups.flatMapIndexed { groupIndex, group -> (0 until group.length).filter(group::isTrackSupported).map { index ->
            val format = group.getTrackFormat(index)
            SubtitleTrackOption("$groupIndex:$index", format.label ?: format.language ?: "Captions ${index + 1}", group.isTrackSelected(index))
        } }
        SubtitleSelectionDialog(options, 0, { id ->
            player?.let {
                val builder = it.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, id == null)
                if (id != null) {
                    val parts = id.split(':').map(String::toInt)
                    builder.addOverride(TrackSelectionOverride(groups[parts[0]].mediaTrackGroup, listOf(parts[1])))
                }
                it.trackSelectionParameters = builder.build()
            }
        }, {}, { captions.requestFocus(); captionsOpen = false }, delaySupported = false, appearance = tile.subtitleAppearance, onAppearanceChange = { tile.subtitleAppearance = it }, appearanceSupported = true)
    }
    }
}
