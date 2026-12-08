package com.nikhil.niktv.ui

import android.app.Application
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.torrent.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

/** Opens the production movie Sources action with local results; never starts a torrent. */
class TorrentSourceSheetDeviceTest {
    @Test fun movieSourcesSelectWithoutPlayingAndKeepFocusAcrossLateResultsAndMenus() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        lateinit var vm: TorrentPortalViewModel
        lateinit var state: MutableStateFlow<TorrentPortalState>
        fun row(hash: String, name: String, seeds: Int, quality: String) = TorrentSource(hash, name,
            "magnet:?xt=urn:btih:$hash", null, 2_000_000_000, seeds, quality, "Fixture provider")
        val best = row("a".repeat(40), "Fixture movie with a long release name 1080p WEB-DL x265", 44, "1080p")
        val weak = row("b".repeat(40), "Fixture movie 2160p BluRay", 2, "2160p")
        val other = row("c".repeat(40), "Fixture movie 720p WEB-DL", 12, "720p")
        assertEquals(best, recommendedTorrentPlaybackSource(listOf(weak, best, other)))
        fun nodes(): List<AccessibilityNodeInfo> {
            ins.uiAutomation.clearCache()
            val rows = mutableListOf<AccessibilityNodeInfo>()
            fun walk(n: AccessibilityNodeInfo?) { n ?: return; rows += n; repeat(n.childCount) { walk(n.getChild(it)) } }
            walk(ins.uiAutomation.rootInActiveWindow)
            return rows
        }
        fun node(label: String) = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
        fun focused(label: String): Boolean {
            var item = node(label)
            while (item != null) { if (item.isFocused) return true; item = item.parent }
            return false
        }
        fun await(label: String, check: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < until) { ins.waitForIdleSync(); if (check()) return; SystemClock.sleep(40) }
            NavigationAuditEvidence.capture("torrent-source-failure")
            assertTrue(label, check())
        }
        fun click(label: String) {
            await("Found $label") { node(label) != null }
            var target = node(label)!!
            while (!target.isClickable && target.parent != null) target = target.parent
            assertTrue("Clicked $label", target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        try {
            ins.runOnMainSync {
                vm = TorrentPortalViewModel(ins.targetContext.applicationContext as Application,
                    collectionSource = { _, _, _, _ -> error("Unexpected fixture collection lookup") })
                vm.viewModelScope.coroutineContext.cancelChildren()
                @Suppress("UNCHECKED_CAST")
                state = TorrentPortalViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
                    .get(vm) as MutableStateFlow<TorrentPortalState>
                state.value = TorrentPortalState(home = false, title = DiscoveryCard(12, false, "Fixture movie"),
                    sources = TorrentSearchSnapshot(listOf(weak, best, other), searchedProviders = setOf("Fixture provider")))
                host.setContent { MaterialTheme(colorScheme = NikColors) { TorrentPortalScreen(vm, "fixture", {}, {}) } }
            }
            click("Sources")
            await("Production Sources action opens the chooser") { node("Torrent playback sources") != null }
            await("Safe entry focus") { focused("Close torrent sources") }
            NavigationAuditEvidence.capture("torrent-source-entry")
            val label = "${weak.title}, ${weak.quality}, ${weak.availabilityLabel}"
            click(label)
            await("Selecting a source does not play") { vm.state.value.selectedSource?.key == weak.key }
            assertNull(vm.state.value.playing)
            var card = node(label)!!
            while (!card.isFocusable && card.parent != null) card = card.parent
            assertTrue(card.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Card focused") { focused(label) }
            NavigationAuditEvidence.capture("torrent-source-card-focus")
            ins.runOnMainSync { state.value = state.value.copy(sources = state.value.sources!!.copy(
                results = state.value.sources!!.results + row("d".repeat(40), "Late 2160p release", 500, "2160p"))) }
            await("Late results preserve card focus") { focused(label) }
            assertEquals(weak.key, vm.state.value.selectedSource?.key)
            click("Quality")
            await("Quality menu opened") { node("Torrent quality") != null }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Quality menu restores its trigger") { focused("Quality") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad reaches Play") { focused("Play") }
            NavigationAuditEvidence.capture("torrent-source-play-focus")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            await("D-pad returns to Quality") { focused("Quality") }
            click("Torrent source options")
            await("Options opened") { node("Refresh torrent results") != null }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Options restore their trigger") { focused("Torrent source options") }
            NavigationAuditEvidence.capture("torrent-source-options-return")
            assertNull(vm.state.value.playing)
        } finally {
            ins.runOnMainSync { runCatching { vm.viewModelScope.cancel() }; host.finish() }
        }
    }
}
