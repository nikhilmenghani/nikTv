package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/** Native focus paint, input switching and real shared Settings controls; no remote services. */
class SettingsThemeDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { ins.waitForIdleSync(); if (condition()) return; SystemClock.sleep(40) }
        NavigationAuditEvidence.capture("settings-theme-failure")
        assertTrue(message, condition())
    }
    private fun target(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label) return n
            repeat(n.childCount) { find(n.getChild(it))?.let { return it } }
            return null
        }
        var node = find(ins.uiAutomation.rootInActiveWindow)
        while (node != null && !node.isFocused && !node.isClickable && node.parent != null) node = node.parent
        return node
    }
    private fun edgeWhites(rect: Rect, density: Float): Int {
        val shot = requireNotNull(ins.uiAutomation.takeScreenshot())
        try {
            var whites = 0
            for (y in rect.top until (rect.top + 5 * density).toInt().coerceAtMost(shot.height)) {
                for (x in rect.left + rect.width()/4 until rect.right - rect.width()/4) {
                    val c = shot.getPixel(x,y)
                    if (android.graphics.Color.red(c) > 220 && android.graphics.Color.green(c) > 220 && android.graphics.Color.blue(c) > 220) whites++
                }
            }
            return whites
        } finally { shot.recycle() }
    }
    @Test fun settingsFocusUsesTheControlShapeAndDisappearsOnTouch() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        for (wide in listOf(false, true)) {
            val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
            val host = ins.startActivitySync(Intent(ins.targetContext,type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
            val row = FocusRequester()
            val choice = FocusRequester()
            val inputMode = AtomicReference<InputMode>()
            try {
                ins.runOnMainSync { host.setContent { SettingsInteractionTheme(colorScheme = NikColors) {
                    val input = LocalInputModeManager.current.inputMode
                    SideEffect { inputMode.set(input) }
                    CompositionLocalProvider(LocalSamsungSettingsStyle provides true, LocalRemoteFocusColor provides Color.White) {
                        Column(Modifier.fillMaxSize().background(NikDesign.settingsBackground).safeDrawingPadding().padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            SamsungSettingsTopBar("Settings", {})
                            Surface(shape = NikDesign.samsungSettingsGroupShape,color = NikDesign.samsungSettingsSurface) {
                                Column(Modifier.padding(6.dp)) {
                                    SettingsControlRow("Gesture controls", value = "Off", modifier = Modifier.focusRequester(row), onClick = {})
                                    SettingsChoiceRow(Modifier.fillMaxWidth()) {
                                        SettingsChoiceButton(true, {}, modifier = Modifier.focusRequester(choice)) { Text("Standard") }
                                        SettingsChoiceButton(false, {}) { Text("Easy") }
                                    }
                                }
                            }
                            SettingsSearchDock(true,rememberTextFieldState(), {}, {}, {}, remember { FocusRequester() },remember { FocusRequester() },showKeyboardOnEntry = false)
                        }
                    }
                } } }
                for ((label,requester) in listOf("Gesture controls" to row,"Standard" to choice)) {
                    ins.setInTouchMode(false)
                    ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
                    ins.runOnMainSync { requester.requestFocus() }
                    await("Directional focus reaches $label") { inputMode.get() == InputMode.Keyboard && target(label)?.isFocused == true }
                    val rect = Rect().also { target(label)!!.getBoundsInScreen(it) }
                    await("D-pad draws a border inside $label") { edgeWhites(rect,host.resources.displayMetrics.density) > 20 }
                    NavigationAuditEvidence.capture("settings-themed-dpad-$wide-$label")
                    val at = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val e = MotionEvent.obtain(at,SystemClock.uptimeMillis(),action,rect.centerX().toFloat(),rect.centerY().toFloat(),0)
                        e.source = InputDevice.SOURCE_TOUCHSCREEN
                        try { assertTrue(ins.uiAutomation.injectInputEvent(e,true)) } finally { e.recycle() }
                    }
                    await("Touch hides the retained outline on $label") { inputMode.get() == InputMode.Touch && edgeWhites(rect,host.resources.displayMetrics.density) == 0 }
                    NavigationAuditEvidence.capture("settings-themed-touch-$wide-$label")
                }
            } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
        }
    }
}
