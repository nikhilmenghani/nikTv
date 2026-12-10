package com.nikhil.niktv.ui

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import com.nikhil.niktv.data.ProfileStore
import com.nikhil.niktv.data.StalkerPortalClient
import com.nikhil.niktv.data.UserSyncStore
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Real selected-channel policy/client with intercepted responses; no sockets or provider. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class SelectedLiveGuidePolicyTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scheduler = TestCoroutineScheduler()
    private lateinit var context: Application
    private lateinit var storeScope: CoroutineScope
    private lateinit var vm: NikTvViewModel
    private lateinit var state: MutableStateFlow<NikTvState>
    private lateinit var portal: StalkerPortalClient
    private lateinit var profile: PortalProfile
    private lateinit var session: PortalSession
    private val requests = AtomicInteger()
    private val first = MediaItem("1", "First channel", null, "unchanged-stream-command", portalCategoryId = "220")
    private val second = first.copy(id = "2", title = "Second channel")

    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
        context = RuntimeEnvironment.getApplication()
        UserSyncStore.get(context).disconnect()
        context.getSharedPreferences("portal_traffic_diagnostics", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE).edit().clear().commit()
        storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val preferences = PreferenceDataStoreFactory.create(scope = storeScope,
            produceFile = { temporary.newFolder().resolve("selected-guide.preferences_pb") })
        vm = NikTvViewModel(context, ProfileStore(context, preferences))
        vm.viewModelScope.coroutineContext.cancelChildren()
        state = field("_state")
        portal = field("portal")
        val endpoint = "https://guide-${System.nanoTime()}.invalid/portal.php"
        profile = PortalProfile("Guide policy fixture", endpoint, "00:00:00:00:00:01")
        session = PortalSession(profile, "old", endpoint, "", "", "")
        val category = Category("220", "Channels", CatalogType.LIVE_TV)
        state.value = NikTvState(savedProfile = profile, session = session, restoring = false,
            selectedType = CatalogType.LIVE_TV, selectedCategory = category, modernIptvCategory = category,
            items = listOf(first, second), liveGuidePriorityId = first.id, automaticReauthentication = true,
            nowPlaying = PlayingMedia(first, "https://video.invalid/playing", CatalogType.LIVE_TV,
                episodeQueue = listOf(first, second), profileKey = profile.cacheKey(), progressKey = "playing-channel"))
    }

    @After fun stop() {
        vm.viewModelScope.cancel()
        scheduler.runCurrent()
        portal.close()
        runBlocking { storeScope.coroutineContext.job.cancelAndJoin() }
        Dispatchers.resetMain()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(name: String): T = NikTvViewModel::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.get(vm) as T

    private fun selected(item: MediaItem = first) {
        NikTvViewModel::class.java.getDeclaredMethod("requestSelectedLiveGuide", PortalSession::class.java,
            MediaItem::class.java, java.lang.Boolean.TYPE).apply { isAccessible = true }
            .invoke(vm, state.value.session!!, item, false)
        scheduler.runCurrent()
    }

    private fun currentJob(): Job? = field("channelScheduleJob")
    private fun attempts(): Map<String, Long> = field("liveGuideAttemptedAt")
    private fun await(message: String, ready: () -> Boolean) {
        val until = System.currentTimeMillis() + 7_000L
        while (System.currentTimeMillis() < until) {
            scheduler.runCurrent()
            if (ready()) return
            Thread.sleep(10)
        }
        assertTrue(message, ready())
    }

    private fun install(body: (Interceptor.Chain) -> String) {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(body(chain).toResponseBody()).build()
        }.build()
        StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(portal, http)
    }

    private fun programme(id: String = first.id): String {
        val now = System.currentTimeMillis() / 1_000L
        return """{"js":[{"ch_id":"$id","name":"Current movie","start_timestamp":${now - 10},"stop_timestamp":${now + 300}}]}"""
    }

    private fun events(): List<JsonObject> = Json.parseToJsonElement(context
        .getSharedPreferences("portal_traffic_diagnostics", Context.MODE_PRIVATE).getString("events", "[]")!!)
        .jsonArray.map { it.jsonObject }.filter { it["event"]?.jsonPrimitive?.content == "request_started" }

    private fun assertBackground(expected: Boolean) {
        val events = events()
        assertTrue("Guide requests were recorded", events.isNotEmpty())
        assertTrue("Optional guide metadata must use the background budget: $events",
            events.all { it["background"]?.jsonPrimitive?.boolean == expected })
    }

    private fun selectedId(): String? {
        val target = field<Any?>("selectedLiveGuideTarget") ?: return null
        return target.javaClass.getDeclaredField("itemId").apply { isAccessible = true }.get(target) as String
    }

    @Test fun automaticGuideDenialNeverAuthenticatesOrUsesForegroundCapacity() {
        var authentications = 0
        vm.authenticatePortal = { authentications++; error("Optional metadata cannot renew playback authentication") }
        install { "Authorization failed." }
        selected()
        await("Denied guide finishes") { currentJob()?.isCompleted == true }
        assertEquals(1, requests.get())
        assertEquals(0, authentications)
        assertEquals("old", state.value.session!!.token)
        assertBackground(true)
        assertEquals(first.id, selectedId())
        assertEquals(first.id, state.value.liveGuidePriorityId)
        assertEquals(first.command, state.value.nowPlaying!!.media.command)
        val policy = field<LiveGuideRetryPolicy>("liveGuideRetryPolicy")
        assertTrue("Guide denial quiets other automatic metadata without touching playback",
            policy.retryAt(profile.cacheKey(), second.id) > System.currentTimeMillis())
    }

    @Test fun automaticGuideRetainsFullFallbackAndReusesPublishedCurrentProgramme() {
        install { chain ->
            when (chain.request().url.queryParameter("action")) {
                "get_short_epg", "get_epg_info" -> """{"js":[]}"""
                "get_simple_data_table" -> programme()
                else -> error("Unexpected request")
            }
        }
        selected()
        await("All existing fallback stages finish") { currentJob()?.isCompleted == true }
        assertEquals(listOf("get_short_epg", "get_epg_info", "get_simple_data_table"),
            events().map { it["action"]!!.jsonPrimitive.content })
        assertBackground(true)
        assertEquals("Current movie", state.value.nowPlaying!!.media.currentLiveProgramme(System.currentTimeMillis())?.title)
        selected()
        assertEquals("Cached current programme avoids a second lookup", 3, requests.get())
        assertEquals(first.command, state.value.nowPlaying!!.media.command)
        assertEquals("playing-channel", state.value.nowPlaying!!.progressKey)
    }

    @Test fun sentCancellationKeepsAttemptSpacingOnReplayWithoutBlockingOtherChannels() {
        val release = CountDownLatch(1)
        install { chain ->
            if (chain.request().url.queryParameter("ch_id") == first.id && requests.get() == 1)
                release.await(5, TimeUnit.SECONDS)
            programme(chain.request().url.queryParameter("ch_id") ?: first.id)
        }
        try {
            selected()
            await("First guide reached the intercepted transport") { requests.get() == 1 }
            val sent = currentJob()!!
            sent.cancel()
            await("Sent cancellation unwinds") { sent.isCompleted }
            assertEquals(1, attempts().size)
            release.countDown()
            selected()
            assertEquals("Rapid replay cannot repeat an already-sent guide", 1, requests.get())
            assertEquals(first.id, selectedId())
            selected(second)
            await("Different selected channel still gets its own guide") { currentJob()?.isCompleted == true }
            assertEquals(2, requests.get())
            assertEquals(second.id, selectedId())
            assertBackground(true)
        } finally { release.countDown() }
    }

    @Test fun unsentCancellationDoesNotChargeAnAttemptAndReplayCanRequestImmediately() = runBlocking {
        install { programme() }
        val mutex = StalkerPortalClient::class.java.getDeclaredField("networkMutex").apply { isAccessible = true }.get(portal) as Mutex
        mutex.lock()
        try {
            selected()
            await("Guide is queued before network capacity is available") { attempts().size == 1 }
            assertEquals(0, requests.get())
            val queued = currentJob()!!
            queued.cancel()
            await("Unsent cancellation unwinds") { queued.isCompleted }
            assertTrue("A lookup which never started is free to retry", attempts().isEmpty())
        } finally { mutex.unlock() }
        selected()
        await("Replay sends the previously unsent guide") { currentJob()?.isCompleted == true }
        assertEquals(1, requests.get())
        assertBackground(true)
    }

    @Test fun explicitManualRefreshCanRecoverAuthenticationAndUseForegroundCapacity() {
        var authentications = 0
        vm.authenticatePortal = { authentications++; session.copy(token = "renewed") }
        install { chain -> if (chain.request().header("Authorization") == "Bearer old") "Authorization failed." else programme() }
        vm.refreshLiveProgramme(first)
        scheduler.runCurrent()
        await("Explicit refresh renews once and completes") { currentJob()?.isCompleted == true }
        assertEquals(1, authentications)
        assertEquals(2, requests.get())
        assertEquals("renewed", state.value.session!!.token)
        assertBackground(false)
        assertEquals(first.id, selectedId())
        assertEquals("Current movie", state.value.nowPlaying!!.media.currentLiveProgramme(System.currentTimeMillis())?.title)
    }
}
