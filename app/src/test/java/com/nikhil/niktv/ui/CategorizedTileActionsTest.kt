package com.nikhil.niktv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import org.junit.Assert.*
import org.junit.Test

class CategorizedTileActionsTest {
    @Test fun navigationNeverExecutesALeafOrDropsSiblingChoices() {
        var calls = 0
        val leaf = TileMenuAction("manual", "Manual search", Icons.Default.PlayArrow) { calls++ }
        val sources = requireNotNull(tileMenuGroup("sources", "Sources", Icons.Default.PlayArrow, listOf(leaf)))
        val roots = listOf(sources, TileMenuAction("play", "Play", Icons.Default.PlayArrow) { calls++ })
        assertEquals(listOf(leaf), tileMenuPage(roots, listOf("sources")))
        assertEquals(roots, tileMenuPage(roots, emptyList()))
        assertEquals(0, calls)
        tileMenuPage(roots, listOf("sources")).single().invoke()
        assertEquals(1, calls)
        assertEquals(2, roots.size)
    }
    @Test fun unavailableGroupsAndRemovedPathsExposeNoStaleActions() {
        assertNull(tileMenuGroup("empty", "Downloads", Icons.Default.PlayArrow, emptyList()))
        assertTrue(tileMenuPage(emptyList(), listOf("removed", "child")).isEmpty())
    }
}
