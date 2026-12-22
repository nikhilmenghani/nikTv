package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.EasyHomeAction
import com.nikhil.niktv.discovery.EasyNavigation
import com.nikhil.niktv.discovery.LocalEasyNavigation
import com.nikhil.niktv.discovery.components.DiscoverySearchContent
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Production search controls in actual phone/wide windows; local data and no provider requests. */
class CompactSearchDesignDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()

    @Test fun portraitHistoryIsCompactWithSeparateTouchActions() = verify(false, false, false)
    @Test fun landscapeHistoryRetainsDpadEntryDeletionAndVisibleLastRow() = verify(true, false, true)
    @Test fun easyPortraitHistoryKeepsReadableCompactTouchRows() = verify(false, true, false)

    private fun nodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (n == null) emptyList()
            else listOf(n) + (0 until n.childCount).flatMap { walk(n.getChild(it)) }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun node(label: String) = nodes().firstOrNull {
        it.text?.toString() == label || it.contentDescription?.toString() == label
    }
    private fun action(label: String): AccessibilityNodeInfo? = node(label)?.let {
        generateSequence(it) { n -> n.parent }.firstOrNull { n -> n.isClickable }
    }
    private fun bounds(n: AccessibilityNodeInfo) = Rect().also(n::getBoundsInScreen)
    private fun await(message: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < until) { if (check()) return; SystemClock.sleep(35) }
        NavigationAuditEvidence.capture("compact-search-design-failure")
        assertTrue(message, check())
    }
    private fun focused(label: String): Boolean {
        if (Build.VERSION.SDK_INT in 29..32) {
            var result = false
            ins.runOnMainSync {
                fun inspect(view: android.view.View) {
                    if (view is ViewRootForTest) result = result || view.semanticsOwner
                        .getAllSemanticsNodes(mergingEnabled = true).any {
                            it.config.getOrNull(SemanticsProperties.Focused) == true &&
                                (it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label } ||
                                    it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { text -> text == label })
                        }
                    if (view is android.view.ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
                }
                android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::inspect)
            }
            return result
        }
        return node(label)?.let { generateSequence(it) { n -> n.parent }.any { n -> n.isFocused } } == true
    }
    private fun tap(rect: Rect) {
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                rect.centerX().toFloat(), rect.centerY().toFloat(), 0)
            try { ins.sendPointerSync(event) } finally { event.recycle() }
        }
    }
    private fun verify(landscape: Boolean, easy: Boolean, remote: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(!remote)
        SearchTestWindows.observe(ins)
        val hostType = if (landscape) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
        val host = ins.startActivitySync(Intent(ins.targetContext, hostType)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        val profile = PortalProfile("Compact history fixture", "https://search.invalid", "")
        val history = (1..8).map { RecentSearch("History title $it", SearchContentType.ALL,
            searchedAtMillis = 100L - it, profileKey = profile.cacheKey()) }
        val state = mutableStateOf(NikTvState(savedProfile = profile, restoring = false,
            session = PortalSession(profile, "fixture", "https://search.invalid", "", "", ""),
            searchOpen = true, recentSearches = history,
            searchCategories = listOf(Category("local-movies", "Hindi films", CatalogType.MOVIES))))
        val opened = AtomicInteger()
        val removed = AtomicInteger()
        val ready = AtomicBoolean()
        val query = FocusRequester()
        try {
            val navigation = if (easy) EasyNavigation(EasyHomeAction.SEARCH,
                EasyHomeAction.entries.associateWith { FocusRequester() }) {} else null
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalEasyNavigation provides navigation) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().onGloballyPositioned { ready.set(true) }) {
                        DiscoverySearchContent(state.value, {}, {}, {}, { state.value = state.value.copy(searchQuery = it) }, {},
                            useRecent = {
                                opened.incrementAndGet()
                                state.value = state.value.copy(searchQuery = it.query)
                            },
                            deleteRecent = { recent ->
                                removed.incrementAndGet()
                                state.value = state.value.copy(recentSearches = state.value.recentSearches.filterNot { it.key == recent.key })
                            }, openResult = {}, loadMore = {}, toggleFavorite = {}, queryFocusRequester = query,
                            easyHome = if (easy) ({}) else null)
                    }
                }
            } } }
            await("The real search window has laid out its history") { ready.get() && action("History title 1") != null }
            for (label in listOf("All", "Movies", "Series", "Live TV")) {
                assertNotNull("Choose $label before typing, including in Easy mode", node("Search type: $label"))
            }
            val density = ins.targetContext.resources.displayMetrics.density
            if (easy) {
                val back = bounds(requireNotNull(action("Back")))
                val title = bounds(nodes().first { it.text?.toString() == "Search" })
                assertTrue("Search shares the Back row", title.centerY() in back.top..back.bottom)
            }
            val rowBefore = bounds(requireNotNull(action("History title 1")))
            val removeBefore = bounds(requireNotNull(action("Remove History title 1")))
            val phone = host.resources.configuration.smallestScreenWidthDp < 600
            val phoneTouch = phone && !landscape
            val minimum = if (phoneTouch) 48f else 40f
            val maximum = (if (easy) 64f else 56f) * host.resources.configuration.fontScale.coerceAtLeast(1f)
            NavigationAuditEvidence.capture("compact-history-${if (easy) "easy" else "standard"}-$landscape-first")
            assertTrue("History rows retain a usable target", rowBefore.height() / density >= minimum - 1)
            assertTrue("History rows stay compact: $rowBefore", rowBefore.height() / density <= maximum + 1)
            assertTrue("Remove stays inside its own history row", rowBefore.contains(removeBefore))
            assertTrue("Remove has an accessible touch height", removeBefore.height() / density >= minimum - 1)
            if (phoneTouch) assertTrue("Remove has an accessible touch width", removeBefore.width() / density >= 47f)
            assertNull("Default scope does not repeat below every query", node("All · All categories"))
            assertNull("The redundant history instructions are removed", node("Select to search again · × to remove"))
            if (remote) {
                ins.setInTouchMode(false)
                ins.runOnMainSync { query.requestFocus() }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches the first scope tab") { focused("Search type: All") }
                repeat(4) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT) }
                fun categoryFocused() = focused("Choose category") || focused("All categories")
                await("Right reaches category without opening an editor") { categoryFocused() }
                val categoryBounds = bounds(requireNotNull(action("Choose category") ?: action("All categories")))
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("OK opens the category picker") { node("Close category picker") != null }
                await("The selected category receives native entry focus") { focused("All categories") }
                assertFalse("Opening a category picker must not activate its search keyboard", SearchTestWindows.keyboardVisible(ins))
                NavigationAuditEvidence.capture("compact-search-category-$landscape-open")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Up through category search reaches Close") { focused("Close category picker") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down through search restores the chosen category") { focused("All categories") }
                assertFalse("Moving through a field never starts editing", SearchTestWindows.keyboardVisible(ins))
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Back returns to the category trigger") { node("Close category picker") == null && categoryFocused() }
                assertEquals("The category trigger keeps its geometry", categoryBounds,
                    bounds(requireNotNull(action("Choose category") ?: action("All categories"))))
                ins.runOnMainSync { query.requestFocus() }
                // The field, filters and first history target form the production focus path.
                repeat(2) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN) }
                await("Directional entry reaches the first recent query") { focused("History title 1") }
                assertFalse("Directional search/history focus must not open the keyboard", SearchTestWindows.keyboardVisible(ins))
                assertEquals("Focus border does not resize the first row", rowBefore, bounds(requireNotNull(action("History title 1"))))
                NavigationAuditEvidence.capture("compact-history-$landscape-first-focused")
                for (index in 2..8) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("D-pad reaches recent query $index") { focused("History title $index") }
                }
                val last = bounds(requireNotNull(action("History title 8")))
                assertTrue("The last history row is fully visible", last.top >= 0 && last.bottom <= host.window.decorView.height)
                NavigationAuditEvidence.capture("compact-history-$landscape-last-focused")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Right reaches the distinct remove action") { focused("Remove History title 8") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Deleting the last query retains its predecessor") { removed.get() == 1 && focused("History title 7") }
                assertEquals("Removing never executes the query", 0, opened.get())
            } else {
                tap(removeBefore)
                await("Touching X only deletes that query") { removed.get() == 1 && node("History title 1") == null }
                assertEquals("X never executes the query", 0, opened.get())
                tap(bounds(requireNotNull(node("History title 2"))))
                await("Touching a query invokes only its search action") { opened.get() == 1 }
                assertEquals("Selecting a query does not delete another row", 1, removed.get())
                assertFalse("History touch actions must not open an unrelated keyboard", SearchTestWindows.keyboardVisible(ins))
                await("Selected recent query has a clear action") { action("Clear search") != null }
                val clear = bounds(requireNotNull(action("Clear search")))
                val submit = bounds(nodes().first { it.contentDescription?.toString() == "Search" && it.isClickable })
                assertEquals("Only the 8dp row gap separates Clear and Submit", 8f, (submit.left - clear.right) / density, 1f)
                NavigationAuditEvidence.capture("compact-search-clear-${if (easy) "easy" else "standard"}")
                tap(clear)
                await("Clearing returns to history") { state.value.searchQuery.isEmpty() && action("History title 2") != null }
                assertFalse("Clearing does not open the keyboard", SearchTestWindows.keyboardVisible(ins))
                assertEquals(1, opened.get())
                assertEquals(1, removed.get())
            }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
