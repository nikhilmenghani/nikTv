package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import org.junit.Test

class InitialFocusAttachmentDeviceTest {
    @Test fun delayedEntryWaitsForAttachmentWithoutFocusingTheFirstChildOrStealingLaterFocus() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        var showTarget by mutableStateOf(false)
        var refresh by mutableIntStateOf(0)
        val events = CopyOnWriteArrayList<String>()
        var parentPlaced = false
        var targetPlaced by mutableStateOf(false)
        fun node(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (n == null || !n.refresh()) return null
                if (n.text?.toString() == label) return n
                for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
                return null
            }
            return walk(ins.uiAutomation.rootInActiveWindow)
        }
        fun focused(label: String): Boolean {
            var n = node(label)
            while (n != null) { if (n.isFocused) return true; n = n.parent }
            return false
        }
        fun await(label: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 5000
            while (SystemClock.uptimeMillis() < end) { if (condition()) return; SystemClock.sleep(20) }
            NavigationAuditEvidence.capture("initial-focus-attachment-failure")
            fail(label)
        }
        try {
            ins.setInTouchMode(false)
            await("Fresh fixture window owns focus") { host.hasWindowFocus() }
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val target = remember { FocusRequester() }
                Column(Modifier.fillMaxSize().padding(24.dp).onGloballyPositioned { parentPlaced = true }
                    .initialFocusEntry(target, targetReady = targetPlaced), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NikTvSecondaryActionButton({}, Modifier.onFocusChanged { if (it.isFocused) events += "unrelated" }) { Text("Unrelated first action") }
                    if (showTarget) NikTvSecondaryActionButton({}, Modifier.focusRequester(target)
                        .onGloballyPositioned { targetPlaced = true }
                        .onFocusChanged { if (it.isFocused) { assertTrue("Target is placed before entry", targetPlaced); events += "target" } }) {
                        Text("Selected action")
                    }
                    NikTvSecondaryActionButton({}, Modifier.onFocusChanged { if (it.isFocused) events += "next" }) { Text("Next action") }
                    Text("Metadata $refresh")
                }
            } } }
            await("Parent is placed while its requested target is absent") { parentPlaced && node("Unrelated first action") != null }
            ins.waitForIdleSync()
            assertNull(node("Selected action"))
            assertTrue("Entry cannot fall through to an unrelated first child", events.isEmpty())
            ins.runOnMainSync { showTarget = true }
            await("The attached target receives entry") { focused("Selected action") }
            assertEquals(listOf("target"), events.toList())
            NavigationAuditEvidence.capture("initial-focus-delayed-target")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("User can move to the next action") { focused("Next action") }
            ins.runOnMainSync { refresh++ }
            ins.waitForIdleSync()
            assertTrue("Later redraw cannot reclaim initial entry", focused("Next action"))
            assertEquals(listOf("target", "next"), events.toList())
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
