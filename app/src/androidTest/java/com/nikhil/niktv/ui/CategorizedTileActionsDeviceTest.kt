package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.components.ModernTileActionsMenu
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.TorrentEpisodeTileActions
import org.junit.Assert.*
import org.junit.Test

/** Only local callbacks: entering categories cannot search, play or touch profile data. */
class CategorizedTileActionsDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { n ?: return; result += n; repeat(n.childCount) { visit(n.getChild(it)) } }
        visit(ins.uiAutomation.rootInActiveWindow)
        return result
    }
    private fun button(label: String): AccessibilityNodeInfo? {
        var n = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
        while (n != null && !n.isFocusable) n = n.parent
        return n
    }
    private fun await(message: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < until) { if (check()) return; SystemClock.sleep(30) }
        NavigationAuditEvidence.capture("categorized-failure")
        assertTrue(message, check())
    }
    private fun key(key: Int) = ins.sendKeyDownUpSync(key)
    private fun activate(label: String) {
        navigateSheetDpadTo(label)
        assertTrue("$label owns native focus", button(label)?.isFocused == true)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
    }
    @Test fun categoriesStayInOneWindowAndRestoreTheirOriginAcrossLayouts() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        for (layout in listOf("portrait", "landscape", "tablet", "tv")) {
            val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
            var calls = 0
            try {
                ins.runOnMainSync { host.setContent {
                    val config = Configuration(LocalConfiguration.current).apply {
                        screenWidthDp = if (layout == "portrait") 390 else 1000
                        screenHeightDp = if (layout == "portrait") 800 else if (layout == "landscape") 360 else 680
                        smallestScreenWidthDp = if (layout in listOf("portrait", "landscape")) 390 else 680
                        uiMode = if (layout == "tv") Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                    }
                    CompositionLocalProvider(LocalConfiguration provides config) { MaterialTheme(colorScheme = NikColors) {
                        val origin = remember { FocusRequester() }
                        var open by remember { mutableStateOf(false) }
                        fun close() { origin.requestFocus(); open = false }
                        Column(Modifier.initialFocusEntry(origin)) {
                            Button({ open = true }, Modifier.focusRequester(origin)) { Text("Fixture tile") }
                        }
                        val leaf = TileMenuAction("manual", "Alternate servers", Icons.Default.Search) { calls++; close() }
                        val actions = listOf(
                            TileMenuAction("play", "Play", Icons.Default.PlayArrow) { calls++; close() },
                            requireNotNull(tileMenuGroup("sources", "Play from another source", Icons.Default.AltRoute,
                                listOf(leaf, TileMenuAction("torrent", "Torrent files", Icons.Default.Search) { calls++ }, TileMenuAction("box", "MovieBox", Icons.Default.Search) { calls++ }))),
                            requireNotNull(tileMenuGroup("downloads", "Downloads", Icons.Default.Download,
                                (1..12).map { TileMenuAction("download-$it", "Download $it", Icons.Default.Download) { calls++ } })),
                            requireNotNull(tileMenuGroup("details", "Details & discover", Icons.Default.Info, listOf(leaf.copy(id = "description", label = "View description")))),
                            requireNotNull(tileMenuGroup("library", "My List & progress", Icons.Default.FavoriteBorder, listOf(leaf.copy(id = "favorite", label = "Add to My List")))),
                            requireNotNull(tileMenuGroup("manage", "Manage tile", Icons.Default.Tune, listOf(leaf.copy(id = "reset", label = "Reset this tile")))))
                        if (open) CategorizedTileActionSheet("Fixture media", actions, ::close)
                    } }
                } }
                await("Origin enters") { button("Fixture tile")?.isFocused == true }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Sources is the safe default") { button("Play from another source")?.isFocused == true }
                var previous = Rect(); var stable = 0
                await("Sheet entrance reaches stable geometry") {
                    val next = Rect().also { button("Play from another source")!!.getBoundsInScreen(it) }
                    stable = if (next == previous) stable + 1 else 0; previous = next; stable >= 4
                }
                val sheetWindow = ins.uiAutomation.rootInActiveWindow.windowId
                val rootBounds = Rect().also { button("Play from another source")!!.getBoundsInScreen(it) }
                NavigationAuditEvidence.capture("categorized-$layout-root")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Sources enters manual search") { button("Alternate servers")?.isFocused == true }
                assertEquals("Submenu uses the existing sheet window", sheetWindow, ins.uiAutomation.rootInActiveWindow.windowId)
                assertEquals(0, calls)
                activate("Torrent files") // Explicitly selecting a source executes only that callback.
                assertEquals(1, calls)
                key(KeyEvent.KEYCODE_BACK)
                await("Back restores exact category") { button("Play from another source")?.isFocused == true }
                assertEquals(rootBounds, Rect().also { button("Play from another source")!!.getBoundsInScreen(it) })
                activate("Downloads")
                await("Long downloads category loads") { button("Download 1")?.isFocused == true }
                navigateSheetDpadTo("Download 12")
                assertEquals(1, calls)
                key(KeyEvent.KEYCODE_BACK)
                await("Back returns directly to Downloads") { button("Downloads")?.isFocused == true }
                NavigationAuditEvidence.capture("categorized-$layout-return")
                key(KeyEvent.KEYCODE_BACK)
                await("Root Back closes once and returns to the tile") { button("Fixture tile")?.isFocused == true }
                assertEquals(1, calls)
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
    @Test fun productionIptvAndTorrentMenusRequireExplicitSourceSelection() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        for (torrent in listOf(false, true)) {
            val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
            var searches = 0; var plays = 0; var boxes = 0
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var open by remember { mutableStateOf(true) }
                    val movie = MediaItem("fixture-movie", "Fixture movie", null, null)
                    CompositionLocalProvider(LocalSearchAlternateSource provides { searches++; open = false },
                        LocalSearchMovieBox provides { boxes++; open = false }, LocalPlayAlternateSource provides { plays++ }) {
                        if (open && torrent) TorrentEpisodeTileActions({ plays++ }, { searches++ },
                            searchAlternate = { searches++; open = false }, searchMovieBox = { boxes++; open = false }, dismiss = { open = false })
                        else ModernTileActionsMenu(open, false, { open = false }, {}, clear = null,
                            alternateSource = AlternateSourceRequest(movie, CatalogType.MOVIES), playAction = { plays++ })
                    }
                } } }
                await("Sources focuses") { button("Play from another source")?.isFocused == true }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Manual server source focuses") { button("Alternate servers")?.isFocused == true }
                assertEquals(0, searches); assertEquals(0, plays); assertEquals(0, boxes)
                activate("MovieBox")
                await("Only MovieBox executes") { boxes == 1 }
                assertEquals(0, searches); assertEquals(0, plays)
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
}
