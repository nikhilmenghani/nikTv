package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun sheetActionColumns(width: Float, fontScale: Float, portraitPhone: Boolean): Int =
    if (portraitPhone) 1 else ((width + 8f) / (224f * fontScale.coerceAtLeast(1f) + 8f)).toInt().coerceIn(1, 3)

@Composable
internal fun actionOptionsSheetWidth(): Dp =
    (LocalConfiguration.current.screenWidthDp * .94f).dp.coerceAtMost(960.dp)

private data class ActionCellData(val original: Any?)
private object ActionCell : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = ActionCellData(parentData)
}

internal fun Modifier.sheetActionCell(): Modifier = then(ActionCell)

/** Action buttons form a grid; fields, explanatory text and editor rows retain the full width. */
@Composable
internal fun AdaptiveSheetActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val config = LocalConfiguration.current
    val television = rememberPlayerTvDevice()
    val density = LocalDensity.current
    val portraitPhone = !television && config.smallestScreenWidthDp < 600 && config.screenWidthDp < config.screenHeightDp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = sheetActionColumns(maxWidth.value, density.fontScale, portraitPhone)
        val gap = with(density) { 8.dp.roundToPx() }
        val cellWidth = with(density) { ((maxWidth.roundToPx() - gap * (columns - 1)) / columns).toDp() }
        CompositionLocalProvider(LocalTileActionWidth provides cellWidth) {
            Layout(content = content) { children, constraints ->
                val width = constraints.maxWidth
                val actualColumns = columns.coerceAtMost(children.count { it.parentData is ActionCellData }.coerceAtLeast(1))
                val cell = ((width - gap * (actualColumns - 1)) / actualColumns).coerceAtLeast(1)
                val placed = mutableListOf<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>()
                var y = 0
                var column = 0
                var rowHeight = 0
                fun finishRow() {
                    if (column > 0) { y += rowHeight + gap; column = 0; rowHeight = 0 }
                }
                children.forEach { child ->
                    if (child.parentData is ActionCellData) {
                        val item = child.measure(constraints.copy(minWidth = cell, maxWidth = cell, minHeight = 0))
                        placed += Triple(item, column * (cell + gap), y)
                        rowHeight = maxOf(rowHeight, item.height)
                        column++
                        if (column == actualColumns) finishRow()
                    } else {
                        finishRow()
                        val item = child.measure(constraints.copy(minWidth = width, maxWidth = width, minHeight = 0))
                        placed += Triple(item, 0, y)
                        y += item.height + gap
                    }
                }
                finishRow()
                layout(width, (y - gap).coerceAtLeast(0)) {
                    placed.forEach { (item, x, top) -> item.placeRelative(x, top) }
                }
            }
        }
    }
}
