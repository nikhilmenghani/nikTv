package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// VLC accepts signed microseconds. Keep only the representation limit, not a UX cap.
internal fun subtitleOffset(value: Long) = value.coerceIn(Long.MIN_VALUE / 1000L, Long.MAX_VALUE / 1000L)

internal fun subtitleHoldStep(heldMs: Long): Long = when {
    heldMs < 1_500 -> 250L
    heldMs < 3_000 -> 1_000L
    heldMs < 6_000 -> 2_500L
    else -> 10_000L
}

internal fun subtitleOffsetLabel(value: Long): String =
    if (value == 0L) "0 ms" else if (value in -9999L..9999L) "%+d ms".format(value)
    else String.format(Locale.ROOT, "%+.3f s", value / 1000.0)

internal fun matchedSubtitleOffset(voiceMs: Long, displayedMs: Long, previousDelay: Long): Long =
    subtitleOffset(voiceMs - displayedMs + previousDelay)

@Composable
internal fun SubtitleSyncOverlay(delay: Long, clock: () -> Long, file: File?, change: (Long) -> Unit, close: () -> Unit) {
    val entry = remember { FocusRequester() }
    var voice by remember { mutableStateOf<Long?>(null) }
    var caption by remember { mutableStateOf<Long?>(null) }
    val cues by produceState(emptyList<DownloadedSubtitleCue>(), file) {
        if (file != null) value = withContext(Dispatchers.IO) { readDownloadedSubtitle(file).sortedBy { it.startMs } }
    }
    var index by remember(file) { mutableIntStateOf(0) }
    val cue = cues.getOrNull(index)
    fun apply(value: Long) {
        voice = null
        caption = null
        change(subtitleOffset(value))
    }
    fun mark(speech: Boolean) {
        val now = clock().coerceAtLeast(0)
        if (speech) voice = now else caption = now
        val heard = voice ?: return
        val seen = caption ?: return
        apply(matchedSubtitleOffset(heard, seen, delay))
    }
    val instruction = when {
        voice != null -> if (cue == null) "Mark the matching caption when it appears." else "Mark the matching caption or match a line below."
        caption != null -> "Mark voice when you hear the matching words."
        else -> "Mark the same words as you hear and see them, in either order."
    }
    PlayerPreviewOverlay("Subtitle sync   " + subtitleOffsetLabel(delay), instruction, close,
        modifier = Modifier.initialFocusEntry(entry), alignTop = true, actions = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvActionButton("Reset", { apply(0L) }, Modifier.weight(1f).height(44.dp))
                NikTvActionButton("Done", close, Modifier.weight(1f).height(44.dp), primary = true)
            }
        }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NikTvActionButton("Mark voice", { mark(true) }, Modifier.weight(1f).height(44.dp).focusRequester(entry), primary = voice != null)
                NikTvActionButton("Mark caption", { mark(false) }, Modifier.weight(1f).height(44.dp), primary = caption != null)
            }
            if (cue != null) {
                Text(cue.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NikTvActionButton("Prev", { index = if (index == 0) cues.lastIndex else index - 1 }, Modifier.weight(1f).height(44.dp), enabled = cues.size > 1)
                    NikTvActionButton("Match line", { apply((voice ?: clock()) - cue.startMs) },
                        Modifier.weight(1.6f).height(44.dp))
                    NikTvActionButton("Next", { index = (index + 1) % cues.size }, Modifier.weight(1f).height(44.dp), enabled = cues.size > 1)
                }
            }
        }
    }
}
