package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.InputDevice
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.components.*
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.CategoryBrowseMode
import org.junit.Assert.*
import org.junit.Test

class LiveCategoryFilterNavigationDeviceTest {
    private val providerCount = mutableIntStateOf(41)
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (index in 0 until n.childCount) walk(n.getChild(index))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun focused(label: String): Boolean {
        var n = node(label)
        while (n != null) { if (n.isFocused) return true; n = n.parent }
        return false
    }
    private fun await(label: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 6000
        while (!check() && SystemClock.uptimeMillis() < deadline) Thread.sleep(30)
        if (!check()) NavigationAuditEvidence.capture("category-filter-failure-$label")
        assertTrue(label, check())
    }
    private fun key(code: Int, expected: String) {
        ins.sendKeyDownUpSync(code)
        await("D-pad reaches $expected") { focused(expected) }
        var n = node(expected)
        while (n != null && !n.isFocusable) n = n.parent
        val bounds = android.graphics.Rect().also { n?.getBoundsInScreen(it) }
        assertTrue("Focused $expected is visible", bounds.height() > 0)
    }
    private fun fixture(content: @Composable () -> Unit, test: () -> Unit) {
        val c = ins.targetContext
        check(c.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(c, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { content() } } }
            test()
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun browseGridKeepsDirectionAndReturnsToItsTrigger() = fixture({
        var mode by remember { mutableStateOf(CategoryBrowseMode.COLLECTIONS) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            CategoryBrowseControls(mode, "", { mode = it }, {}, {})
        }
    }) {
        await("Browse control attached") { node("Browse by") != null }
        var n = node("Browse by")
        while (n != null && !n.isFocusable) n = n.parent
        assertTrue(n?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Selected mode focused") { focused("Collections") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "My collections")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Region")
        key(KeyEvent.KEYCODE_DPAD_LEFT, "Language")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Genre & theme")
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Service & network")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Provider categories")
        key(KeyEvent.KEYCODE_DPAD_LEFT, "Quality")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Done")
        key(KeyEvent.KEYCODE_DPAD_UP, "Quality")
        NavigationAuditEvidence.capture("browse-grid-quality-focused")
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Selection returns to Browse by") { node("Done") == null && focused("Browse by") }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Reopen selected offscreen mode") { focused("Quality") }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        await("Back returns to Browse by") { node("Done") == null && focused("Browse by") }
    }

    @Test fun touchOpeningThenDpadClosingRestoresBrowseInsteadOfTopMenu() = fixture({
        val registered = remember { FocusRequester() }
        val header = remember { SharedDiscoveryHeader() }
        CompositionLocalProvider(LocalSharedDiscoveryHeader provides header) {
            DiscoveryLibraryScreen(NikTvState(), DiscoveryLibraryDestination.LIVE_TV, {}, {}, {}, content = {
                RegisterLibraryBodyEntry(registered)
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                    modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Text("Registered media entry", Modifier.focusRequester(registered).focusable())
                    }
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        CategoryBrowseControls(CategoryBrowseMode.COLLECTIONS, "", {}, {}, {})
                    }
                }
            })
        }
    }) {
        await("Production library menu focused") { focused("Live TV") }
        val bounds = android.graphics.Rect().also { node("Browse by")!!.getBoundsInScreen(it) }
        ins.setInTouchMode(true)
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try { assertTrue(ins.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        await("Touch opens selected option") { node("Done") != null }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("D-pad mode enters the selected option") { focused("Collections") || focused("My collections") }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        await("Touch opener restored after D-pad Back") { node("Done") == null && focused("Browse by") }
        key(KeyEvent.KEYCODE_DPAD_UP, "Registered media entry")
        key(KeyEvent.KEYCODE_DPAD_UP, "Live TV")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Registered media entry")
    }

    @Test fun longProviderGridScrollsBothWaysAndFooterReturnsToExactChoice() = fixture({
        CollectionGridDialog("Filter English", "Content, provider categories and quality", Icons.Default.Tune,
            (0 until providerCount.intValue).map { index -> CollectionGridChoice("source-$index", "Provider category $index",
                index == 30, "Provider categories") {} }, "source-30", {},
            listOf(CollectionGridAction("Subcategories") {}, CollectionGridAction("Close") {}))
    }) {
        await("Selected provider entry focused") { focused("Provider category 30") }
        key(KeyEvent.KEYCODE_DPAD_LEFT, "Provider category 30")
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Provider category 31")
        ins.runOnMainSync { providerCount.intValue = 43 }
        ins.waitForIdleSync()
        assertTrue("Late categories do not reset selection to the initial item", focused("Provider category 31"))
        repeat(4) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN) }
        await("Rapid Down preserves all four requested rows") { focused("Provider category 39") }
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Provider category 41")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Provider category 42")
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Provider category 42")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Subcategories")
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Close")
        key(KeyEvent.KEYCODE_DPAD_UP, "Provider category 42")
        NavigationAuditEvidence.capture("provider-grid-last-focused")
        for (index in 40 downTo 0 step 2) key(KeyEvent.KEYCODE_DPAD_UP, "Provider category $index")
        key(KeyEvent.KEYCODE_DPAD_UP, "Provider category 0")
        NavigationAuditEvidence.capture("provider-grid-first-focused")
    }
}
