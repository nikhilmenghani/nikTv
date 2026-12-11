package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.components.ModernTileActionsMenu
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.TorrentEpisodeTileActions
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

/** Isolated local callbacks only; these menus never contact a provider or load profile data. */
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
        NavigationAuditEvidence.capture("flat-tile-menu-failure")
        assertTrue(message, check())
    }
    private fun key(key: Int) = ins.sendKeyDownUpSync(key)
    private fun activate(label: String) {
        navigateSheetDpadTo(label)
        assertTrue("$label owns native focus", button(label)?.isFocused == true)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
    }
    private fun assertFlatMenu() {
        val hidden = setOf("Downloads", "Details & discover", "My List & progress", "Manage tile",
            "Back to tile options", "Alternate servers", "Torrent files", "MovieBox", "Play best available")
        val labels = nodes().flatMap { listOfNotNull(it.text?.toString(), it.contentDescription?.toString()) }
        assertFalse("Only leaf actions appear, without category navigation", labels.any { it in hidden })
        assertFalse("No submenu breadcrumb appears", labels.any { "›" in it })
    }

    @Test fun flatMenusKeepEveryLeafReachableAndRestoreOriginAcrossPhoneAndTablet() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        try {
            for (portrait in listOf(true, false)) {
                val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
                val calls = AtomicInteger()
                val selected = AtomicReference<String?>()
                val labels = listOf("Play", "Search from another source", "Search torrent files", "Search MovieBox",
                    "Play from another source") + (1..24).map { "Download $it" } +
                    listOf("View description", "Add to My List", "Reset this tile")
                try {
                    ins.runOnMainSync { host.setContent {
                        val config = Configuration(LocalConfiguration.current).apply {
                            screenWidthDp = if (portrait) 390 else 1000
                            screenHeightDp = if (portrait) 800 else 680
                            smallestScreenWidthDp = if (portrait) 390 else 680
                            uiMode = Configuration.UI_MODE_TYPE_NORMAL
                        }
                        CompositionLocalProvider(LocalConfiguration provides config) { MaterialTheme(colorScheme = NikColors) {
                            val input = LocalInputModeManager.current
                            LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                            val origin = remember { FocusRequester() }
                            var open by remember { mutableStateOf(false) }
                            fun close() { origin.requestFocus(); open = false }
                            fun leaf(id: String, label: String) = TileMenuAction(id, label, Icons.Default.PlayArrow) {
                                selected.set(id); calls.incrementAndGet(); close()
                            }
                            Column(Modifier.initialFocusEntry(origin)) {
                                Button({ open = true }, Modifier.focusRequester(origin)) { Text("Fixture tile") }
                            }
                            val actions = listOf(
                                leaf("play", "Play"),
                                requireNotNull(tileMenuGroup("sources", "Play from another source", Icons.Default.AltRoute,
                                    listOf(leaf("servers", "Alternate servers"), leaf("torrents", "Torrent files"),
                                        leaf("moviebox", "MovieBox"), leaf("autoplay", "Play best available")))),
                                requireNotNull(tileMenuGroup("downloads", "Downloads", Icons.Default.Download,
                                    (1..24).map { leaf("download-$it", "Download $it") })),
                                requireNotNull(tileMenuGroup("details", "Details & discover", Icons.Default.Info,
                                    listOf(leaf("description", "View description")))),
                                requireNotNull(tileMenuGroup("library", "My List & progress", Icons.Default.FavoriteBorder,
                                    listOf(leaf("favorite", "Add to My List")))),
                                requireNotNull(tileMenuGroup("manage", "Manage tile", Icons.Default.Tune,
                                    listOf(leaf("reset", "Reset this tile")))))
                            if (open) CategorizedTileActionSheet("Fixture media", actions, ::close)
                        } }
                    } }
                    await("Origin enters") { button("Fixture tile")?.isFocused == true }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Manual search is the safe initial action") { button("Search from another source")?.isFocused == true }
                    assertFlatMenu()
                    val window = ins.uiAutomation.rootInActiveWindow.windowId
                    val first = Rect().also { button("Play")!!.getBoundsInScreen(it) }
                    val second = Rect().also { button("Search from another source")!!.getBoundsInScreen(it) }
                    assertEquals("Portrait has one column; tablet uses adaptive columns", portrait, first.top != second.top)
                    for (label in labels) {
                        navigateSheetDpadTo(label)
                        val focused = requireNotNull(button(label))
                        assertTrue("$label remains visible after D-pad scrolling", focused.isVisibleToUser)
                        assertFalse(Rect().also(focused::getBoundsInScreen).isEmpty)
                        assertEquals("Scrolling never opens another sheet", window, ins.uiAutomation.rootInActiveWindow.windowId)
                    }
                    assertEquals("Focus/scrolling never invokes a leaf", 0, calls.get())
                    activate("Reset this tile")
                    await("Action returns to its origin") { button("Fixture tile")?.isFocused == true }
                    assertEquals("reset", selected.get())
                    assertEquals("One explicit selection invokes exactly once", 1, calls.get())

                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Reopening starts on manual search") { button("Search from another source")?.isFocused == true }
                    key(KeyEvent.KEYCODE_BACK)
                    await("One Back dismisses directly to origin") { button("Fixture tile")?.isFocused == true }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Menu reopens") { button("Search from another source")?.isFocused == true }
                    activate("Close tile options")
                    await("Explicit Close restores origin") { button("Fixture tile")?.isFocused == true }
                    assertEquals("Back and Close execute no action", 1, calls.get())
                } finally { ins.runOnMainSync { host.finish() } }
            }
        } finally { ins.setInTouchMode(true) }
    }

    @Test fun productionIptvAndTorrentMenusExposeDirectManualSourcesWithoutAutoplay() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        try {
            for (torrent in listOf(false, true)) {
                val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
                val searches = AtomicInteger(); val plays = AtomicInteger(); val boxes = AtomicInteger()
                try {
                    ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                        val input = LocalInputModeManager.current
                        LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                        var open by remember { mutableStateOf(true) }
                        val movie = MediaItem("fixture-movie", "Fixture movie", null, null)
                        CompositionLocalProvider(LocalSearchAlternateSource provides { searches.incrementAndGet(); open = false },
                            LocalSearchMovieBox provides { boxes.incrementAndGet(); open = false }, LocalPlayAlternateSource provides { plays.incrementAndGet(); Unit }) {
                            if (open && torrent) TorrentEpisodeTileActions({ plays.incrementAndGet(); Unit }, { searches.incrementAndGet(); Unit },
                                searchAlternate = { searches.incrementAndGet(); open = false },
                                searchMovieBox = { boxes.incrementAndGet(); open = false }, dismiss = { open = false })
                            else ModernTileActionsMenu(open, false, { open = false }, {}, clear = null,
                                alternateSource = AlternateSourceRequest(movie, CatalogType.MOVIES), playAction = { plays.incrementAndGet(); Unit })
                        }
                    } } }
                    await("Manual search owns initial focus") { button("Search from another source")?.isFocused == true }
                    assertFlatMenu()
                    assertEquals(0, searches.get()); assertEquals(0, plays.get()); assertEquals(0, boxes.get())
                    activate("Search MovieBox")
                    await("Only the explicitly chosen MovieBox lookup executes") { boxes.get() == 1 }
                    ins.waitForIdleSync()
                    assertEquals(1, boxes.get()); assertEquals(0, searches.get()); assertEquals(0, plays.get())
                } finally { ins.runOnMainSync { host.finish() } }
            }
        } finally { ins.setInTouchMode(true) }
    }
}
