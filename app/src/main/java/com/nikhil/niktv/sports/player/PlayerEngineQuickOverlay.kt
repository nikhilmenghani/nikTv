package com.nikhil.niktv.sports.player

import com.nikhil.niktv.ui.*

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

internal val PROTECTED_PLAYER_ENGINES = setOf(PlaybackEngine.AUTO, PlaybackEngine.MEDIA3, PlaybackEngine.FLOW)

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
    allowedEngines: Set<PlaybackEngine>? = null
) {
    val options = remember(allowedEngines) { playerPickerOptions(Build.VERSION.SDK_INT).filter {
        allowedEngines == null || it in allowedEngines
    } }
    val selected = selectedEngine.pickerChoice()
    val requesters = remember(options) { options.map { FocusRequester() } }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    NikMenuSheet(expanded = true, onDismissRequest = onDismiss, title = "Choose player",
        initialFocus = requesters.getOrNull(selectedIndex)) {
        Text("Current: ${selected.playerChoiceLabel()}", style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFB8C0CE))
        if (allowedEngines != null) Text("Protected stream · compatible players", style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = .7f))
        options.forEachIndexed { index, engine -> key(engine) {
            NikDropdownMenuItem(text = { Text(engine.playerChoiceLabel()) }, onClick = { onSelect(engine) },
                modifier = Modifier.focusRequester(requesters[index]), selected = engine == selected)
        } }
    }
}
