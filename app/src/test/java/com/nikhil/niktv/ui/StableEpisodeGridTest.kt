package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class StableEpisodeGridTest {
    @Test fun completeRowsFitDifferentResolutionsAndFontSizes() {
        for (viewport in listOf(241, 399, 577, 800)) for (preferred in listOf(78, 132, 160, 208)) {
            val height = fittedEpisodeRowHeight(viewport, preferred, 64, 8, 4)
            val rows = (viewport - 8 + 8) / (height + 8)
            assertTrue(rows >= 1)
            assertTrue(rows * height + (rows - 1) * 8 + 8 <= viewport)
            assertTrue(viewport - (rows * height + (rows - 1) * 8 + 8) < rows)
        }
    }
}
