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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val PLAYBACK_SPEED_PRESETS = listOf(.1f, .25f, .5f, .75f, 1f)
private val playbackSpeedRange = .1f..4f
internal fun normalizedPlaybackSpeed(value: Float): Float = if (value.isFinite()) value.coerceIn(playbackSpeedRange) else 1f
internal fun playbackSpeedLabel(value: Float): String =
    java.math.BigDecimal(normalizedPlaybackSpeed(value).toString()).stripTrailingZeros().toPlainString() + "×"
internal fun sliderPlaybackSpeed(value: Float): Float =
    (normalizedPlaybackSpeed(value) * 100).roundToInt() / 100f
internal fun adjustedPlaybackSpeed(value: Float, direction: Int, fine: Boolean = false): Float =
    sliderPlaybackSpeed(normalizedPlaybackSpeed(value) + direction.coerceIn(-1, 1) * (if (fine) .01f else .1f))

@Composable
internal fun PlaybackSpeedOverlay(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    val configuration = LocalConfiguration.current
    val useCornerPanel = configuration.screenWidthDp.dp > PlayerPanelWidth + PlayerPanelMargin * 2
    val availableWidth = if (useCornerPanel) PlayerPanelWidth else configuration.screenWidthDp.dp
    val columns = if (availableWidth >= 310.dp * configuration.fontScale.coerceAtLeast(1f))
        PLAYBACK_SPEED_PRESETS.size else 3
    val requesters = remember { PLAYBACK_SPEED_PRESETS.map { FocusRequester() } }
    val close = remember { FocusRequester() }
    val decrease = remember { FocusRequester() }
    val increase = remember { FocusRequester() }
    val slider = remember { FocusRequester() }
    val selectedPreset = requesters.getOrNull(PLAYBACK_SPEED_PRESETS.indexOf(speed))
    val entry = remember { selectedPreset ?: slider }
    var sliderFocused by remember { mutableStateOf(false) }
    val controls: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(12.dp).verticalScroll(rememberScrollState())
            .initialFocusEntry(entry), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Playback speed · ${playbackSpeedLabel(speed)}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TileSheetCloseButton(onDismiss, label = "Close", size = 44.dp,
                    modifier = Modifier.focusRequester(close)
                        .focusProperties { down = selectedPreset ?: slider; left = selectedPreset ?: slider; up = FocusRequester.Cancel })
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
                                        0 -> decrease; values.lastIndex -> increase; else -> slider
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
                        .focusProperties { right = slider; up = requesters[((requesters.size - 1) / columns) * columns]; down = close })
                PlayerAdjustmentSlider(value = speed, onValueChange = { onSpeed(sliderPlaybackSpeed(it)) },
                    range = playbackSpeedRange, compact = true, focused = sliderFocused, valueLabel = playbackSpeedLabel(speed),
                    modifier = Modifier.weight(1f).height(44.dp).focusRequester(slider)
                        .onFocusChanged { sliderFocused = it.isFocused }
                        .focusProperties { up = selectedPreset ?: requesters.last(); down = close; left = decrease; right = increase }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                                Key.DirectionLeft -> { onSpeed(adjustedPlaybackSpeed(speed, -1, fine = true)); true }
                                Key.DirectionRight -> { onSpeed(adjustedPlaybackSpeed(speed, 1, fine = true)); true }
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
    // Keep the full-width sheet on phones where the corner panel would just lose space.
    if (useCornerPanel) {
        PlayerPreviewPanel("Playback speed controls", onDismiss) { SheetTheme(controls) }
    } else {
        NikContentSheet(onDismissRequest = onDismiss, sheetMaxWidth = availableWidth, content = controls)
    }
}
