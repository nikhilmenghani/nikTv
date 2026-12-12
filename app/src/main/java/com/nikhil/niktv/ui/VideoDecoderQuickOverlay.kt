package com.nikhil.niktv.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color

/** Opening/moving focus previews no changes. Only OK/touch selection rebuilds the decoder. */
@Composable
internal fun VideoDecoderQuickOverlay(mode: VideoDecoderMode, active: ActiveVideoDecoder?,
    onSelect: (VideoDecoderMode) -> Unit, onDismiss: () -> Unit) {
    val requesters = remember { VideoDecoderMode.entries.map { FocusRequester() } }
    NikMenuSheet(expanded = true, onDismissRequest = onDismiss, title = "Video decoder",
        initialFocus = requesters[mode.ordinal]) {
        Text("Current: ${active?.description ?: "No active video decoder"}",
            style = MaterialTheme.typography.bodySmall, color = Color(0xFFCDD3DD))
        VideoDecoderMode.entries.forEachIndexed { index, choice -> key(choice) {
            NikDropdownMenuItem(text = { Text(choice.label) }, onClick = { onSelect(choice) },
                modifier = Modifier.focusRequester(requesters[index]), selected = mode == choice)
        } }
        Text(mode.explanation, style = MaterialTheme.typography.bodySmall, color = Color(0xFFBFC5CE))
        Text("Applies on this device. Changing mode briefly restarts playback.",
            style = MaterialTheme.typography.labelSmall, color = Color(0xFF979EAA))
    }
}
