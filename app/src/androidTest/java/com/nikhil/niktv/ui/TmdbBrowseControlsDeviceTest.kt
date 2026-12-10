package com.nikhil.niktv.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.discovery.components.ModernTmdbCollection
import com.nikhil.niktv.data.TrendingMovie
import com.nikhil.niktv.torrent.TorrentPortalViewModel
import com.nikhil.niktv.torrent.TorrentHomeCollection
import com.nikhil.niktv.torrent.TorrentPortalScreen
import androidx.lifecycle.ViewModelStore
import com.nikhil.niktv.model.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Actual full-collection component and shared sheets, with a synthetic page source. */
class TmdbBrowseControlsDeviceTest {
    private val i get() = InstrumentationRegistry.getInstrumentation()
    private fun root(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 33) i.uiAutomation.clearCache()
        return i.uiAutomation.rootInActiveWindow
    }
    private fun node(label: String): AccessibilityNodeInfo? {
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString()?.lineSequence()?.any { it == label } == true || n.contentDescription?.toString() == label) return n
            for (index in 0 until n.childCount) walk(n.getChild(index))?.let { return it }
            return null
        }
        return walk(root())
    }
    private fun button(label: String): AccessibilityNodeInfo? {
        var n = node(label)
        repeat(10) { if (n?.isClickable == true) return n; n = n?.parent }
        return null
    }
    private fun focused(label: String): Boolean {
        // Fire OS API 30 can retain virtual accessibility focus from the
        // preceding sheet. Read the focused owner in the active native window.
        if (Build.VERSION.SDK_INT in 29..32) {
            var found = false
            i.runOnMainSync {
                fun visit(view: View) {
                    if (view is ViewRootForTest) found = found || view.semanticsOwner
                        .getAllSemanticsNodes(mergingEnabled = true).any { item ->
                            item.config.getOrNull(SemanticsProperties.Focused) == true &&
                                (label in item.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                                    item.config.getOrNull(SemanticsProperties.Text).orEmpty().firstOrNull()?.text == label)
                        }
                    if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                }
                android.view.inspector.WindowInspector.getGlobalWindowViews()
                    .filter { it.hasWindowFocus() }.forEach(::visit)
            }
            return found
        }
        var n = node(label)
        repeat(10) { n?.refresh(); if (n?.isFocused == true) return true; n = n?.parent }
        return false
    }
    private fun await(message: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8_000
        while (!condition() && SystemClock.uptimeMillis() < until) Thread.sleep(40)
        if (!condition()) {
            NavigationAuditEvidence.capture("tmdb-browse-failure-${message.take(40).replace(' ', '-')}")
            val focus = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= 29) i.runOnMainSync {
                fun visit(view: View) {
                    if (view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                        .filter { it.config.getOrNull(SemanticsProperties.Focused) == true }.forEach {
                            focus += (it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                                it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text }).joinToString(" / ")
                        }
                    if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                }
                android.view.inspector.WindowInspector.getGlobalWindowViews()
                    .filter { it.hasWindowFocus() }.forEach(::visit)
            }
            fail("$message; active native Compose focus=$focus")
        }
    }
    private fun key(code: Int) = i.sendKeyDownUpSync(code)
    private fun click(label: String) {
        await("Action exists: $label") { button(label) != null }
        assertTrue(button(label)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        i.waitForIdleSync()
    }
    private fun bounds(label: String) = Rect().also { requireNotNull(button(label)).getBoundsInScreen(it) }
    private fun fixture(tv: Boolean, landscape: Boolean, iptv: Boolean = false, torrent: Boolean = false, emptyEnd: Boolean = false) {
        val context = i.targetContext
        check(context.packageName.endsWith(".regression"))
        val host = i.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val calls = CopyOnWriteArrayList<Pair<TmdbBrowseOptions, Int>>()
        val backFocus = CopyOnWriteArrayList<Boolean>()
        val oldPage = CompletableDeferred<Unit>()
        val models = ViewModelStore()
        val source: suspend (TmdbBrowseOptions, Int, Boolean, (WatchProviderPage) -> Unit) -> WatchProviderPage = { options, page, _, _ ->
            calls += options to page
            if (!options.active && page == 2) withContext(NonCancellable) { oldPage.await() }
            WatchProviderPage(if (emptyEnd && options.minimumRating == 9) emptyList() else (1..20).map { index -> DiscoveryCard((if (options.active) 10000 else 0) + page * 100 + index, false,
                "${if (options.active) "Filtered" else "Original"} title $page-$index", date = "2020-01-01", rating = 8.0) },
                page, if (options.active && options.minimumRating != 9) 1 else 2)
        }
        try {
            i.runOnMainSync { host.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            if (landscape) await("Landscape is applied") { host.resources.configuration.screenWidthDp > host.resources.configuration.screenHeightDp }
            i.setInTouchMode(false)
            i.runOnMainSync { host.setContent {
                val config = Configuration(LocalConfiguration.current).apply {
                    if (tv) uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
                }
                MaterialTheme(colorScheme = NikColors) {
                    CompositionLocalProvider(LocalConfiguration provides config) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            Button(onClick = {}, modifier = Modifier.onFocusChanged { if (it.isFocused) backFocus += true }) { Text("Page Back") }
                            Box(Modifier.weight(1f)) {
                                if (torrent) {
                                    val model = remember {
                                        TorrentPortalViewModel(context.applicationContext as android.app.Application,
                                            collectionSource = { _, options, page, stale -> source(options, page, false, stale) })
                                            .also { models.put("torrent", it) }
                                    }
                                    LaunchedEffect(model) { model.homeCollection(TorrentHomeCollection("fixture", "Fixture collection", false,
                                        provider = WatchProvider(8, "Fixture provider")), "fixture") }
                                    TorrentPortalScreen(model, "Fixture", {}, {})
                                } else if (iptv) {
                                    val scope = rememberCoroutineScope()
                                    val pager = remember { TmdbCollectionPager(scope, source) }
                                    val row by pager.state.collectAsState()
                                    val options by pager.options.collectAsState()
                                    LaunchedEffect(pager) { pager.load() }
                                    DisposableEffect(pager) { onDispose { pager.stop() } }
                                    ModernTmdbCollection(NikTvState(restoring = false,
                                        modernTmdbSection = TmdbHomeSection.HOLLYWOOD,
                                        modernTmdbBrowse = options, modernTmdbMovies = row.cards.map { TrendingMovie(it.movie()) },
                                        modernTmdbLoading = row.loading, modernTmdbHasMore = row.more),
                                        refreshMatches = { _, _ -> }, section = TmdbHomeSection.HOLLYWOOD,
                                        close = {}, openMovie = {}, openSeries = {}, toggleFavorite = {},
                                        loadMore = { pager.load(true) }, enrichFocusedMetadata = { _, _ -> },
                                        isTv = tv, configureBrowse = pager::configure)
                                } else FilteredTmdbCollection(WatchProvider(8, "A provider with a longer title that must remain readable"), "IN",
                                    TmdbCollectionSpec(false, provider = 8), close = {}, metadataActive = true,
                                    open = { _, _ -> }, pageSource = source)
                            }
                        }
                    }
                }
            } }
            await("Initial titles appear") { node("Original title 1-1") != null }
            assertTrue(requireNotNull(button("Sort & filter")).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Toolbar is focused") { focused("Sort & filter") }
            val originalBounds = bounds("Sort & filter")
            backFocus.clear()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Sheet enters its first control") { focused("Sort titles") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected order is focused") { focused("TMDB order") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Next sort choice is reachable") { focused("Newest first") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Sort picker returns to its row") { focused("Sort titles") }
            click("Minimum rating")
            await("Rating picker enters its selected value") { focused("Any rating") }
            repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
            await("7+ rating is reachable") { focused("7+") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Picker closes without changing the source") { focused("Minimum rating") }
            assertFalse("Draft choices send no query", calls.any { it.first.active })
            val applyBounds = bounds("Apply")
            val screen = Rect().also { requireNotNull(root()).getBoundsInScreen(it) }
            assertTrue("Apply stays visible in a short/phone viewport", applyBounds.top >= screen.top && applyBounds.bottom <= screen.bottom)
            NavigationAuditEvidence.capture(if (tv) "tmdb-filter-tv-sheet" else if (landscape) "tmdb-filter-landscape-sheet" else "tmdb-filter-device-sheet")
            click("Apply")
            await("Applied results arrive") { node("Filtered title 1-1") != null }
            await("Apply retains the original toolbar target") { focused("Sort & filter") }
            oldPage.complete(Unit)
            Thread.sleep(650) // Catch the former delayed initial-focus request after Apply.
            i.waitForIdleSync()
            assertTrue("Late data must not move focus into the first tile", focused("Sort & filter"))
            assertNull("A late previous page cannot reappear", node("Original title 1-1"))
            assertTrue("All new pages share the complete applied query", calls.filter { it.first.active }.all {
                it.first.sort == TmdbBrowseSort.NEWEST && it.first.minimumRating == 7
            })
            assertEquals("Toolbar target does not resize on Apply", originalBounds, bounds("Sort & filter"))
            assertTrue("No intermediate Back focus during sheets or results", backFocus.isEmpty())
            // Closing without Apply preserves options and the exact trigger.
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Reopened sheet keeps the applied sort") { node("Newest first") != null && focused("Sort titles") }
            key(KeyEvent.KEYCODE_BACK)
            await("Back closes just the sheet and retains its trigger") { focused("Sort & filter") && node("Apply") == null }
            assertTrue(backFocus.isEmpty())
            if (emptyEnd) {
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Filter sheet reopens") { focused("Sort titles") }
                click("Minimum rating")
                await("Applied rating is selected") { focused("7+") }
                repeat(2) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
                await("Stricter rating is reachable") { focused("9+") }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                click("Apply")
                val load = if (iptv) "Load 20 more" else if (torrent) "Load more" else "Load more titles"
                await("An empty first page can continue") { button(load) != null }
                assertTrue(button(load)!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("The empty terminal page keeps a stable target") { focused("No more titles") }
                Thread.sleep(350)
                assertTrue(focused("No more titles"))
                assertTrue("End of results must not fall back to Back", backFocus.isEmpty())
            }
            NavigationAuditEvidence.capture(if (tv) "tmdb-filter-tv-applied" else if (landscape) "tmdb-filter-landscape-applied" else "tmdb-filter-device-applied")
        } finally {
            oldPage.complete(Unit)
            i.runOnMainSync { models.clear(); host.finish() }
        }
    }
    @Test fun deviceCollectionAppliesAtomicallyAndRetainsFocus() = fixture(false, false)
    @Test fun shortLandscapeKeepsSheetActionsAndFocusStable() = fixture(false, true)
    @Test fun televisionCollectionUsesTheSameDpadContract() = fixture(true, true)
    @Test fun iptvCategoryApplyDoesNotRestartInitialTileFocus() = fixture(true, true, iptv = true)
    @Test fun torrentCollectionUsesItsRealViewModelAndRetainsAppliedOptions() = fixture(false, false, torrent = true)
    @Test fun emptyTerminalPagesKeepFocusInProviderCollections() = fixture(false, true, emptyEnd = true)
    @Test fun emptyTerminalPagesKeepFocusInIptvCategories() = fixture(true, true, iptv = true, emptyEnd = true)
    @Test fun emptyTerminalPagesKeepFocusInTorrentCollections() = fixture(false, true, torrent = true, emptyEnd = true)
}
