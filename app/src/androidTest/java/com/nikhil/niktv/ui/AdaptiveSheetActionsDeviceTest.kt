package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.DashboardSurface
import com.nikhil.niktv.torrent.TorrentEpisodeTileActions
import org.junit.Assert.*
import org.junit.Test

class AdaptiveSheetActionsDeviceTest {
    @Test fun sharedMenusUseReadableColumnsAndKeepDpadGeometryAcrossLayouts() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        fun nodes(): List<AccessibilityNodeInfo> {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            val result = mutableListOf<AccessibilityNodeInfo>()
            fun visit(n: AccessibilityNodeInfo?) { n ?: return; result += n; repeat(n.childCount) { visit(n.getChild(it)) } }
            visit(ins.uiAutomation.rootInActiveWindow)
            return result
        }
        fun action(label: String): AccessibilityNodeInfo? {
            var n = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
            while (n != null && !n.isFocusable) n = n.parent
            return n
        }
        fun await(message: String, check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < deadline) { ins.waitForIdleSync(); if (check()) return; SystemClock.sleep(40) }
            NavigationAuditEvidence.capture("adaptive-sheet-failure")
            assertTrue(message, check())
        }
        fun bounds(label: String) = Rect().also { requireNotNull(action(label)).getBoundsInScreen(it) }
        try {
            for (layout in listOf("portrait", "landscape", "tablet", "tv")) for (family in listOf("torrent", "iptv", "menu")) {
                // Keep the physical window wide without changing global device
                // rotation, which can stay at 90 degrees on sensorless Fire TV.
                val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as androidx.activity.ComponentActivity
                ins.runOnMainSync { host.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                var chosen = false
                val labels = if (family == "torrent") listOf("Search alternate sources", "Search torrent files", "Search MovieBox", "Play from another source", "Download for later", "Refresh TMDB info", "Reset this tile") else listOf("Play from another source", "Search alternate sources", "Search MovieBox", "Search torrent files", "Download for later", "Refresh TMDB info", "Reset this tile")
                try {
                    await("Landscape fixture owns a wide window") {
                        val configuration = host.resources.configuration
                        val window = if (android.os.Build.VERSION.SDK_INT >= 30) host.windowManager.currentWindowMetrics.bounds
                            else Rect(0, 0, host.resources.displayMetrics.widthPixels, host.resources.displayMetrics.heightPixels)
                        host.hasWindowFocus() && configuration.screenWidthDp > configuration.screenHeightDp && window.width() > window.height()
                    }
                    ins.runOnMainSync { host.setContent {
                        val configuration = Configuration(LocalConfiguration.current).apply {
                            screenWidthDp = when(layout) { "portrait" -> 390; "landscape" -> 640; else -> 1000 }
                            screenHeightDp = if(layout == "portrait") 800 else if(layout == "landscape") 360 else 680
                            smallestScreenWidthDp = if(layout in listOf("portrait", "landscape")) 390 else 680
                            uiMode = if(layout == "tv") Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                        }
                        CompositionLocalProvider(LocalConfiguration provides configuration) { MaterialTheme(colorScheme = NikColors) {
                            val origin = remember { FocusRequester() }
                            val firstAction = remember { FocusRequester() }
                            var open by remember { mutableStateOf(false) }
                            fun close() { origin.requestFocus(); open = false }
                            Column(Modifier.initialFocusEntry(origin)) {
                                Button({ open = true }, Modifier.focusRequester(origin)) { Text("Episode") }
                            }
                            when(family) {
                                "torrent" -> if(open)
                                    TorrentEpisodeTileActions({ chosen = true; close() }, { chosen = true; close() },
                                        refreshMetadata = { chosen = true; close() }, download = { chosen = true; close() }, reset = { close() },
                                        searchAlternate = { chosen = true; close() }, searchMovieBox = { chosen = true; close() }, dismiss = ::close)

                                "iptv" -> TileActionsDropdown(open, ::close) {
                                    labels.forEach { label -> NikDropdownMenuItem({ Text(label) }, { chosen = true; close() }) }
                                }
                                else -> NikMenuSheet(open, ::close, title = "Episode options", initialFocus = firstAction) {
                                    TextField("", {}, label = { Text("Filter options") }, modifier = Modifier.fillMaxWidth())
                                    labels.forEachIndexed { index, label -> SourcePickerButton(label, { chosen = true; close() },
                                        Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(firstAction) else Modifier), icon = Icons.Default.PlayArrow) }
                                }
                            }
                        } }
                    } }
                    await("Episode rendered") { action("Episode") != null }
                    if (action("Episode")?.isFocused != true) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Episode starts with focus") { action("Episode")?.isFocused == true }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Action menu is open") { action(labels[0]) != null && action(labels[1]) != null }
                    await("Menu starts on its intended action") { action(labels[0])?.isFocused == true }
                    // Wait for the sheet's entrance to settle before comparing geometry.
                    var last = bounds(labels[0]); var stable = 0
                    await("Action bounds settle") { val now = bounds(labels[0]); stable = if(now == last) stable + 1 else 0; last = now; stable >= 4 }
                    val first = bounds(labels[0]); val second = bounds(labels[1])
                    val visible = labels.filter { action(it) != null }.map(::bounds)
                    if (visible.size == labels.size) {
                        val rows = visible.groupBy { it.top }.toSortedMap().values
                        assertTrue("$layout/$family rows share actions evenly: ${rows.map { it.size }}",
                            rows.maxOf { it.size } - rows.minOf { it.size } <= 1)
                        if (layout != "portrait" && rows.first().size == 3)
                            assertEquals("Seven options avoid a lone last action", listOf(3, 2, 2), rows.map { it.size })
                    }
                    assertTrue("Visible actions keep equal widths", visible.map { it.width() }.distinct().size == 1)
                    capture("adaptive-sheet-$layout-$family-before")
                    if (layout == "portrait") assertTrue("Portrait options use one column", first.top != second.top)
                    assertTrue(action(labels[0])!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                    await("First action owns focus") { action(labels[0])?.isFocused == true }
                    assertEquals("Focus outline does not resize its card", first, bounds(labels[0]))
                    val horizontalNeighbor = first.top == second.top
                    ins.sendKeyDownUpSync(if (horizontalNeighbor) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Neighbor action is reachable") { action(labels[1])?.isFocused == true }
                    ins.sendKeyDownUpSync(if (horizontalNeighbor) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_UP)
                    await("Reverse navigation returns to the first option") { action(labels[0])?.isFocused == true }
                    if (horizontalNeighbor) {
                        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                        await("Down reaches another row") { labels.drop(1).any { action(it)?.isFocused == true } }
                        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                        await("Up returns to first row") { action(labels[0])?.isFocused == true }
                    }
                    capture("adaptive-sheet-$layout-$family")
                    assertFalse("Navigation does not run an action", chosen)
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Action returns to its episode") { chosen && action("Episode")?.isFocused == true }
                } finally { ins.runOnMainSync { host.finish() } }
            }
        } finally { ins.setInTouchMode(true) }
    }

    @Test fun portalOptionsUseProgressiveColumnsThroughTheProductionHeader() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as androidx.activity.ComponentActivity
        ins.runOnMainSync { host.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        fun action(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                node ?: return null
                if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
                repeat(node.childCount) { find(node.getChild(it))?.let { match -> return match } }
                return null
            }
            var node = find(ins.uiAutomation.rootInActiveWindow)
            while (node != null && !node.isFocusable) node = node.parent
            return node
        }
        fun await(message: String, check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < deadline) { ins.waitForIdleSync(); if (check()) return; SystemClock.sleep(40) }
            capture("balanced-portals-failure")
            assertTrue(message, check())
        }
        fun bounds(label: String) = Rect().also { requireNotNull(action(label)).getBoundsInScreen(it) }
        val names = listOf("Xtream", "Stalker", "Sports", "Torrents")
        var selected: String? = null
        try {
            await("Balanced portal rows use a genuine wide window") {
                val configuration = host.resources.configuration
                val window = if (android.os.Build.VERSION.SDK_INT >= 30) host.windowManager.currentWindowMetrics.bounds
                    else Rect(0, 0, host.resources.displayMetrics.widthPixels, host.resources.displayMetrics.heightPixels)
                configuration.screenWidthDp > configuration.screenHeightDp && window.width() > window.height()
            }
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val tab = remember { FocusRequester() }
                val play = remember { FocusRequester() }
                CompositionLocalProvider(LocalDirectPortalActions provides names.map { name ->
                    DirectPortalAction(name, Icons.Default.PlayArrow, name == "Xtream", id = name) { selected = name }
                }) {
                    Box(Modifier.fillMaxSize().initialFocusEntry(tab)) {
                        DiscoveryTopNavigation(DashboardSurface.HOME, "Test", tab, play, {}, {}, {}, {}, false, {}, null)
                    }
                }
            } } }
            val trigger = "Profile and portals: Test"
            await("Production header is ready") { action(trigger) != null }
            ins.waitForIdleSync()
            if (action("Home")?.isFocused != true) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("Header initial entry has completed") { action("Home")?.isFocused == true }
            assertTrue(action(trigger)!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Profile owns focus") { action(trigger)?.isFocused == true }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected portal receives focus") { action("Xtream")?.isFocused == true }
            UiGeometrySettler.stableBounds(ins, host, readBounds = { action("Xtream")?.let { bounds("Xtream") } },
                ready = { action("Xtream")?.isFocused == true })
            val cards = names.map(::bounds)
            val rows = names.groupBy { bounds(it).top }.toSortedMap().values.toList()
            assertTrue("Portal options use at most three balanced columns", rows.all { it.size in 1..3 } &&
                rows.maxOf { it.size } - rows.minOf { it.size } <= 1)
            assertEquals(1, cards.map { it.width() }.distinct().size)
            assertTrue("Switch profile remains full width below the portals", bounds("Switch profile").width() >= cards[0].width())
            capture("balanced-portals-selected")
            for ((rowIndex, row) in rows.withIndex()) {
                if (rowIndex > 0) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Down reaches the next portal row") { action(row.first())?.isFocused == true }
                }
                for (target in row.drop(1)) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("Right reaches $target") { action(target)?.isFocused == true }
                    assertEquals("Focus never resizes an option", cards[names.indexOf(target)], bounds(target))
                }
                for (target in row.dropLast(1).asReversed()) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                    await("Left returns to $target") { action(target)?.isFocused == true }
                }
            }
            assertNull("Moving between portals never switches one", selected)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back closes the sheet and restores the profile") { action("Xtream") == null && action(trigger)?.isFocused == true }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }

    private fun capture(label: String) {
        NavigationAuditEvidence.capture(label)
        // Private cache remains readable through run-as on older Fire OS builds.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (extension in listOf("png", "txt")) {
            val file = java.io.File(context.externalCacheDir, "navigation-audit/$label.$extension")
            if (file.exists()) file.copyTo(java.io.File(context.cacheDir, "$label.$extension"), overwrite = true)
        }
    }
}
