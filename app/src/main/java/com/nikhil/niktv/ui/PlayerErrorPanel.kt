package com.nikhil.niktv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal fun playbackErrorSummary(message: String): String = when {
    message.contains("parsing container", true) || message.contains("extractor", true) || message.contains("NoDeclaredBrand", true) ->
        "This player couldn’t read the stream. Retry, or choose another source or player."
    message.contains("did not start", true) || message.contains("timeout", true) ->
        "The stream is taking too long to respond. Retry, or choose another source."
    else -> "The stream could not be played. Retry, or choose another source or player."
}

/** All player engines share a restrained recovery panel; technical output is opt-in. */
@Composable
internal fun PlayerErrorPanel(message: String, retry: FocusRequester, modifier: Modifier = Modifier,
    torrent: Boolean = false, playing: com.nikhil.niktv.model.PlayingMedia? = null,
    engine: String = "Playback", actions: @Composable (copyLogs: () -> Unit) -> Unit) {
    var details by remember { mutableStateOf(false) }
    var returnPending by remember { mutableStateOf(false) }
    var directionalReturn by remember { mutableStateOf(false) }
    val detailOrigin = remember { FocusRequester() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val parentInput = LocalInputModeManager.current
    val parentMode = parentInput.inputMode
    val remote = playerUsesDirectionalInput()
    fun recordDirectionalReturn() {
        directionalReturn = true
        // A native child has its own mode owner. Propagate real D-pad intent
        // before returning so the parent's next key sees keyboard-focusable actions.
        parentInput.requestInputMode(InputMode.Keyboard)
    }
    LaunchedEffect(details, windowFocused, parentMode) {
        if (!details && returnPending && windowFocused) {
            val restore = remote || directionalReturn
            if (restore && parentMode != InputMode.Keyboard) {
                parentInput.requestInputMode(InputMode.Keyboard)
                // Complete once the new mode has actually been composed. No
                // timer or second late request may override the next arrow key.
            } else {
                if (restore) runCatching { detailOrigin.requestFocus() }
                returnPending = false
                directionalReturn = false
            }
        }
    }
    Surface(modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .88f).dp)
        // Opening Details is explicit user navigation: retire Retry entry before
        // the child window can change input mode and re-enter this group.
        .initialFocusEntry(retry, entryHandled = details || returnPending)
        .focusProperties { onExit = { cancelFocusChange() } }.focusGroup()
        .semantics { contentDescription = "Playback recovery" },
        shape = RoundedCornerShape(14.dp), color = Color(0xF21D222D), contentColor = Color.White,
        border = BorderStroke(1.dp, Color(0xFF454D5B))) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.error)
                Text("Playback unavailable", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                NikTvActionButton("Details", { returnPending = true; directionalReturn = remote; details = true },
                    Modifier.width(80.dp).height(44.dp).focusRequester(detailOrigin).focusProperties { down = retry })
            }
            playing?.let { current ->
                val episode = current.media.episodeNumber
                Text(listOfNotNull(current.series?.title ?: current.media.title,
                    current.media.seasonNumber?.let { "Season $it" }, episode?.let { "Episode $it" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFFC6CCD6),
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Text(if (torrent && (message.contains("timeout", true) || message.contains("timed out", true)))
                "Still waiting for video pieces. Retry uses the saved pieces for this torrent."
                else playbackErrorSummary(message), style = MaterialTheme.typography.bodySmall, color = Color(0xFFC6CCD6))
            HorizontalDivider(color = Color(0xFF343945))
            actions(diagnosticCopyAction(message, engine, playing))
        }
    }
    if (details) NikContentSheet(onDismissRequest = { details = false }, sheetMaxWidth = 560.dp) {
        // Native sheets have a separate input-mode owner. Preserve the first
        // remote key here even when the parent was originally opened by touch.
        val childDirectional = playerUsesDirectionalInput()
        LaunchedEffect(childDirectional) { if (childDirectional) recordDirectionalReturn() }
        val close = remember { FocusRequester() }
        val body = remember { FocusRequester() }
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        val step = with(LocalDensity.current) { 120.dp.toPx() }
        Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .8f).dp)
            .onPreviewKeyEvent { event ->
                // Capture the first key synchronously; Back may dismiss the native
                // window before the input-mode observer gets a recomposition.
                if (event.type == KeyEventType.KeyDown && event.key in listOf(Key.DirectionUp, Key.DirectionDown,
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.NumPadEnter))
                    recordDirectionalReturn()
                false
            }.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Playback details", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TileSheetCloseButton({ details = false }, Modifier.focusRequester(close).initialFocusEntry(close)
                    .focusProperties { down = body }, label = "Close playback details", size = 44.dp)
            }
            HorizontalDivider(color = Color(0xFF343945))
            Text(message, Modifier.fillMaxWidth().weight(1f, fill = false).focusRequester(body)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                        Key.DirectionUp -> { if (scroll.canScrollBackward) scope.launch { scroll.scrollBy(-step) } else close.requestFocus(); true }
                        Key.DirectionDown -> { if (scroll.canScrollForward) scope.launch { scroll.scrollBy(step) } else close.requestFocus(); true }
                        else -> false
                    }
                }.focusable().verticalScroll(scroll).padding(4.dp).semantics { contentDescription = "Playback error details" },
                style = MaterialTheme.typography.bodySmall, color = Color(0xFFC6CCD6))
        }
    }
}
