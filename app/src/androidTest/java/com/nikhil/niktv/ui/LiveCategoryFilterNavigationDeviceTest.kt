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

/** Two-column filter and wide-library return paths use a real landscape window. */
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
    private var fixtureHost: LandscapeSearchFixtureHostActivity? = null
    private fun fixture(content: @Composable () -> Unit, test: () -> Unit) {
        val c = ins.targetContext
        check(c.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(c, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as LandscapeSearchFixtureHostActivity
        fixtureHost = host
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { content() } } }
            test()
        } finally { fixtureHost = null; ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }

    @Test fun filterSheetMatchesItsContentWidthOnTablet() = compactFilter(false)
    @Test fun filterSheetMatchesItsContentWidthInTvLayout() = compactFilter(true)

    private fun compactFilter(tv: Boolean) = fixture({
        val config = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
        if (tv) config.uiMode = (config.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK.inv()) or
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config) {
            var open by remember { mutableStateOf(true) }
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawRect(androidx.compose.ui.graphics.Color.Black) }
                if (open) CollectionGridDialog("Filter channels", "ENGLISH | 24x7 ACTORS", Icons.Default.Tune,
                    listOf(CollectionGridChoice("all", "All channels", true, "Availability") {},
                        CollectionGridChoice("hide", "Hide flagged", false, "Availability") {},
                        CollectionGridChoice("flagged", "Flagged only", false, "Availability") {}),
                    "all", { open = false }, listOf(CollectionGridAction("Manage visibility") {},
                        CollectionGridAction("Done") { open = false }))
            }
        }
    }) {
        await("Filter selected entry focused") { focused("All channels") }
        Thread.sleep(650)
        fun bounds(label: String): android.graphics.Rect {
            var target = node(label)
            while (target != null && !target.isClickable && !target.isFocusable) target = target.parent
            return android.graphics.Rect().also { checkNotNull(target).getBoundsInScreen(it) }
        }
        NavigationAuditEvidence.capture("filter-sheet-${if (tv) "tv" else "tablet"}-bounds")
        val left = bounds("All channels"); val right = bounds("Hide flagged")
        val density = ins.targetContext.resources.displayMetrics.density
        var verified = false
        val deadline = SystemClock.uptimeMillis() + 4000
        while (!verified && SystemClock.uptimeMillis() < deadline) {
            val image = checkNotNull(ins.uiAutomation.takeScreenshot())
            try {
                val y = left.centerY()
                val xs = (0 until image.width).filter { x ->
                    val color = image.getPixel(x, y)
                    android.graphics.Color.blue(color) > 18 && android.graphics.Color.red(color) > 10
                }
                if (xs.isNotEmpty()) {
                    val leftGap = left.left - xs.first()
                    val rightGap = xs.last() - right.right
                    verified = leftGap >= 0 && rightGap >= 0 && leftGap <= 24 * density && rightGap <= 24 * density &&
                        xs.last() - xs.first() <= 562 * density
                }
                if (verified) {
                    val file = java.io.File(ins.targetContext.externalCacheDir,
                        "navigation-audit/filter-sheet-${if (tv) "tv" else "tablet"}-verified.png")
                    file.parentFile?.mkdirs()
                    file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                }
            } finally { image.recycle() }
            if (!verified) Thread.sleep(100)
        }
        assertTrue("Full sheet surface is drawn with balanced padding and no empty columns", verified)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Hide flagged")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Flagged only")
        key(KeyEvent.KEYCODE_DPAD_DOWN, "Manage visibility")
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Done")
        key(KeyEvent.KEYCODE_DPAD_UP, "Flagged only")
        NavigationAuditEvidence.capture("filter-sheet-${if (tv) "tv" else "tablet"}-compact")
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        await("Filter closes with Back") { node("Done") == null }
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
        await("Selection returns to Browse by") {
            fixtureHost?.hasWindowFocus() == true && node("Done") == null && focused("Browse by")
        }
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
        val entryEvents = java.util.concurrent.CopyOnWriteArrayList<String>()
        ins.uiAutomation.setOnAccessibilityEventListener { event ->
            if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                entryEvents += listOfNotNull(event.contentDescription?.toString(),
                    event.source?.contentDescription?.toString(), event.text.joinToString()).joinToString(" ")
            }
        }
        try {
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad mode enters the selected option") { focused("Collections") || focused("My collections") }
            assertFalse("Entering the sheet must not refocus the background header: $entryEvents",
                entryEvents.any { it.contains("Live TV") || it.contains("Registered media entry") })
        } finally { ins.uiAutomation.setOnAccessibilityEventListener(null) }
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
