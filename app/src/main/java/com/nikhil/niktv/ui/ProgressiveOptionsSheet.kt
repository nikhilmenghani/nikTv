package com.nikhil.niktv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** Measure candidate widths before laying out the live controls. The same focus
 * nodes survive sizing, larger fonts and changing option counts. */
@Composable
internal fun ProgressiveOptionsSheet(
    close: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = actionOptionsSheetWidth(),
    properties: DialogProperties = DialogProperties(),
    bodyFocus: FocusRequester? = null,
    bodyHeightAtWidth: ((Int) -> Int)? = null,
    preferFullWidth: Boolean = false,
    maxHeightFraction: Float = .75f,
    header: @Composable () -> Unit,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val configuration = LocalConfiguration.current
    val television = rememberPlayerTvDevice()
    val portraitPhone = !television && configuration.smallestScreenWidthDp < 600 &&
        configuration.screenWidthDp < configuration.screenHeightDp
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val paintedWidth = remember { mutableIntStateOf(0) }
    val dismiss by rememberUpdatedState(close)
    TileOptionsSheet(close, maxHeightFraction = maxHeightFraction, sheetMaxWidth = maxWidth,
        properties = properties,
        scrollContent = false, containerColor = Color.Transparent, contentPadding = PaddingValues(0.dp),
        modifier = Modifier.pointerInput(properties.dismissOnClickOutside) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val inset = (size.width - paintedWidth.intValue) / 2f
                if (properties.dismissOnClickOutside && paintedWidth.intValue > 0 &&
                    (down.position.x < inset || down.position.x > size.width - inset)) {
                    down.consume()
                    if (waitForUpOrCancellation() != null) dismiss()
                }
            }
        }) {
        val actionScope = this
        CompositionLocalProvider(LocalNikBottomSheet provides true) {
            Layout(modifier = modifier.align(Alignment.CenterHorizontally)
                .onSizeChanged { paintedWidth.intValue = it.width }
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Color(0xF51D222D)), content = {
                if (bodyHeightAtWidth == null) {
                    AdaptiveSheetActions((bodyFocus?.let { Modifier.focusRequester(it).focusGroup() } ?: Modifier)
                        .verticalScroll(rememberScrollState())) { content(actionScope) }
                } else {
                    Box(bodyFocus?.let { Modifier.focusRequester(it).focusGroup() } ?: Modifier) { content(actionScope) }
                }
                // Default entry sees the options before Close, independently
                // of the header's visual position above them.
                Box(Modifier.fillMaxWidth()) { header() }
                Box(Modifier.fillMaxWidth()) { footer?.invoke() }
            }) { children, constraints ->
                val padding = 16.dp.roundToPx()
                val gap = 10.dp.roundToPx()
                val limit = constraints.maxWidth
                val maxHeight = constraints.maxHeight
                val candidates = if (portraitPhone || preferFullWidth) listOf(limit) else (1..3).map { columns ->
                    val width = if (columns == 1) (360.dp * fontScale).roundToPx()
                        else (280.dp * fontScale * columns + 8.dp * (columns - 1)).roundToPx() + padding * 2
                    width.coerceAtMost(limit)
                }.distinct()
                // Include the header, safe-space padding and wrapped labels in
                // the height decision. At the widest layout only the body scrolls.
                val width = candidates.firstOrNull { candidate ->
                    val bodyWidth = (candidate - padding * 2).coerceAtLeast(1)
                    val controlsFit = bodyWidth >= maxOf(children[1].minIntrinsicWidth(maxHeight), children[2].minIntrinsicWidth(maxHeight))
                    controlsFit && children[1].maxIntrinsicHeight(bodyWidth).toLong() + children[2].maxIntrinsicHeight(bodyWidth) +
                        (bodyHeightAtWidth?.invoke(bodyWidth) ?: children[0].maxIntrinsicHeight(bodyWidth)) +
                        padding * 2 + gap * (if (footer == null) 1 else 2) <= maxHeight
                } ?: candidates.last()
                val innerWidth = (width - padding * 2).coerceAtLeast(1)
                val heading = children[1].measure(Constraints.fixedWidth(innerWidth).copy(
                    maxHeight = (maxHeight - padding * 2).coerceAtLeast(0)))
                val bottom = children[2].measure(Constraints.fixedWidth(innerWidth).copy(
                    maxHeight = (maxHeight - padding * 2 - heading.height).coerceAtLeast(0)))
                val spacing = gap * (if (footer == null) 1 else 2)
                val body = children[0].measure(Constraints.fixedWidth(innerWidth).copy(
                    maxHeight = (maxHeight - heading.height - bottom.height - padding * 2 - spacing).coerceAtLeast(0)))
                val height = (heading.height + body.height + bottom.height + padding * 2 + spacing).coerceAtMost(maxHeight)
                layout(width, height) {
                    heading.placeRelative(padding, padding)
                    body.placeRelative(padding, padding + heading.height + gap)
                    bottom.placeRelative(padding, height - padding - bottom.height)
                }
            }
        }
    }
}
