package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Production sheet, synthetic actions; never opens a stream or reads profiles. */
class TileActionSheetDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun find(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null || !node.refresh()) return null
            if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
            for (i in 0 until node.childCount) walk(node.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun closeBounds(): Rect = Rect().also {
        checkNotNull(find("Close tile options")).getBoundsInScreen(it)
    }
    private fun await(condition: () -> Boolean) {
        val until = android.os.SystemClock.uptimeMillis() + 8000
        while (android.os.SystemClock.uptimeMillis() < until) {
            if (condition()) return
            Thread.sleep(50)
        }
        fail("Sheet did not reach the expected state")
    }
    @Test fun continueWatchingLongTitleAndActionsWrapWithoutClipping() = checkLongTitle(false)
    @Test fun movieBoxResultKeepsTheFullTitleAndYear() = checkLongTitle(true)

    private fun checkLongTitle(catalogue: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        check(ins.targetContext.packageName.endsWith(".regression"))
        val title = "Mission: Impossible – Dead Reckoning Part One · Behind the Scenes and Extended Interviews"
        val action = if (catalogue) "2023 · Movie" else "Remove from Continue Watching"
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                if (catalogue) {
                    val item = com.nikhil.niktv.data.MovieBoxCatalogueItem("fixture", title, 2023, false)
                    MovieBoxCatalogueSheet(MovieBoxCatalogueState("Mission", items = listOf(item)), {}, {}, {})
                } else TileActionSheet(title, {}) {
                    TileSheetAction(action, Icons.Default.Info) {}
                    repeat(12) { TileSheetAction("Media option $it", Icons.Default.Info) {} }
                }
            } } }
            await { find(action) != null && find(title) != null }
            Thread.sleep(650)
            NavigationAuditEvidence.capture(if (catalogue) "catalogue-long-title" else "continue-long-title")
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            ins.runOnMainSync {
                fun visit(view: android.view.View) {
                    if (view is androidx.compose.ui.platform.ViewRootForTest && view.hasWindowFocus()) {
                        view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).forEach { node ->
                            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                        }
                    }
                    if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                }
                android.view.inspector.WindowInspector.getGlobalWindowViews().forEach(::visit)
            }
            for (label in listOf(title, action)) {
                val layout = layouts.first { it.layoutInput.text.text == label }
                assertFalse("Clipped text: $label", layout.multiParagraph.height > layout.size.height + 1f ||
                    (0 until layout.lineCount).any { layout.isLineEllipsized(it) || layout.getLineRight(it) > layout.size.width + 1f })
            }
        } finally { ins.runOnMainSync { host.finish() } }
    }
    @Test fun dpadScrollsActionsWithoutDraggingSheetAndRowsKeepEqualHeights() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val heights = java.util.concurrent.ConcurrentHashMap<Int, Int>()
        val widths = java.util.concurrent.ConcurrentHashMap<Int, Int>()
        val clicks = java.util.concurrent.atomic.AtomicInteger()
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme {
                var open by remember { mutableStateOf(true) }
                if (open) TileActionSheet("Friends", { open = false }) {
                    repeat(8) { index ->
                        TileSheetAction("Option $index", Icons.Default.Info,
                            modifier = Modifier.onGloballyPositioned {
                                heights[index] = it.size.height; widths[index] = it.size.width
                            },
                            supportingText = if (index % 2 == 0) null else
                                "Choose a server and video quality. A longer description wraps inside the same card.") {
                            clicks.incrementAndGet()
                        }
                    }
                }
            } } }
            await { find("Close tile options") != null && heights.size == 8 }
            // Wait for the sheet's entrance animation, not for a focus correction.
            Thread.sleep(650)
            var close = find("Close tile options")
            while (close != null && !close.isFocusable) close = close.parent
            assertTrue(checkNotNull(close).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            ins.waitForIdleSync()
            val anchor = closeBounds()
            assertEquals("Descriptions must not resize individual cards", 1, heights.values.toSet().size)
            val density = ins.targetContext.resources.displayMetrics.density
            assertTrue("Wide sheets should remain compact", widths.values.max() <= 560 * density)
            for (direction in listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP)) {
                repeat(9) {
                    ins.sendKeyDownUpSync(direction)
                    val until = android.os.SystemClock.uptimeMillis() + 300
                    do {
                        ins.waitForIdleSync()
                        assertEquals("Up/Down must not move the sheet header, even during focus scrolling", anchor, closeBounds())
                        Thread.sleep(25)
                    } while (android.os.SystemClock.uptimeMillis() < until)
                }
                val suffix = if (direction == KeyEvent.KEYCODE_DPAD_DOWN) "last" else "first"
                NavigationAuditEvidence.capture("tile-sheet-$suffix")
                // Fire OS prevents ADB from reading even the debug app's external
                // cache; keep this fixture's visual evidence accessible via run-as.
                val image = checkNotNull(ins.uiAutomation.takeScreenshot())
                try {
                    java.io.File(ins.targetContext.cacheDir, "tile-sheet-$suffix.png").outputStream().use {
                        image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                    }
                } finally { image.recycle() }
            }
            assertEquals("Directional navigation cannot activate an option", 0, clicks.get())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await { find("Close tile options") == null }
        } finally { ins.runOnMainSync { host.finish() } }
    }
}
