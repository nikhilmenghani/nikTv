package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.discovery.components.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

/** Synthetic metadata only: toolbar, IME and D-pad tests never call a provider. */
class CompactLiveCollectionDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private var programmeFetches = 0
    private var fetchedIds = emptyList<String>()
    private val category = Category("compact-actors", "ENGLISH | 24x7 ACTORS", CatalogType.LIVE_TV)
    private val now = System.currentTimeMillis()
    private val rows = (0 until 24).map { index -> MediaItem("compact-$index", "ACTOR | Performer $index", null, null,
        portalCategoryId = category.id, liveProgramme = if (index == 1) null else
            LiveProgramme(if (index == 0) "A long programme title that should wrap across two lines (2026)" else "Programme $index",
                now - 600000, now + 600000)) }
    private val state get() = NikTvState(items = rows, loading = false, restoring = false,
        modernIptvCategory = category, rawCategoriesByType = mapOf(CatalogType.LIVE_TV to listOf(category)))
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun target(label: String): AccessibilityNodeInfo? {
        var n = node(label)
        while (n != null && !n.isFocusable) n = n.parent
        return n
    }
    private fun focused(label: String): Boolean {
        var n = node(label)
        while (n != null) { if (n.isFocused) return true; n = n.parent }
        return false
    }
    private fun await(message: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (test()) return; Thread.sleep(35) }
        NavigationAuditEvidence.capture("compact-live-failure")
        assertTrue(message, test())
    }
    private fun bounds(label: String, action: Boolean = false) = Rect().also {
        checkNotNull(if (action) target(label) else node(label)) { "Missing $label" }.getBoundsInScreen(it)
    }
    private fun key(code: Int, expected: String) {
        ins.sendKeyDownUpSync(code)
        await("D-pad reaches $expected") { focused(expected) }
    }
    private fun fixture(width: Int, height: Int, tv: Boolean, header: Boolean = false, test: () -> Unit) {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        programmeFetches = 0
        fetchedIds = emptyList()
        LiveChannelCardStyle.set(context, true)
        ins.setInTouchMode(false)
        ins.uiAutomation.serviceInfo = ins.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent {
                val config = Configuration(LocalConfiguration.current).apply {
                    screenWidthDp = width; screenHeightDp = height; smallestScreenWidthDp = minOf(width, height)
                    orientation = if (width > height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
                    fontScale = 1f
                }
                CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(1f),
                    LocalFetchVisibleLiveProgrammes provides { channels -> programmeFetches++; fetchedIds = channels.map { it.id } }) {
                    MaterialTheme(colorScheme = NikColors) {
                        Box(Modifier.fillMaxSize().wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(width.dp, height.dp)) {
                            val content: @Composable () -> Unit = {
                                ModernIptvCollection(state, category, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, isTv = tv)
                            }
                            if (header) CompositionLocalProvider(LocalSharedDiscoveryHeader provides remember { SharedDiscoveryHeader() }) {
                                DiscoveryLibraryScreen(state, DiscoveryLibraryDestination.LIVE_TV, {}, {}, {},
                                    focusNavigationOnEntry = false, content = content)
                            } else content()
                        }
                    }
                }
            } }
            await("Real collection loaded") { node("Performer 0") != null && node("Filters") != null }
            test()
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun compactToolbarAndEqualCardsFitPortraitLandscapeTabletAndTv() {
        for ((width, height, tv) in listOf(Triple(390, 700, false), Triple(780, 360, false),
            Triple(1000, 680, false), Triple(960, 540, true))) fixture(width, height, tv) {
            val filter = bounds("Filter channels", true)
            val search = bounds("Search channels", true)
            val refresh = bounds("Refresh category", true)
            assertTrue("Filters uses its content width", filter.width() < width / 2)
            assertEquals(filter.height(), search.height())
            assertEquals(search.height(), refresh.height())
            assertEquals("All toolbar icons share a row", search.top, refresh.top)
            assertTrue("Toolbar follows visual order", search.right <= filter.left && filter.right <= refresh.left)
            assertTrue(refresh.right <= width)
            assertTrue("Titles stay above the tabs", bounds("24x7 Actors").bottom <= bounds("All", true).top)
            assertTrue("Channel grid stays below the tabs", bounds("Performer 0", true).top >= bounds("All", true).bottom)
            assertNull("Card-style preference is not an inline control", node("Modern cards"))
            assertNull("Fallback classification is not repeated on cards", node("Unclassified"))
            assertEquals("Guide and missing-guide cards have identical heights",
                bounds("Performer 0", true).height(), bounds("Performer 1", true).height())
            assertTrue(target("Filter channels")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Filter focused") { focused("Filter channels") }
            key(KeyEvent.KEYCODE_DPAD_LEFT, "Search channels")
            key(KeyEvent.KEYCODE_DPAD_RIGHT, "Filter channels")
            key(KeyEvent.KEYCODE_DPAD_RIGHT, "Refresh category")
            val programmeLabel = "Fetch programmes for visible channels"
            val programmeButton = bounds(programmeLabel, true)
            assertEquals(refresh.height(), programmeButton.height())
            assertTrue(programmeButton.left >= refresh.right && programmeButton.right <= width)
            assertEquals("Browsing does not fetch programme data", 0, programmeFetches)
            key(KeyEvent.KEYCODE_DPAD_RIGHT, programmeLabel)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Explicit fetch action is called once") { programmeFetches == 1 }
            assertTrue(fetchedIds.isNotEmpty())
            assertTrue(fetchedIds.all { id -> rows.any { it.id == id } })
            assertTrue("Fetch keeps focus on its button", focused(programmeLabel))
            key(KeyEvent.KEYCODE_DPAD_LEFT, "Refresh category")
            key(KeyEvent.KEYCODE_DPAD_DOWN, "All")
            key(KeyEvent.KEYCODE_DPAD_RIGHT, "Pinned")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Empty pinned collection is ready") { node("No pinned channels in this category.") != null }
            key(KeyEvent.KEYCODE_DPAD_DOWN, "Pinned")
            key(KeyEvent.KEYCODE_DPAD_LEFT, "All")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("All collection restored") { node("Performer 0") != null }
            key(KeyEvent.KEYCODE_DPAD_DOWN, "Performer 0")
            key(KeyEvent.KEYCODE_DPAD_UP, "All")
            key(KeyEvent.KEYCODE_DPAD_UP, "Refresh category")
            NavigationAuditEvidence.capture("compact-live-$width-$height-$tv")
        }
    }

    @Test fun rightFromSearchEditorKeepsCloseFocusedAfterImeHides() = fixture(1000, 680, false, header = true) {
        assertTrue(target("Search channels")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Editor mounted") { node("Find channel or programme") != null }
        await("IME shown") { ins.uiAutomation.windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } }
        assertTrue(target("Find channel or programme")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Close channel search")
        // Observe the IME handoff as well as the immediate destination.
        val until = SystemClock.uptimeMillis() + 1000
        while (SystemClock.uptimeMillis() < until) {
            assertTrue("No focus detour after Right", focused("Close channel search"))
            assertNotNull("Search stays expanded", node("Close channel search"))
            Thread.sleep(35)
        }
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Filter channels")
        key(KeyEvent.KEYCODE_DPAD_LEFT, "Close channel search")
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Close returns directly to Search") { focused("Search channels") && node("Find channel or programme") == null }
    }

    @Test fun filtersAndSearchRestoreTheirOwnActionsThroughRealLibraryHeader() = fixture(1000, 680, false, header = true) {
        assertTrue(target("Filter channels")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("Filter receives focus") { focused("Filter channels") }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Availability opens with current selection") { focused("All channels") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Hide flagged")
        key(KeyEvent.KEYCODE_BACK, "Filter channels")
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Filter reopened") { node("Manage visibility") != null }
        assertTrue(target("Manage visibility")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Visibility submenu has its own entry") { focused("Channel subcategories") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Provider categories")
        key(KeyEvent.KEYCODE_BACK, "Filter channels")
        key(KeyEvent.KEYCODE_DPAD_LEFT, "Search channels")
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Search editor and close action are mounted") { node("Find channel or programme") != null && node("Close channel search") != null }
        await("IME shown") { ins.uiAutomation.windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        await("Back collapses search directly to its surviving action") { node("Close channel search") == null && focused("Search channels") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Filter channels")
        key(KeyEvent.KEYCODE_DPAD_UP, "Live TV")
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "My List")
        key(KeyEvent.KEYCODE_DPAD_RIGHT, "Options")
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Card style moved into screen options") { node("Modern cards") != null }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        NavigationAuditEvidence.capture("compact-live-menu-return")
    }
}
