package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class StableEpisodeGridDeviceTest {
    @Test fun verticalMovesKeepColumnAcrossOffscreenRowsAndRefresh() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        fun nodes(): List<AccessibilityNodeInfo> {
            ins.uiAutomation.clearCache()
            val result = mutableListOf<AccessibilityNodeInfo>()
            fun visit(n: AccessibilityNodeInfo?) { n ?: return; result += n; repeat(n.childCount) { visit(n.getChild(it)) } }
            visit(ins.uiAutomation.rootInActiveWindow); return result
        }
        fun await(label: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < end) { if (condition()) return; SystemClock.sleep(30) }
            NavigationAuditEvidence.capture("episode-grid-failure"); assertTrue(label, condition())
        }
        fun contains(n: AccessibilityNodeInfo, id: Int): Boolean =
            n.contentDescription?.toString() == "Episode $id" || n.text?.toString() == "Episode $id" ||
                (0 until n.childCount).any { n.getChild(it)?.let { child -> contains(child, id) } == true }
        fun focused(id: Int) = nodes().any { it.isFocused && contains(it, id) }
        ins.setInTouchMode(false)
        for (columns in listOf(2, 4)) {
            val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
            val targets = (0..100).associateWith { FocusRequester() }
            var update: (() -> Unit)? = null
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var count by remember { mutableIntStateOf(80) }
                    update = { count = 100 }
                    Column(Modifier.fillMaxSize().padding(12.dp).initialFocusEntry(targets.getValue(columns - 1))) {
                        EpisodeToolbarIcon(androidx.compose.material.icons.Icons.Default.Search, "Search", false) { }
                        StableEpisodeGrid((0 until count).toList(), columns, rememberLazyGridState(),
                            key = { it.toString() }, requester = { targets.getValue(it) },
                            preferredHeight = if (columns == 2) 78.dp else 132.dp, fitRows = true,
                            modifier = Modifier.fillMaxWidth().height(310.dp).semantics { contentDescription = "Episode viewport" }) { _, id, cell ->
                            NikTvSecondaryActionButton({}, cell.focusRequester(targets.getValue(id)).semantics {
                                contentDescription = "Episode $id"
                            }) { Text("Episode $id") }
                        }
                        Text("Loaded $count")
                    }
                } } }
                var expected = columns - 1
                await("Right column enters") { focused(expected) }
                repeat(8) {
                    expected += columns
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Down preserves column at $expected") { focused(expected) }
                }
                ins.runOnMainSync { update!!() }
                await("Refresh committed") { nodes().any { it.text?.toString() == "Loaded 100" } }
                assertTrue("Appending episodes preserves focus", focused(expected))
                repeat(8) {
                    expected -= columns
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                    await("Up preserves column at $expected") { focused(expected) }
                }
                val viewport = Rect().also { r -> nodes().first { it.contentDescription?.toString() == "Episode viewport" }.getBoundsInScreen(r) }
                val card = Rect().also { r -> nodes().first { it.isFocused }.getBoundsInScreen(r) }
                assertTrue("Focused first row is fully visible", viewport.contains(card))
                NavigationAuditEvidence.capture("episode-grid-$columns-columns")
            } finally { ins.runOnMainSync { host.finish() } }
        }
        ins.setInTouchMode(true)
    }
}
