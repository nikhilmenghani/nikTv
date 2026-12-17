package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.DashboardSurface
import com.nikhil.niktv.model.TmdbHomeSection
import com.nikhil.niktv.torrent.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class WatchProvidersDeviceTest {
    private val test get() = InstrumentationRegistry.getInstrumentation()
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) test.uiAutomation.clearCache()
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString()?.lineSequence()?.any { it == label } == true || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
            return null
        }
        return find(test.uiAutomation.rootInActiveWindow)
    }
    private fun await(message: String, ready: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (ready()) return; Thread.sleep(40) }
        NavigationAuditEvidence.capture("watch-provider-failure")
        fail(message)
    }
    private fun action(label: String, action: Int) {
        var n = node(label)
        repeat(8) { if ((action == AccessibilityNodeInfo.ACTION_FOCUS && n?.isFocusable != true) || (action == AccessibilityNodeInfo.ACTION_CLICK && n?.isClickable != true)) n = n?.parent }
        assertTrue("Reachable $label", n?.performAction(action) == true)
    }
    private fun focused(label: String): Boolean {
        var n = node(label); repeat(8) { if (n?.isFocused == true) return true; n = n?.parent }; return false
    }
    private fun host(): PlaybackFixtureHostActivity {
        val context = test.targetContext; check(context.packageName.endsWith(".regression"))
        return test.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
    }
    private fun key(code: Int) { test.sendKeyDownUpSync(code); test.waitForIdleSync() }

    @Test fun tvBackFromLoadingGenrePreservesHomeMenu() {
        org.junit.Assume.assumeTrue(test.targetContext.isTvLikeDevice(test.targetContext.resources.configuration))
        val activity = host()
        test.setInTouchMode(false)
        val shared = SharedDiscoveryHeader()
        val open = mutableStateOf(false)
        val gate = CompletableDeferred<Unit>()
        val cards = (1..12).map { DiscoveryCard(it, false, "Late film $it") }
        try {
            test.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalSharedDiscoveryHeader provides shared, LocalDiscoveryExperiment provides true) {
                    val tab = remember { FocusRequester() }
                    val tile = remember { FocusRequester() }
                    Column {
                        DiscoveryTopNavigation(DashboardSurface.HOME, "Test", tab, tile, {}, {}, {}, {}, false, {}, null,
                            shareAcrossTabs = true)
                        DiscoveryAction("Comedy genre", modifier = Modifier.focusRequester(tile).onPreviewKeyEvent {
                            it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown &&
                                shared.entryRequester(tab).requestFocus()
                        }) { open.value = true }
                    }
                    LaunchedEffect(open.value) { if (!open.value) tile.requestFocus() }
                    val back = { open.value = false }
                    if (open.value) androidx.compose.ui.window.Dialog(back,
                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                        DiscoveryLibraryScreen(NikTvState(), DiscoveryLibraryDestination.PROVIDERS, back,
                            select = { back() }, navigate = { back() }, focusNavigationOnEntry = false) {
                            FilteredTmdbCollection(WatchProvider(35, "Comedy"), "Hollywood",
                                TmdbCollectionSpec(false, genre = 35), back, true, { _, _ -> },
                                pageSource = { _, _, _, _ -> gate.await(); WatchProviderPage(cards, 1, 1) })
                        }
                    }
                }
            } } }
            await("Home genre focused") { focused("Comedy genre") }
            val home = requireNotNull(shared.focusTargets["Home"])
            repeat(2) { visit ->
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Reach parent Home tab") { focused("Home") }
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Reenter genre tile") { focused("Comedy genre") }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Enter genre while loading") { open.value && node("Comedy genre") == null && focused("Home") }
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Navigate to Movies before results arrive") { focused("Movies") }
                if (visit == 1) {
                    gate.complete(Unit)
                    await("Results load") { node("Late film 1") != null }
                    test.waitForIdleSync()
                    assertTrue(focused("Movies"))
                }
                key(KeyEvent.KEYCODE_BACK)
                await("Back restores genre") { focused("Comedy genre") }
                assertSame(home, shared.focusTargets["Home"])
            }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Reach Home after second visit") { focused("Home") }
            NavigationAuditEvidence.capture("genre-return-home")
        } finally { gate.cancel(); test.runOnMainSync { activity.finish() } }
    }

    @Test fun tvTorrentGenreMenuAndReturn() = torrentMenu(false)
    @Test fun torrentTabActivationKeepsTheSelectedDestination() = torrentMenu(true)

    private fun torrentMenu(switchTabs: Boolean) {
        org.junit.Assume.assumeTrue(test.targetContext.isTvLikeDevice(test.targetContext.resources.configuration))
        val activity = host()
        test.setInTouchMode(false)
        val context = test.targetContext
        val users = UserSyncStore.get(context)
        val account = "8" + SystemClock.uptimeMillis()
        runBlocking {
            users.selectAccount(account)
            val profile = users.createProfile("Genre fixture")
            users.setProfileEnabled(profile.id, true)
            users.selectProfile(profile.id)
            ProfilePortalAccess.setAllowed(context, UserScope(account, profile.id), ProfilePortalAccess.TORRENTS, true)
        }
        val store = androidx.lifecycle.ViewModelStore()
        val cards = (1..24).map { DiscoveryCard(it, false, "Torrent film $it", date = "2020-01-01") }
        val comedy = WatchProvider(35, "Comedy")
        lateinit var model: TorrentPortalViewModel
        fun openGenre() = model.homeCollection(TorrentHomeCollection("genre", "Comedy", false,
            genre = comedy, market = GenreMarket.HOLLYWOOD), "home:genres:HOLLYWOOD:35")
        try {
            test.runOnMainSync {
                model = TorrentPortalViewModel(activity.application,
                    collectionSource = { _, _, _, _ -> WatchProviderPage(cards, 1, 1) })
                store.put("genre", model)
                @Suppress("UNCHECKED_CAST")
                val state = TorrentPortalViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
                    .get(model) as kotlinx.coroutines.flow.MutableStateFlow<TorrentPortalState>
                state.value = state.value.copy(homeData = TorrentHomeState(
                    shelves = listOf(TorrentHomeShelf(TmdbHomeSection.TRENDING_MOVIES, cards.map { it.copy(title = "Home film") }, loaded = true)),
                    genres = listOf(comedy), genresLoaded = true))
                activity.setContent { MaterialTheme(colorScheme = NikColors) {
                    TorrentPortalScreen(model, "Test", {}, {})
                } }
            }
            if (switchTabs) {
                await("Home hero ready") { node("Open") != null }
                val tabs = listOf("Home", "Movies", "Series", "My List")
                lateinit var frames: MenuFocusFrames
                test.runOnMainSync { frames = MenuFocusFrames(activity) }
                action("Home", AccessibilityNodeInfo.ACTION_FOCUS)
                await("Initial Home focus") { focused("Home") }
                try {
                    fun selected(label: String) = if (label == "My List") model.state.value.libraryPage == TorrentLibraryPage.MY_LIST
                        else model.state.value.libraryPage == null && model.state.value.surface.trialTitle() == label
                    fun switch(label: String, touch: Boolean = false) {
                        frames.history.clear()
                        if (touch) {
                            frames.tap(test, label)
                        } else {
                            await("Reach $label before activation") { frames.focus == label }
                            key(KeyEvent.KEYCODE_DPAD_CENTER)
                        }
                        await("Navigate to $label") { selected(label) }
                        test.waitForIdleSync()
                        await("Committed $label") { frames.selected == label }
                        test.uiAutomation.waitForIdle(100, 3000)
                        val current = frames.focus
                        assertFalse("Back flashed on $label: ${frames.history}", "Back" in frames.history)
                        NavigationAuditEvidence.capture("torrent-tab-${if (touch) "tap" else "ok"}-${label.replace(" ", "-")}")
                        assertTrue("After $label (touch=$touch), focus moved to $current", current == label || touch && current == null)
                    }
                    for (label in tabs.drop(1)) {
                        key(KeyEvent.KEYCODE_DPAD_RIGHT)
                        switch(label)
                    }
                    for (label in tabs.dropLast(1).asReversed()) {
                        key(KeyEvent.KEYCODE_DPAD_LEFT)
                        switch(label)
                    }
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Home Down reaches hero") { focused("Open") }
                    key(KeyEvent.KEYCODE_DPAD_UP)
                    await("Home Up returns to selected tab") { frames.focus == "Home" }
                    for (label in tabs.drop(1) + "Home") switch(label, touch = true)
                    frames.history.clear()
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("Remote re-enters the tapped menu") { frames.focus in listOf("Home", "Movies") }
                    assertFalse("Remote flashed Back after touch: ${frames.history}", "Back" in frames.history)
                    frames.assertStablePosition()
                } finally { test.runOnMainSync { frames.dispose() } }
                return
            }
            repeat(2) { visit ->
                if (visit == 0) {
                    await("Home ready") { node("Open") != null }
                    action("Open", AccessibilityNodeInfo.ACTION_FOCUS)
                    await("Home hero focused") { focused("Open") }
                    repeat(12) { if (!focused("Comedy")) { key(KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(200) } }
                    await("Reach Comedy rail") { focused("Comedy") }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                } else test.runOnMainSync { openGenre() }
                await("Torrent genre loaded") { model.state.value.homeCollection != null && node("Torrent film 1") != null }
                await("First poster is ready") { node("Torrent film 1")?.isVisibleToUser == true }
                action("Torrent film 1", AccessibilityNodeInfo.ACTION_FOCUS)
                await("Torrent film focused") { focused("Torrent film 1") }
                repeat(2) { key(KeyEvent.KEYCODE_DPAD_UP) }
                await("Reach menu from Torrent collection") { focused("Home") || focused("Search") }
                if (focused("Search")) key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Reach Torrent Home tab") { focused("Home") }
                Thread.sleep(250)
                NavigationAuditEvidence.capture("torrent-genre-menu")
                if (visit == 0) {
                    key(KeyEvent.KEYCODE_BACK)
                    await("Torrent returns to genre") { model.state.value.homeCollection == null && model.state.value.returnFocus == null && focused("Comedy") }
                    repeat(14) { if (!focused("Home") && !focused("Search")) { key(KeyEvent.KEYCODE_DPAD_UP); Thread.sleep(180) } }
                    await("Reach menu from Torrent Home") { focused("Home") || focused("Search") }
                    NavigationAuditEvidence.capture("torrent-genre-return")
                } else {
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("Reach Movies") { focused("Movies") }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Open Movies") { model.state.value.homeCollection == null && model.state.value.surface == DashboardSurface.MOVIES }
                }
            }
        } finally { test.runOnMainSync { activity.finish(); store.clear() } }
    }

    @Test fun tvGenreGridReturnsToMenuAndActivatesEachDestination() {
        org.junit.Assume.assumeTrue(test.targetContext.isTvLikeDevice(test.targetContext.resources.configuration))
        val activity = host()
        test.setInTouchMode(false)
        val route = mutableStateOf("")
        val visit = mutableIntStateOf(0)
        val cards = (1..24).map { DiscoveryCard(it, false, "Comedy film $it") }
        try {
            test.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val shared = remember { SharedDiscoveryHeader() }
                CompositionLocalProvider(
                    LocalSharedDiscoveryHeader provides shared, LocalDiscoveryExperiment provides true) {
                    key(visit.intValue) {
                        val back = { route.value = "Back" }
                        if (route.value.isEmpty()) androidx.compose.ui.window.Dialog(back,
                            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                            DiscoveryLibraryScreen(NikTvState(), DiscoveryLibraryDestination.PROVIDERS, back,
                                select = { route.value = it.trialTitle() }, navigate = { route.value = it },
                                focusNavigationOnEntry = false) {
                                FilteredTmdbCollection(WatchProvider(35, "Comedy"), "Hollywood",
                                    TmdbCollectionSpec(false, genre = 35), back, true, { _, _ -> },
                                    pageSource = { _, _, _, _ -> WatchProviderPage(cards, 1, 1) })
                            }
                        }
                    }
                }
            } } }
            for ((offset, destination) in listOf(0 to "Home", -2 to "Back", 1 to "Movies",
                2 to "Series", 3 to "Live TV", 4 to "My List")) {
                test.runOnMainSync { route.value = ""; visit.intValue++ }
                await("Genre opens on a film") { focused("Comedy film 1") }
                if (offset == 0) NavigationAuditEvidence.capture("genre-first-film")
                key(KeyEvent.KEYCODE_DPAD_UP)
                if (!focused("Home")) key(KeyEvent.KEYCODE_DPAD_UP)
                await("Up reaches the Home tab from the genre") { focused("Home") }
                if (offset == 0) NavigationAuditEvidence.capture("genre-home-menu")
                fun homeBounds() = Rect().also { requireNotNull(node("Home")).getBoundsInScreen(it) }
                val before = homeBounds()
                repeat(kotlin.math.abs(offset)) { key(if (offset < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT) }
                await("Reach $destination") { focused(destination) }
                if (destination == "Movies") {
                    assertEquals("Moving focus must not open Movies", "", route.value)
                    assertEquals("Home stays in place as the outline moves", before, homeBounds())
                    NavigationAuditEvidence.capture("iptv-home-focus-movies")
                }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Activate $destination") { route.value == destination }
            }
        } finally { test.runOnMainSync { activity.finish() } }
    }

    @Test fun lazyRowsSupportRemotePagingTouchFiltersAndBoundedMetadata() {
        val activity = host(); test.setInTouchMode(false)
        var model: WatchProvidersModel? = null
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        var opened = ""
        val source = object : WatchProvidersSource {
            override suspend fun regions() = listOf(WatchRegion("IN", "India"))
            override suspend fun providers(region: String, series: Boolean, refresh: Boolean) = (1..30).map { WatchProvider(it, "Provider $it") }
            override suspend fun titles(region: String, series: Boolean, provider: Int, page: Int, stale: (WatchProviderPage) -> Unit, refresh: Boolean): WatchProviderPage {
                requests += "$provider:$page:$series:refresh=$refresh"
                return WatchProviderPage((1..10).map { DiscoveryCard(page * 100 + it, series, "${if (series) "Show" else "Film"} $provider-$page-$it", date = "2020-01-01") }, page, 2)
            }
        }
        try {
            test.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val scope = rememberCoroutineScope()
                val controller = remember { WatchProvidersModel(scope, source).also { model = it } }
                val state by controller.state.collectAsState()
                var query by remember { mutableStateOf("") }; var search by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { controller.select() }
                WatchProviderRows(state, controller::load, controller::leave, query, search, { query = it },
                    remember { FocusRequester() }, remember { FocusRequester() }, {}, { search = !search },
                    { controller.select(series = it) }, controller::refresh, { card, _ -> opened = card.title })
            } } }
            await("First provider ready") { node("Film 1-1-1") != null }
            assertTrue("Opening tab must not fetch all 30 provider feeds", requests.size < 8)
            action("Film 1-1-1", AccessibilityNodeInfo.ACTION_FOCUS)
            await("First film focused") { focused("Film 1-1-1") }
            val before = Rect(); node("Film 1-1-1")!!.getBoundsInScreen(before)
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right enters adjacent title") { focused("Film 1-1-2") }
            val after = Rect(); node("Film 1-1-2")!!.getBoundsInScreen(after)
            assertTrue("Horizontal focus must not vertically jump", kotlin.math.abs(before.top - after.top) < 12)
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK opens selected details callback") { opened == "Film 1-1-2" }
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches the next provider heading or posters") {
                focused("Film 2-1-2") || focused("Film 2-1-1") || focused("View all Provider 2")
            }
            NavigationAuditEvidence.capture("watch-provider-next-row-entry")
            if (focused("View all Provider 2")) {
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down from the provider heading enters its posters") { focused("Film 2-1-2") || focused("Film 2-1-1") }
            }
            action("Film 2-1-1", AccessibilityNodeInfo.ACTION_CLICK)
            await("Touch opens selected title") { opened == "Film 2-1-1" }
            // Reset viewport without relying on a particular remote scroll timing.
            test.runOnMainSync { model!!.select(series = true) }
            await("Media type change rejects movie rows") { node("Show 1-1-1") != null }
            assertNull(node("Film 1-1-1"))
            action("Refresh providers", AccessibilityNodeInfo.ACTION_CLICK)
            await("Refresh reloads same-region rows even with immediate cached catalogue") { requests.any { it.startsWith("1:1:true:") && it.endsWith("refresh=true") } }
            action("Filter providers", AccessibilityNodeInfo.ACTION_CLICK)
            await("Search expands only on click") { node("Filter providers") != null }
            action("Show 1-1-1", AccessibilityNodeInfo.ACTION_FOCUS)
            repeat(10) { test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT); Thread.sleep(40) }
            await("More receives focus at row end") { focused("More") }
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Provider pagination appends next page") { model!!.state.value.rows[1]?.page == 2 }
            await("New page focuses its first title") { focused("Show 1-2-1") }
            assertEquals(20, model!!.state.value.rows[1]!!.cards.size)
        } finally { test.runOnMainSync { activity.finish() } }
    }
    @Test fun emptyAndLoadingProviderRowsDoNotTrapVerticalRemoteFocus() {
        for (loading in listOf(false, true)) {
            val activity = host()
            test.setInTouchMode(false)
            val firstName = if (loading) "Loading provider" else "Empty provider"
            val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
            val state = WatchProvidersState(
                providers = listOf(WatchProvider(1, firstName), WatchProvider(2, "Ready provider")),
                rows = mapOf(1 to WatchProviderRow(emptyList(), 1, false, loading),
                    2 to WatchProviderRow(listOf(DiscoveryCard(991, false, "Ready provider film", date = "2020-01-01")), 1, false)),
                loading = false)
            fun exactFocus(label: String): Boolean {
                if (android.os.Build.VERSION.SDK_INT >= 33) test.uiAutomation.clearCache()
                val root = test.uiAutomation.rootInActiveWindow
                fun walk(node: AccessibilityNodeInfo?, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
                    node ?: return null
                    for (index in 0 until node.childCount) walk(node.getChild(index), matches)?.let { return it }
                    return node.takeIf(matches)
                }
                val target = walk(root) { it.text?.toString()?.lineSequence()?.any { text -> text == label } == true || it.contentDescription?.toString() == label }
                    ?: return false
                val owner = generateSequence(target) { it.parent }.firstOrNull { it.isClickable } ?: target
                val input = walk(root) { it.isFocused }
                val currentOwner = input?.let { generateSequence(it) { parent -> parent.parent }.firstOrNull { it.isClickable } ?: it }
                return owner == currentOwner
            }
            try {
                test.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                    WatchProviderRows(state, { _, _ -> }, {}, "", false, {}, remember { FocusRequester() },
                        remember { FocusRequester() }, {}, {}, {}, {}, { card, _ -> opened.add(card.title) },
                        viewAll = { provider, _ -> opened.add(provider.name) })
                } } }
                await("Both provider headings are attached, loading=$loading") {
                    node("View all $firstName") != null && node("View all Ready provider") != null
                }
                action("View all $firstName", AccessibilityNodeInfo.ACTION_FOCUS)
                await("The empty/loading heading owns focus") { exactFocus("View all $firstName") }
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down skips the noninteractive provider row") { exactFocus("View all Ready provider") }
                NavigationAuditEvidence.capture("watch-provider-${if (loading) "loading" else "empty"}-row-next")
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down enters the ready provider posters") { exactFocus("Ready provider film") }
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Poster Up returns to its provider heading") { exactFocus("View all Ready provider") }
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Up returns across the noninteractive provider row") { exactFocus("View all $firstName") }
                assertTrue("Remote browsing never opens details or collections", opened.isEmpty())
            } finally { test.runOnMainSync { activity.finish() } }
        }
    }

    @Test fun smallPhoneNavigationAlwaysShowsEveryTitle() {
        val activity = host(); var selected = DiscoveryPhoneDestination.HOME
        try {
            test.runOnMainSync { activity.setContent { MaterialTheme {
                val config = android.content.res.Configuration(LocalConfiguration.current).apply { screenWidthDp = 360; smallestScreenWidthDp = 360 }
                CompositionLocalProvider(LocalConfiguration provides config) {
                    var active by remember { mutableStateOf(DiscoveryPhoneDestination.HOME) }
                    Box(Modifier.width(360.dp)) { DiscoveryPhoneBottomNavigation(active, { active = it; selected = it }) }
                }
            } } }
            val primaryDestinations = DiscoveryPhoneDestination.entries.filterNot { it == DiscoveryPhoneDestination.PROVIDERS }
            await("All five primary destinations are accessible") { primaryDestinations.all { node(it.title) != null } }
            fun hasVisibleText(label: String): Boolean {
                fun find(n: AccessibilityNodeInfo?): Boolean {
                    if (n == null) return false
                    if (n.text?.toString() == label && n.isVisibleToUser) return true
                    return (0 until n.childCount).any { find(n.getChild(it)) }
                }
                return find(test.uiAutomation.rootInActiveWindow)
            }
            assertTrue("Inactive destinations must have visible titles too", primaryDestinations.all { hasVisibleText(it.title) })
            for (destination in primaryDestinations) {
                action(destination.title, AccessibilityNodeInfo.ACTION_CLICK)
                await("${destination.title} selected") { selected == destination }
            }
            val rect = Rect(); node("My List")!!.getBoundsInScreen(rect)
            NavigationAuditEvidence.capture("phone-five-primary-destinations")
            assertTrue(rect.width() > 0 && rect.height() > 0)
        } finally { test.runOnMainSync { activity.finish() } }
    }
    @Test fun countryChooserStartsAtSelectionAndKeyboardRequiresActivation() {
        val activity = host(); test.setInTouchMode(false)
        val automation = test.uiAutomation
        val original = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun ime() = automation.windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        try {
            test.runOnMainSync { activity.setContent { MaterialTheme {
                WatchRegionDialog(listOf(WatchRegion("AL", "Albania"), WatchRegion("CA", "Canada"),
                    WatchRegion("IN", "India"), WatchRegion("US", "United States")), "IN", {}, {})
            } } }
            await("Selected region is focused") { focused("India (IN)") }
            Thread.sleep(200)
            assertFalse("Country navigation must not open keyboard", ime())
            action("Filter countries", AccessibilityNodeInfo.ACTION_FOCUS)
            Thread.sleep(200)
            assertFalse("Focusing filter must not open keyboard", ime())
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK explicitly opens keyboard") { ime() }
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back hides keyboard") { !ime() }
        } finally {
            automation.serviceInfo = automation.serviceInfo.apply { flags = original }
            test.runOnMainSync { activity.finish() }
        }
    }

    @Test fun everyProviderOpensPagedCollectionAndBackRestoresViewAll() {
        val activity = host(); test.setInTouchMode(false)
        var active: WatchProvider? = null
        var rowCount = 24
        var detail = ""
        var pages = 0
        try {
            test.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val scope = rememberCoroutineScope()
                var provider by remember { mutableStateOf<WatchProvider?>(null) }
                var loading by remember { mutableStateOf(false) }
                var count by remember { mutableIntStateOf(24) }
                val cards = remember(count) { (1..count).map { DiscoveryCard(it, false, "Grid film $it", date = "2020-01-01") } }
                val registry = remember { mutableMapOf<Int, FocusRequester>() }
                val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                fun close() {
                    provider = null; active = null
                    scope.launch { repeat(30) { withFrameNanos { }; if (runCatching { registry[1]?.requestFocus() ?: false }.getOrDefault(false)) return@launch } }
                }
                if (provider != null) WatchProviderCollection(provider!!, "IN", false,
                    WatchProviderRow(cards, if (count == 24) 1 else 2, count == 24, loading),
                    load = { more -> if (more && !loading && count == 24) {
                        pages++; loading = true
                        scope.launch { delay(100); count = 48; rowCount = 48; loading = false }
                    } }, refresh = {}, close = ::close, metadataActive = true,
                    open = { card, _ -> detail = card.title })
                else holder.SaveableStateProvider("rows") { WatchProviderRows(
                    WatchProvidersState(providers = listOf(WatchProvider(1, "Fixture one"), WatchProvider(2, "Fixture two")),
                        rows = mapOf(1 to WatchProviderRow(cards, 1, false), 2 to WatchProviderRow(cards, 1, false)), loading = false),
                    { _, _ -> }, {}, "", false, {}, remember { FocusRequester() }, remember { FocusRequester() }, {}, {}, {}, {}, { _, _ -> },
                    viewAll = { selected, _ -> provider = selected; active = selected }, viewAllRequesters = registry) }
            } } }
            await("Every provider exposes View all") { node("View all Fixture one") != null && node("View all Fixture two") != null }
            action("View all Fixture one", AccessibilityNodeInfo.ACTION_FOCUS)
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Provider full collection opens at its first tile") { active?.id == 1 && focused("Grid film 1") }
            repeat(6) { test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(80) }
            await("Scrolling auto-loads next page") { rowCount == 48 }
            assertEquals("One request per next page", 1, pages)
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Grid opens selected title callback") { detail.startsWith("Grid film ") }
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back returns to originating provider action") { active == null && focused("View all Fixture one") }
            action("View all Fixture two", AccessibilityNodeInfo.ACTION_CLICK)
            await("Another provider opens a new grid at the top") { active?.id == 2 && focused("Grid film 1") }
        } finally { test.runOnMainSync { activity.finish() } }
    }

}
