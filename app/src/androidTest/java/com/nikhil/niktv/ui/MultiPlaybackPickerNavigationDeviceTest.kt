package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Real split-player picker and native remote input; metadata is an in-memory fixture. */
class MultiPlaybackPickerNavigationDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = ins.runOnMainSync(action)
    private fun focused(): String? {
        var result: String? = null
        main {
            fun visit(view: View) {
                if (view is ViewRootForTest) for (node in view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)) {
                    if (node.config.getOrNull(SemanticsProperties.Focused) == true) {
                        val value = node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                            ?: node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                        if (value != null) result = value
                    }
                }
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
        }
        return result
    }
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (condition()) return; SystemClock.sleep(40) }
        NavigationAuditEvidence.capture("multi-picker-failure")
        assertTrue(message, condition())
    }
    private fun key(key: Int) { ins.sendKeyDownUpSync(key); ins.waitForIdleSync() }
    private fun bounds(label: String): Rect? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun find(n: android.view.accessibility.AccessibilityNodeInfo?): Rect? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return Rect().also(n::getBoundsInScreen)
            repeat(n.childCount) { find(n.getChild(it))?.let { return it } }
            return null
        }
        return find(ins.uiAutomation.rootInActiveWindow)
    }
    /** Focus can arrive before lazy bring-into-view finishes its scroll animation. */
    private fun settledBounds(label: String): Rect {
        var last: Rect? = null
        var stableSince = SystemClock.uptimeMillis()
        await("$label settles in its viewport") {
            val current = bounds(label)
            if (current == null || current != last) {
                last = current
                stableSince = SystemClock.uptimeMillis()
            }
            current != null && SystemClock.uptimeMillis() - stableSince >= 180
        }
        return requireNotNull(last)
    }
    @Test fun backFromDeepChannelCategoryRestoresItsRowAndViewport() = verify(false)
    @Test fun categoriesActionRestoresItsRowWithoutAnotherLookup() = verify(true)
    private fun verify(useCategoriesButton: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as LandscapeSearchFixtureHostActivity
        val categories = (1..30).map { Category("category-$it", "Fixture category $it", CatalogType.LIVE_TV) }
        val categoryCalls = AtomicInteger(); val channelCalls = AtomicInteger()
        val environment = MultiPlaybackEnvironment({ categoryCalls.incrementAndGet(); categories }, { _, page ->
            channelCalls.incrementAndGet()
            PortalCatalogPage((1..10).map { MediaItem("channel-$it", "Fixture channel $it", null, null) }, page, false)
        }, { error("Navigation must not resolve or play media") })
        val cache = MultiPlaybackBrowseState()
        val trace = CopyOnWriteArrayList<String>()
        var sampling = false
        val frame = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!sampling) return
                // Already on the UI thread, so collect through the same helper after this frame.
                WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach { root ->
                    fun visit(v: View) {
                        if (v is ViewRootForTest) v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).forEach { n ->
                            if (n.config.getOrNull(SemanticsProperties.Focused) == true) {
                                val label = n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                                    ?: n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                                if (label != null) trace += label
                            }
                        }
                        if (v is ViewGroup) repeat(v.childCount) { visit(v.getChildAt(it)) }
                    }
                    visit(root)
                }
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        try {
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                MultiPlaybackChannelPicker(environment, cache, emptySet(), onDismiss = {}, onSelect = { fail("No playback") })
            } } }
            await("Picker initially focuses its Close control") { focused() == "Close channel picker" }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("First category is reachable") { focused() == "Fixture category 1" }
            settledBounds("Fixture category 1")
            for (index in 2..22) {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches category $index before the next key") { focused() == "Fixture category $index" }
                settledBounds("Fixture category $index")
            }
            val before = settledBounds("Fixture category 22")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Category channels have loaded") { bounds("Fixture channel 1") != null }
            await("Category entry focuses stable Close") { focused() == "Close channel picker" }
            if (useCategoriesButton) {
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Categories action is reachable") { focused() == "Categories" }
            } else {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Channel receives D-pad focus") { focused() == "Fixture channel 1" }
            }
            main { sampling = true; Choreographer.getInstance().postFrameCallback(frame) }
            key(if (useCategoriesButton) KeyEvent.KEYCODE_DPAD_CENTER else KeyEvent.KEYCODE_BACK)
            await("Return restores exact category") { focused() == "Fixture category 22" }
            val after = settledBounds("Fixture category 22")
            SystemClock.sleep(300)
            main { sampling = false; Choreographer.getInstance().removeFrameCallback(frame) }
            assertEquals("Returning preserves settled category viewport", before, after)
            assertFalse("Return must not flash Close: $trace", trace.any { it == "Close channel picker" })
            assertEquals("Categories are cached across nested return", 1, categoryCalls.get())
            assertEquals("Back does not refetch channels", 1, channelCalls.get())
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Immediate Up moves from restored category") { focused() == "Fixture category 21" }
            NavigationAuditEvidence.capture("multi-picker-category-return-${if (useCategoriesButton) "action" else "back"}")
        } finally { main { sampling = false; Choreographer.getInstance().removeFrameCallback(frame); host.finish() }; ins.setInTouchMode(true) }
    }

    @Test fun missingCurrentCategoryReturnsToCloseAndStillAllowsBrowsing() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as LandscapeSearchFixtureHostActivity
        val existing = Category("enabled", "Available category", CatalogType.LIVE_TV)
        val initial = MediaItem("current", "Current channel", null, null, portalCategoryId = "removed")
        val environment = MultiPlaybackEnvironment({ listOf(existing) }, { _, page -> PortalCatalogPage(listOf(initial), page, false) }, { error("No playback") })
        try {
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                MultiPlaybackChannelPicker(environment, MultiPlaybackBrowseState(), emptySet(), initial, {}, {})
            } } }
            await("Current channel initially focused") { focused() == "Current channel" }
            key(KeyEvent.KEYCODE_BACK)
            await("Unavailable category falls back to Close") { focused() == "Close channel picker" && bounds("Available category") != null }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Fallback still permits browsing enabled categories") { focused() == "Available category" }
        } finally { main { host.finish() }; ins.setInTouchMode(true) }
    }
}
