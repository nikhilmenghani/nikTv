package com.nikhil.niktv.discovery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.nikhil.niktv.ui.*

internal val LocalSeriesExtrasClose = staticCompositionLocalOf<FocusRequester?> { null }
internal val LocalSeriesTrailer = staticCompositionLocalOf<DiscoveryCard?> { null }

/** The episode viewport stays mounted while supplemental browsing owns a native sheet. */
@Composable
internal fun SeriesExtrasSheet(open: Boolean, title: String, origin: FocusRequester,
    close: () -> Unit, enter: (() -> Boolean)? = null, fullWidth: Boolean = false, content: @Composable () -> Unit) {
    val active = LocalWindowInfo.current.isWindowFocused
    val remote = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var returnPending by remember { mutableStateOf(false) }
    var remoteReturn by remember { mutableStateOf(false) }
    LaunchedEffect(open, active) {
        if (open) { returnPending = true; if (remote) remoteReturn = true }
        else if (returnPending && active) {
            if (remote || remoteReturn) runCatching { origin.requestFocus() }
            returnPending = false
            remoteReturn = false
        }
    }
    if (!open) return
    NikContentSheet(close, sheetMaxWidth = if (fullWidth) Dp.Unspecified else tileActionSheetWidth()) {
        val sheetMode = LocalInputModeManager.current.inputMode
        LaunchedEffect(sheetMode) { if (sheetMode == InputMode.Keyboard) remoteReturn = true }
        val closeFocus = remember { FocusRequester() }
        Column(Modifier.fillMaxWidth().heightIn(max =
            (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .85f).dp).padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TileSheetCloseButton(close, Modifier.focusRequester(closeFocus).initialFocusEntry(closeFocus)
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.DirectionDown && enter != null) {
                            if (event.type == KeyEventType.KeyDown) enter()
                            true
                        } else false
                    }, label = "Close $title", size = 48.dp)
            }
            Spacer(Modifier.height(8.dp))
            CompositionLocalProvider(LocalSeriesExtrasClose provides closeFocus) {
                Box(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) { content() }
            }
        }
    }
}
