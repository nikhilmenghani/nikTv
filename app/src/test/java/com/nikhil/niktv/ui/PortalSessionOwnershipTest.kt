package com.nikhil.niktv.ui

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nikhil.niktv.data.UserSyncStore
import org.junit.rules.TemporaryFolder
import com.nikhil.niktv.data.ProfileStore
import com.nikhil.niktv.data.StalkerPortalClient
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class PortalSessionOwnershipTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scheduler = TestCoroutineScheduler()
    private lateinit var storeScope: CoroutineScope
    private lateinit var vm: NikTvViewModel
    private lateinit var state: MutableStateFlow<NikTvState>
    private lateinit var store: ProfileStore
    private val a = PortalProfile("A", "https://a.invalid", "00:00:00:00:00:01")
    private val b = PortalProfile("B", "https://b.invalid", "00:00:00:00:00:02")
    private fun session(p: PortalProfile, token: String) = PortalSession(p, token, "https://fixture.invalid/portal.php", "", "", "")
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
        val context = RuntimeEnvironment.getApplication()
        UserSyncStore.get(context).disconnect()
        storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val preferences = PreferenceDataStoreFactory.create(scope = storeScope,
            produceFile = { temporary.newFolder().resolve("session-ownership.preferences_pb") })
        store = ProfileStore(context, preferences)
        vm = NikTvViewModel(context, store)
        vm.viewModelScope.coroutineContext.cancelChildren()
        @Suppress("UNCHECKED_CAST")
        val field = NikTvViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(vm) as MutableStateFlow<NikTvState>
        state = field
        state.value = NikTvState(savedProfile = a, session = session(a, "old"), restoring = false)
    }
    @After fun stop() {
        val scopeJob = vm.viewModelScope.coroutineContext.job
        scopeJob.cancel()
        // IO cancellation can still dispatch its finally block to Main.
        runBlocking {
            withTimeout(5_000) {
                while (!scopeJob.isCompleted) { scheduler.runCurrent(); delay(5) }
            }
        }
        runBlocking { storeScope.coroutineContext.job.cancelAndJoin() }
        scheduler.runCurrent()
        Dispatchers.resetMain()
    }
    @Test fun delayedARefreshCannotOverwriteBOrPersistItAsActive() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        vm.authenticatePortal = { started.complete(Unit); finish.await(); session(a, "late") }
        val work = async(Dispatchers.Default) { runCatching { vm.refreshSession(a) } }
        withTimeout(5_000) { started.await() }
        withTimeout(5_000) { store.save(session(b, "b")) }
        state.value = state.value.copy(savedProfile = b, session = session(b, "b"))
        finish.complete(Unit)
        assertTrue(withTimeout(5_000) { work.await() }.exceptionOrNull() is CancellationException)
        assertEquals("b", state.value.session?.token)
        assertEquals("b", withTimeout(5_000) { store.activeSession.first() }?.token)
        assertNull(store.sessionFor(a)?.takeIf { it.token == "late" })
    }
    @Test fun persistentSearchDenialRenewsOnceAndLeavesOtherTypesAndCategoriesPending() = runBlocking {
        val pager = GlobalSearchPager(true)
        val recovery = SearchAuthenticationRecovery()
        var authentications = 0
        var requests = 0
        vm.authenticatePortal = { authentications++; session(a, "renewed") }
        val failure = runCatching {
            pager.next(search = { _, _, _ ->
                vm.withAutomaticSessionRetry(state.value.session!!, searchRecovery = recovery) {
                    requests++; throw IllegalStateException("Authorization failed")
                }
            }) { listOf("enabled-a", "enabled-b") }
        }.exceptionOrNull()
        assertTrue(failure is SessionRecoveryRejectedException)
        assertEquals(1, authentications)
        assertEquals(2, requests)
        assertTrue(pager.hasMore)
        assertEquals(globalSearchTypes, pager.snapshot().pending.map { it.type })
    }

    @Test fun rejectedHandshakeStopsTheWholeSearchInsteadOfAuthenticatingPerCategory() = runBlocking {
        var authentications = 0
        vm.authenticatePortal = { authentications++; error("Authorization failed") }
        val recovery = SearchAuthenticationRecovery()
        val failure = runCatching {
            searchAllCategoryPage(1, (1..20).map { it.toString() }, search = {
                vm.withAutomaticSessionRetry(state.value.session!!, searchRecovery = recovery) { error("Authorization failed") }
            })
        }.exceptionOrNull()
        assertTrue(failure is SessionRecoveryRejectedException)
        assertEquals(1, authentications)
    }
    @Test fun failedRenewalConnectionDoesNotRetryAuthenticationForEveryCategory() = runBlocking {
        var authentications = 0
        vm.authenticatePortal = { authentications++; throw java.io.IOException("Offline fixture") }
        val recovery = SearchAuthenticationRecovery()
        val failure = runCatching {
            searchAllCategoryPage(1, (1..20).map { it.toString() }, search = {
                vm.withAutomaticSessionRetry(state.value.session!!, searchRecovery = recovery) { error("Authorization failed") }
            })
        }.exceptionOrNull()
        assertTrue(failure is SessionRecoveryRejectedException)
        assertEquals(1, authentications)
    }

    @Test fun healthyPagesDoNotAuthenticateAndLaterGenuineExpiryCanRecoverAgain() = runBlocking {
        var authentications = 0
        vm.authenticatePortal = { authentications++; session(a, "new-$authentications") }
        val recovery = SearchAuthenticationRecovery()
        repeat(10) { vm.withAutomaticSessionRetry(state.value.session!!, searchRecovery = recovery) { "healthy" } }
        assertEquals(0, authentications)
        repeat(2) {
            val expired = state.value.session!!.token
            vm.withAutomaticSessionRetry(state.value.session!!, searchRecovery = recovery) {
                if (it.token == expired) error("Authorization failed")
                "healthy"
            }
        }
        assertEquals(2, authentications)
    }

    @Test fun concurrentRejectedPagesShareOneRenewal() = runBlocking {
        var authentications = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        vm.authenticatePortal = { authentications++; started.complete(Unit); release.await(); session(a, "new") }
        val initial = state.value.session!!
        val recovery = SearchAuthenticationRecovery()
        val pages = (1..3).map { async {
            vm.withAutomaticSessionRetry(initial, searchRecovery = recovery) {
                if (it.token == "old") error("Authorization failed")
                "ok"
            }
        } }
        started.await()
        release.complete(Unit)
        assertEquals(listOf("ok", "ok", "ok"), pages.awaitAll())
        assertEquals(1, authentications)
    }

    @Test fun passiveGuideDenialAndScrollingNeverAuthenticateOrKeepRequestingOtherChannels() = runBlocking {
        var authentications = 0
        val requests = java.util.concurrent.atomic.AtomicInteger()
        vm.authenticatePortal = { authentications++; error("Background guides must not authenticate") }
        val portal = NikTvViewModel::class.java.getDeclaredField("portal").apply { isAccessible = true }.get(vm) as StalkerPortalClient
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("Authorization failed.".toResponseBody()).build()
        }.build()
        StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(portal, http)
        val category = Category("220", "Actors", CatalogType.LIVE_TV)
        val items = listOf(MediaItem("1", "First", null, null, portalCategoryId = "220"),
            MediaItem("2", "Next row", null, null, portalCategoryId = "220"))
        state.value = state.value.copy(selectedType = CatalogType.LIVE_TV, selectedCategory = category,
            modernIptvCategory = category, items = items, automaticReauthentication = true)
        vm.enrichVisibleLiveGuides(listOf(items[0]))
        scheduler.runCurrent()
        assertEquals("Opening the channel screen does not request EPG", 0, requests.get())
        vm.fetchVisibleLiveProgrammes(listOf(items[0]))
        val policy = NikTvViewModel::class.java.getDeclaredField("liveGuideRetryPolicy").apply { isAccessible = true }.get(vm) as LiveGuideRetryPolicy
        val until = System.currentTimeMillis() + 5_000
        while (policy.retryAt(a.cacheKey(), "2") == 0L && System.currentTimeMillis() < until) {
            scheduler.runCurrent(); Thread.sleep(10)
        }
        assertTrue("An auth-denied guide immediately pauses the profile", policy.retryAt(a.cacheKey(), "2") > System.currentTimeMillis())
        vm.enrichVisibleLiveGuides(listOf(items[1]))
        scheduler.runCurrent()
        assertEquals("Scrolling during the pause sends no new guide request", 1, requests.get())
        assertEquals(0, authentications)
        assertEquals("old", state.value.session!!.token)
    }

    @Test fun scrollingCancellationRetainsSentGuideAttemptAndDoesNotSendItAgain() = runBlocking {
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val release = java.util.concurrent.CountDownLatch(1)
        val portal = NikTvViewModel::class.java.getDeclaredField("portal").apply { isAccessible = true }.get(vm) as StalkerPortalClient
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            release.await(5, java.util.concurrent.TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("{\"js\":[]}".toResponseBody()).build()
        }.build()
        StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(portal, http)
        val category = Category("220", "Actors", CatalogType.LIVE_TV)
        val item = MediaItem("1", "Channel", null, null, portalCategoryId = "220")
        state.value = state.value.copy(selectedType = CatalogType.LIVE_TV, selectedCategory = category,
            modernIptvCategory = category, items = listOf(item))
        try {
            vm.enrichVisibleLiveGuides(listOf(item))
            scheduler.runCurrent()
            assertEquals(0, requests.get())
            vm.fetchVisibleLiveProgrammes(listOf(item))
            val until = System.currentTimeMillis() + 4_000
            while (requests.get() == 0 && System.currentTimeMillis() < until) { scheduler.runCurrent(); Thread.sleep(10) }
            assertEquals(1, requests.get())
            vm.enrichVisibleLiveGuides(emptyList())
            scheduler.runCurrent()
            vm.enrichVisibleLiveGuides(listOf(item))
            scheduler.runCurrent()
            assertEquals("A sent lookup is not immediately retried after a scroll", 1, requests.get())
            @Suppress("UNCHECKED_CAST")
            val attempts = NikTvViewModel::class.java.getDeclaredField("liveGuideAttemptedAt").apply { isAccessible = true }.get(vm) as Map<String, Long>
            assertEquals(1, attempts.size)
        } finally { release.countDown() }
    }

    @Test fun watchedEpisodeDiscoveryOnlyRunsOnHomeAndBacksOffAuthFailuresWithoutRenewal() = runBlocking {
        val requests = java.util.concurrent.atomic.AtomicInteger()
        var authentications = 0
        vm.authenticatePortal = { authentications++; error("Passive discovery must not authenticate") }
        val portal = NikTvViewModel::class.java.getDeclaredField("portal").apply { isAccessible = true }.get(vm) as StalkerPortalClient
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("Authorization failed.".toResponseBody()).build()
        }.build()
        StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(portal, http)
        @Suppress("UNCHECKED_CAST")
        val visible = NikTvViewModel::class.java.getDeclaredField("dashboardVisible").apply { isAccessible = true }.get(vm) as MutableStateFlow<Boolean>
        visible.value = true
        store.saveWatchedSeries(listOf(WatchedSeries(a.cacheKey(), MediaItem("1", "Series", null, null)),
            WatchedSeries(a.cacheKey(), MediaItem("2", "Other series", null, null))))
        state.value = state.value.copy(homeOpen = false, discoverySurface = DashboardSurface.HOME)
        vm.refreshWatchedSeriesIfDue()
        assertEquals(0, requests.get())
        state.value = state.value.copy(homeOpen = true)
        vm.refreshWatchedSeriesIfDue()
        vm.refreshWatchedSeriesIfDue()
        assertEquals("Stop at the first authentication rejection and back off subsequent Home visits", 1, requests.get())
        assertEquals(0, authentications)
        assertTrue("Failed checks must not sync a successful checked timestamp", store.watchedSeries.first().all { it.checkedAtMillis == 0L })
    }

    @Test fun genericGatewayDenialAndRateLimitDoNotTriggerAuthentication() = runBlocking {
        vm.authenticatePortal = { error("Must not authenticate") }
        listOf(403, 429).forEach { status ->
            val error = com.nikhil.niktv.data.PortalHttpException(status, if (status == 429) 3600L else null, "HTTP status: $status")
            assertSame(error, runCatching { vm.withAutomaticSessionRetry(state.value.session!!) { throw error } }.exceptionOrNull())
        }
    }
    @Test fun explicitForbiddenTokenRejectionCanRenewWithoutTreatingGeneric403AsExpiry() = runBlocking {
        var authentications = 0
        vm.authenticatePortal = { authentications++; session(a, "new") }
        vm.withAutomaticSessionRetry(state.value.session!!) {
            if (it.token == "old") throw com.nikhil.niktv.data.PortalHttpException(403, null,
                "Token expired", authorizationRejected = true)
            "ok"
        }
        assertEquals(1, authentications)
    }

    @Test fun openingCachedPortalDoesNotAuthenticateInTheBackground() = runBlocking {
        store.save(state.value.session!!)
        vm.authenticatePortal = { error("Must reuse the saved token") }
        assertEquals("old", vm.localFirstSession(a).token)
        scheduler.runCurrent()
        assertEquals("old", state.value.session!!.token)
    }

    @Test fun xtreamChannelSearchReadsTheCachedCategoryOnceBeforeAnyGuideLookup() = runBlocking {
        val profile = a.copy(portalType = PortalType.XTREAM, username = "fixture", password = "fixture")
        val active = session(profile, "xtream")
        val category = Category("220", "Sports", CatalogType.LIVE_TV)
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val portal = NikTvViewModel::class.java.getDeclaredField("portal").apply { isAccessible = true }.get(vm) as StalkerPortalClient
        val payload = (1..291).joinToString(",", "[", "]") { id ->
            """{"stream_id":"$id","name":"Channel $id","category_id":"220"}"""
        }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(payload.toResponseBody()).build()
        }.build()
        StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(portal, http)
        val page = portal.catalogPage(active, category, 1, pageSize = 14, includeEpg = false)
        assertEquals(14, page.items.size)
        val now = System.currentTimeMillis()
        val programme = LiveProgramme("Final", now - 1000, now + 60000)
        val previous = listOf(page.items.first().copy(id = "removed"),
            page.items.first().copy(title = "Old title", liveSchedule = listOf(programme))) + page.items.drop(1)
        state.value = state.value.copy(savedProfile = profile, session = active, selectedType = CatalogType.LIVE_TV,
            selectedCategory = category, modernIptvCategory = category, catalogHasMore = true, catalogPage = 1,
            items = previous, loading = false)
        vm.findChannelsInCategory("Channel 291")
        // Pump real IO completions without advancing the virtual 650ms guide delay.
        val end = System.nanoTime() + 5_000_000_000L
        while (!state.value.categoryFindCheckingGuides && System.nanoTime() < end) {
            scheduler.runCurrent()
            Thread.sleep(5)
        }
        assertEquals((1..291).map { it.toString() }, state.value.items.map { it.id })
        assertEquals("Channel 1", state.value.items.first().title)
        assertEquals(programme, state.value.items.first().currentLiveProgramme(now))
        assertFalse(state.value.catalogHasMore)
        assertEquals(1, requests.get())
        vm.cancelCategoryFind()
        scheduler.runCurrent()
        assertFalse(state.value.categoryFindSearching)
        vm.refreshCatalog()
        val refreshEnd = System.nanoTime() + 5_000_000_000L
        while (state.value.browseCachesByType[CatalogType.LIVE_TV] == null && System.nanoTime() < refreshEnd) {
            scheduler.runCurrent()
            Thread.sleep(5)
        }
        assertEquals(2, requests.get())
        assertEquals(291, state.value.browseCachesByType[CatalogType.LIVE_TV]?.itemsByCategory?.get("220")?.size)
        assertEquals("291", state.value.items.last().id)
        assertEquals(programme, state.value.items.first().currentLiveProgramme(now))
        assertFalse(state.value.catalogHasMore)
    }

    @Test fun xtreamQueriesReuseCompleteCataloguesIncludingMissesUntilExplicitRefresh() = runBlocking {
        val profile = a.copy(portalType = PortalType.XTREAM, username = "fixture", password = "fixture")
        val active = session(profile, "xtream")
        state.value = state.value.copy(savedProfile = profile, session = active)
        var requests = 0
        var title = "Old matching title"
        val portal = NikTvViewModel::class.java.getDeclaredField("portal").apply { isAccessible = true }.get(vm) as StalkerPortalClient
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            // An interceptor returns every response; no socket or provider is contacted.
            requests++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("""[{"stream_id":"fixture","series_id":"fixture","name":"$title","category_id":"enabled"}]""".toResponseBody()).build()
        }.build()
        StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(portal, http)
        globalSearchTypes.forEach { type ->
            assertEquals(1, vm.searchProviderPage(active, type, "Old", 1, "*").items.size)
            assertTrue(vm.searchProviderPage(active, type, "Missing", 1, "*").items.isEmpty())
            assertEquals(1, vm.searchProviderPage(active, type, "matching", 1, "*").items.size)
        }
        assertEquals(3, requests)
        title = "New provider title"
        vm.collectionCatalog(active, CatalogType.MOVIES, force = true)
        assertEquals(4, requests)
        assertEquals(listOf(title), vm.searchProviderPage(active, SearchContentType.MOVIES, "New provider", 1, "*").items.map { it.title })
        assertEquals(4, requests)
    }

    @Test fun coverageScopeTracksFiltersAndCredentialsButSurvivesTokenRenewal() {
        val scope = vm.searchCoverageScope()
        state.value = state.value.copy(session = session(a, "renewed"))
        assertEquals(scope, vm.searchCoverageScope())
        state.value = state.value.copy(categoryFilters = mapOf("fixture" to listOf("enabled-a")))
        assertNotEquals(scope, vm.searchCoverageScope())
        val filteredScope = vm.searchCoverageScope()
        state.value = state.value.copy(session = session(a.copy(macAddress = "00:00:00:00:00:03"), "new"))
        assertNotEquals(filteredScope, vm.searchCoverageScope())
    }
    @Test fun tokenRotationRetriesOnlyTheStillCurrentOperationOnce() = runBlocking {
        var attempts = 0
        val result = vm.withAutomaticSessionRetry(state.value.session!!) { active ->
            attempts++
            if (attempts == 1) {
                state.value = state.value.copy(session = session(a, "new"))
                throw NikTvViewModel.SessionRotatedDuringPlayback()
            }
            active.token
        }
        assertEquals("new", result)
        assertEquals(2, attempts)
    }
    @Test fun repeatedTokenRotationIsBounded() = runBlocking {
        var attempts = 0
        assertTrue(runCatching {
            vm.withAutomaticSessionRetry(state.value.session!!) {
                attempts++; throw NikTvViewModel.SessionRotatedDuringPlayback()
            }
        }.isFailure)
        assertEquals(2, attempts)
    }
    @Test fun delayedRefreshCannotAdoptAReactivatedPortalWithTheSameIdentity() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        vm.authenticatePortal = { started.complete(Unit); finish.await(); session(a, "obsolete") }
        val work = async(Dispatchers.Default) { runCatching { vm.refreshSession(a) } }
        withTimeout(5_000) { started.await() }
        vm.switchProfile(b)
        vm.switchProfile(a)
        vm.viewModelScope.coroutineContext.cancelChildren()
        state.value = state.value.copy(savedProfile = a, session = session(a, "reactivated"))
        finish.complete(Unit)
        assertTrue(withTimeout(5_000) { work.await() }.exceptionOrNull() is CancellationException)
        assertEquals("reactivated", state.value.session?.token)
    }
    @Test fun manualAuthenticationTimesOutAndRestoresDismissal() = runTest {
        state.value = state.value.copy(error = "Authorization failed")
        vm.authenticatePortal = { awaitCancellation() }
        vm.reauthenticate()
        runCurrent()
        assertTrue(state.value.reauthenticating)
        advanceTimeBy(20_001)
        runCurrent()
        assertFalse(state.value.reauthenticating)
        assertTrue(state.value.error.orEmpty().contains("20 seconds"))
        vm.dismissError()
        assertNull(state.value.error)
    }
    @Test fun dismissingDuringAuthenticationCancelsItAndCannotReopenTheDialog() = runTest {
        state.value = state.value.copy(error = "Authorization failed")
        var canceled = false
        vm.authenticatePortal = { try { awaitCancellation() } finally { canceled = true } }
        vm.reauthenticate()
        runCurrent()
        vm.dismissError()
        runCurrent()
        assertTrue(canceled)
        assertFalse(state.value.reauthenticating)
        assertNull(state.value.error)
        assertEquals("old", state.value.session?.token)
        advanceTimeBy(30_000)
        runCurrent()
        assertNull(state.value.error)
    }
    @Test fun repeatedAuthenticationClicksCannotQueueDuplicateAttempts() = runTest {
        var requests = 0
        vm.authenticatePortal = { requests++; awaitCancellation() }
        vm.reauthenticate()
        vm.reauthenticate()
        runCurrent()
        assertEquals(1, requests)
        vm.dismissError()
    }
    @Test fun changingPortalCancelsManualAuthenticationAndClearsBusyState() = runTest {
        vm.authenticatePortal = { awaitCancellation() }
        vm.reauthenticate()
        runCurrent()
        assertTrue(state.value.reauthenticating)
        vm.switchProfile(b)
        assertFalse(state.value.reauthenticating)
        vm.viewModelScope.coroutineContext.cancelChildren()
        runCurrent()
    }
}
