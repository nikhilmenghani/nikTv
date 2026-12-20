package com.nikhil.niktv.ui

import androidx.compose.runtime.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Shared by IPTV and the Torrent portal's alternate-source player. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlternateEpisodeProgress(vm: NikTvViewModel, transition: AlternateEpisodeTransition) {
    val closeFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = vm::cancelAlternateEpisodeTransition,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.padding(20.dp).widthIn(max = 520.dp).fillMaxWidth().initialFocusEntry(closeFocus),
            shape = RoundedCornerShape(18.dp), color = NikColors.background,
            contentColor = NikColors.onBackground,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Preparing episode ${transition.target.episode ?: 1}", style = MaterialTheme.typography.titleMedium)
                if (transition.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(transition.error ?: transition.message, style = MaterialTheme.typography.bodyMedium)
                transition.error?.let { CopyErrorDiagnostics(it, "Next episode") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NikTvActionButton("Cancel", vm::cancelAlternateEpisodeTransition, modifier = Modifier.width(88.dp).height(42.dp).focusRequester(closeFocus))
                    NikTvActionButton("Choose source", vm::chooseAlternateEpisodeSource, modifier = Modifier.width(130.dp).height(42.dp))
                    if (transition.error != null) NikTvActionButton("Retry", vm::retryAlternateEpisodeTransition, modifier = Modifier.width(80.dp).height(42.dp))
                }
            }
        }
    }
}
