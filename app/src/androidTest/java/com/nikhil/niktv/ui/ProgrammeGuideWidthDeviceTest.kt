package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.graphics.Color
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.LiveProgramme
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Test

class ProgrammeGuideWidthDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun control(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString()?.lines()?.contains(label) == true || n.contentDescription?.toString() == label) return n
            repeat(n.childCount) { visit(n.getChild(it))?.let { return it } }
            return null
        }
        var node = visit(ins.uiAutomation.rootInActiveWindow)
        while (node != null && !node.isFocusable && node.parent != null) node = node.parent
        return node
    }
    private fun await(message: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (!test() && SystemClock.uptimeMillis() < end) SystemClock.sleep(40)
        assertTrue(message, test())
    }
    @Test fun programmeRowsFillTheirSheetAndKeepTheHeaderReachable() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val television = ins.targetContext.isTvLikeDevice(ins.targetContext.resources.configuration)
        for (wide in if (television) listOf(true) else listOf(false, true)) {
            val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
            val host = ins.startActivitySync(Intent(ins.targetContext, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
            val now = System.currentTimeMillis()
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
                        PlayerLiveScheduleOverlay(MediaItem("guide", "Local channel", null, null,
                            liveSchedule = (0..19).map { i -> LiveProgramme("Programme $i", now + (i - 1) * 3_600_000L, now + (i + 1) * 3_600_000L) }), {})
                    }
                } } }
                await("Guide enters the current programme") { control("Programme 0")?.isFocused == true }
                val row = UiGeometrySettler.stableBounds(ins, host, {
                    control("Programme 0")?.let { item -> Rect().also(item::getBoundsInScreen) }
                }, ready = { control("Programme 0")?.isFocused == true })
                NavigationAuditEvidence.capture("programme-guide-header-$wide")
                val shot = requireNotNull(ins.uiAutomation.takeScreenshot())
                try {
                    val y = row.centerY()
                    val surfacePixels = (0 until shot.width).filter { x ->
                        val p = shot.getPixel(x, y); Color.red(p) > 15 && Color.green(p) > 15 && Color.blue(p) > 25
                    }
                    assertTrue(surfacePixels.isNotEmpty())
                    val padding = 24 * host.resources.displayMetrics.density
                    assertTrue("Guide must fill the left side of its sheet", row.left - surfacePixels.first() <= padding)
                    assertTrue("Guide must fill the right side of its sheet", surfacePixels.last() - row.right <= padding)
                } finally { shot.recycle() }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Up from the first programme reaches Close") { control("Close")?.isFocused == true }
                val close = Rect().also { requireNotNull(control("Close")).getBoundsInScreen(it) }
                assertTrue("Close $close aligns with programme rows $row", kotlin.math.abs(close.right - row.right) <= 3)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down returns to the first programme") { control("Programme 0")?.isFocused == true }
                for (index in 1..19) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Down reaches programme $index before the next key") { control("Programme $index")?.isFocused == true }
                }
                assertEquals("Scrolling keeps the header in place", close,
                    Rect().also { requireNotNull(control("Close")).getBoundsInScreen(it) })
                NavigationAuditEvidence.capture("programme-guide-full-width-$wide")
            } finally { ins.runOnMainSync { host.finish() } }
        }
        ins.setInTouchMode(true)
    }
}
