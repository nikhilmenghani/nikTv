package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

/** Production category editor, local catalogue only: no profile writes or provider requests. */
class CategorySheetScrollDeviceTest {
    @Test fun touchScrollsCategoriesBothWaysWithoutDraggingOrDismissingEditor() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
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
        fun bounds(label: String) = Rect().also { checkNotNull(node(label)) { label }.getBoundsInScreen(it) }
        fun await(label: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 6000
            while (SystemClock.uptimeMillis() < end) { if (condition()) return; SystemClock.sleep(30) }
            NavigationAuditEvidence.capture("category-scroll-failure")
            fail(label)
        }
        var closed = false
        var saved = false
        try {
            ins.setInTouchMode(true)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                var open by remember { mutableStateOf(true) }
                if (open) {
                    val profile = remember { PortalProfile("Fixture", "https://fixture.invalid", "") }
                    CategoryManagerDialog(NikTvState(savedProfile = profile, categoryManagerType = CatalogType.LIVE_TV,
                        rawCategoriesByType = mapOf(CatalogType.LIVE_TV to (1..113).map {
                            Category("$it", "Fixture category $it", CatalogType.LIVE_TV)
                        }), categoryFilters = mapOf("${profile.cacheKey()}|LIVE_TV" to listOf("1"))),
                        close = { closed = true; open = false }, applyFilters = { saved = true })
                }
            } } }
            val heading = "IPTV Live TV categories"
            await("Editor opens") { node(heading) != null && node("Fixture category 1") != null && node("Save") != null }
            // Samsung settles the new sheet window's system insets after entry.
            // Establish geometry only once both anchors have stopped changing.
            var last = bounds(heading) to bounds("Save")
            var unchangedSince = SystemClock.uptimeMillis()
            await("Sheet entry and window insets settle before swiping") {
                if (node(heading) == null || node("Save") == null) return@await false
                val current = bounds(heading) to bounds("Save")
                if (current != last) { last = current; unchangedSince = SystemClock.uptimeMillis() }
                SystemClock.uptimeMillis() - unchangedSince >= 400
            }
            val header = bounds(heading)
            val footer = bounds("Save")
            val first = bounds("Fixture category 1")
            val x = first.centerX().toFloat()
            val upper = first.top + first.height() / 2f
            val lower = footer.top - first.height() * 3f
            assertTrue("Fixture has room to swipe inside its list", lower > upper + 60)
            fun swipe(from: Float, to: Float) {
                val start = SystemClock.uptimeMillis()
                fun send(action: Int, y: Float) {
                    val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
                    try { ins.sendPointerSync(e) } finally { e.recycle() }
                }
                send(MotionEvent.ACTION_DOWN, from)
                for (step in 1..12) {
                    SystemClock.sleep(20)
                    send(MotionEvent.ACTION_MOVE, from + (to - from) * step / 12)
                    fun stationary(label: String, expected: Rect, actual: Rect) {
                        assertEquals(label, expected.width(), actual.width())
                        assertEquals(label, expected.height(), actual.height())
                        val fixed = kotlin.math.abs(expected.top - actual.top) <= 2 && kotlin.math.abs(expected.left - actual.left) <= 2
                        if (!fixed) NavigationAuditEvidence.capture("category-scroll-movement")
                        assertTrue("$label: $expected -> $actual", fixed)
                    }
                    // Accessibility rounds fractional sheet-animation coordinates to pixels.
                    stationary("The editor header must stay fixed during touch scrolling", header, bounds(heading))
                    stationary("Save stays fixed during touch scrolling", footer, bounds("Save"))
                }
                send(MotionEvent.ACTION_UP, to)
                ins.waitForIdleSync()
                assertFalse("Scrolling cannot dismiss the category draft", closed)
            }
            swipe(lower, upper)
            await("Swiping up reveals later categories") { node("Fixture category 1") == null }
            NavigationAuditEvidence.capture("category-sheet-scrolled")
            repeat(3) { swipe(upper, lower) }
            await("Swiping down returns to the beginning") { node("Fixture category 1") != null }
            // Overscroll at the first row previously pulled the whole sheet down.
            repeat(2) { swipe(upper, lower) }
            assertTrue(kotlin.math.abs(header.top - bounds(heading).top) <= 2)
            assertTrue(kotlin.math.abs(footer.top - bounds("Save").top) <= 2)
            assertFalse(saved)
            NavigationAuditEvidence.capture("category-sheet-top-stable")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back still closes the editor") { closed }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
