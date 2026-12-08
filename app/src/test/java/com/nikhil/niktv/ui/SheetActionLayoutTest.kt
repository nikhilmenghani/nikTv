package com.nikhil.niktv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetActionLayoutTest {
    @Test fun columnsRespectWindowWidthAndReadableLabels() {
        assertEquals(1, sheetActionColumns(1000f, 1f, true))
        assertEquals(1, sheetActionColumns(420f, 1f, false))
        assertEquals(2, sheetActionColumns(570f, 1f, false))
        assertEquals(3, sheetActionColumns(900f, 1f, false))
        assertEquals(2, sheetActionColumns(900f, 1.5f, false))
    }

    @Test fun wideOptionsShareRowsWithoutAnOrphan() {
        assertEquals(emptyList<Int>(), sheetActionRowSizes(0, 3))
        assertEquals(listOf(1), sheetActionRowSizes(1, 3))
        assertEquals(listOf(2), sheetActionRowSizes(2, 3))
        assertEquals(listOf(3), sheetActionRowSizes(3, 3))
        assertEquals(listOf(2, 2), sheetActionRowSizes(4, 3))
        assertEquals(listOf(3, 2), sheetActionRowSizes(5, 3))
        assertEquals(listOf(3, 3), sheetActionRowSizes(6, 3))
        assertEquals(listOf(3, 2, 2), sheetActionRowSizes(7, 3))
        assertEquals(listOf(3, 3, 2), sheetActionRowSizes(8, 3))
    }

    @Test fun balancingPreservesEveryOptionAndRespectsReadableColumnLimit() {
        for (columns in 1..3) for (count in 1..40) {
            val rows = sheetActionRowSizes(count, columns)
            assertEquals(count, rows.sum())
            assertTrue(rows.all { it in 1..columns })
            assertTrue(rows.max() - rows.min() <= 1)
            assertEquals((count - 1) / columns + 1, rows.size)
        }
        assertEquals(List(4) { 1 }, sheetActionRowSizes(4, sheetActionColumns(390f, 1f, true)))
        assertEquals(listOf(2, 2, 1), sheetActionRowSizes(5, sheetActionColumns(900f, 1.5f, false)))
    }
}
