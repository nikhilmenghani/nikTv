package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ProgressiveOptionSheetDeviceTest {
    @Test fun menusGrowBeforeWideningAndKeepFocusWhileScrolling() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        fun node(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
                if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
                repeat(n.childCount) { find(n.getChild(it))?.let { found -> return found } }
                return null
            }
            var found = find(ins.uiAutomation.rootInActiveWindow)
            while (found != null && !found.isFocusable) found = found.parent
            return found
        }
        fun bounds(label: String) = Rect().also { requireNotNull(node(label)).getBoundsInScreen(it) }
        fun await(message: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 8_000
            while (SystemClock.uptimeMillis() < end) {
                ins.waitForIdleSync()
                if (condition()) return
                SystemClock.sleep(30)
            }
            NavigationAuditEvidence.capture("progressive-failed")
            assertTrue(message, condition())
        }
        try {
            val widths = mutableListOf<Int>()
            for (stage in 1..3) {
                val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
                ins.runOnMainSync { host.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                var chosen = false
                try {
                    await("Landscape fixture window ready") {
                        val config = host.resources.configuration
                        val window = if (android.os.Build.VERSION.SDK_INT >= 30) host.windowManager.currentWindowMetrics.bounds
                            else Rect(0, 0, host.resources.displayMetrics.widthPixels, host.resources.displayMetrics.heightPixels)
                        host.hasWindowFocus() && config.screenWidthDp > config.screenHeightDp && window.width() > window.height()
                    }
                    val count = when (stage) { 1 -> 2; 2 -> if (host.resources.configuration.screenHeightDp >= 500) 12 else 6; else -> 30 }
                    ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                        val origin = remember { FocusRequester() }
                        var open by remember { mutableStateOf(false) }
                        var restore by remember { mutableStateOf(false) }
                        val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
                        fun close() { restore = true; open = false }
                        LaunchedEffect(restore, windowFocused) {
                            if (restore && windowFocused) { origin.requestFocus(); restore = false }
                        }
                        Column(Modifier.initialFocusEntry(origin)) {
                            NikTvSecondaryActionButton({ open = true }, Modifier.focusRequester(origin)) { Text("Open options") }
                        }
                        NikMenuSheet(open, ::close, title = "Progressive options") {
                            repeat(count) { index -> key(index) {
                                NikDropdownMenuItem({ Text("Option ${index + 1}") }, { chosen = true; close() })
                            } }
                        }
                    } } }
                    await("Origin rendered") { node("Open options") != null }
                    if (node("Open options")?.isFocused != true) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Origin ready") { node("Open options")?.isFocused == true }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Menu opens on the first action") { node("Option 1")?.isFocused == true }
                    UiGeometrySettler.stableBounds(ins, host, readBounds = { node("Option 1")?.let { bounds("Option 1") } },
                        ready = { node("Option 1")?.isFocused == true })
                    val first = bounds("Option 1")
                    val row = (1..minOf(count, 3)).filter { bounds("Option $it").top == first.top }
                    assertEquals("Progressive column count at stage $stage", stage, row.size)
                    widths += bounds("Close Progressive options").right - first.left
                    NavigationAuditEvidence.capture("progressive-stage-$stage")
                    ins.sendKeyDownUpSync(if (stage == 1) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("Adjacent option reachable") { node("Option 2")?.isFocused == true }
                    assertEquals(first.width(), bounds("Option 2").width())
                    if (stage == 3) {
                        repeat(9) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN) }
                        await("Last row reached") { (28..30).any { node("Option $it")?.isFocused == true } }
                        val closeBefore = bounds("Close Progressive options")
                        ins.setInTouchMode(true)
                        val last = bounds("Option 29")
                        val x = last.centerX().coerceAtLeast(first.left)
                        android.os.ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(
                            "input swipe $x ${last.top} $x ${first.top} 400")).use { it.readBytes() }
                        ins.waitForIdleSync()
                        assertNotNull(node("Close Progressive options"))
                        assertEquals("Body swipe keeps header fixed", closeBefore, bounds("Close Progressive options"))
                        ins.setInTouchMode(false)
                        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                        await("Directional input resumes after touch scrolling") {
                            (1..count).any { node("Option $it")?.isFocused == true }
                        }
                    }
                    assertFalse(chosen)
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    await("Back restores the origin") { node("Option 1") == null && node("Open options")?.isFocused == true }
                } finally { ins.runOnMainSync { host.finish() } }
            }
            assertTrue("Sheet widens with each added column: $widths", widths.zipWithNext().all { it.first < it.second })
        } finally { ins.setInTouchMode(true) }
    }
}
