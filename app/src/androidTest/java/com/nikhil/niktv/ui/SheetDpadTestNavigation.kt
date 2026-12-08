package com.nikhil.niktv.ui

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue

/** Follow current laid-out geometry rather than assuming an option menu has one column. */
internal fun navigateSheetDpadTo(label: String) {
    val ins = InstrumentationRegistry.getInstrumentation()
    fun nodes(): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { n ?: return; result += n; repeat(n.childCount) { visit(n.getChild(it)) } }
        visit(ins.uiAutomation.rootInActiveWindow)
        return result
    }
    fun button(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var item = n
        while (item != null && !item.isFocusable) item = item.parent
        return item
    }
    val deadline = SystemClock.uptimeMillis() + 6000
    while (SystemClock.uptimeMillis() < deadline) {
        ins.waitForIdleSync()
        val all = nodes()
        val target = button(all.firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label })
        if (target?.isFocused == true) return
        val focused = all.firstOrNull { it.isFocused }
        val from = Rect().also { focused?.getBoundsInScreen(it) }
        val to = Rect().also { target?.getBoundsInScreen(it) }
        val direction = when {
            target == null || from.isEmpty -> KeyEvent.KEYCODE_DPAD_DOWN
            to.top >= from.bottom -> KeyEvent.KEYCODE_DPAD_DOWN
            to.bottom <= from.top -> KeyEvent.KEYCODE_DPAD_UP
            to.centerX() > from.centerX() -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> KeyEvent.KEYCODE_DPAD_LEFT
        }
        ins.sendKeyDownUpSync(direction)
        SystemClock.sleep(100)
    }
    NavigationAuditEvidence.capture("sheet-dpad-failure")
    assertTrue("D-pad could not reach $label", false)
}
