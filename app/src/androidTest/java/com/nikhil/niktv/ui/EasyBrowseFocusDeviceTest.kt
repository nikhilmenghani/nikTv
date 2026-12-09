package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.EasyBrowseEntry
import com.nikhil.niktv.discovery.EasyBrowseTile
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import org.junit.Test

/** Focus redraw and metadata arrival must not detach a surviving Easy card. */
class EasyBrowseFocusDeviceTest {
    @Test fun easyCardsRetainFocusAcrossHighlightMetadataAndDirectionalTraversal() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val requests = List(2) { FocusRequester() }
        val events = CopyOnWriteArrayList<String>()
        val last = BooleanArray(2)
        var loaded by mutableStateOf(false)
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
        fun owner(label: String): AccessibilityNodeInfo? {
            var n = node(label)
            while (n != null && !n.isClickable) n = n.parent
            return n
        }
        fun focused(label: String) = owner(label)?.isFocused == true
        fun bounds(label: String) = Rect().also { checkNotNull(owner(label)).getBoundsInScreen(it) }
        fun await(label: String, check: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 5000
            while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(25) }
            NavigationAuditEvidence.capture("easy-card-focus-failure")
            fail(label)
        }
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                Column(Modifier.fillMaxSize().padding(24.dp).initialFocusEntry(requests[0]),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (index in 0..1) EasyBrowseTile(EasyBrowseEntry("card-$index", "Easy card $index", Icons.Default.Tv,
                        subtitle = if (loaded) "Metadata ready" else "Loading metadata"), {},
                        Modifier.focusRequester(requests[index]).onFocusChanged {
                            if (last[index] != it.isFocused) {
                                last[index] = it.isFocused
                                events += "$index:${it.isFocused}"
                            }
                        })
                }
            } } }
            await("First Easy card receives focus") { focused("Easy card 0") }
            ins.waitForIdleSync()
            val first = bounds("Easy card 0")
            val second = bounds("Easy card 1")
            NavigationAuditEvidence.capture("easy-card-first-focused")
            events.clear()
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches the next Easy card") { focused("Easy card 1") }
            ins.waitForIdleSync()
            ins.runOnMainSync { loaded = true }
            await("Metadata updates without dropping focus") { node("Metadata ready") != null && focused("Easy card 1") }
            ins.waitForIdleSync()
            assertEquals(second, bounds("Easy card 1"))
            assertEquals("Highlight/metadata redraw must not create a transient focus loss", listOf("0:false", "1:true"), events.toList())
            NavigationAuditEvidence.capture("easy-card-second-focused")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("Up returns to the previous Easy card") { focused("Easy card 0") }
            ins.waitForIdleSync()
            assertEquals(first, bounds("Easy card 0"))
            assertEquals(listOf("0:false", "1:true", "1:false", "0:true"), events.toList())
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
