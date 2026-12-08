package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class SeasonDropdownFocusDeviceTest {
    @Test fun touchPopupKeepsParentFocusOnSeasonAndReturnsThere() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val season = FocusRequester()
        val back = FocusRequester()
        val backFocused = mutableStateOf(false)
        val selected = mutableStateOf(2)
        var mode: androidx.compose.ui.input.InputMode? = null
        fun node(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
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
        fun await(message: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 5000
            while (!condition() && SystemClock.uptimeMillis() < end) Thread.sleep(30)
            assertTrue(message, condition())
        }
        fun tapSeason() {
            val r = Rect().also { requireNotNull(node("Season 2")).getBoundsInScreen(it) }
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, r.centerX().toFloat(), r.centerY().toFloat(), 0)
                try { ins.sendPointerSync(event) } finally { event.recycle() }
            }
        }
        try {
            ins.runOnMainSync { host.setContent {
                mode = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode
                MaterialTheme(colorScheme = NikColors) {
                    Column {
                        NikTvSecondaryActionButton({}, Modifier.focusRequester(back)
                            .onFocusChanged { backFocused.value = it.isFocused }) { Text("Back") }
                        SeriesSeasonDropdown(listOf(1, 2, 3), selected.value, season, choose = { selected.value = it })
                    }
                }
            } }
            await("Season trigger attached") { node("Season 2") != null }
            ins.setInTouchMode(false)
            ins.runOnMainSync { back.requestFocus() }
            await("Back initially focused") { backFocused.value }
            tapSeason()
            await("Touch opens season choices") { node("Season 1") != null }
            ins.waitForIdleSync()
            assertEquals("Touch must not be forced into keyboard focus mode", androidx.compose.ui.input.InputMode.Touch, mode)
            assertFalse("Back must not remain highlighted behind the menu", backFocused.value)
            NavigationAuditEvidence.capture("season-touch-selected")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Touch dismiss closes choices") { node("Season 1") == null }
            ins.setInTouchMode(false)
            await("Owner window regains focus before D-pad") { var ready = false; ins.runOnMainSync { ready = host.window.decorView.hasWindowFocus() }; ready }
            ins.runOnMainSync { season.requestFocus() }
            await("D-pad returns to season origin") { focused("Season 2") }
            assertFalse(backFocused.value)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("D-pad reopens with selected season focused") { focused("Season 2") && node("Season 1") != null }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("D-pad reaches next season") { focused("Season 3") }
            assertFalse(backFocused.value)
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
