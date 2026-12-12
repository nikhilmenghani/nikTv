package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

internal data class PlayerAudioTrackOption(val id: String, val label: String, val selected: Boolean)

@Composable
internal fun PlayerAudioTrackDialog(
    tracks: List<PlayerAudioTrackOption>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val requesters = remember(tracks.map { it.id }) { tracks.map { FocusRequester() } }
    val entry = requesters.getOrNull(tracks.indexOfFirst { it.selected }.coerceAtLeast(0))
    NikMenuSheet(expanded = true, onDismissRequest = onDismiss, title = "Audio language", initialFocus = entry) {
        tracks.forEachIndexed { index, track -> key(track.id) {
            NikDropdownMenuItem(
                text = { Text(track.label) },
                onClick = { onSelect(track.id) },
                modifier = Modifier.focusRequester(requesters[index]),
                trailingIcon = if (track.selected) ({ Icon(Icons.Default.Check, "Selected") }) else null,
                selected = track.selected)
        } }
    }
}
