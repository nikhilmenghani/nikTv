package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

internal val PLAYBACK_SPEED_PRESETS = listOf(.1f, .25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f)
internal fun normalizedPlaybackSpeed(value: Float): Float = if (value.isFinite()) value.coerceIn(.1f, 4f) else 1f
internal fun playbackSpeedLabel(value: Float): String =
    java.math.BigDecimal(normalizedPlaybackSpeed(value).toString()).stripTrailingZeros().toPlainString() + "×"
internal fun adjustedPlaybackSpeed(value: Float, direction: Int): Float =
    normalizedPlaybackSpeed(((normalizedPlaybackSpeed(value) * 100).roundToInt() + direction.coerceIn(-1, 1) * 10) / 100f)

@Composable
internal fun PlaybackSpeedOverlay(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    val configuration = LocalConfiguration.current
    val columns = if ((configuration.screenWidthDp >= 600 || configuration.screenWidthDp > configuration.screenHeightDp) && configuration.fontScale <= 1.2f) 6 else 4
    val requesters = remember { PLAYBACK_SPEED_PRESETS.map { FocusRequester() } }
    val close = remember { FocusRequester() }
    val decrease = remember { FocusRequester() }
    val increase = remember { FocusRequester() }
    val slider = remember { FocusRequester() }
    val active = PLAYBACK_SPEED_PRESETS.indexOf(speed).takeIf { it >= 0 } ?: 4
    val entryIndex = remember { active }
    var sliderFocused by remember { mutableStateOf(false) }
    NikContentSheet(onDismissRequest = onDismiss, sheetMaxWidth = 460.dp) {
        Column(Modifier.fillMaxWidth().padding(12.dp).verticalScroll(rememberScrollState())
            .initialFocusEntry(requesters[entryIndex]), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Playback speed · ${playbackSpeedLabel(speed)}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                NikTvActionButton("Close", onDismiss, icon = Icons.Default.Close,
                    modifier = Modifier.width(82.dp).height(44.dp).focusRequester(close)
                        .focusProperties { down = requesters[active]; left = requesters[active]; up = close })
            }
            PLAYBACK_SPEED_PRESETS.chunked(columns).forEachIndexed { row, values ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    values.forEachIndexed { column, value ->
                        val index = row * columns + column
                        PlayerVisualChoiceButton(playbackSpeedLabel(value), speed == value, compact = true, onClick = { onSpeed(value) },
                            modifier = Modifier.weight(1f).height(44.dp).focusRequester(requesters[index])
                                .semantics { selected = speed == value }
                                .focusProperties {
                                    left = requesters.getOrNull(index - 1) ?: close
                                    right = requesters.getOrNull(index + 1) ?: close
                                    up = requesters.getOrNull(index - columns) ?: close
                                    down = requesters.getOrNull(index + columns) ?: when (column) {
                                        0 -> decrease; columns - 1 -> increase; else -> slider
                                    }
                                })
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = .12f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NikTvActionButton("−", { onSpeed(adjustedPlaybackSpeed(speed, -1)) },
                    modifier = Modifier.size(44.dp).focusRequester(decrease)
                        .semantics { contentDescription = "Decrease speed" }
                        .focusProperties { right = slider; up = requesters[PLAYBACK_SPEED_PRESETS.size - columns]; down = close })
                PlayerAdjustmentSlider(value = speed, onValueChange = { onSpeed((it * 10).roundToInt() / 10f) },
                    range = .1f..4f, compact = true, focused = sliderFocused, valueLabel = playbackSpeedLabel(speed),
                    modifier = Modifier.weight(1f).height(44.dp).focusRequester(slider)
                        .onFocusChanged { sliderFocused = it.isFocused }
                        .focusProperties { up = requesters[active]; down = close; left = decrease; right = increase }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                                Key.DirectionLeft -> { onSpeed(adjustedPlaybackSpeed(speed, -1)); true }
                                Key.DirectionRight -> { onSpeed(adjustedPlaybackSpeed(speed, 1)); true }
                                else -> false
                            }
                        }
                        .semantics { contentDescription = "Playback speed adjustment" }
                        .focusable())
                NikTvActionButton("+", { onSpeed(adjustedPlaybackSpeed(speed, 1)) },
                    modifier = Modifier.size(44.dp).focusRequester(increase)
                        .semantics { contentDescription = "Increase speed" }
                        .focusProperties { left = slider; up = requesters.last(); down = close })
            }
        }
    }
}
