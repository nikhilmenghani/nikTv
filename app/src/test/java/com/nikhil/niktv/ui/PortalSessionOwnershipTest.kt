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
        vm.viewModelScope.cancel()
        scheduler.runCurrent()
        runBlocking { storeScope.coroutineContext.job.cancelAndJoin() }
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
