package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.torrent.*
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** Production detail menu and shared toolbar, backed by local state only. */
class TorrentEpisodeControlsDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun focused(label: String): Boolean {
        ins.uiAutomation.clearCache()
        fun contains(n: AccessibilityNodeInfo): Boolean = n.text?.toString() == label ||
            n.contentDescription?.toString() == label || (0 until n.childCount).any { n.getChild(it)?.let(::contains) == true }
        fun visit(n: AccessibilityNodeInfo?): Boolean = n != null &&
            ((n.isFocused && contains(n)) || (0 until n.childCount).any { visit(n.getChild(it)) })
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun await(label: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 6000
        while (SystemClock.uptimeMillis() < until) { ins.waitForIdleSync(); if (check()) break; Thread.sleep(30) }
        val passed = check()
        if (!passed) NavigationAuditEvidence.capture("torrent-series-failed-$label")
        assertTrue(label, passed)
    }
    @Test fun episodeSheetRefreshAndDownloadAreDistinctAndReturnToEpisode() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val activity = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val origin = FocusRequester()
        val refresh = AtomicInteger()
        val download = AtomicInteger()
        val manualSearch = AtomicInteger()
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val input = androidx.compose.ui.platform.LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                var open by remember { mutableStateOf(false) }
                fun close() { origin.requestFocus(); open = false }
                Column {
                    Button(onClick = { open = true }, modifier = Modifier.focusRequester(origin)) { Text("Episode 4886") }
                    if (open)
                        TorrentEpisodeTileActions(playAlternate = {}, searchTorrents = {},
                            searchAlternate = { manualSearch.incrementAndGet(); close() },
                            refreshMetadata = { refresh.incrementAndGet(); close() },
                            download = { download.incrementAndGet(); close() }, dismiss = ::close)

                }
                LaunchedEffect(Unit) { origin.requestFocus() }
            } } }
            fun ownerReady(): Boolean {
                var ready = false
                ins.runOnMainSync { ready = activity.window.decorView.hasWindowFocus() }
                return ready
            }
            fun openSheet() {
                await("Episode owns focus before opening") { ownerReady() && focused("Episode 4886") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Episode sheet enters Sources") { focused("Play from another source") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Episode sheet enters the preferred manual source search") { focused("Alternate servers") }
            }
            openSheet()
            navigateSheetDpadTo("Alternate servers")
            await("Manual server search is reachable independently of Play") { focused("Alternate servers") }
            assertEquals(0, manualSearch.get())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Manual search returns to its exact episode") { ownerReady() && focused("Episode 4886") && manualSearch.get() == 1 }
            openSheet()
            navigateSheetDpadTo("Alternate servers")
            await("Manual search remains before torrent search") { focused("Alternate servers") }
            navigateSheetDpadTo("Torrent files")
            await("Search action reachable") { focused("Torrent files") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            navigateSheetDpadTo("Downloads")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            navigateSheetDpadTo("Download for later")
            await("Download action reachable") { focused("Download for later") }
            assertEquals(0, download.get())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Download returns to exact episode") { ownerReady() && focused("Episode 4886") && download.get() == 1 }
            assertEquals(0, refresh.get())
            openSheet()
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            navigateSheetDpadTo("Manage tile")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            navigateSheetDpadTo("Refresh TMDB info")
            await("Refresh action reachable") { focused("Refresh TMDB info") }
            NavigationAuditEvidence.capture("torrent-per-episode-refresh-download")
            assertEquals(0, refresh.get())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Refresh returns to exact episode") { ownerReady() && focused("Episode 4886") && refresh.get() == 1 }
            assertEquals(1, download.get())
        } finally { ins.runOnMainSync { activity.finish() }; ins.setInTouchMode(true) }
    }
    @Test fun detailOptionsAndEpisodeOptionsRemainReachableWithDpad() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val activity = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val options = FocusRequester()
        val season = FocusRequester()
        val search = FocusRequester()
        val sort = FocusRequester()
        val layout = FocusRequester()
        val descriptionCalls = AtomicInteger()
        val trailerCalls = AtomicInteger()
        val refreshCalls = AtomicInteger()
        fun ownerWindowReady(): Boolean {
            var ready = false
            ins.runOnMainSync { ready = activity.window.decorView.hasWindowFocus() }
            return ready
        }
        fun focusControl(label: String, requester: FocusRequester) {
            await("Owner window ready before focusing $label") { ownerWindowReady() }
            ins.runOnMainSync { requester.requestFocus() }
            await("$label focused before OK") { ownerWindowReady() && focused(label) }
        }
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val input = androidx.compose.ui.platform.LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                var enabled by remember { mutableStateOf(true) }
                var filter by remember { mutableStateOf(TorrentEpisodeFilter.ALL) }
                var newest by remember { mutableStateOf(true) }
                var list by remember { mutableStateOf(true) }
                var searchOpen by remember { mutableStateOf(false) }
                var selectedSeason by remember { mutableIntStateOf(11) }
                Column(Modifier.width(700.dp).padding(16.dp)) {
                    TorrentSeriesDetailOptions(enabled, true, { enabled = it }, filter, { filter = it }, {},
                        Modifier.focusRequester(options), onDescription = { descriptionCalls.incrementAndGet() },
                        onWatchTrailer = { trailerCalls.incrementAndGet() }, onRefreshMetadata = { refreshCalls.incrementAndGet() })
                    SeriesEpisodeToolbar(season = {
                        SeriesSeasonDropdown((1..16).toList(), selectedSeason, season, { selectedSeason = it })
                    }, count = "4886 episodes", compact = false, newestFirst = newest, onNewestFirst = { newest = it },
                        listView = list, onListView = { list = it }, searchOpen = searchOpen, onSearch = { searchOpen = !searchOpen },
                        searchField = { Text("Episode search active") }, searchRequester = search, sortRequester = sort,
                        layoutRequester = layout, onGoToEpisode = {})
                }
            } } }
            await("Series menu attached") { node("Series options") != null }
            focusControl("Series options", options)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Open magnet is the first detail option") { focused("Open magnet or torrent") }
            NavigationAuditEvidence.capture("torrent-series-detail-menu")
            navigateSheetDpadTo("Prefetch next episode · On")
            await("Prefetch is reachable by D-pad") { focused("Prefetch next episode · On") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Prefetch selection closes the sheet") { node("Open magnet or torrent") == null }
            await("Prefetch selection returns directly to its origin") { ownerWindowReady() && focused("Series options") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Explicit Off remains shown") { node("Prefetch next episode · Off") != null }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Detail sheet closed") { node("Open magnet or torrent") == null }
            await("Back returns directly to Series options") { ownerWindowReady() && focused("Series options") }
            focusControl("Season 11", season)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected season is focused") { focused("Season 11") && node("Choose season") != null }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            // A virtualized offscreen season disappearing does not establish
            // dismissal. Wait for the actual owner window and origin restoration
            // before sending input to the next control.
            await("Season sheet closed and origin restored") {
                ownerWindowReady() && node("Choose season") == null && focused("Season 11")
            }
            focusControl("Episode options", sort)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Shared options include Go to episode") { node("Go to episode…") != null }
            assertNotNull(node("Latest first")); assertNotNull(node("Earliest first"))
            NavigationAuditEvidence.capture("torrent-series-shared-episode-options")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Episode options closed and origin restored") {
                ownerWindowReady() && node("Go to episode…") == null && focused("Episode options")
            }
            fun checkMenuAction(label: String, down: Int, calls: AtomicInteger) {
                // The fixture deliberately substitutes the next description/trailer
                // screen with a local callback; production owns that screen's return.
                focusControl("Series options", options)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Each detail opening focuses Open magnet") { focused("Open magnet or torrent") }
                navigateSheetDpadTo(label)
                await("$label reachable by D-pad") { focused(label) }
                if (label == "Refresh TMDB info") NavigationAuditEvidence.capture("torrent-series-detail-menu-metadata-actions")
                assertEquals("Focus alone must not invoke $label", 0, calls.get())
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("$label invoked once") { calls.get() == 1 && node("Open magnet or torrent") == null }
            }
            checkMenuAction("Description", 4, descriptionCalls)
            checkMenuAction("Watch trailer", 5, trailerCalls)
            checkMenuAction("Refresh TMDB info", 6, refreshCalls)
            await("Metadata refresh retains menu origin") { ownerWindowReady() && focused("Series options") }
        } finally { ins.runOnMainSync { activity.finish() }; ins.setInTouchMode(true) }
    }
}
