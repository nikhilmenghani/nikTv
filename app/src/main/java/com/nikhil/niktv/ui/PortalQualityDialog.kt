package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.model.PlayingMedia

data class PortalQualityPickerState(val playing: PlayingMedia, val positionMillis: Long,
    val loading: Boolean = false, val error: String? = null,
    val id: String = java.util.UUID.randomUUID().toString())

@Composable
internal fun PortalQualityDialog(state: PortalQualityPickerState, close: () -> Unit, choose: (String?) -> Unit) {
    val quality = state.playing.portalQuality ?: return
    val entry = remember { FocusRequester() }
    val current = quality.variants.firstOrNull { it.id == quality.selectedId }
    NikMenuSheet(expanded = true, onDismissRequest = close, title = "Source and quality", initialFocus = entry) {
        current?.let { Text("Playing ${it.label}", style = MaterialTheme.typography.bodyMedium) }
        val best = quality.preferredHeight == 0
        NikDropdownMenuItem(text = { Text("Best available") }, onClick = { choose(null) },
            modifier = if (best || current == null) Modifier.focusRequester(entry) else Modifier,
            selected = best)
        quality.variants.forEach { variant -> key(variant.id) {
            val active = !best && variant.id == quality.selectedId
            NikDropdownMenuItem(text = { Text(variant.label) }, onClick = { choose(variant.id) },
                modifier = if (active) Modifier.focusRequester(entry) else Modifier, selected = active)
        } }
        Box(Modifier.fillMaxWidth().heightIn(min = 24.dp)) {
            if (state.loading) Text("Switching quality…", style = MaterialTheme.typography.bodySmall)
            else state.error?.let { androidx.compose.foundation.layout.Column {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                CopyErrorDiagnostics(it, "Portal")
            } }
        }
    }
}
