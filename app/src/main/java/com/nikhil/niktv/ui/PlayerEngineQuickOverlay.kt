package com.nikhil.niktv.ui

import android.os.Build
import androidx.compose.foundation.focusGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import com.nikhil.niktv.model.PlaybackEngine

internal fun playerPickerOptions(sdk: Int) = PLAYER_ENGINE_OPTIONS.filter {
    it != PlaybackEngine.MPV || mpvSupportedSdk(sdk)
}

internal fun PlaybackEngine.pickerChoice() = if (this == PlaybackEngine.EXOPLAYER) PlaybackEngine.MEDIA3 else this

/** Route automatic dialog focus before the first item can receive or paint focus. */
internal fun Modifier.playerChoiceFocusEntry(initial: FocusRequester): Modifier =
    focusProperties { onEnter = { initial.requestFocus() } }.focusGroup()

/** Choosing is explicit: moving focus or dismissing never changes the playing engine. */
@Composable
internal fun PlayerEngineQuickOverlay(
    selectedEngine: PlaybackEngine,
    onSelect: (PlaybackEngine) -> Unit,
    onDismiss: () -> Unit,
    unavailable: Map<PlaybackEngine, String> = emptyMap()
) {
    val options = remember { playerPickerOptions(Build.VERSION.SDK_INT) }
    val selected = selectedEngine.pickerChoice()
    val requesters = remember(options) { options.map { FocusRequester() } }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val enabledIndices = options.indices.filter { options[it] !in unavailable }.toSet()
    val entryIndex = selectedIndex.takeIf { it in enabledIndices } ?: enabledIndices.firstOrNull()
    val entry = entryIndex?.let { requesters[it] }
    NikMenuSheet(expanded = true, onDismissRequest = onDismiss, title = "Choose player", initialFocus = entry) {
        Text("Current: ${selected.playerChoiceLabel()}", style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFB8C0CE))
        options.forEachIndexed { index, engine -> key(engine) {
            NikDropdownMenuItem(text = { Text(engine.playerChoiceLabel()) }, onClick = { onSelect(engine) },
                modifier = Modifier.focusRequester(requesters[index]), enabled = engine !in unavailable,
                selected = engine == selected)
        } }
        unavailable.forEach { (engine, reason) -> Text("${engine.playerChoiceLabel()}: $reason",
            style = MaterialTheme.typography.bodySmall, color = Color(0xFFB8C0CE)) }
    }
}

internal fun playerEngineUnavailableReasons(media: com.nikhil.niktv.model.PlayingMedia): Map<PlaybackEngine, String> = buildMap {
    if (media.separateAudioUrl != null) {
        put(PlaybackEngine.VLC, "This source uses separate audio and video. Use ExoPlayer.")
        put(PlaybackEngine.MPV, "This source uses separate audio and video. Use ExoPlayer.")
    } else if (!alternateSourceSupportsVlc(media.alternateSource))
        put(PlaybackEngine.VLC, "This source has incompatible stream timing. Choose MPV or ExoPlayer.")
    else if (vlcHeaderOptions(media.streamRequestHeaders) == null)
        put(PlaybackEngine.VLC, "This stream requires headers VLC cannot send. Choose MPV or ExoPlayer.")
}
