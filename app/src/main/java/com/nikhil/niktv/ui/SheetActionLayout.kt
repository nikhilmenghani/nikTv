package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight

internal fun sheetActionColumns(width: Float, fontScale: Float, portraitPhone: Boolean): Int =
    if (portraitPhone) 1 else ((width + 8f) / (224f * fontScale.coerceAtLeast(1f) + 8f)).toInt().coerceIn(1, 3)

/** Use the fewest rows that fit, sharing actions evenly instead of leaving an orphan. */
internal fun sheetActionRowSizes(count: Int, maxColumns: Int): List<Int> {
    if (count <= 0) return emptyList()
    val columns = maxColumns.coerceAtLeast(1)
    val rows = (count - 1) / columns + 1
    return List(rows) { row -> count / rows + if (row < count % rows) 1 else 0 }
}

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
internal fun AdaptiveSheetActions(modifier: Modifier = Modifier, maxColumns: Int = 3, content: @Composable () -> Unit) {
    val config = LocalConfiguration.current
    val television = rememberPlayerTvDevice()
    val density = LocalDensity.current
    val portraitPhone = !television && config.smallestScreenWidthDp < 600 && config.screenWidthDp < config.screenHeightDp
    val policy = androidx.compose.runtime.remember(density, portraitPhone, maxColumns) {
        object : MeasurePolicy {
            val gap = with(density) { 8.dp.roundToPx() }
            fun columns(width: Int) = sheetActionColumns(with(density) { width.toDp().value },
                density.fontScale, portraitPhone).coerceAtMost(maxColumns.coerceAtLeast(1))

            override fun IntrinsicMeasureScope.maxIntrinsicHeight(children: List<IntrinsicMeasurable>, width: Int): Int {
                var height = 0
                var index = 0
                while (index < children.size) {
                    if (children[index].parentData is ActionCellData) {
                        val start = index
                        while (index < children.size && children[index].parentData is ActionCellData) index++
                        val rows = sheetActionRowSizes(index - start, columns(width))
                        val cell = ((width - gap * (rows.first() - 1)) / rows.first()).coerceAtLeast(1)
                        val rowHeight = (start until index).maxOf { children[it].maxIntrinsicHeight(cell) }
                        height += rows.size * (rowHeight + gap)
                    } else {
                        height += children[index++].maxIntrinsicHeight(width) + gap
                    }
                }
                return (height - gap).coerceAtLeast(0)
            }

            override fun MeasureScope.measure(children: List<Measurable>, constraints: Constraints): MeasureResult {
                val width = constraints.maxWidth
                val columns = columns(width)
                val placed = mutableListOf<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>()
                var y = 0
                var index = 0
                while (index < children.size) {
                    if (children[index].parentData is ActionCellData) {
                        val start = index
                        while (index < children.size && children[index].parentData is ActionCellData) index++
                        // A full-width field/divider separates independent action groups.
                        val rowSizes = sheetActionRowSizes(index - start, columns)
                        val actualColumns = rowSizes.first()
                        val cell = ((width - gap * (actualColumns - 1)) / actualColumns).coerceAtLeast(1)
                        val rowHeight = (start until index).maxOf { children[it].maxIntrinsicHeight(cell) }
                        var action = start
                        rowSizes.forEach { rowSize ->
                            val inset = (width - (cell * rowSize + gap * (rowSize - 1))) / 2
                            repeat(rowSize) { column ->
                                val item = children[action++].measure(Constraints.fixed(cell, rowHeight))
                                placed += Triple(item, inset + column * (cell + gap), y)
                            }
                            y += rowHeight + gap
                        }
                    } else {
                        val item = children[index++].measure(constraints.copy(minWidth = width, maxWidth = width, minHeight = 0))
                        placed += Triple(item, 0, y)
                        y += item.height + gap
                    }
                }
                return layout(width, constraints.constrainHeight((y - gap).coerceAtLeast(0))) {
                    placed.forEach { (item, x, top) -> item.placeRelative(x, top) }
                }
            }
        }
    }
    // The presence of this local selects the shared action surface. Cell width
    // comes from measurement, so labels can wrap at the selected column width.
    CompositionLocalProvider(LocalTileActionWidth provides 0.dp) {
        Layout(content = content, modifier = modifier.fillMaxWidth(), measurePolicy = policy)
    }
}
