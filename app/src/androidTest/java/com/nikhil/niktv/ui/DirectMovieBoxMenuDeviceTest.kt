package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.TorrentEpisodeTileActions
import org.junit.Assert.*
import org.junit.Test

class DirectMovieBoxMenuDeviceTest {
    @Test fun movieBoxIsDirectlyReachableFromBothTileMenusWithoutOtherSourceLookups() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        for (torrent in listOf(false, true)) {
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            var catalogueCalls = 0
            var otherCalls = 0
            fun find(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
                node ?: return null
                if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
                repeat(node.childCount) { find(node.getChild(it), label)?.let { child -> return child } }
                return null
            }
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var menu by remember { mutableStateOf(true) }
                    val movie = MediaItem("movie", "Movie", null, null)
                    val direct: () -> Unit = { catalogueCalls++; menu = false }
                    CompositionLocalProvider(LocalSearchMovieBox provides { direct() }, LocalPlayAlternateSource provides { otherCalls++ }) {
                        if (torrent && menu)
                            TorrentEpisodeTileActions(playAlternate = { otherCalls++ }, searchTorrents = { otherCalls++ }, searchMovieBox = direct, dismiss = { menu = false })
                         else AlternateSourceOnlyMenu(menu, movie, CatalogType.MOVIES, { menu = false })
                    }
                } } }
                val deadline = SystemClock.uptimeMillis() + 8000
                var target: AccessibilityNodeInfo? = null
                while (SystemClock.uptimeMillis() < deadline && target == null) {
                    ins.waitForIdleSync()
                    if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
                    target = find(ins.uiAutomation.rootInActiveWindow, "Search MovieBox")
                    SystemClock.sleep(40)
                }
                var focus = checkNotNull(target) { "Direct MovieBox action is visible" }
                assertEquals("Opening the flat menu does not search MovieBox", 0, catalogueCalls)
                assertEquals("Opening the flat menu does not start alternate playback", 0, otherCalls)
                while (!focus.isFocusable && focus.parent != null) focus = focus.parent
                assertTrue(focus.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                ins.waitForIdleSync()
                assertEquals(1, catalogueCalls)
                assertEquals(0, otherCalls)
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
}
