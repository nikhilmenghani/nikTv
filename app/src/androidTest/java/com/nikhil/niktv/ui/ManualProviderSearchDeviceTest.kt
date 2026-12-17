package com.nikhil.niktv.ui

import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import android.os.SystemClock
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Actual ViewModel/store paths. All provider responses come from loopback, never a subscription. */
class ManualProviderSearchDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(message: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 10000
        while (!condition() && SystemClock.uptimeMillis() < until) Thread.sleep(30)
        assertTrue(message, condition())
    }
    private fun fixture(beforeResponse: (String) -> Unit = {}, verify: (NikTvViewModel, MutableStateFlow<NikTvState>, ProfileStore, List<String>) -> Unit) {
        val app = ins.targetContext.applicationContext as Application
        check(app.packageName.endsWith(".regression"))
        runBlocking { UserSyncStore.get(app).disconnect() }
        val file = File(app.cacheDir, "search-policy-${UUID.randomUUID()}.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = ProfileStore(app, PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
        val server = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        val requests = CopyOnWriteArrayList<String>()
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    val request = reader.readLine().orEmpty()
                    while (!reader.readLine().isNullOrEmpty()) { }
                    requests += request
                    beforeResponse(request)
                    val body = """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"fresh","name":"Friends fresh result","cmd":"fixture"}]}}""".toByteArray()
                    it.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                }
            }
        }
        lateinit var vm: NikTvViewModel
        ins.runOnMainSync {
            vm = NikTvViewModel(app, store)
            vm.viewModelScope.coroutineContext.cancelChildren()
        }
        @Suppress("UNCHECKED_CAST")
        val state = NikTvViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }
            .get(vm) as MutableStateFlow<NikTvState>
        val root = "http://127.0.0.1:${server.localPort}"
        val profile = PortalProfile("Local search fixture", root, "00:00:00:00:00:00")
        val category = Category("movies", "Movies", CatalogType.MOVIES)
        state.value = NikTvState(savedProfile = profile,
            session = PortalSession(profile, "fixture", "$root/server/load.php", "", "", ""), restoring = false,
            searchOpen = true, searchType = SearchContentType.MOVIES, searchCategoryId = category.id,
            selectedType = CatalogType.MOVIES, selectedCategory = category,
            rawCategoriesByType = mapOf(CatalogType.MOVIES to listOf(category)),
            items = listOf(MediaItem("cached", "Friends cached result", null, null, portalCategoryId = category.id)))
        try { verify(vm, state, store, requests) }
        finally {
            ins.runOnMainSync { vm.viewModelScope.cancel() }
            server.close(); worker.join(1000)
            runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            file.delete()
            runBlocking { UserSyncStore.get(app).disconnect() }
        }
    }

    @Test fun manualTypingFiltersAndCachedPaginationStayLocalUntilSubmit() = fixture { vm, state, store, requests ->
        assertFalse(state.value.automaticProviderSearch)
        runBlocking { store.savePagedSearch(SearchResultCache(state.value.savedProfile!!.cacheKey(),
            SearchContentType.MOVIES, "friends", "movies", 1, true, state.value.items,
            coverageScope = vm.searchCoverageScope())) }
        ins.runOnMainSync { vm.setSearchQuery("friends") }
        await("Cached result appears and local spinner stops") { state.value.searchResults.isNotEmpty() && !state.value.searchLocalLoading }
        Thread.sleep(1300)
        assertEquals("Paused typing cannot call IPTV", 0, requests.size)
        assertFalse("Cached unfinished pages do not auto-fetch before submission", state.value.searchHasMore)
        ins.runOnMainSync { vm.loadMoreSearch() }
        Thread.sleep(200)
        assertEquals(0, requests.size)
        ins.runOnMainSync { vm.setSearchType(SearchContentType.SERIES) }
        await("Filter cache check finishes") { !state.value.searchLocalLoading }
        Thread.sleep(1200)
        assertEquals("Changing filters cannot fetch missing categories or search IPTV", 0, requests.size)
        ins.runOnMainSync { vm.setSearchType(SearchContentType.MOVIES); vm.setSearchCategory("movies") }
        await("Movie cache returns") { state.value.searchResults.isNotEmpty() && !state.value.searchLocalLoading }
        ins.runOnMainSync { vm.search() }
        await("Explicit Search reaches the provider even with cached matches") { requests.isNotEmpty() }
        await("Provider request completes") { !state.value.searchServerLoading }
    }

    @Test fun automaticModeRestoresFallbackAndDisablingCancelsWaitingFallback() = fixture { vm, state, _, requests ->
        state.value = state.value.copy(automaticProviderSearch = true)
        ins.runOnMainSync { vm.setSearchQuery("uncached title") }
        await("Automatic fallback reaches the provider") { requests.isNotEmpty() }
        await("First request completes") { !state.value.searchServerLoading }
        val before = requests.size
        ins.runOnMainSync { vm.setSearchQuery("another uncached title") }
        Thread.sleep(500)
        state.value = state.value.copy(automaticProviderSearch = false)
        await("Turning automatic off clears the waiting spinner") { !state.value.searchLocalLoading }
        Thread.sleep(1100)
        assertEquals("A waiting fallback must recheck the preference before requesting", before, requests.size)
    }

    @Test fun manualAllCategoriesKeepsAttributedResultsAndNeverRequestsDisabledCategories() = fixture { vm, state, _, requests ->
        val profile = state.value.savedProfile!!.cacheKey()
        val movies = Category("movies", "Movies", CatalogType.MOVIES)
        val disabled = movies.copy(id = "disabled", title = "Hidden movies")
        val favorite = MediaItem("known", "Friends favorite", null, null, portalCategoryId = movies.id)
        val hidden = favorite.copy(portalCategoryId = disabled.id)
        state.value = state.value.copy(searchCategoryId = "*", searchCategories = listOf(movies, disabled),
            categoryFilters = mapOf("$profile|MOVIES" to listOf(movies.id)), items = emptyList(),
            favorites = listOf(FavoriteItem(FavoriteKind.MOVIE, favorite, profileKey = profile)),
            recentlyPlayed = listOf(RecentItem(FavoriteKind.MOVIE, hidden, profileKey = profile)))
        ins.runOnMainSync { vm.setSearchQuery("friends") }
        await("Local search keeps the enabled copy of an ID already seen in recent items") {
            !state.value.searchLocalLoading && state.value.searchResults == listOf(favorite)
        }
        assertTrue("Typing in manual mode uses no HTTP requests", requests.isEmpty())
        ins.runOnMainSync { vm.search() }
        await("Manual provider search finds the category-scoped copy omitted from wildcard results") {
            !state.value.searchServerLoading && state.value.searchResults.any { it.id == "fresh" && it.portalCategoryId == movies.id }
        }
        val searches = requests.filter { it.contains("action=get_ordered_list") }
        assertEquals("One wildcard and one enabled category", 2, searches.size)
        assertTrue("Movies must not search live TV or series", searches.all { it.contains("type=vod") })
        assertFalse(searches.any { it.contains("category=disabled") })
        assertTrue(state.value.searchResults.all { it.portalCategoryId == movies.id })
    }

    @Test fun disablingACategoryDuringItsRequestDiscardsTheResponseAndLeavesSearchUsable() {
        val respond = CountDownLatch(1)
        fixture(beforeResponse = { respond.await(10, TimeUnit.SECONDS) }) { vm, state, store, requests ->
            val profile = state.value.savedProfile!!.cacheKey()
            ins.runOnMainSync {
                vm.setSearchQuery("friends")
                vm.search()
            }
            try {
                await("Manual search reached the loopback provider") { requests.isNotEmpty() }
                state.update { it.copy(categoryFilters = mapOf("$profile|MOVIES" to emptyList())) }
            } finally { respond.countDown() }
            await("A changed filter leaves the search button usable") { !state.value.searchServerLoading }
            assertFalse(state.value.searchResults.any { it.id == "fresh" })
            assertTrue(runBlocking { store.pagedSearches.first() }.none { it.query == "friends" })
        }
    }

    @Test fun typingTheWholeTitleDefersSearchUntilSubmissionAndFindsKnownHindiVersion() = fixture { vm, state, _, requests ->
        val hindi = MediaItem("hindi-ultron", "Avengers: Age of Ultron (Hindi-Amazon Prime) - HINDI | ENGLISH DUBB MOVIES",
            null, null, portalCategoryId = "movies")
        state.value = state.value.copy(automaticProviderSearch = true, items = emptyList(), recentlyPlayed = listOf(
            RecentItem(FavoriteKind.MOVIE, hindi, profileKey = state.value.savedProfile!!.cacheKey())))
        ins.runOnMainSync { vm.setSearchInputEditing(true) }
        var prefix = ""
        for (part in listOf("a", "ge", " of", " ultron")) {
            prefix += part
            ins.runOnMainSync { vm.setSearchQuery(prefix) }
            Thread.sleep(1400)
            assertTrue("The IME owns editing without starting a search", requests.isEmpty())
            assertFalse(state.value.searchLocalLoading)
            assertFalse(state.value.searchServerLoading)
        }
        // The keyboard's Search action is explicit even before IME dismissal.
        state.value = state.value.copy(automaticProviderSearch = false)
        ins.runOnMainSync { vm.search() }
        await("Explicit Search finds the known Hindi movie without its catalogue page") {
            state.value.searchResults.any { it.id == hindi.id } }
        await("Submitted search checks provider") { requests.isNotEmpty() }
        assertEquals("age of ultron", state.value.searchQuery)
        ins.runOnMainSync { vm.setSearchInputEditing(false) }
    }

    @Test fun settingTogglesAndKeepsDpadFocusAcrossLayouts() = fixture { _, _, store, requests ->
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        fun node(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
                if (n.text?.toString() == label) return n
                for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
                return null
            }
            return walk(ins.uiAutomation.rootInActiveWindow)
        }
        fun target(label: String): AccessibilityNodeInfo {
            var n = requireNotNull(node(label))
            while (!n.isFocusable) n = requireNotNull(n.parent)
            return n
        }
        try {
            for ((width, height, tv) in listOf(Triple(390, 700, false), Triple(780, 360, false),
                Triple(1000, 680, false), Triple(960, 540, true))) {
                runBlocking { store.setAutomaticProviderSearch(false) }
                val focus = FocusRequester()
                ins.runOnMainSync { host.setContent {
                    val config = Configuration(LocalConfiguration.current).apply {
                        screenWidthDp = width; screenHeightDp = height
                        smallestScreenWidthDp = minOf(width, height)
                        if (tv) uiMode = Configuration.UI_MODE_TYPE_TELEVISION
                    }
                    CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(1f)) {
                        MaterialTheme(colorScheme = NikColors) {
                            val enabled by store.automaticProviderSearch.collectAsState(initial = false)
                            val scope = rememberCoroutineScope()
                            Column(Modifier.width(minOf(width, 600).dp)) {
                                ProviderSearchSetting(enabled, { value -> scope.launch { store.setAutomaticProviderSearch(value) } },
                                    Modifier.focusRequester(focus))
                                SettingsControlRow("Next setting", onClick = {})
                            }
                        }
                    }
                } }
                await("Setting attached") { node("Automatic provider search") != null }
                ins.runOnMainSync { focus.requestFocus() }
                await("Setting focused") { target("Automatic provider search").isFocused }
                val before = Rect().also { target("Automatic provider search").getBoundsInScreen(it) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("D-pad enables automatic mode") { runBlocking { store.automaticProviderSearch.first() } }
                assertTrue(target("Automatic provider search").isFocused)
                val after = Rect().also { target("Automatic provider search").getBoundsInScreen(it) }
                assertEquals("Focus/toggle never resize the setting", before, after)
                NavigationAuditEvidence.capture("provider-search-setting-$width-$height-$tv")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches next setting") { target("Next setting").isFocused }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Up returns to search setting") { target("Automatic provider search").isFocused }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("D-pad restores manual mode") { runBlocking { !store.automaticProviderSearch.first() } }
            }
            assertTrue("Settings never contact the provider", requests.isEmpty())
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }

    @Test fun preferenceDefaultsToManualAndIsPortableAndProfileScoped() = fixture { _, _, store, _ -> runBlocking {
        assertFalse(store.automaticProviderSearch.first())
        store.setAutomaticProviderSearch(true)
        assertTrue(store.automaticProviderSearch.first())
        store.setAutomaticProviderSearch(false)
        assertFalse(store.automaticProviderSearch.first())
        val app = ins.targetContext
        val users = UserSyncStore.get(app)
        val account = "9${System.nanoTime().toString().takeLast(10)}"
        users.selectAccount(account); users.initializeDefaults(account)
        val first = UserScope(account, UserSyncStore.defaultProfileId(account, UserProfileType.GENERAL))
        val other = UserScope(account, UserSyncStore.defaultProfileId(account, UserProfileType.KIDS))
        val selected = store.scoped(first)
        assertFalse(selected.automaticProviderSearch.first())
        selected.setAutomaticProviderSearch(true)
        assertTrue(selected.automaticProviderSearch.first())
        assertFalse(store.scoped(other).automaticProviderSearch.first())
        val record = users.snapshot(account).single { it.profileId == first.profileId &&
            it.recordId == "portable_preferences:iptv_search|automatic_provider_search" }
        assertTrue(record.payload.contains("true"))
        assertTrue(users.pending(account).any { it.recordId == record.recordId })
        users.merge(account, listOf(record.copy(revision = record.revision + 100, mutationId = "remote-search-mode",
            payload = record.payload.replace("true", "false"))))
        await("Synced search mode is applied") { runBlocking { !selected.automaticProviderSearch.first() } }
        assertFalse(store.scoped(other).automaticProviderSearch.first())
        users.disconnect()
    } }
}
