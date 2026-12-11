package com.nikhil.niktv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.junit.Assert.*
import org.junit.Test

class CategorizedTileActionsTest {
    @Test fun flatteningExposesEveryLeafInCallerOrderWithoutExecutingActions() {
        var calls = 0
        val leaf = TileMenuAction("manual", "Manual search", Icons.Default.PlayArrow) { calls++ }
        val nested = requireNotNull(tileMenuGroup("nested", "Nested", Icons.Default.PlayArrow, listOf(leaf)))
        val sources = requireNotNull(tileMenuGroup("sources", "Sources", Icons.Default.PlayArrow, listOf(nested)))
        val play = TileMenuAction("play", "Play", Icons.Default.PlayArrow) { calls++ }
        val roots = listOf(sources, play)
        val flat = flatTileMenuActions(roots)
        assertEquals(listOf(leaf, play), flat)
        assertTrue(flat.all { it.children.isEmpty() })
        assertEquals(0, calls)
        flat.first().invoke()
        assertEquals(1, calls)
        assertEquals(2, roots.size)
    }

    @Test fun unavailableGroupsAndEmptyMenusExposeNoStaleActions() {
        assertNull(tileMenuGroup("empty", "Downloads", Icons.Default.PlayArrow, emptyList()))
        assertTrue(flatTileMenuActions(emptyList()).isEmpty())
        assertNull(initialFlatTileMenuAction(emptyList()))
    }

    @Test fun flatteningPreservesCustomActionsAndInheritsDisabledGroups() {
        val custom: @Composable (Modifier) -> Unit = {}
        val leaf = TileMenuAction("trailer", "Watch trailer", Icons.Default.PlayArrow, custom = custom)
        val group = TileMenuAction("details", "Details", Icons.Default.PlayArrow,
            children = listOf(leaf), enabled = false)
        val disabledLeaf = TileMenuAction("download", "Download for later", Icons.Default.PlayArrow,
            enabled = false)
        val flat = flatTileMenuActions(listOf(group, disabledLeaf))
        assertEquals(listOf("trailer", "download"), flat.map { it.id })
        assertTrue(flat.none { it.enabled })
        assertSame(custom, flat.first().custom)
        assertNull(initialFlatTileMenuAction(flat))
        assertSame(custom, flatTileMenuActions(listOf(leaf)).single().custom)
    }

    @Test fun sourceLabelsAreExplicitAndManualSearchIsTheSafeEntry() {
        var calls = 0
        val actions = listOf(
            TileMenuAction("autoplay", "Play best available", Icons.Default.PlayArrow) { calls++ },
            TileMenuAction("torrents", "Torrent files", Icons.Default.PlayArrow),
            TileMenuAction("moviebox", "MovieBox", Icons.Default.PlayArrow),
            TileMenuAction("servers", "Alternate servers", Icons.Default.PlayArrow) { calls++ })
        val flat = flatTileMenuActions(actions)
        assertEquals(listOf("Play from another source", "Search torrent files", "Search MovieBox",
            "Search from another source"), flat.map { it.label })
        assertEquals("servers", initialFlatTileMenuAction(flat)?.id)
        assertEquals(0, calls)
        flat.last().invoke()
        assertEquals(1, calls)
        assertSame(actions.first().invoke, flat.first().invoke)
    }

    @Test fun unavailableManualSearchFallsBackToAnEnabledAction() {
        val disabled = TileMenuAction("servers", "Alternate servers", Icons.Default.PlayArrow, enabled = false)
        val available = TileMenuAction("favorite", "Add to My List", Icons.Default.PlayArrow)
        val flat = flatTileMenuActions(listOf(disabled, available))
        assertEquals("favorite", initialFlatTileMenuAction(flat)?.id)
    }
}
