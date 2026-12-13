package com.nikhil.niktv.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.EpisodeDownloadSelection
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class EpisodeDownloadSelectionDeviceTest {
    @Test fun actionSheetKeepsSelectionAfterMenuClosesAndQueuesMixedRanges() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val queued = AtomicReference<EpisodeDownloadSelection>()
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
                if (predicate(n)) return n
                for (i in 0 until n.childCount) visit(n.getChild(i))?.let { return it }
                return null
            }
            return visit(ins.uiAutomation.rootInActiveWindow)
        }
        fun await(message: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < end) { if (condition()) return; Thread.sleep(40) }
            NavigationAuditEvidence.capture("episode-download-failure"); fail(message)
        }
        fun click(label: String) {
            var target = find { it.text?.toString() == label || it.contentDescription?.toString() == label }
            while (target != null && !target.isClickable) target = target.parent
            assertTrue("Click $label", target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                var menu by remember { mutableStateOf(true) }
                NikTvActionButton("Episode options", { menu = true })
                val episode = MediaItem("s2e23", "Episode 23", null, null, seasonNumber = 2, episodeNumber = 23)
                val actions = rememberEpisodeDownloadMenuActions(episode, { queued.set(it) }) { menu = false }
                if (menu) CategorizedTileActionSheet("Episode 23", actions) { menu = false }
            } } }
            await("Episode download actions appear") { find { it.text?.toString() == "Download selected episodes" } != null }
            click("Download selected episodes")
            await("Selection editor survives action menu dismissal") { find { it.className == "android.widget.EditText" } != null }
            val edit = requireNotNull(find { it.className == "android.widget.EditText" })
            ins.setInTouchMode(false)
            assertTrue(edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Selection field owns remote focus") { find { it.className == "android.widget.EditText" && it.isFocused } != null }
            ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK activates the selection editor") { find { it.className == "android.widget.EditText" && it.isEditable } != null }
            assertTrue(edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "23-27,29,30")
            }))
            await("Native field accepts the range") { find { it.className == "android.widget.EditText" && it.text?.toString() == "23-27,29,30" } != null }
            fun actionBounds(label: String): android.graphics.Rect {
                var node = find { it.text?.toString() == label }
                while (node != null && !node.isClickable) node = node.parent
                return android.graphics.Rect().also { requireNotNull(node).getBoundsInScreen(it) }
            }
            val downloadBounds = actionBounds("Download")
            val cancelBounds = actionBounds("Cancel")
            assertTrue("Download stays compact", downloadBounds.height() <= ins.targetContext.resources.displayMetrics.density * 60)
            assertEquals("Actions have equal height", downloadBounds.height(), cancelBounds.height())
            assertTrue("Cancel remains beside Download", cancelBounds.left >= downloadBounds.right)
            NavigationAuditEvidence.capture("episode-download-selection")
            ins.setInTouchMode(false)
            click("Download")
            await("Only the selected season and numbers are queued") { queued.get()?.numbers == listOf(23,24,25,26,27,29,30) }
            assertEquals(2, queued.get().season)
            await("Selection sheet closes before reopening options") { find { it.className == "android.widget.EditText" } == null && find { it.text?.toString() == "Episode options" } != null }
            click("Episode options")
            await("Episode actions reopen") { find { it.text?.toString() == "Download from this episode onward" } != null }
            click("Download from this episode onward")
            await("Remaining download includes the selected episode") { queued.get()?.fromEpisode == 23 }
            assertEquals(2, queued.get().season)
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
