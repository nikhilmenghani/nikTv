package com.nikhil.niktv.torrent

import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class TorrentTitleSourcesSheetDeviceTest {
    @Test fun seriesKeepsEpisodesBehindTorrentSheetAndReopensWithoutLookupAcrossLayouts() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        for (layout in listOf("phone", "tablet", "tv")) {
            val badgeOwner = com.nikhil.niktv.data.UserScope("fixture-badge", layout)
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            lateinit var model: TorrentPortalViewModel
            lateinit var data: MutableStateFlow<TorrentPortalState>
            val row = TorrentSource("fixture", if (layout == "tv")
                "Fixture Movie (2026) 1080p AMZN WEB-DL DDP5.1 H.264 Multi Audio English + Hindi Extended Edition" else "Fixture episode source", "magnet:?xt=urn:btih:fixture",
                null, 1234, 10, "1080p", "Fixture")
            fun nodes(): List<AccessibilityNodeInfo> {
                ins.uiAutomation.clearCache()
                val result = mutableListOf<AccessibilityNodeInfo>()
                fun visit(node: AccessibilityNodeInfo?) {
                    node ?: return
                    result += node
                    repeat(node.childCount) { visit(node.getChild(it)) }
                }
                visit(ins.uiAutomation.rootInActiveWindow)
                return result
            }
            fun contains(n: AccessibilityNodeInfo, text: String): Boolean = n.text?.toString() == text ||
                n.contentDescription?.toString() == text || (0 until n.childCount).any { n.getChild(it)?.let { child -> contains(child, text) } == true }
            fun visible(text: String) = nodes().any { it.text?.toString() == text || it.contentDescription?.toString() == text }
            fun focused(text: String) = nodes().any { it.isFocused && contains(it, text) }
            fun await(message: String, check: () -> Boolean) {
                val until = SystemClock.uptimeMillis() + 8000
                while (SystemClock.uptimeMillis() < until) {
                    ins.waitForIdleSync()
                    if (check()) return
                    SystemClock.sleep(50)
                }
                assertTrue(message, check())
            }
            try {
                ins.setInTouchMode(false)
                ins.runOnMainSync {
                    model = TorrentPortalViewModel(ins.targetContext.applicationContext as Application,
                        collectionSource = { _, _, _, _ -> error("Unexpected fixture collection lookup") })
                    model.viewModelScope.coroutineContext[Job]!!.cancelChildren()
                    @Suppress("UNCHECKED_CAST")
                    data = TorrentPortalViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
                        .get(model) as MutableStateFlow<TorrentPortalState>
                    data.value = TorrentPortalState(title = DiscoveryCard(999999, true, "Fixture series"),
                        seasons = listOf(1), season = 1, episode = TmdbEpisode(1, 1423, "Fixture episode", null, null, null),
                        sources = TorrentSearchSnapshot(if (layout != "tv") listOf(row) else listOf(row) + (1..13).map {
                            row.copy(infoHash = "extra$it", title = "Fixture release $it · 1080p WEB-DL · English", seeders = 1)
                        }), sourcesOpen = true)
                    host.setContent {
                        val config = Configuration(LocalConfiguration.current).apply {
                            screenWidthDp = if (layout == "phone") 390 else 1000
                            screenHeightDp = if (layout == "phone") 800 else 680
                            smallestScreenWidthDp = if (layout == "phone") 390 else 680
                            uiMode = if (layout == "tv") Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                        }
                        CompositionLocalProvider(LocalConfiguration provides config,
                            LocalViewingOwner provides badgeOwner,
                            androidx.compose.material3.LocalContentColor provides androidx.compose.ui.graphics.Color.White) {
                            MaterialTheme(colorScheme = NikColors) { TorrentPortalScreen(model, "Fixture", {}, {}) }
                        }
                    }
                }
                await("Torrent results open in the sheet with Close focused") { visible("Torrent playback sources") && focused("Close torrent sources") }
                if (layout == "tv") {
                    val source = nodes().first { contains(it, row.title) && it.isFocusable }
                    assertTrue(source.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                } else ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches source result") { focused(row.title) }
                var previous: android.graphics.Rect? = null
                var stableFrames = 0
                await("Sheet entrance settles before measuring source progress") {
                    val rect = android.graphics.Rect().also { nodes().first { it.isFocused && contains(it, row.title) }.getBoundsInScreen(it) }
                    if (rect == previous) stableFrames++ else stableFrames = 0
                    previous = rect
                    stableFrames >= 4
                }
                val before = checkNotNull(previous)
                ins.runOnMainSync { MediaDownloadBadges.publish(badgeOwner, com.nikhil.niktv.model.MediaItem("fixture", "Episode", null, null),
                    mediaDownloadBadgeState(8,100), source = row.infoHash) }
                await("Source byte progress appears without taking focus") { focused(row.title) && nodes().any { it.text?.toString()?.contains("Downloading · 8%") == true } }
                val after = android.graphics.Rect().also { rect -> nodes().first { it.isFocused && contains(it, row.title) }.getBoundsInScreen(rect) }
                assertEquals("Source progress must not resize the focused card", before, after)
                NavigationAuditEvidence.capture("torrent-title-sources-$layout")
                if (layout == "tv") {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Selecting a source goes directly to Play") { focused("Play") }
                    assertNull(data.value.playing)
                    NavigationAuditEvidence.capture("tv-source-play")
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                    await("Left returns to that source") { focused(row.title) }
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Back closes only the sheet and keeps series controls") { !visible("Torrent playback sources") && visible("Season 1") }
                assertFalse(data.value.sourcesOpen)
                assertNotNull(data.value.sources)
                assertEquals(1423, data.value.episode!!.episodeNumber)
                ins.runOnMainSync { model.showTorrentSources() }
                await("Reopen retains results and focuses Close") { visible(row.title) && focused("Close torrent sources") }
                assertNull(data.value.loading)
            } finally {
                ins.runOnMainSync { model.viewModelScope.cancel(); host.finish() }
                ins.setInTouchMode(true)
            }
        }
    }
}
