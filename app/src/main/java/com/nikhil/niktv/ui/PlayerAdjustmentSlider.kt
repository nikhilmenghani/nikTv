package com.nikhil.niktv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** One slim painted track for playback and player adjustments; focus never resizes it. */
@Composable
internal fun PlayerProgressTrack(fraction: Float, compact: Boolean = false, bufferedFraction: Float? = null,
    modifier: Modifier = Modifier, overlay: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.fillMaxWidth().height(if (compact) 4.dp else 5.dp)
        .clip(RoundedCornerShape(999.dp)).background(Color.White.copy(alpha = .24f))) {
        bufferedFraction?.let { Box(Modifier.fillMaxHeight().fillMaxWidth(it.coerceIn(0f, 1f))
            .background(Color.White.copy(alpha = .35f))) }
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(MaterialTheme.colorScheme.primary))
        overlay()
    }
}

/** Touch slider inside an owner's existing remote focus/arrow-key graph. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerAdjustmentSlider(value: Float, onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>, valueLabel: String, compact: Boolean = false,
    focused: Boolean = false, modifier: Modifier = Modifier, testLabel: String? = null) {
    val primary = MaterialTheme.colorScheme.primary
    val directional = playerUsesDirectionalInput()
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val showFocus = focused && directional && windowFocused
    val shape = RoundedCornerShape(6.dp)
    // Scale with the configured text size once, never with focus or the label.
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    val thumbWidth = (48 * fontScale).dp
    val thumbHeight = (24 * fontScale).dp
    val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Slider(value = value, onValueChange = onValueChange, valueRange = range,
        modifier = modifier.height(maxOf(40.dp, thumbHeight + 4.dp)).focusProperties { canFocus = false },
        thumb = {
            Box(Modifier.width(thumbWidth).height(thumbHeight)
                .then(testLabel?.let { Modifier.testTag("$it adjustment value") } ?: Modifier)
                .clip(shape).background(primary)
                .border(2.dp, if (showFocus) Color.White else Color.Transparent, shape), contentAlignment = Alignment.Center) {
                Text(valueLabel, color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
            }
        },
        track = { PlayerProgressTrack(fraction, compact,
            modifier = testLabel?.let { Modifier.testTag("$it adjustment track") } ?: Modifier) },
        colors = SliderDefaults.colors(thumbColor = primary, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
}
