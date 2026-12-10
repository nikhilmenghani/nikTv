package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.torrent.*
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.data.TmdbEpisode
import org.junit.Assert.*
import org.junit.Test

class EpisodePrefetchMenuDeviceTest {
    @Test fun longPressActionsPauseCancelResumeAndRedownloadOnlyTheMatchingNextEpisode() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val policy = NextEpisodeDownloadPolicy().apply { select("99:2:3") }
        val target = TorrentEpisodeTarget(DiscoveryCard(99, true, "Fixture series"), TmdbEpisode(2, 3, "Episode 3", null, null, null))
        val request = torrentAlternateRequest(target.card, target.episode)
        var redownloads = 0
        var plays = 0
        assertFalse(torrentPrefetchRequestMatches(target, request.copy(episode = 4)))
        assertFalse(torrentPrefetchRequestMatches(target, request.copy(series = request.series!!.copy(externalTmdbId = 100))))
        fun focused(label: String): Boolean {
            ins.uiAutomation.clearCache()
            fun visit(n: AccessibilityNodeInfo?): Boolean {
                n ?: return false
                if (n.text?.toString() == label) { var p: AccessibilityNodeInfo? = n; while(p != null) { if(p.isFocused) return true; p = p.parent } }
                repeat(n.childCount) { if(visit(n.getChild(it))) return true }; return false
            }
            return visit(ins.uiAutomation.rootInActiveWindow)
        }
        fun await(label: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 6000
            while(SystemClock.uptimeMillis() < end) { ins.waitForIdleSync(); if(condition()) return; SystemClock.sleep(40) }
            assertTrue(label, condition())
        }
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val origin = remember { FocusRequester() }
                var open by remember { mutableStateOf(false) }
                var revision by remember { mutableIntStateOf(0) }
                fun close() { origin.requestFocus(); open = false }
                Column(Modifier.initialFocusEntry(origin)) { Button({ open = true }, Modifier.focusRequester(origin)) { Text("Next episode") } }
                CompositionLocalProvider(LocalEpisodePrefetchActions provides { value ->
                    revision
                    if(!torrentPrefetchRequestMatches(target, value)) null else EpisodePrefetchActions(policy.paused.value, policy.cancelled,
                        { if(policy.paused.value || policy.cancelled) policy.resume() else policy.pause(); revision++ },
                        { policy.cancel(); revision++ }, { policy.redownload(); redownloads++; revision++ })
                }) { if(open)
                    TorrentEpisodeTileActions({ plays++ }, {}, request = request, dismiss = ::close)
                 }
            } } }
            fun choose(label: String) {
                await("Origin focused") { focused("Next episode") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                navigateSheetDpadTo("Downloads")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                navigateSheetDpadTo(label)
                assertEquals(0, plays)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Return directly to episode") { focused("Next episode") }
            }
            choose("Pause next-episode download"); assertTrue(policy.paused.value)
            choose("Resume next-episode download"); assertFalse(policy.paused.value)
            choose("Cancel next-episode download"); assertFalse(policy.canStart(true))
            policy.select("99:2:3"); assertFalse(policy.canStart(true))
            choose("Resume next-episode download"); assertTrue(policy.canStart(true))
            choose("Redownload next episode"); assertEquals(1, redownloads); assertTrue(policy.freshDownload)
            assertEquals(0, plays)
            NavigationAuditEvidence.capture("next-episode-download-actions")
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
