package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class PlayerQueueNavigationTest {
    @org.junit.Before fun enableRemoteInput() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun focused(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null || !node.refresh()) return null
        if (node.isFocused) return node
        for (index in 0 until node.childCount) focused(node.getChild(index))?.let { return it }
        return null
    }
    private fun bounds(): Rect? = focused(instrumentation.uiAutomation.rootInActiveWindow)?.let {
        Rect().also(it::getBoundsInScreen)
    }
    private fun key(code: Int) = instrumentation.sendKeyDownUpSync(code)

    @Test fun retryLoadingFitsListAndGridAndRetainsItsFocusBounds() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        fun find(text: String, node: AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.text?.toString() == text) return node
            for (index in 0 until node.childCount) find(text, node.getChild(index))?.let { return it }
            return null
        }
        fun await(message: String, condition: () -> Boolean) {
            val until = android.os.SystemClock.uptimeMillis() + 8000
            while (android.os.SystemClock.uptimeMillis() < until) {
                if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
                if (condition()) return
                Thread.sleep(50)
            }
            fail(message)
        }
        for (layout in listOf("LIST", "GRID")) {
            val host = instrumentation.startActivitySync(Intent(context, PlayerQueueRegressionActivity::class.java)
                .putExtra("retryLoading", true).putExtra("layout", layout).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            data class RetryGeometry(val card: Rect, val label: Rect, val focused: Boolean)
            fun geometry(): RetryGeometry? {
                var result: RetryGeometry? = null
                instrumentation.runOnMainSync {
                    fun visit(view: android.view.View) {
                        if (view is ViewRootForTest) {
                            val nodes = view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
                            val label = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Text).orEmpty()
                                .any { text -> text.text == "Retry loading" } }
                            var owner = label
                            while (owner != null && owner.config.getOrNull(SemanticsActions.OnClick) == null) owner = owner.parent
                            if (label != null && owner != null) {
                                fun rect(node: androidx.compose.ui.semantics.SemanticsNode) = node.boundsInWindow.let {
                                    Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
                                }
                                val card = rect(owner)
                                result = RetryGeometry(card, rect(label), nodes.any {
                                    it.config.getOrNull(SemanticsProperties.Focused) == true && rect(it) == card
                                })
                            }
                        }
                        if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                    }
                    visit(host.window.decorView)
                }
                return result
            }
            try {
                await("Retry appears after failed automatic append in $layout") { find("Retry loading") != null }
                // The panel reveals horizontally. Wait for its rendered bounds,
                // not a cached Fire OS accessibility child from an earlier frame.
                val before = UiGeometrySettler.stableBounds(instrumentation, host,
                    readBounds = { geometry()?.card }, ready = {
                        geometry()?.let { !it.label.isEmpty && it.card.contains(it.label) } == true
                    })
                val screenshot = instrumentation.uiAutomation.takeScreenshot()
                try { java.io.File(context.filesDir, "queue-retry-$layout.png").outputStream().use {
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                } } finally { screenshot.recycle() }
                val text = requireNotNull(geometry()).label
                assertTrue("Retry label is visible in $layout", !text.isEmpty)
                assertTrue("Retry label fits inside its card in $layout: label=$text card=$before", before.contains(text))
                assertTrue("Retry label has a full text line in $layout: $text", text.height() >= 16 * context.resources.displayMetrics.density)
                await("Queue has an initial D-pad target in $layout") { bounds() != null }
                repeat(if (layout == "LIST") 3 else 1) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
                await("D-pad reaches Retry in $layout") { geometry()?.focused == true }
                assertEquals("Focusing Retry keeps the same bounds in $layout", before, geometry()?.card)
                val focusedScreenshot = instrumentation.uiAutomation.takeScreenshot()
                try { java.io.File(context.filesDir, "queue-retry-$layout-focused.png").outputStream().use {
                    focusedScreenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                } } finally { focusedScreenshot.recycle() }
                assertFalse("Navigation does not play media", PlayerQueueRegressionActivity.selected)
            } finally { instrumentation.runOnMainSync { host.finish() } }
        }
    }

    @Test fun touchRailEdgesKeepBordersAndNavigateToTheCorrectChannel() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        instrumentation.setInTouchMode(false)
        val activity = instrumentation.startActivitySync(Intent(context, PlayerQueueRegressionActivity::class.java)
            .putExtra("touchRail", true).putExtra("phone", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun capture(name: String) {
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            java.io.File(context.externalCacheDir, name).outputStream().use {
                screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            screenshot.recycle()
        }
        try {
            val deadline = System.currentTimeMillis() + 8000
            while (bounds() == null && System.currentTimeMillis() < deadline) Thread.sleep(100)
            Thread.sleep(350)
            val first = requireNotNull(bounds())
            capture("queue-first-edge.png")
            repeat(3) { key(KeyEvent.KEYCODE_DPAD_RIGHT); Thread.sleep(200) }
            val last = requireNotNull(bounds())
            assertTrue("Fourth tile must remain fully on screen", last.right < context.resources.displayMetrics.widthPixels)
            capture("queue-last-edge.png")
            assertFalse("Focusing edge tiles must not select a channel", PlayerQueueRegressionActivity.selected)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            val selectedDeadline = System.currentTimeMillis() + 4000
            while (PlayerQueueRegressionActivity.selectedId != "3" && System.currentTimeMillis() < selectedDeadline) Thread.sleep(100)
            assertEquals("Three Right presses must reach the fourth tile", "3", PlayerQueueRegressionActivity.selectedId)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun layoutToggleKeepsTheBrowsedChannelAndDoesNotPlayIt() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        instrumentation.setInTouchMode(false)
        val activity = instrumentation.startActivitySync(Intent(context, PlayerQueueRegressionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun await(message: String, condition: () -> Boolean) {
            val deadline = System.currentTimeMillis() + 8000L
            while (System.currentTimeMillis() < deadline) { if (condition()) return; Thread.sleep(100) }
            fail(message)
        }
        fun find(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
            if (node == null || !node.refresh()) return null
            if (node.text?.toString() == label) return node
            for (index in 0 until node.childCount) find(node.getChild(index), label)?.let { return it }
            return null
        }
        try {
            await("Queue must focus its first tile") { bounds() != null }
            Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_UP)
            Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Header toggles to list") { PlayerQueuePreferences.layout(context) == PlayerQueueLayout.LIST }
            assertFalse(PlayerQueueRegressionActivity.selected)
            Thread.sleep(200)
            repeat(2) { index ->
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                val expected = if (index == 0) PlayerQueueLayout.GRID else PlayerQueueLayout.LIST
                await("Repeated OK must toggle without leaving the header") { PlayerQueuePreferences.layout(context) == expected }
                Thread.sleep(200)
                assertFalse("Toggling must never play a channel", PlayerQueueRegressionActivity.selected)
            }
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            java.io.File(context.externalCacheDir, "channel-list-toggle.png").outputStream().use {
                screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            screenshot.recycle()
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("List must retain the browsed channel") { PlayerQueueRegressionActivity.selectedId == "1" }
            var button = requireNotNull(find(instrumentation.uiAutomation.rootInActiveWindow, "Tiles"))
            while (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) button = requireNotNull(button.parent)
            await("Header switches back to tiles") { PlayerQueuePreferences.layout(context) == PlayerQueueLayout.GRID }
            Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("Grid must retain the same channel", "1", PlayerQueueRegressionActivity.selectedId)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun horizontalNavigationKeepsScrolledRowStill() {
        val context = instrumentation.targetContext
        assertTrue(context.packageName.endsWith(".regression"))
        val activity = instrumentation.startActivitySync(
            Intent(context, PlayerQueueRegressionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            val deadline = System.currentTimeMillis() + 10000
            while (bounds() == null && System.currentTimeMillis() < deadline) Thread.sleep(100)
            repeat(5) { key(KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(400) }
            val before = requireNotNull(bounds())
            assertTrue("Focus must be on a compact card", before.height() < 250)
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            Thread.sleep(200)
            assertEquals("Left at the first column must not navigate down", before, bounds())
            repeat(4) { move ->
                key(if (move % 2 == 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                repeat(20) {
                    bounds()?.let { current ->
                        assertTrue("Focused row bounced: before=$before current=$current", kotlin.math.abs(current.top - before.top) <= 2)
                    }
                    Thread.sleep(20)
                }
            }
            assertFalse("Navigation must not start a channel", PlayerQueueRegressionActivity.selected)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun listUsesVerticalNavigationAndLeftCloses() {
        val context = instrumentation.targetContext
        assertTrue(context.packageName.endsWith(".regression"))
        val activity = instrumentation.startActivitySync(Intent(context, PlayerQueueRegressionActivity::class.java)
            .putExtra("layout", "LIST").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            val deadline = System.currentTimeMillis() + 10000
            while (bounds() == null && System.currentTimeMillis() < deadline) Thread.sleep(100)
            val first = requireNotNull(bounds())
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            Thread.sleep(400)
            val second = requireNotNull(bounds())
            assertTrue("List moves down one item", second.top > first.top)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            Thread.sleep(200)
            assertNotEquals("Right opens the fixed layout control", second, bounds())
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            Thread.sleep(200)
            assertEquals("Layout control Down restores the browsed channel", second, bounds())
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            Thread.sleep(300)
            assertTrue("Left closes the side panel", activity.isFinishing || activity.isDestroyed)
            assertFalse(PlayerQueueRegressionActivity.selected)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun pinned65KeepsItsProviderPositionBetween64And66() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val activity = instrumentation.startActivitySync(Intent(context, PlayerQueueRegressionActivity::class.java)
            .putExtra("layout", "LIST").putExtra("pinnedId", "65").putExtra("playingId", "64")
            .putExtra("browseHandoff", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun awaitSelection(id: String, index: Int) {
            val until = System.currentTimeMillis() + 8000
            while (System.currentTimeMillis() < until) {
                if (PlayerQueueRegressionActivity.selectedId == id && PlayerQueueRegressionActivity.selectedIndex == index) return
                Thread.sleep(80)
            }
            fail("Expected channel $id at index $index; got ${PlayerQueueRegressionActivity.selectedId} at ${PlayerQueueRegressionActivity.selectedIndex}")
        }
        try {
            val until = System.currentTimeMillis() + 8000
            while (bounds() == null && System.currentTimeMillis() < until) Thread.sleep(100)
            Thread.sleep(350)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitSelection("64", 65)
            key(KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitSelection("65", 66)
            key(KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(200)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitSelection("66", 67)
            // Move back through the provider rows to the pinned shortcut at index zero.
            repeat(67) { key(KeyEvent.KEYCODE_DPAD_UP); Thread.sleep(220) }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitSelection("65", 0)
            key(KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(250)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitSelection("0", 1) // The shortcut must not be followed by another copy of channel 65.
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

}
