package com.nikhil.niktv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetActionLayoutTest {
    @Test fun columnsRespectWindowWidthAndReadableLabels() {
        assertEquals(1, sheetActionColumns(1000f, 1f, true))
        assertEquals(1, sheetActionColumns(420f, 1f, false))
        assertEquals(2, sheetActionColumns(570f, 1f, false))
        assertEquals(3, sheetActionColumns(900f, 1f, false))
        assertEquals(2, sheetActionColumns(900f, 1.5f, false))
    }
}
