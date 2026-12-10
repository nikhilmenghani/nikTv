package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.torrent.TorrentEpisodeTileActions
import org.junit.Assert.*
import org.junit.Test

class TileMenuSearchFocusDeviceTest {
    @Test fun tileMenusEnterSearchAndAllowNavigationWithoutStartingPlayback() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        for (torrent in listOf(false, true)) {
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            var searches = 0
            var plays = 0
            val searchLabel = if (torrent) "Alternate servers" else "Search alternate sources"
            fun contains(node: AccessibilityNodeInfo?, text: String): Boolean {
                node ?: return false
                return node.text?.toString() == text || (0 until node.childCount).any { contains(node.getChild(it), text) }
            }
            fun focusedSearch(): Boolean {
                ins.uiAutomation.clearCache()
                fun focused(node: AccessibilityNodeInfo?): Boolean {
                    node ?: return false
                    return (node.isFocused && contains(node, searchLabel)) ||
                        (0 until node.childCount).any { focused(node.getChild(it)) }
                }
                return focused(ins.uiAutomation.rootInActiveWindow)
            }
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var open by remember { mutableStateOf(true) }
                    CompositionLocalProvider(LocalSearchAlternateSource provides { searches++; open = false },
                        LocalPlayAlternateSource provides { plays++ }) {
                        if (torrent && open)
                            TorrentEpisodeTileActions(playAlternate = { plays++ }, searchTorrents = {},
                                searchAlternate = { searches++; open = false }, dismiss = { open = false })
                         else if (open) TileActionsDropdown(true, { open = false }) {
                            NikDropdownMenuItem(text = { Text("Play") }, onClick = { plays++ })
                            AlternateSourceMenuItem(MediaItem("movie", "Movie", null, null), CatalogType.MOVIES, { open = false })
                        }
                    }
                } } }
                if (torrent) { navigateSheetDpadTo("Play from another source"); ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER) }
                val until = SystemClock.uptimeMillis() + 6000
                while (!focusedSearch() && SystemClock.uptimeMillis() < until) Thread.sleep(30)
                assertTrue("Search is the default for torrent=$torrent", focusedSearch())
                assertEquals(0, searches)
                assertEquals(0, plays)
                for (key in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN)) {
                    ins.sendKeyDownUpSync(key); ins.waitForIdleSync()
                    val settle = SystemClock.uptimeMillis() + 400
                    while (focusedSearch() && SystemClock.uptimeMillis() < settle) Thread.sleep(20)
                    if (!focusedSearch()) break
                }
                assertFalse("Navigation can leave the initial target; torrent=$torrent", focusedSearch())
                ins.uiAutomation.clearCache()
                fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                    node ?: return null
                    if (node.text?.toString() == searchLabel) return node
                    for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
                    return null
                }
                var search = requireNotNull(find(ins.uiAutomation.rootInActiveWindow))
                while (!search.isFocusable && search.parent != null) search = search.parent
                assertTrue(search.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                ins.waitForIdleSync()
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                ins.waitForIdleSync()
                assertEquals(1, searches)
                assertEquals(0, plays)
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
}
