package com.nikhil.niktv.ui

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.TrendingMovie
import com.nikhil.niktv.data.UserProfileType
import com.nikhil.niktv.data.UserSyncStore
import com.nikhil.niktv.data.ProfilePortalAccess
import com.nikhil.niktv.data.ViewerLayout
import kotlinx.coroutines.runBlocking
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.discovery.components.ModernTmdbCollection
import com.nikhil.niktv.model.TmdbBrowseOptions
import com.nikhil.niktv.model.TmdbHomeSection
import com.nikhil.niktv.torrent.TorrentHomeCollection
import com.nikhil.niktv.torrent.TorrentPortalScreen
import com.nikhil.niktv.torrent.TorrentPortalViewModel
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Full production grids and local pages; no metadata/provider or playback requests. */
class TmdbCollectionPagingDeviceTest {
    private enum class Collection { PROVIDER, IPTV, TORRENT }
    private data class Tile(val label: String, val number: Int, val bounds: Rect)
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val titlePattern = Regex("Collection title (\\d{3})")

    private fun root(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        return ins.uiAutomation.rootInActiveWindow
    }
    private fun nodes(): List<AccessibilityNodeInfo> {
        val found = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo?) {
            node ?: return
            found += node
            for (index in 0 until node.childCount) walk(node.getChild(index))
        }
        walk(root())
        return found
    }
    private fun node(label: String): AccessibilityNodeInfo? = nodes().firstOrNull {
        it.text?.toString()?.lineSequence()?.any { line -> line == label } == true || it.contentDescription?.toString() == label
    }
    private fun button(label: String): AccessibilityNodeInfo? {
        var node = node(label)
        repeat(10) { if (node?.isClickable == true) return node; node = node?.parent }
        return null
    }
    private fun focused(label: String): Boolean {
        var node = node(label)
        repeat(10) { node?.refresh(); if (node?.isFocused == true) return true; node = node?.parent }
        return false
    }
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000L
        while (!condition() && SystemClock.uptimeMillis() < end) Thread.sleep(40L)
        if (!condition()) NavigationAuditEvidence.capture("collection-paging-failure")
        assertTrue(message, condition())
    }
    private fun bounds(node: AccessibilityNodeInfo): Rect = Rect().also(node::getBoundsInScreen)
    private fun visibleTiles(): List<Tile> = nodes().mapNotNull { node ->
        val label = listOfNotNull(node.contentDescription?.toString(), node.text?.toString())
            .flatMap { it.lineSequence().toList() }.firstOrNull(titlePattern::matches) ?: return@mapNotNull null
        val match = requireNotNull(titlePattern.matchEntire(label))
        val box = bounds(node)
        if (!node.isVisibleToUser || box.isEmpty) return@mapNotNull null
        Tile(label, match.groupValues[1].toInt(), box)
    }.distinctBy { it.number }.sortedWith(compareBy<Tile> { it.bounds.top }.thenBy { it.bounds.left })

    private fun stableTiles(): List<Tile> {
        var previous = emptyList<Tile>()
        var same = 0
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) {
            val next = visibleTiles()
            same = if (next.isNotEmpty() && next == previous) same + 1 else 0
            if (same >= 2) return next
            previous = next
            Thread.sleep(80)
        }
        assertTrue("Collection must settle on visible titles", previous.isNotEmpty())
        return previous
    }
    private fun gridBounds(): Rect {
        val candidates = nodes().filter { it.isScrollable && it.isVisibleToUser }.map(::bounds)
            .filter { it.width() > 0 && it.height() > 0 }
        return requireNotNull(candidates.maxByOrNull { it.width().toLong() * it.height() }) { "Collection grid is visible" }
    }
    private fun touch(x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            if (action == MotionEvent.ACTION_UP) SystemClock.sleep(30L)
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try { assertTrue(ins.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        ins.waitForIdleSync()
    }
    private fun swipeGrid() {
        val area = gridBounds()
        val x = area.exactCenterX()
        val start = area.top + area.height() * .78f
        val end = area.top + area.height() * .24f
        val time = SystemClock.uptimeMillis()
        for (step in 0..10) {
            if (step > 0) SystemClock.sleep(24L)
            val action = when (step) { 0 -> MotionEvent.ACTION_DOWN; 10 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, start + (end - start) * step / 10f, 0)
                .apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try { assertTrue(ins.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        ins.waitForIdleSync()
        stableTiles()
    }
    private fun click(label: String) {
        await("Control exists: $label") { button(label) != null }
        assertTrue(button(label)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        ins.waitForIdleSync()
    }
    private fun applyRating() {
        click("Sort & filter")
        click("Minimum rating")
        click("7+")
        click("Apply")
    }
    private fun footer(): AccessibilityNodeInfo? = listOf("Retry titles", "Retry load more", "Load more titles", "Load 20 more", "Load more")
        .firstNotNullOfOrNull { label -> button(label)?.takeIf { it.isVisibleToUser && !bounds(it).isEmpty } }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }

    private fun fixture(collection: Collection, directional: Boolean = false, retry: Boolean = false, emptyAppend: Boolean = false,
                        easy: Boolean = false) {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val previousAccount = users.selectedAccount.value
        val previousOwner = users.selectedScope.value
        val models = ViewModelStore()
        val requests = CopyOnWriteArrayList<Pair<TmdbBrowseOptions, Int>>()
        val pageTwo = CompletableDeferred<Unit>()
        val completedPage = AtomicInteger()
        val pageTwoAttempts = AtomicInteger()
        val backFocus = CopyOnWriteArrayList<Boolean>()
        val source: suspend (TmdbBrowseOptions, Int, Boolean, (WatchProviderPage) -> Unit) -> WatchProviderPage = { options, page, _, _ ->
            requests += options to page
            if (page == 2) {
                val attempt = pageTwoAttempts.incrementAndGet()
                if (retry && attempt == 1) throw java.io.IOException("Synthetic page failure")
                pageTwo.await()
            }
            val cards = if (emptyAppend && page > 1) emptyList() else ((page - 1) * 60 + 1..page * 60).map { number ->
                DiscoveryCard(number, false, "Collection title ${number.toString().padStart(3, '0')}",
                    date = "2020-01-01", rating = 8.0)
            }
            completedPage.set(page)
            WatchProviderPage(cards, page, if (emptyAppend) 3 else 2)
        }
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            if (collection == Collection.TORRENT) runBlocking {
                // A fresh installation has no active viewer and optional portals start disabled.
                val account = "991145"
                users.selectAccount(account)
                users.initializeDefaults(account)
                users.selectProfile(UserSyncStore.defaultProfileId(account, UserProfileType.GENERAL))
                ProfilePortalAccess.setAllowed(context, requireNotNull(users.selectedScope.value), ProfilePortalAccess.TORRENTS, true)
            }
            val wide = directional || context.resources.configuration.smallestScreenWidthDp >= 600 || context.isTvLikeDevice(context.resources.configuration)
            ins.runOnMainSync { host.requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            await("Requested orientation settles") { (host.resources.configuration.screenWidthDp > host.resources.configuration.screenHeightDp) == wide }
            ins.setInTouchMode(!directional)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Button({}, Modifier.onFocusChanged { if (it.isFocused) backFocus += true }) { Text("Page Back") }
                    Box(Modifier.weight(1f)) {
                        when (collection) {
                            Collection.TORRENT -> {
                                val model = remember { TorrentPortalViewModel(context.applicationContext as Application,
                                    collectionSource = { _, options, page, stale -> source(options, page, false, stale) })
                                    .also { models.put("collection", it) } }
                                LaunchedEffect(model) { model.homeCollection(TorrentHomeCollection("paging-fixture", "Paging fixture", false,
                                    provider = WatchProvider(8, "Fixture provider")), "paging-fixture") }
                                CompositionLocalProvider(LocalViewerLayout provides
                                    if (easy) ViewerLayout.EASY else ViewerLayout.STANDARD) {
                                    TorrentPortalScreen(model, "Fixture", {}, {})
                                }
                            }
                            Collection.IPTV -> {
                                val scope = rememberCoroutineScope()
                                val pager = remember { TmdbCollectionPager(scope, source) }
                                val row by pager.state.collectAsState()
                                val options by pager.options.collectAsState()
                                LaunchedEffect(pager) { pager.load() }
                                DisposableEffect(pager) { onDispose { pager.stop() } }
                                ModernTmdbCollection(NikTvState(restoring = false,
                                    modernTmdbSection = TmdbHomeSection.HOLLYWOOD, modernTmdbBrowse = options,
                                    modernTmdbMovies = row.cards.map { TrendingMovie(it.movie()) },
                                    modernTmdbLoading = row.loading, modernTmdbHasMore = row.more,
                                    modernTmdbPage = row.page, modernTmdbError = row.error),
                                    refreshMatches = { _, _ -> }, section = TmdbHomeSection.HOLLYWOOD,
                                    close = {}, openMovie = {}, openSeries = {}, toggleFavorite = {},
                                    loadMore = { pager.load(true) }, enrichFocusedMetadata = { _, _ -> },
                                    isTv = context.isTvLikeDevice(context.resources.configuration), configureBrowse = pager::configure)
                            }
                            Collection.PROVIDER -> FilteredTmdbCollection(WatchProvider(8, "Paging fixture provider"), "IN",
                                TmdbCollectionSpec(false, provider = 8), close = {}, metadataActive = true,
                                open = { _, _ -> }, pageSource = source)
                        }
                    }
                }
            } } }
            await("Page one appears") { node("Collection title 001") != null }
            applyRating()
            await("Applied query finishes page one") { requests.any { it.first.minimumRating == 7 && it.second == 1 } && node("Collection title 001") != null }
            ins.setInTouchMode(!directional)
            requests.clear(); pageTwoAttempts.set(0); completedPage.set(1); backFocus.clear()

            if (directional) {
                await("First card can receive remote focus") { button("Collection title 001")?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true }
                for (step in 0 until 60) {
                    if (pageTwoAttempts.get() > 0) break
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    stableTiles()
                }
            } else {
                for (step in 0 until 35) {
                    if (pageTwoAttempts.get() > 0) break
                    swipeGrid()
                }
            }
            await("Scrolling prefetches page two without pressing Load more") { pageTwoAttempts.get() == 1 }
            assertTrue("Page two keeps all applied options", requests.filter { it.second == 2 }.all { it.first.minimumRating == 7 })

            if (retry) {
                for (step in 0 until 35) {
                    if (footer() != null) break
                    if (directional) key(KeyEvent.KEYCODE_DPAD_DOWN) else swipeGrid()
                    stableTiles()
                }
                await("Failed page exposes a stable retry") { footer() != null }
            }
            val before = stableTiles()
            val anchor = before.first()
            assertTrue("Pagination starts below the initial viewport", anchor.number > 1)
            val selected = before.firstOrNull { focused(it.label) }?.label
            if (directional && !retry) assertNotNull("A visible tile owns focus before automatic append", selected)
            if (retry) {
                val action = requireNotNull(footer())
                if (directional) {
                    assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                } else {
                    val area = bounds(action)
                    touch(area.exactCenterX(), area.exactCenterY())
                }
                await("Retry repeats the failed page") { pageTwoAttempts.get() == 2 }
            }
            NavigationAuditEvidence.capture("collection-paging-${collection.name.lowercase()}-${if (directional) "dpad" else "touch"}-before")
            pageTwo.complete(Unit)
            await("Page two completes") { completedPage.get() == 2 }
            // Observe the resulting composition, including a late focus/scroll handoff.
            ins.waitForIdleSync(); Thread.sleep(350)
            val after = stableTiles()
            if (directional && retry && !emptyAppend) {
                await("An explicit remote retry continues at the first new tile") { focused("Collection title 061") }
                assertTrue("Remote continuation stays around the appended row", stableTiles().first().number > 1)
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Navigation continues into the next appended tile") { focused("Collection title 062") }
            } else {
                val retained = after.firstOrNull { it.number == anchor.number }
                assertNotNull("Appending must retain the visible anchor, not return to the top", retained)
                assertEquals("Append keeps the same vertical viewport", anchor.bounds.top, retained!!.bounds.top)
                if (directional && selected != null) assertTrue("Automatic append retains the currently focused tile", focused(selected))
            }
            assertTrue("No intermediate page-Back focus", backFocus.isEmpty())
            assertEquals("Only the requested page is fetched", if (retry) listOf(2, 2) else listOf(2), requests.map { it.second })
            Thread.sleep(300)
            assertEquals("Empty/terminal batches must not trigger a request loop", if (retry) 2 else 1, pageTwoAttempts.get())
            assertFalse("No third page is fetched after an unchanged or terminal batch", requests.any { it.second > 2 })
            NavigationAuditEvidence.capture("collection-paging-${collection.name.lowercase()}-${if (directional) "dpad" else "touch"}-after")
        } finally {
            pageTwo.complete(Unit)
            ins.runOnMainSync { models.clear(); host.finish() }
            if (collection == Collection.TORRENT) runBlocking {
                if (previousAccount == null) users.disconnect() else {
                    users.selectAccount(previousAccount)
                    previousOwner?.let { users.selectProfile(it.profileId) } ?: users.clearSelection()
                }
            }
        }
    }

    @Test fun providerTouchAutomaticallyAppendsWithoutMovingViewport() = fixture(Collection.PROVIDER)
    @Test fun iptvTouchAutomaticallyAppendsWithoutMovingViewport() = fixture(Collection.IPTV)
    @Test fun easyTorrentTouchAutomaticallyAppendsWithoutMovingViewport() = fixture(Collection.TORRENT, easy = true)
    @Test fun torrentTouchAutomaticallyAppendsWithoutMovingViewport() = fixture(Collection.TORRENT)
    @Test fun providerTouchRetryContinuesTheExistingViewport() = fixture(Collection.PROVIDER, retry = true)
    @Test fun torrentTouchRetryContinuesTheExistingViewport() = fixture(Collection.TORRENT, retry = true)
    @Test fun iptvDpadAutomaticAppendRetainsFocusedTile() = fixture(Collection.IPTV, directional = true)
    @Test fun torrentDpadRetryContinuesAtNewTiles() = fixture(Collection.TORRENT, directional = true, retry = true)
    @Test fun providerEmptyAppendDoesNotContinuouslyFetch() = fixture(Collection.PROVIDER, emptyAppend = true)
}
