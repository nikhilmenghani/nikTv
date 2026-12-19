package com.nikhil.niktv.sports

import com.nikhil.niktv.ui.isTvLikeDevice

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.ui.NikColors
import com.nikhil.niktv.ui.NavigationAuditEvidence
import com.nikhil.niktv.ui.SportsFixtureHostActivity
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import org.junit.Test

/** Touch, real remote keys and real catalogue smoke coverage in the isolated package. */
class SportsHubDeviceTest {
    @Test fun easyPhoneSportsTabsAcceptTouchFromHighlights() {
        val activity = host()
        val store = androidx.lifecycle.ViewModelStore()
        val repository = object : SportsCatalogueRepository {
            override val transport = SportsTransport { _, _ -> error("No network expected") }
            override val servers = kotlinx.coroutines.flow.MutableStateFlow(SportsServersState())
            override suspend fun events(refresh: Boolean) = listOf(
                SportsEvent("fixture", "India vs Pakistan", "fixture-match", "Cricket", "Fixture league", "",
                    "India", "Pakistan", Instant.now().minusSeconds(600), Instant.now().plusSeconds(3600),
                    emptyList(), catalogue = "CRICFY"))
            override suspend fun categories(refresh: Boolean) = listOf(SportsCategory("fixture", "Fixture channels", catalogue = "CRICFY"))
            override suspend fun channels(category: SportsCategory, refresh: Boolean) = emptyList<SportsChannel>()
            override suspend fun eventFilters(refresh: Boolean) = emptyList<SportsEventFilter>()
            override suspend fun detail(slug: String, refresh: Boolean) = error("No playback expected")
            override suspend fun checkServers() = Unit
            override suspend fun selectServer(base: String?) = Unit
        }
        lateinit var model: SportsViewModel
        val highlightsOnly = androidx.compose.runtime.mutableStateOf(false)
        try {
            org.junit.Assume.assumeTrue(activity.resources.configuration.smallestScreenWidthDp < 600)
            ins.setInTouchMode(true)
            ins.runOnMainSync {
                model = SportsViewModel(activity.application, unified = true, catalogue = repository)
                store.put("sports", model)
                // Install an offline Highlights model under the same key used by CricketHighlightsScreen.
                ViewModelProvider(activity, viewModelFactory {
                    initializer {
                        CricketHighlightsViewModel(CricketHighlightsRepository(
                            transport = CricketHighlightsTransport { _, _ -> error("No network expected") },
                            connection = { CricketHighlightsConnection("") }))
                    }
                })[CricketHighlightsViewModel::class.java]
                model.selectTab(SportsTab.HIGHLIGHTS)
                activity.setContent { MaterialTheme(colorScheme = NikColors) {
                    val state by model.state.collectAsState()
                    val focus = remember { SportsCatalogueSource.entries.associateWith { androidx.compose.ui.focus.FocusRequester() } }
                    val hub = SportsHubSelection(if (highlightsOnly.value) emptyList() else state.allowedSources.toList(),
                        state.selectedSources.singleOrNull() ?: SportsCatalogueSource.CRICFY, {}, focus,
                        unified = true, showTabs = state.tab != SportsTab.HIGHLIGHTS)
                    CompositionLocalProvider(com.nikhil.niktv.ui.LocalViewerLayout provides com.nikhil.niktv.data.ViewerLayout.EASY,
                        LocalSportsHub provides hub) {
                        SportsScreen(onClose = {}, vm = model, unified = true)
                    }
                } }
            }
            fun tap(label: String, tab: SportsTab) {
                await("Dock displays $label") { find(label) != null }
                ins.waitForIdleSync()
                val box = android.graphics.Rect().also { find(label)!!.getBoundsInScreen(it) }
                val start = SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val e = android.view.MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, box.exactCenterX(), box.exactCenterY(), 0)
                    try { ins.sendPointerSync(e) } finally { e.recycle() }
                }
                val heading = when (tab) {
                    SportsTab.EVENTS -> "India vs Pakistan"
                    SportsTab.HIGHLIGHTS -> "Connect Cricbuzz"
                    else -> "Fixture channels"
                }
                await("$label opens") { model.state.value.tab == tab && find(heading) != null }
                ins.waitForIdleSync()
                NavigationAuditEvidence.capture("easy-sports-$label")
            }
            tap("Events", SportsTab.EVENTS)
            tap("Cricbuzz", SportsTab.HIGHLIGHTS)
            tap("Channels", SportsTab.CHANNELS)
            tap("Events", SportsTab.EVENTS)
            ins.runOnMainSync {
                model.selectTab(SportsTab.HIGHLIGHTS)
                highlightsOnly.value = true
            }
            await("Highlights-only profile has no dead tabs") {
                find("Connect Cricbuzz") != null && find("Events") == null && find("Channels") == null
            }
        } finally { ins.runOnMainSync { store.clear(); activity.finish() } }
    }

    @Test fun unifiedSportsRailsSourceFilterAndChannelNavigation() {
        val activity = host()
        val now = Instant.parse("2026-12-03T12:00:00Z")
        val sources = SportsCatalogueSource.entries.toSet()
        val events = sources.mapIndexed { index, source ->
            SportsEvent("hub-$index", "India vs Pakistan ${source.label()}",
                when (source) { SportsCatalogueSource.CRICFY -> "fixture-match"; SportsCatalogueSource.PLAYFY -> "playfy-fixture-match"; else -> "fql-fixture-match" },
                "Cricket", "Fixture league", "", "India", "Pakistan", now.minusSeconds(600), now.plusSeconds(3600), emptyList(), catalogue = source.name)
        }
        val categories = listOf(SportsCategory("cricket", "Cricket channels", catalogue = "CRICFY"), SportsCategory("playfy-news", "News channels", catalogue = "PLAYFY"))
        val channel = SportsChannel("willow", "Willow fixture", "willow", group = "Cricket", catalogue = "CRICFY")
        val state = mutableStateOf(SportsState(unified = true, allowedSources = sources, selectedSources = setOf(sources.first()), events = events.take(1), categories = categories, favourites = listOf(channel), loading = false))
        fun focus(label: String) {
            var node = find(label)
            while (node != null && !node.isFocusable) node = node.parent
            assertTrue("Focusable $label", node?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
            await("Focused $label") { focused(label) }
        }
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val tabs = remember { SportsCatalogueSource.entries.associateWith { androidx.compose.ui.focus.FocusRequester() } }
                CompositionLocalProvider(LocalSportsHub provides SportsHubSelection(sources.toList(), state.value.selectedSources.single(),
                    { provider -> state.value = state.value.copy(selectedSources = setOf(provider), events = events.filter { it.catalogue == provider.name }) },
                    tabs, unified = true, showTabs = true)) {
                    SportsBrowseContent(state.value, now, "All sports", {}, "All events", {}, "", {},
                        back = { state.value = state.value.copy(collection = null, collectionChannels = emptyList(), event = null, channel = null) }, refresh = {},
                        open = { state.value = state.value.copy(event = it, channel = it.asChannel(), autoPlay = true, loadingStreams = true) }, play = {},
                        chooseStreams = { state.value = state.value.copy(channel = it, autoPlay = false, loadingStreams = false, streamError = null,
                            streams = listOf(SportsStream("https://fixture.invalid/1", "Fixture stream"))) },
                        selectTab = { state.value = state.value.copy(tab = it, collection = null, collectionChannels = emptyList()) },
                        openCategory = { state.value = state.value.copy(collection = it, collectionChannels = listOf(channel)) })
                }
            } } }
            await("Unified events visible") { find(events[0].title) != null }
            assertNull(find(events[1].title))
            focus("Sports source: Cricfy")
            NavigationAuditEvidence.capture("unified-sports-events-focused")
            if (activity.isTvLikeDevice(activity.resources.configuration)) {
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Source Up reaches Events") { focused("Events") }
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Events Right reaches Channels") { focused("Channels") }
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Channels Right reaches Cricbuzz") { focused("Cricbuzz") }
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down returns to the selected source") { focused("Sports source: Cricfy") }
            }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Playfy") { focused("Sports source: Playfy") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Only Playfy events") { find(events[1].title) != null && find(events[0].title) == null }
            click("Sports source: Cricfy")
            await("Cricfy restored") { find(events[0].title) != null }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down from the source enters the first event") { focused(events[0].title) }
            ins.waitForIdleSync()
            NavigationAuditEvidence.capture("sports-event-tile")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Slow automatic opening gives inline feedback") { find("Starting playback") != null }
            fun assertCatalogueFocused() {
                ins.waitForIdleSync()
                assertNull("Automatic playback must not open a sheet", find("Close streams"))
                assertTrue("Starting playback keeps tile focus", focused(events[0].title))
            }
            assertCatalogueFocused()
            ins.runOnMainSync { state.value = state.value.copy(loadingStreams = false,
                streams = listOf(SportsStream("https://fixture.invalid/1", "Fixture stream"))) }
            assertCatalogueFocused()
            ins.runOnMainSync { state.value = state.value.copy(resolving = 0) }
            assertCatalogueFocused()
            val provider = android.graphics.Rect().also { requireNotNull(find("Sports source: Cricfy")).getBoundsInScreen(it) }
            val tab = android.graphics.Rect().also { requireNotNull(find("Channels")).getBoundsInScreen(it) }
            assertFalse("Provider and navigation rows overlap: $provider / $tab",
                provider.top < tab.bottom && tab.top < provider.bottom)
            NavigationAuditEvidence.capture("sports-autoplay-inline")
            ins.runOnMainSync { state.value = state.value.copy(resolving = null, streamError = "Fixture failure") }
            await("Automatic failure offers manual choices") { focused("Fixture stream") && find("Fixture failure") != null }
            key(KeyEvent.KEYCODE_BACK)
            await("Back restores event after a failure") { focused(events[0].title) }
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 120L)
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            await("Hold opens stream picker") { focused("Fixture stream") }
            key(KeyEvent.KEYCODE_BACK)
            await("Back restores event") { focused(events[0].title) }
            click("Channels"); await("Channel rails mounted") { find("Pinned channels") != null && find("Willow fixture") != null }
            focus("Willow fixture"); NavigationAuditEvidence.capture("unified-sports-channels-focused")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters category rail") { focused("Cricket channels") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Category opens its channel grid") { state.value.collection != null && find("Willow fixture") != null }
            focus("Willow fixture"); key(KeyEvent.KEYCODE_DPAD_UP)
            NavigationAuditEvidence.capture("unified-sports-category-channel-grid")
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    @Test fun refreshingEventsKeepsTileBoundsScrollAndDpadFocusStable() {
        val activity = host()
        val clock = mutableStateOf(Instant.parse("2026-12-03T12:00:00Z"))
        val events = (1..12).map { index ->
            val start = if (index == 1) clock.value.minusSeconds(600) else clock.value.plusSeconds(if (index == 2) 2 else index * 3600L)
            SportsEvent("event-$index", "Refresh fixture $index", "refresh-$index", "Cricket", "Fixture", "", "A", "B",
                start, if (index == 1) clock.value.minusSeconds(1) else start.plusSeconds(1800), emptyList())
        }
        val state = mutableStateOf(SportsState(unified = true, allowedSources = setOf(SportsCatalogueSource.CRICFY), events = events, loading = false))
        fun bounds(): android.graphics.Rect = android.graphics.Rect().also { requireNotNull(find(events.first().title)).getBoundsInScreen(it) }
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                SportsBrowseContent(state.value, clock.value, "All sports", {}, "All events", {}, "", {}, {}, {}, {}, {})
            } } }
            await("Event rail mounted") { find(events.first().title) != null }
            var tile = find(events.first().title)
            while (tile != null && !tile.isFocusable) tile = tile.parent
            assertTrue(tile!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("First event focused") { focused(events.first().title) }
            val original = bounds()
            val sectionHeading = find(SportsCatalogueSource.CRICFY.label())?.let { heading ->
                android.graphics.Rect().also(heading::getBoundsInScreen)
            }
            for (phase in 0..3) {
                ins.runOnMainSync {
                    state.value = state.value.copy(loading = phase == 0 || phase == 2,
                        error = if (phase == 1) "Fixture refresh failed. Existing events are retained." else null)
                }
                ins.waitForIdleSync()
                repeat(6) {
                    assertEquals("Refresh status cannot move the first tile (phase $phase)", original, bounds())
                    assertTrue("Refresh status retains tile focus (phase $phase)", focused(events.first().title))
                    SystemClock.sleep(35)
                }
            }
            val second = android.graphics.Rect().also { requireNotNull(find(events[1].title)).getBoundsInScreen(it) }
            val singleColumn = second.top > original.top && second.left == original.left
            key(if (singleColumn) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT)
            await("The next event is reachable in the current grid shape") { focused(events[1].title) }
            key(if (singleColumn) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_LEFT)
            await("Original event remains reachable") { focused(events.first().title) }
            ins.runOnMainSync { clock.value = clock.value.plusSeconds(3) }
            ins.waitForIdleSync()
            val reordered = bounds()
            if (singleColumn && sectionHeading != null) {
                val headingAfter = android.graphics.Rect().also {
                    requireNotNull(find(SportsCatalogueSource.CRICFY.label())).getBoundsInScreen(it)
                }
                // Event promotion may move cards within the list. The section's
                // viewport must stay stationary, and focus must follow its identity.
                assertEquals("Live reordering keeps the vertical viewport", sectionHeading, headingAfter)
            } else assertEquals("Live reordering must not jump the vertical viewport", original.top, reordered.top)
            assertEquals("Live reordering keeps the row height stable", original.height(), reordered.height())
            assertTrue("Live reordering retains the focused event identity", focused(events.first().title))
            NavigationAuditEvidence.capture("sports-live-events-refresh-stable")
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(label: String, timeout: Long = 10_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < end) { if (condition()) return; Thread.sleep(70) }
        NavigationAuditEvidence.capture("sports-failure-$label")
        assertTrue(label, condition())
    }
    private fun find(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.contentDescription?.toString() == label || n.text?.toString()?.lineSequence()?.any { it == label } == true) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun focused(label: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.contentDescription?.toString() == label || node.text?.toString()?.lineSequence()?.any { it == label } == true) {
                var ancestor: AccessibilityNodeInfo? = node
                repeat(8) { if (ancestor?.isFocused == true) return true; ancestor = ancestor?.parent }
            }
            for (i in 0 until node.childCount) if (walk(node.getChild(i))) return true
            return false
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun click(label: String) {
        var n = find(label)
        repeat(8) { if (n?.isClickable != true) n = n?.parent }
        assertTrue("Clickable $label", n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); Thread.sleep(160) }
    private fun availability(current: String, next: String) {
        click("Availability: $current")
        await("Availability chooser opens") { find("Channel availability") != null && find(next) != null }
        click(next)
    }
    private fun host(): SportsFixtureHostActivity {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        return ins.startActivitySync(Intent(ins.targetContext, SportsFixtureHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SportsFixtureHostActivity
    }

    @Test fun streamChoicesStartAtTopAfterLoadingAndReopening() {
        val activity = host()
        ins.setInTouchMode(true)
        val state = mutableStateOf(SportsState(loading = false))
        var viewport: androidx.compose.foundation.lazy.grid.LazyGridState? = null
        val sources = (1..40).map { SportsStream("https://fixture.invalid/$it", "Fixture source $it") }
        val channel = SportsChannel("fixture", "Fixture event", "fixture-event")
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val scroll = rememberSportsStreamScroll(state.value.selected?.key)
                SideEffect { viewport = scroll }
                val pages = rememberSaveableStateHolder()
                pages.SaveableStateProvider(state.value.browseRoute) {
                    SportsBrowseContent(state.value, Instant.now(), "All sports", {}, "Now & next", {}, "", {},
                        {}, {}, {}, {}, streamsScroll = scroll)
                }
            } } }
            for (portal in SportsCatalogueSource.entries) {
                repeat(2) { opening ->
                    ins.runOnMainSync { state.value = SportsState(source = portal, channel = channel, loading = false, loadingStreams = true) }
                    await("Empty loading grid is measured") { viewport?.layoutInfo?.totalItemsCount != null }
                    ins.waitForIdleSync()
                    ins.runOnMainSync { state.value = state.value.copy(loadingStreams = false, streams = sources,
                        detail = SportsChannelDetail(related = listOf(channel))) }
                    await("Sources are measured") { viewport?.layoutInfo?.totalItemsCount?.let { it >= sources.size } == true }
                    ins.waitForIdleSync()
                    Thread.sleep(350)
                    assertEquals("$portal opening $opening starts at first source", 0, viewport!!.firstVisibleItemIndex)
                    assertEquals("$portal opening $opening shows the whole first row", 0, viewport!!.firstVisibleItemScrollOffset)
                    // Leave the page scrolled; reopening the same event must start fresh.
                    ins.runOnMainSync { viewport!!.requestScrollToItem(30) }
                    await("Sources scrolled down") { viewport!!.firstVisibleItemIndex > 0 }
                    ins.runOnMainSync { state.value = SportsState(source = portal, loading = false) }
                    ins.waitForIdleSync()
                }
            }
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    @Test fun streamChoicesDpadKeepsWholeRowsVisibleWithoutRelatedFooter() {
        for (portal in SportsCatalogueSource.entries) {
            val activity = host()
            var viewport: androidx.compose.foundation.lazy.grid.LazyGridState? = null
            val sources = (1..40).map { SportsStream("https://fixture.invalid/$it", "Fixture source $it") }
            val channel = SportsChannel("fixture", "Fixture event", "fixture-event")
            try {
                ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                    val scroll = rememberSportsStreamScroll(channel.key)
                    SideEffect { viewport = scroll }
                    SportsBrowseContent(SportsState(source = portal, channel = channel, streams = sources, loading = false,
                        detail = SportsChannelDetail(related = listOf(channel), previous = "previous", next = "next")),
                        Instant.now(), "All sports", {}, "Now & next", {}, "", {}, {}, {}, {}, {}, streamsScroll = scroll)
                } } }
                await("$portal starts on first source") { focused("Fixture source 1") }
                val columns = viewport!!.layoutInfo.visibleItemsInfo.count { it.row == 0 }
                assertTrue(columns > 0)
                var index = 0
                while (index / columns < sources.lastIndex / columns) {
                    index = (index + columns).coerceAtMost(sources.lastIndex)
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("$portal moves to source ${index + 1}") { focused("Fixture source ${index + 1}") }
                    val item = viewport!!.layoutInfo.visibleItemsInfo.first { it.index == index }
                    assertTrue("Focused row is fully revealed", item.offset.y >= viewport!!.layoutInfo.viewportStartOffset &&
                        item.offset.y + item.size.height <= viewport!!.layoutInfo.viewportEndOffset)
                }
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                assertTrue("Bottom does not jump to another control", focused("Fixture source ${index + 1}"))
                while (index >= columns) {
                    index -= columns
                    key(KeyEvent.KEYCODE_DPAD_UP)
                    await("$portal returns to source ${index + 1}") { focused("Fixture source ${index + 1}") }
                }
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Up exits the first row to the header") {
                    focused("Add to Favourites")
                }
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Up reaches the sheet close button") { focused("Close streams") }
                assertNull(find("Related channels (1)"))
                assertNull(find("Previous channel"))
                assertNull(find("Next channel"))
            } finally { ins.runOnMainSync { activity.finish() } }
        }
    }

    @Test fun tabsTilesSourceChoicesAndCategoryReturnSupportDpadAndTouch() {
        val activity = host()
        val now = Instant.parse("2026-10-28T10:00:00Z")
        val event = SportsEvent("event", "Fixture A vs B", "fixture-event", "Cricket", "Test", "", "A", "B", now.minusSeconds(30), now.plusSeconds(1000), listOf("One"))
        val channels = (1..40).map { SportsChannel("$it", "Fixture channel $it", "fixture-$it", "Sports") }
        val categories = listOf(SportsCategory("news", "Fixture News"), SportsCategory("external", "Fixture Playlist", link = "https://fixture.invalid/list"))
        val state = mutableStateOf(SportsState(events = listOf(event), channels = channels, categories = categories, loading = false))
        var picked = -1; var favourites = 0
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val pages = rememberSaveableStateHolder()
                fun back() { state.value = state.value.let { old -> when {
                    old.selected != null -> old.copy(channel = null, event = null, streams = emptyList(), restoreBrowseFocus = true)
                    old.collection != null -> old.copy(collection = null, collectionChannels = emptyList(), restoreBrowseFocus = true)
                    else -> old
                } } }
                pages.SaveableStateProvider(state.value.browseRoute) {
                    androidx.activity.compose.BackHandler(state.value.selected != null || state.value.collection != null) { back() }
                    var sport by rememberSaveable { mutableStateOf("All sports") }; var status by rememberSaveable { mutableStateOf("Now & next") }
                    var query by rememberSaveable { mutableStateOf("") }
                    SportsBrowseContent(state.value, now, sport, { sport = it }, status, { status = it }, query, { query = it },
                        ::back, {}, { state.value = state.value.copy(event = it) }, { picked = it },
                        selectTab = { state.value = state.value.copy(tab = it, channel = null, event = null, collection = null, restoreBrowseFocus = false) },
                        openChannel = { state.value = state.value.copy(channel = it, streams = listOf(SportsStream("https://fixture.invalid/one", "Fixture source 1"), SportsStream("https://fixture.invalid/two", "Fixture source 2"))) },
                        openCategory = { state.value = state.value.copy(collection = it, collectionChannels = channels, restoreBrowseFocus = false) },
                        toggleFavourite = { favourites++; state.value = state.value.copy(favourites = listOf(it)) })
                }
            } } }
            val configuration = ins.targetContext.resources.configuration
            val phone = com.nikhil.niktv.discovery.usesDiscoveryPhoneLayout(configuration,
                ins.targetContext.isTvLikeDevice(configuration))
            await("The current layout's intended Sports entry is focused") { focused(if (phone) "Sports options" else "Events") }
            if (phone) {
                // The phone has a bottom dock; wide layouts navigate the header.
                click("Channels")
                await("Phone channel dock destination is mounted") { find("40 channels") != null }
                var destination = find("Channels")
                while (destination != null && !destination.isFocusable) destination = destination.parent
                assertTrue("Channel dock accepts directional focus", destination?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
                await("Channel dock has focus before entering content") { focused("Channels") }
            } else {
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Right reaches Channels") { focused("Channels") }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Channels shows its directory") { find("40 channels") != null && focused("Channels") }
            }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters first channel") { focused("Fixture channel 1") }
            val firstBounds = android.graphics.Rect().also { requireNotNull(find("Fixture channel 1")).getBoundsInScreen(it) }
            val secondBounds = android.graphics.Rect().also { requireNotNull(find("Fixture channel 2")).getBoundsInScreen(it) }
            key(if (firstBounds.top == secondBounds.top) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN)
            await("Direction moves exactly one channel tile") { focused("Fixture channel 2") }
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 120L)
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            await("Held tile opens action popup") { find("Add to Favourites") != null }
            assertEquals("Release cannot select a popup action", 0, favourites)
            await("Hold opens the source sheet without playing") { focused("Fixture source 1") }
            Thread.sleep(350)
            NavigationAuditEvidence.capture("tv-sports-streams")
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Favourites remains accessible above the links") { focused("Add to Favourites") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Popup closes and restores its tile") { favourites == 1 && focused("Fixture channel 2") }
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 120L)
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            await("First source focuses without autoplay") { focused("Fixture source 1") }
            assertEquals(-1, picked)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right moves to source two") { focused("Fixture source 2") }
            key(KeyEvent.KEYCODE_BACK)
            await("Back restores the opened channel") { focused("Fixture channel 2") }
            click("Sports options")
            await("Category navigation belongs to the options menu") { find("Categories") != null }
            val categoryFocus = CopyOnWriteArrayList<String>()
            ins.uiAutomation.setOnAccessibilityEventListener { event ->
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED && event.packageName?.toString() == ins.targetContext.packageName) {
                    val source = event.source
                    // A focus event may describe an aggregate pane. Descendant
                    // labels do not establish which child actually had focus.
                    val directLabels = listOfNotNull(event.contentDescription, source?.contentDescription, source?.text)
                        .map { it.toString().trim() }.filter(String::isNotEmpty)
                    if (directLabels.isNotEmpty()) categoryFocus.addAll(directLabels)
                    else event.text.singleOrNull()?.toString()?.trim()?.let(categoryFocus::add)
                }
            }
            click("Categories")
            await("Categories renders and retains its menu origin") { find("2 categories") != null && focused("Sports options") }
            assertFalse("Category entry cannot flash the unrelated Events tab: $categoryFocus",
                categoryFocus.any { it == "Events" })
            NavigationAuditEvidence.capture("sports-categories-options-entry")
            ins.uiAutomation.setOnAccessibilityEventListener(null)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters a category") { focused("Fixture News") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Category channels loaded") { find("40 channels") != null }
            if (phone) key(KeyEvent.KEYCODE_BACK) else click("Back")
            await("Back restores category origin") { focused("Fixture News") }
            assertEquals("Catalogue navigation never plays", -1, picked)
        } finally { ins.uiAutomation.setOnAccessibilityEventListener(null); ins.runOnMainSync { activity.finish() } }
    }

    @Test fun playlistGroupPopupFiltersAndReturnsFocusToItsButton() {
        val activity = host()
        val provider = SportsCategory("fixture", "Fixture Provider", link = "https://fixture.invalid/list")
        val rows = listOf(SportsChannel("1", "Fixture News TV", "", group = "News", playlist = provider), SportsChannel("2", "Fixture Sport TV", "", group = "Sport", playlist = provider))
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                SportsBrowseContent(SportsState(tab = SportsTab.CATEGORIES, collection = provider, collectionChannels = rows, loading = false), Instant.now(),
                    "All sports", {}, "Now & next", {}, "", {}, {}, {}, {}, {})
            } } }
            await("Group action visible") { find("Group: All groups") != null }
            click("Group: All groups")
            await("Group chooser opens") { find("Playlist groups") != null && focused("All groups") }
            click("Sport")
            await("Group filter leaves one channel") { find("1 channel") != null && find("Fixture Sport TV") != null && find("Fixture News TV") == null }
            await("Focus returns to group action") { focused("Group: Sport") }
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    @Test fun emptyDirectoryDoesNotSendDpadFocusToAnUnattachedTile() {
        val activity = host()
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                SportsBrowseContent(SportsState(tab = SportsTab.CHANNELS, loading = false), Instant.now(),
                    "All sports", {}, "Now & next", {}, "", {}, {}, {}, {}, {})
            } } }
            await("Empty Sports directory renders") { focused("Sports") && find("Nothing to show") != null }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Focus remains on the tab without a crash") { focused("Sports") }
            NavigationAuditEvidence.capture("sports-empty-directory-focus")
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    @Test fun unavailableChannelDialogKeepsItsReasonAndRecoveryActionsVisible() {
        val activity = host()
        val message = "The available sources could not play. Retry to fetch fresh links, or choose another source."
        var chosen = false
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                var shown by remember { mutableStateOf(true) }
                if (shown) SportsPlaybackErrorDialog(message, true, {}, { chosen = true; shown = false }, {})
            } } }
            await("Failure reason remains visible") { find(message) != null && focused("Refresh and retry") }
            val screen = ins.targetContext.resources.displayMetrics.heightPixels
            for (label in listOf(message, "Refresh and retry", "Choose another source")) {
                val rect = android.graphics.Rect().also { requireNotNull(find(label)).getBoundsInScreen(it) }
                assertTrue("Visible bounded error content: $label", rect.height() > 0 && rect.top >= 0 && rect.bottom <= screen)
            }
            val retry = android.graphics.Rect().also { requireNotNull(find("Refresh and retry")).getBoundsInScreen(it) }
            assertTrue("Action must not expand to full dialog height", retry.height() < screen / 3)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches source recovery") { focused("Choose another source") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Recovery action closes the failed player") { chosen && find("Channel unavailable") == null }
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    @Test fun holdToFlagFiltersAndUnflaggingLastResultRestoreDpadFocus() {
        val activity = host()
        val store = SportsAvailabilityStore(ins.targetContext)
        ins.targetContext.getSharedPreferences("sports_availability_v1", 0).edit().clear().commit()
        val channels = listOf(SportsChannel("a", "Fixture A", "fixture-a"), SportsChannel("b", "Fixture B", "fixture-b"))
        val state = mutableStateOf(SportsState(tab = SportsTab.CHANNELS, channels = channels, loading = false))
        var played = false
        fun hold() {
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 120L)
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        }
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                SportsBrowseContent(state.value, Instant.now(), "All sports", {}, "Now & next", {}, "", {},
                    { state.value = state.value.copy(channel = null, restoreBrowseFocus = true) }, {}, {}, { played = true },
                    chooseStreams = { state.value = state.value.copy(channel = it) },
                    openChannel = { played = true }, toggleChannelFlag = { item ->
                        val flags = if (item.key in state.value.channelFlags) store.clear(item.key) else store.flag(item.key, SportsFlagReason.MANUAL)
                        state.value = state.value.copy(channelFlags = flags)
                    }, setAvailabilityFilter = { filter -> store.setFilter(filter); state.value = state.value.copy(availabilityFilter = filter) })
            } } }
            await("Sports tab focused") { focused("Sports") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("First tile focused") { focused("Fixture A") }
            hold()
            await("Flag action is available on hold") { focused("Add to Favourites") && find("Flag as unavailable") != null }
            assertTrue(store.flags().isEmpty())
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad reaches flag action") { focused("Flag as unavailable") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Flagged tile regains focus") { focused("Fixture A") && find("Flagged unavailable") != null }
            assertEquals(SportsFlagReason.MANUAL, SportsAvailabilityStore(ins.targetContext).flags()[channels.first().key]?.reason)
            click("Availability: All channels")
            await("Filter opens on current choice") { focused("All channels") }
            click("Hide flagged")
            await("Flagged channel hidden, filter focused") { find("Fixture A") == null && find("Fixture B") != null && focused("Availability: Hide flagged") }
            assertEquals(SportsAvailabilityFilter.HIDE_FLAGGED, SportsAvailabilityStore(ins.targetContext).filter())
            availability("Hide flagged", "Flagged only")
            await("Only flagged channels remain") { find("Fixture A") != null && find("Fixture B") == null && focused("Availability: Flagged only") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters flagged results") { focused("Fixture A") }
            hold()
            await("Flag can be removed") { find("Remove flag") != null }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Remove focused") { focused("Remove flag") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Last result removed and focus recovers") { find("0 channels") != null && find("Fixture A") == null && focused("Availability: Flagged only") }
            assertTrue(SportsAvailabilityStore(ins.targetContext).flags().isEmpty())
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up reaches the active tab") { focused("Sports") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("An empty filtered directory still exposes recovery") { focused("Availability: Flagged only") }
            NavigationAuditEvidence.capture("sports-empty-filter-recovery-focus")
            availability("Flagged only", "All channels")
            await("Both channels return without flags") { find("Fixture A") != null && find("Fixture B") != null && find("Flagged unavailable") == null }
            assertFalse("Flagging/filtering cannot play a stream", played)
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    @Test fun eventAndCategoryChannelFlagsUseTheSameIdentityWithoutHidingCategories() {
        val activity = host()
        val event = SportsEvent("event", "Fixture A vs B", "fixture-event", "Cricket", "Test", "", "A", "B", null, null, emptyList())
        val category = SportsCategory("fixture", "Fixture category")
        val flag = SportsChannelFlag(SportsFlagReason.PLAYBACK_FAILED, System.currentTimeMillis())
        val state = mutableStateOf(SportsState(events = listOf(event), categories = listOf(category), loading = false,
            channelFlags = mapOf(event.slug to flag), availabilityFilter = SportsAvailabilityFilter.FLAGGED_ONLY))
        try {
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                SportsBrowseContent(state.value, Instant.now(), "All sports", {}, "All events", {}, "", {}, {}, {}, {}, {},
                    selectTab = { state.value = state.value.copy(tab = it) },
                    openCategory = { state.value = state.value.copy(collection = it, collectionChannels = listOf(event.asChannel())) },
                    setAvailabilityFilter = { state.value = state.value.copy(availabilityFilter = it) })
            } } }
            await("Event shows automatic failure marker") { find(event.title) != null && find("Previously failed") != null }
            click("Categories")
            await("Category folders are not availability-filtered") { find(category.title) != null && find("Availability: Flagged only") == null }
            click(category.title)
            await("Same channel marker in category results") { find(event.title) != null && find("Previously failed") != null && find("Availability: Flagged only") != null }
            availability("Flagged only", "Hide flagged")
            await("Category results obey availability filter") { find(event.title) == null && find("0 channels") != null }
        } finally { ins.runOnMainSync { activity.finish() } }
    }

    @Test fun tapStartsFirstAvailableStreamAndHoldWaitsForSelection() {
        val activity = host()
        val store = androidx.lifecycle.ViewModelStore()
        val event = SportsEvent("1", "Test match", "test-event", "Cricket", "Series", "", "A", "B", null, null, emptyList())
        val valid = SportsStream("https://fixture.invalid/first.m3u8", "First")
        val alternate = valid.copy(link = "https://fixture.invalid/alternate.m3u8", title = "Alternate")
        var links = listOf(valid, alternate)
        val repository = object : SportsCatalogueRepository {
            override val transport = SportsTransport { _, _ -> error("No network expected") }
            override val servers = kotlinx.coroutines.flow.MutableStateFlow(SportsServersState())
            override suspend fun events(refresh: Boolean) = listOf(event)
            override suspend fun categories(refresh: Boolean) = emptyList<SportsCategory>()
            override suspend fun channels(category: SportsCategory, refresh: Boolean) = emptyList<SportsChannel>()
            override suspend fun eventFilters(refresh: Boolean) = emptyList<SportsEventFilter>()
            override suspend fun detail(slug: String, refresh: Boolean) = SportsChannelDetail(links)
            override suspend fun checkServers() = Unit
            override suspend fun selectServer(base: String?) = Unit
        }
        lateinit var vm: SportsViewModel
        try {
            ins.runOnMainSync {
                vm = SportsViewModel(activity.application, catalogue = repository)
                store.put("sports", vm)
                vm.open(event)
            }
            await("Tap resolves the first stream") { vm.state.value.playing?.link == valid.link }
            ins.runOnMainSync { vm.back() }
            assertNull(vm.state.value.selected)
            ins.runOnMainSync { vm.chooseStreams(event.asChannel()) }
            await("Manual choices are ready") { vm.state.value.streams.size == 2 }
            assertFalse(vm.state.value.playback.active)
            ins.runOnMainSync { vm.play(1) }
            await("Manual selection resolves the chosen link") { vm.state.value.playing?.link == alternate.link }
            ins.runOnMainSync {
                vm.back()
                assertNotNull(vm.state.value.selected)
                vm.back()
                links = listOf(valid.copy(type = 1), alternate)
                vm.openChannel(event.asChannel())
            }
            await("Unavailable first link falls back") { vm.state.value.playing?.link == alternate.link }
            ins.runOnMainSync {
                vm.back()
                links = emptyList()
                vm.open(event)
            }
            await("No links leaves the sheet open for retry") {
                vm.state.value.selected != null && !vm.state.value.loadingStreams && vm.state.value.streams.isEmpty()
            }
            assertNull(vm.state.value.playing)
        } finally { ins.runOnMainSync { store.clear(); activity.finish() } }
    }

    @Test fun liveHubMetadataAndSelectedSportsSourceUseTheExistingPlayer() {
        val activity = host()
        val audio = ins.targetContext.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        val volume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        lateinit var vm: SportsViewModel
        try {
            ins.targetContext.getSharedPreferences("sports_availability_v1", 0).edit().clear().commit()
            SportsAvailabilityStore(ins.targetContext).flag("willow-", SportsFlagReason.PLAYBACK_FAILED)
            ins.runOnMainSync { vm = ViewModelProvider(activity)[SportsViewModel::class.java] }
            await("Live Events catalogue", 45_000) { !vm.state.value.loading }
            assertNull(vm.state.value.error); assertTrue(vm.state.value.events.isNotEmpty()); assertTrue(vm.state.value.filters.isNotEmpty())
            ins.runOnMainSync { vm.selectTab(SportsTab.CHANNELS) }
            await("Sports directory", 45_000) { !vm.state.value.loading }
            assertNull(vm.state.value.error); assertTrue(vm.state.value.channels.isNotEmpty()); assertNull(vm.state.value.playing)
            val willow = vm.state.value.channels.firstOrNull { it.slug == "willow-" } ?: vm.state.value.channels.first()
            ins.runOnMainSync { vm.chooseStreams(willow) }
            await("Channel detail", 35_000) { !vm.state.value.loadingStreams }
            assertNull(vm.state.value.streamError); assertTrue(vm.state.value.streams.isNotEmpty()); assertTrue(vm.state.value.detail.related.isNotEmpty())
            ins.runOnMainSync { vm.play(0) }
            await("Selected source resolves", 35_000) { vm.state.value.playing != null || vm.state.value.streamError != null }
            assertNull(vm.state.value.streamError)
            val stream = requireNotNull(vm.state.value.playing)
            val attemptId = vm.state.value.playback.attemptId
            ins.runOnMainSync { vm.playbackRendered(attemptId - 1) }
            assertEquals("Stale frame must not clear a flag", SportsFlagReason.PLAYBACK_FAILED, vm.state.value.channelFlags[willow.key]?.reason)
            audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
            val rendered = CountDownLatch(1)
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                SportsPlayer(stream, willow.title, {}, onVideoFrameRendered = { vm.playbackRendered(attemptId); rendered.countDown() })
            } } }
            assertTrue("Existing sports player renders the channel", rendered.await(30, TimeUnit.SECONDS))
            await("Actual video clears automatic failure marker") { vm.state.value.channelFlags[willow.key] == null }
            ins.runOnMainSync { vm.toggleChannelFlag(willow); vm.playbackRendered(attemptId) }
            assertEquals("Successful playback preserves manual flags", SportsFlagReason.MANUAL, vm.state.value.channelFlags[willow.key]?.reason)
            ins.runOnMainSync { vm.toggleChannelFlag(willow) }
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) { androidx.compose.material3.Text("Playback check complete") } }; vm.back(); vm.back(); vm.selectTab(SportsTab.CATEGORIES) }
            await("Category index", 45_000) { !vm.state.value.loading }
            assertNull(vm.state.value.error); assertTrue(vm.state.value.categories.any { it.isPlaylist }); assertNull(vm.state.value.playing)
            val external = vm.state.value.categories.first { it.title.equals("SAMSUNG TV", true) }
            ins.runOnMainSync { vm.openCategory(external) }
            await("External playlist channels", 40_000) { !vm.state.value.loading }
            assertNull(vm.state.value.error); assertTrue(vm.state.value.collectionChannels.isNotEmpty()); assertNull(vm.state.value.playing)
            android.util.Log.i("NikTvSportsHubTest", "Events=${vm.state.value.events.size}; Sports=${vm.state.value.channels.size}; categories=${vm.state.value.categories.size}; external channels=${vm.state.value.collectionChannels.size}; first video frame rendered")
        } finally {
            ins.runOnMainSync { runCatching { vm.back() } }
            ins.runOnMainSync { activity.finish() }
            audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, volume, 0)
        }
    }
}
