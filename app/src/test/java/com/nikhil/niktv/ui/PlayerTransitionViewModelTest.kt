package com.nikhil.niktv.ui

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import com.nikhil.niktv.data.ProfileStore
import com.nikhil.niktv.data.UserSyncStore
import com.nikhil.niktv.discovery.ShortcutAction
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.Collections
import kotlin.concurrent.thread

/** Exercise the actual player entry points against local provider responses. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class PlayerTransitionViewModelTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scheduler = TestCoroutineScheduler()
    private lateinit var storage: CoroutineScope
    private lateinit var vm: NikTvViewModel
    private lateinit var profileStore: ProfileStore
    private lateinit var mutable: MutableStateFlow<NikTvState>
    private lateinit var server: ServerSocket
    private lateinit var worker: Thread
    private val requests = Collections.synchronizedList(mutableListOf<String>())
    private lateinit var root: String
    @Volatile private var responseOverride: ((String) -> String)? = null
    @Volatile private var rejectExpiredLink = false
    private val series = MediaItem("show", "Fixture series", null, null)

    @Before fun setup() {
        server = ServerSocket(0)
        root = "http://127.0.0.1:${server.localPort}"
        worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    val request = reader.readLine().orEmpty()
                    requests += URLDecoder.decode(request, "UTF-8")
                    val headers = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.toList()
                    val rejected = rejectExpiredLink && "action=create_link" in request &&
                        headers.any { it.equals("Authorization: Bearer old-token", ignoreCase = true) }
                    val body = (responseOverride?.invoke(URLDecoder.decode(request, "UTF-8")) ?: when {
                        "action=get_series_info" in request -> """{"episodes":{"1":[
                            {"id":"1","title":"Episode 1","episode_num":1,"container_extension":"mkv"},
                            {"id":"2","title":"Episode 2","episode_num":2,"container_extension":"mkv"}]}}"""
                        "action=create_link" in request -> """{"js":{"cmd":"ffmpeg https://media.invalid/fresh.m3u8"}}"""
                        else -> """{"js":{"data":[{"id":"file2"}]}}"""
                    }).toByteArray()
                    it.getOutputStream().apply {
                        write("HTTP/1.1 ${if (rejected) "401 Unauthorized" else "200 OK"}\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                }
            }
        }
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
        val app = RuntimeEnvironment.getApplication()
        UserSyncStore.get(app).disconnect()
        storage = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val preferences = PreferenceDataStoreFactory.create(scope = storage,
            produceFile = { temporary.newFolder().resolve("player-transitions.preferences_pb") })
        profileStore = ProfileStore(app, preferences)
        vm = NikTvViewModel(app, profileStore)
        vm.viewModelScope.coroutineContext.cancelChildren()
        scheduler.runCurrent()
        @Suppress("UNCHECKED_CAST")
        val state = NikTvViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }
            .get(vm) as MutableStateFlow<NikTvState>
        mutable = state
    }

    @After fun teardown() {
        vm.viewModelScope.cancel()
        scheduler.runCurrent()
        runBlocking { storage.coroutineContext.job.cancelAndJoin() }
        server.close(); worker.join(1_000)
        Dispatchers.resetMain()
    }

    private fun start(type: PortalType, missingNextCommand: Boolean = false): PlayingMedia {
        val profile = PortalProfile("Fixture", root, "00:00:00:00:00:00", portalType = type,
            username = "fixture", password = "fixture")
        val session = PortalSession(profile, "old-token", "$root/server/load.php", "", "", "")
        val queue = (1..2).map { n -> MediaItem(n.toString(), "Episode $n", null,
            if (missingNextCommand && n == 2) null else "/media/file_$n.mpg",
            seasonNumber = 1, episodeNumber = n, portalSeasonId = "season1", portalEpisodeId = "provider$n",
            streamType = "mkv") }
        val playing = PlayingMedia(queue.first(), "https://media.invalid/stale.m3u8", CatalogType.SERIES,
            nextEpisode = queue.last(), series = series, episodeQueue = queue,
            profileKey = profile.cacheKey(), decoderSessionId = "failed-decoder", decoderRecoveryCount = 2,
            progressKey = providerProgressKey(profile.cacheKey(), queue.first(), CatalogType.SERIES, series),
            playWhenReady = false)
        mutable.value = NikTvState(savedProfile = profile, session = session, nowPlaying = playing,
            selectedSeries = series, selectedType = CatalogType.SERIES, selectedSeriesSeason = 1,
            items = queue, episodeHasMore = false, restoring = false)
        return playing
    }

    private fun await(predicate: () -> Boolean) {
        val deadline = System.nanoTime() + 8_000_000_000L
        while (System.nanoTime() < deadline) {
            scheduler.runCurrent()
            if (predicate()) return
            Thread.sleep(10)
        }
        fail("Player transition did not finish: ${mutable.value.error}")
    }

    @Test fun xtreamNextWithRestoredCommandlessItemUsesStreamIdWithoutRefetchingSeries() {
        start(PortalType.XTREAM, missingNextCommand = true)
        vm.playNextEpisode()
        await { mutable.value.nowPlaying?.media?.id == "2" }
        assertEquals("$root/series/fixture/fixture/2.mkv", mutable.value.nowPlaying?.url)
        assertEquals(0, requests.size)
        assertEquals(listOf("1", "2"), mutable.value.nowPlaying?.episodeQueue?.map { it.id })
        assertNull(mutable.value.error)
    }

    private fun retryLiveChannel(type: PortalType): PlayingMedia {
        val previous = start(type)
        val now = System.currentTimeMillis()
        val channel = MediaItem("42", "Fixture channel", null,
            if (type == PortalType.STALKER) "/live/original" else null, portalCategoryId = "1",
            liveProgramme = LiveProgramme("Fixture programme", now - 60_000, now + 60_000))
        val playing = previous.copy(media = channel, catalogType = CatalogType.LIVE_TV, series = null,
            nextEpisode = null, episodeQueue = listOf(channel),
            progressKey = providerProgressKey(previous.profileKey, channel, CatalogType.LIVE_TV, null))
        mutable.value = mutable.value.copy(nowPlaying = playing, selectedType = CatalogType.LIVE_TV,
            selectedSeries = null, selectedCategory = Category("1", "Fixture", CatalogType.LIVE_TV),
            catalogHasMore = false, items = listOf(channel))
        vm.retryPlayback(0L, playing)
        await {
            scheduler.advanceTimeBy(125)
            mutable.value.nowPlaying?.playbackAttemptId != playing.playbackAttemptId || mutable.value.error != null
        }
        return requireNotNull(mutable.value.nowPlaying)
    }

    @Test fun pinnedXtreamChannelUsesCurrentCredentialsWithoutLoadingCategories() {
        openPinnedChannel(PortalType.XTREAM)
        assertEquals("$root/live/fixture/fixture/42.ts", mutable.value.nowPlaying?.url)
        assertTrue(requests.isEmpty())
    }

    @Test fun pinnedStalkerChannelLooksUpTheIdBeforeRequestingItsFreshLink() {
        responseOverride = { request -> when {
            "action=get_ordered_list" in request -> """{"js":{"data":[{"id":"43","name":"Fixture channel","cmd":"/live/other"},{"id":"42","name":"Fixture channel","cmd":"/live/replacement"}],"total_items":2}}"""
            "cmd=/live/replacement" in request -> """{"js":{"cmd":"ffmpeg https://media.invalid/repaired.m3u8"}}"""
            else -> """{"js":{"error":"nothing_to_play"}}"""
        } }
        openPinnedChannel(PortalType.STALKER)
        assertEquals("https://media.invalid/repaired.m3u8", mutable.value.nowPlaying?.url)
        assertEquals(2, requests.size)
    }

    private fun openPinnedChannel(type: PortalType) {
        start(type)
        val users = UserSyncStore.get(RuntimeEnvironment.getApplication())
        runBlocking(Dispatchers.IO) {
            users.selectAccount("7")
            users.selectProfile(users.createProfile("Fixture").id)
        }
        mutable.value = mutable.value.copy(nowPlaying = null, selectedSeries = null, homeOpen = true, items = emptyList())
        val target = requireNotNull(com.nikhil.niktv.discovery.shortcutTarget(
            requireNotNull(users.selectedScope.value), com.nikhil.niktv.data.ProfilePortalAccess.key(mutable.value.session!!.profile),
            CatalogType.LIVE_TV, MediaItem("42", "Fixture channel", null, "/live/old", portalCategoryId = "1")))
        assertNull(target.item.command)
        vm.openMediaShortcut(target)
        await { mutable.value.nowPlaying != null || mutable.value.error != null }
        assertNull(mutable.value.error)
        assertEquals(CatalogType.LIVE_TV, mutable.value.nowPlaying?.catalogType)
    }

    @Test fun xtreamLiveRetryRebuildsUrlWithoutDownloadingTheCatalogue() {
        assertEquals("$root/live/fixture/fixture/42.ts", retryLiveChannel(PortalType.XTREAM).url)
        assertTrue(requests.isEmpty())
    }

    @Test fun stalkerLiveRetryOnlyRequestsAFreshLinkForTheKnownChannel() {
        assertEquals("https://media.invalid/fresh.m3u8", retryLiveChannel(PortalType.STALKER).url)
        assertTrue(requests.single(), "action=create_link" in requests.single())
    }

    @Test fun stalkerLiveRetryCanRepairAChangedProviderCommand() {
        responseOverride = { request -> when {
            "action=get_ordered_list" in request -> """{"js":{"data":[{"id":"42","name":"Fixture channel","cmd":"/live/replacement"}],"total_items":1}}"""
            "cmd=/live/replacement" in request -> """{"js":{"cmd":"ffmpeg https://media.invalid/repaired.m3u8"}}"""
            else -> """{"js":{"error":"nothing_to_play"}}"""
        } }
        assertEquals("https://media.invalid/repaired.m3u8", retryLiveChannel(PortalType.STALKER).url)
        assertEquals(3, requests.size)
        assertTrue("action=create_link" in requests[0] && "action=get_ordered_list" in requests[1] &&
            "action=create_link" in requests[2])
    }

    @Test fun stalkerLiveRetryDoesNotRepeatAnUnchangedRejectedCommand() {
        responseOverride = { request -> if ("action=create_link" in request) """{"js":{"error":"nothing_to_play"}}"""
            else """{"js":{"data":[{"id":"42","name":"Fixture channel","cmd":"/live/original"}],"total_items":1}}"""
        }
        retryLiveChannel(PortalType.STALKER)
        assertTrue(mutable.value.error.orEmpty(), mutable.value.error.orEmpty().contains("rejected"))
        assertEquals(1, requests.count { "action=create_link" in it })
        assertEquals(2, requests.size)
    }

    @Test fun stalkerServiceFailureDoesNotTriggerACatalogueSearch() {
        responseOverride = { """{"js":{"error":"service_unavailable"}}""" }
        retryLiveChannel(PortalType.STALKER)
        assertTrue(mutable.value.error.orEmpty(), mutable.value.error.orEmpty().contains("service_unavailable"))
        assertTrue(requests.single(), "action=create_link" in requests.single())
    }

    @Test fun offlineRetryKeepsTheLocalSourceWithoutAConnectedPortal() {
        val offline = start(PortalType.STALKER).copy(url = "content://downloads/fixture",
            offlinePlayback = true, resumePositionMillis = 12_000L)
        mutable.value = mutable.value.copy(session = null, nowPlaying = offline)
        vm.retryPlayback(42_000L, offline)
        scheduler.runCurrent()
        val retried = requireNotNull(mutable.value.nowPlaying)
        assertNotEquals(offline.playbackAttemptId, retried.playbackAttemptId)
        assertNotEquals(offline.decoderSessionId, retried.decoderSessionId)
        assertEquals(offline.url, retried.url)
        assertEquals(42_000L, retried.resumePositionMillis)
        assertTrue(retried.offlinePlayback)
        assertTrue(retried.playWhenReady)
        assertEquals(0, requests.size)
        assertNull(mutable.value.error)
    }

    @Test fun stalkerNextUsesLoadedEpisodeAndCreatesFreshLinkWithoutRescanningSeasons() {
        start(PortalType.STALKER)
        vm.playNextEpisode()
        await { mutable.value.nowPlaying?.media?.id == "2" }
        assertEquals("https://media.invalid/fresh.m3u8", mutable.value.nowPlaying?.url)
        assertEquals(2, requests.size)
        assertTrue(requests.first(), "episode_id=provider2" in requests.first())
        assertTrue(requests.first(), "season_id=season1" in requests.first())
        assertTrue(requests.last(), "action=create_link" in requests.last())
        assertTrue(requests.last(), "series=2" in requests.last())
        assertNull(mutable.value.error)
    }

    private fun liveBookmark(automatic: Boolean = true): FavoriteItem {
        val owner = start(PortalType.STALKER).profileKey
        vm.playbackPaneCapacity = { 4 }
        val panes = (1..4).map { n ->
            SavedPlaybackPane(MediaItem("ch$n", "Channel $n", null, "ffmpeg http://localhost/ch/$n"), CatalogType.LIVE_TV)
        }
        val saved = SavedPlaybackCombination("four", panes, selectedIndex = 2)
        val favorite = FavoriteItem(FavoriteKind.MOVIE, panes.first().media.copy(id = "multi:four"),
            profileKey = owner, combination = saved)
        mutable.value = mutable.value.copy(nowPlaying = null, automaticReauthentication = automatic,
            favorites = listOf(favorite))
        rejectExpiredLink = true
        return favorite
    }

    private fun assertOpenedBookmark(favorite: FavoriteItem) {
        await { mutable.value.nowPlaying != null || mutable.value.error != null && !mutable.value.reauthenticating }
        assertNull(mutable.value.error)
        val playing = requireNotNull(mutable.value.nowPlaying)
        assertEquals(favorite.combination, playing.savedCombination)
        assertEquals(listOf("ch1", "ch2", "ch3", "ch4"), (listOf(playing) + playing.companionMedia).map { it.media.id })
        assertTrue(requests.all { "action=create_link" in it })
    }

    @Test fun bookmarkRenewsExpiredTokenOnceAndOpensAllFourOnFirstTap() {
        val favorite = liveBookmark()
        var renewals = 0
        vm.authenticatePortal = { renewals++; mutable.value.session!!.copy(token = "fresh-token") }
        vm.openFavorite(favorite)
        vm.openFavorite(favorite)
        assertOpenedBookmark(favorite)
        assertEquals(1, renewals)
        assertEquals(5, requests.size)
    }

    @Test fun bookmarkManualAuthenticationResumesWithoutAnotherTap() {
        val favorite = liveBookmark(automatic = false)
        var renewals = 0
        vm.authenticatePortal = { renewals++; mutable.value.session!!.copy(token = "fresh-token") }
        vm.openFavorite(favorite)
        await { mutable.value.error != null }
        assertEquals(0, renewals)
        vm.reauthenticate()
        vm.reauthenticate()
        assertOpenedBookmark(favorite)
        assertEquals(1, renewals)
        assertEquals(5, requests.size)
    }

    @Test fun bookmarkHealthySessionOnlyResolvesFourChannelLinks() {
        val favorite = liveBookmark()
        rejectExpiredLink = false
        vm.authenticatePortal = { error("Healthy sessions must be reused") }
        vm.openFavorite(favorite)
        assertOpenedBookmark(favorite)
        assertEquals(4, requests.size)
    }

    @Test fun bookmarkLeavingMyListDuringRenewalCancelsPlaybackAndClearsBusyState() {
        val favorite = liveBookmark()
        mutable.value = mutable.value.copy(favoritesOpen = true)
        val renewal = CompletableDeferred<PortalSession>()
        vm.authenticatePortal = { renewal.await() }
        vm.openFavorite(favorite)
        await { mutable.value.reauthenticating }
        vm.closeFavorites()
        renewal.complete(mutable.value.session!!.copy(token = "new-token"))
        scheduler.runCurrent()
        assertNull(mutable.value.nowPlaying)
        assertFalse(mutable.value.reauthenticating)
        assertFalse(mutable.value.loading)
        assertEquals(1, requests.size)
    }

    @Test fun bookmarkRebuildsEveryLinkIfSessionExpiresOnThirdChannel() {
        val favorite = liveBookmark()
        rejectExpiredLink = false
        var renewals = 0
        vm.authenticatePortal = { renewals++; mutable.value.session!!.copy(token = "fresh-token") }
        responseOverride = {
            when (requests.size) {
                1, 2 -> """{"js":{"cmd":"ffmpeg https://media.invalid/obsolete.m3u8"}}"""
                3 -> "Authorization failed"
                else -> """{"js":{"cmd":"ffmpeg https://media.invalid/fresh.m3u8"}}"""
            }
        }
        vm.openFavorite(favorite)
        assertOpenedBookmark(favorite)
        val playing = requireNotNull(mutable.value.nowPlaying)
        assertTrue((listOf(playing) + playing.companionMedia).all { it.url.endsWith("/fresh.m3u8") })
        assertEquals(1, renewals)
        assertEquals(7, requests.size)
    }

    @Test fun bookmarkStopsAfterOneRejectedRenewalAndDismissalForgetsIt() {
        val favorite = liveBookmark()
        var renewals = 0
        vm.authenticatePortal = { renewals++; mutable.value.session!! }
        vm.openFavorite(favorite)
        await { mutable.value.error != null }
        assertTrue(mutable.value.error!!.isAuthorizationFailureText())
        assertEquals(1, renewals)
        assertEquals(2, requests.size)
        vm.dismissError()
        vm.authenticatePortal = { mutable.value.session!!.copy(token = "new-token") }
        vm.reauthenticate()
        await { mutable.value.session?.token == "new-token" }
        assertNull(mutable.value.nowPlaying)
        assertFalse(mutable.value.loading)
        assertEquals(2, requests.size)
    }

    @Test fun bookmarkDoesNotReopenIfClosedDuringManualRenewal() {
        val favorite = liveBookmark(automatic = false)
        val renewal = CompletableDeferred<PortalSession>()
        vm.authenticatePortal = { renewal.await() }
        vm.openFavorite(favorite)
        await { mutable.value.error != null }
        vm.reauthenticate()
        await { mutable.value.reauthenticating }
        vm.dismissError()
        renewal.complete(mutable.value.session!!.copy(token = "new-token"))
        scheduler.runCurrent()
        assertNull(mutable.value.error)
        assertNull(mutable.value.nowPlaying)
        assertFalse(mutable.value.reauthenticating)
        assertEquals(1, requests.size)
    }

    @Test fun expiredNextEpisodeLinkRefreshesSessionWithoutRetryingCatalogueWithTheRejectedToken() {
        start(PortalType.STALKER)
        rejectExpiredLink = true
        responseOverride = { request -> when {
            "action=create_link" in request -> """{"js":{"cmd":"ffmpeg https://media.invalid/new-session.m3u8"}}"""
            "episode_id=provider2" in request -> """{"js":{"data":[{"id":"file2"}]}}"""
            else -> """{"js":{"data":[{"id":"provider2","is_episode":true,"series_number":2,
                "season_number":1,"name":"Episode 2","cmd":"/media/file_2.mpg"}],"total_items":1}}"""
        } }
        var authentications = 0
        vm.authenticatePortal = { authentications++; mutable.value.session!!.copy(token = "fresh-token") }
        vm.playNextEpisode()
        await { mutable.value.nowPlaying?.media?.episodeNumber == 2 }
        assertEquals(1, authentications)
        assertEquals("2", mutable.value.nowPlaying?.media?.id)
        assertEquals("https://media.invalid/new-session.m3u8", mutable.value.nowPlaying?.url)
        assertEquals(4, requests.size) // detail + denied link, then detail + fresh link
        assertTrue(requests.filter { "action=get_ordered_list" in it }.all { "episode_id=provider2" in it })
        assertNull(mutable.value.error)
    }

    @Test fun recentEpisodeUsesTheCachedProviderRecordInsteadOfItsSavedCommand() {
        checkRecentProviderRecord(FavoriteKind.EPISODE)
    }

    @Test fun recentSeriesUsesTheCachedProviderRecordAndPreservesResumePosition() {
        checkRecentProviderRecord(FavoriteKind.SERIES)
    }

    @Test fun repairUpdatesBothEpisodeListsWithoutLosingArtworkOrTitles() {
        val old = series.copy(id = "old", title = "Provider", portalEpisodeId = "stale")
        val current = old.copy(id = "new", portalEpisodeId = "fresh", command = "new command")
        val cache = EpisodeSeasonCache("portal", "series", 1, listOf(1),
            listOf(old.copy(title = "TMDB", logo = "poster")), iptvEpisodes = listOf(old))
        val repaired = cache.repairProviderRecord(old, current)
        assertEquals(current, repaired.iptvEpisodes.single())
        assertEquals(current.copy(title = "TMDB", logo = "poster"), repaired.episodes.single())
    }

    @Test fun recentSeriesFallbackStaysOnTheEpisodeWhenQualitiesChange() {
        val playing = start(PortalType.STALKER)
        val current = playing.episodeQueue.last()
        val container = series.copy(command = "/media/container.mpg")
        val cache = EpisodeSeasonCache(playing.profileKey, series.id, 1, listOf(1),
            playing.episodeQueue, iptvEpisodes = playing.episodeQueue)
        NikTvViewModel::class.java.getDeclaredField("episodeSeasonCaches").apply { isAccessible = true }
            .set(vm, listOf(cache))
        val recent = RecentItem(FavoriteKind.SERIES, container, lastPlayed = current, profileKey = playing.profileKey)
        val low = """{"id":"low","is_file":true,"video_id":"show","series_id":"provider2","name":"Hindi / 720p"}"""
        val high = """{"id":"high","is_file":true,"video_id":"show","series_id":"provider2","name":"Hindi / 1080p"}"""
        val other = """{"id":"wrong","is_file":true,"video_id":"show","series_id":"provider1","name":"Hindi / 4K"}"""
        for (rows in listOf(listOf(other, low, high), listOf(high, low, other), listOf(other, low))) {
            requests.clear()
            mutable.value = mutable.value.copy(nowPlaying = null)
            responseOverride = { request -> when {
                "action=create_link" !in request -> """{"js":{"data":[${rows.joinToString(",")}]}}"""
                "file_low.mpg" in request -> """{"js":{"cmd":"ffmpeg https://media.invalid/current.m3u8"}}"""
                else -> """{"js":{"error":"nothing_to_play"}}"""
            } }
            vm.openRecent(recent)
            await { mutable.value.nowPlaying != null }
            val result = requireNotNull(mutable.value.nowPlaying)
            assertEquals(current.id, result.media.id)
            assertEquals("low", result.portalQuality?.selectedId)
            assertEquals("https://media.invalid/current.m3u8", result.url)
            assertEquals(if (high in rows) 3 else 2, requests.size)
            assertTrue(requests.none { "file_wrong" in it })
            if (high in rows) assertTrue("file_high" in requests[1])
        }
    }

    @Test fun pinnedSeriesUsesCurrentProgressAndRenewsAnExpiredSessionOnce() {
        checkRecentProviderRecord(FavoriteKind.SERIES, viaShortcut = true)
    }

    @Test fun shortcutOptionsRespectPortalAndConfiguredSources() {
        val owner = com.nikhil.niktv.data.UserScope("7", "viewer")
        val target = requireNotNull(com.nikhil.niktv.discovery.shortcutTarget(owner, "iptv", CatalogType.SERIES, series))
        val options = target.options(adding = false, movieBox = false)
        assertEquals(listOf(ShortcutAction.PLAY, ShortcutAction.DETAILS, ShortcutAction.SEARCH, ShortcutAction.ALTERNATE), options)
        val torrent = target.copy(portal = com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS)
        val all = torrent.options(adding = true, movieBox = true)
        assertEquals(ShortcutAction.entries.toSet(), all.toSet())
        assertEquals(all.size, all.map { torrent.copy(action = it).launcherLabel }.distinct().size)
        assertNull(com.nikhil.niktv.discovery.shortcutTarget(owner, torrent.portal, CatalogType.LIVE_TV, series))
    }

    @Test fun seriesDetailsShortcutOpensWatchedSeriesWithoutStartingPlayback() {
        val playing = start(PortalType.STALKER)
        val users = UserSyncStore.get(RuntimeEnvironment.getApplication())
        runBlocking(Dispatchers.IO) {
            users.selectAccount("7")
            users.selectProfile(users.createProfile("Fixture").id)
        }
        val recent = RecentItem(FavoriteKind.SERIES, series, lastPlayed = playing.episodeQueue.last(),
            profileKey = playing.profileKey)
        mutable.value = mutable.value.copy(nowPlaying = null, selectedSeries = null, homeOpen = true,
            recentlyPlayed = listOf(recent))
        val play = requireNotNull(com.nikhil.niktv.discovery.shortcutTarget(
            requireNotNull(users.selectedScope.value), com.nikhil.niktv.data.ProfilePortalAccess.key(mutable.value.session!!.profile),
            CatalogType.SERIES, series))
        val details = play.copy(action = com.nikhil.niktv.discovery.ShortcutAction.DETAILS)
        val menu = play.copy(action = com.nikhil.niktv.discovery.ShortcutAction.ASK)
        val json = kotlinx.serialization.json.Json
        val serializer = com.nikhil.niktv.discovery.MediaShortcut.serializer()
        val legacy = json.encodeToString(serializer, play)
        assertFalse(legacy.contains("\"action\""))
        assertEquals(com.nikhil.niktv.discovery.ShortcutAction.PLAY, json.decodeFromString(serializer, legacy).action)
        assertEquals(3, listOf(play, details, menu).map { json.encodeToString(serializer, it) }.distinct().size)
        assertEquals("Menu · Fixture series", menu.launcherLabel)
        assertEquals("Play Fixture series", play.launcherLabel)
        assertEquals("Open Fixture series", details.launcherLabel)
        vm.openMediaShortcut(details)
        await { mutable.value.selectedSeries?.id == series.id }
        assertFalse(mutable.value.homeOpen)
        assertNull(mutable.value.nowPlaying)
        assertFalse(requests.any { "action=create_link" in it })
    }

    @Test fun shortcutDropsPrivateLinkAndCannotStartAnotherViewersPlayback() {
        start(PortalType.STALKER)
        val target = requireNotNull(com.nikhil.niktv.discovery.shortcutTarget(
            com.nikhil.niktv.data.UserScope("7", "another"), com.nikhil.niktv.data.ProfilePortalAccess.key(mutable.value.session!!.profile),
            CatalogType.MOVIES, MediaItem("2", "Fixture", "https://private.invalid/art", "https://private.invalid/file")))
        assertNull(target.item.command)
        assertNull(target.item.logo)
        mutable.value = mutable.value.copy(nowPlaying = null)
        vm.openMediaShortcut(target)
        scheduler.runCurrent()
        assertNull(mutable.value.nowPlaying)
        assertNotNull(mutable.value.error)
        assertTrue(requests.isEmpty())
    }

    @Test fun copyDiagnosticsIncludesEpisodeAndRedactsSignedUrlsAndCredentials() {
        val text = errorSummaryForCopy("HTTP 403 https://private.invalid/video?token=abc\nAuthorization: Bearer secret\npassword=hidden", "ExoPlayer", start(PortalType.STALKER))
        assertTrue("S1 E1" in text && "HTTP 403" in text && "ExoPlayer" in text)
        assertFalse(listOf("private.invalid", "abc", "secret", "hidden").any { it in text })
    }

    private fun checkRecentProviderRecord(kind: FavoriteKind, viaShortcut: Boolean = false) {
        val playing = start(PortalType.STALKER)
        val current = playing.episodeQueue.last()
        val container = series.copy(command = "/media/container.mpg")
        val saved = current.copy(command = "https://expired.invalid/old-episode", portalEpisodeId = "old-file")
        val cache = EpisodeSeasonCache(playing.profileKey, series.id, 1, listOf(1),
            playing.episodeQueue, iptvEpisodes = playing.episodeQueue)
        NikTvViewModel::class.java.getDeclaredField("episodeSeasonCaches").apply { isAccessible = true }
            .set(vm, listOf(cache))
        mutable.value = mutable.value.copy(nowPlaying = null,
            playbackProgress = listOf(PlaybackProgress(providerProgressKey(playing.profileKey, current,
                CatalogType.SERIES, container), 32_000, 600_000)))
        val recent = if (kind == FavoriteKind.EPISODE)
            RecentItem(kind, saved, series = container, profileKey = playing.profileKey)
        else RecentItem(kind, container, lastPlayed = saved, profileKey = playing.profileKey)
        var renewals = 0
        if (viaShortcut) {
            val users = UserSyncStore.get(RuntimeEnvironment.getApplication())
            runBlocking(Dispatchers.IO) {
                users.selectAccount("7")
                users.selectProfile(users.createProfile("Fixture").id)
                // A real selected profile resumes from persisted, owner-scoped progress.
                profileStore.savePlaybackProgress(mutable.value.playbackProgress)
            }
            mutable.value = mutable.value.copy(recentlyPlayed = listOf(recent))
            rejectExpiredLink = true
            vm.authenticatePortal = { renewals++; mutable.value.session!!.copy(token = "fresh-token") }
            vm.openMediaShortcut(requireNotNull(com.nikhil.niktv.discovery.shortcutTarget(
                requireNotNull(users.selectedScope.value), com.nikhil.niktv.data.ProfilePortalAccess.key(mutable.value.session!!.profile),
                CatalogType.SERIES, container)))
        } else {
            vm.openRecent(recent)
            assertEquals(recent.key, mutable.value.openingRecentKey)
            vm.openRecent(recent)
        }
        await { mutable.value.nowPlaying != null }
        await { mutable.value.openingRecentKey == null }
        val resumed = requireNotNull(mutable.value.nowPlaying)
        assertEquals(current.command, resumed.media.command)
        assertEquals(current.portalEpisodeId, resumed.media.portalEpisodeId)
        assertEquals(32_000L, resumed.resumePositionMillis)
        assertEquals(if (viaShortcut) 1 else 0, renewals)
        assertEquals(if (viaShortcut) 4 else 2, requests.size)
        assertTrue("A plain episode ID must not become the parent series ID", "movie_id=show" in requests.first())
        assertTrue(requests.first(), "episode_id=provider2" in requests.first())
        assertNull(mutable.value.error)
    }

    @Test fun stalkerRetryReplacesSavedProviderMetadataAndResetsThePlayerAtTheRequestedPosition() {
        val failed = start(PortalType.STALKER)
        responseOverride = { request -> if ("action=create_link" in request)
            """{"js":{"cmd":"ffmpeg https://media.invalid/rebuilt.m3u8"}}"""
            else """{"js":{"data":[{"id":"new-file","is_episode":true,"series_number":1,
                "season_number":1,"name":"Episode 1","cmd":"/media/file_new-file.mpg"}],"total_items":1}}"""
        }
        vm.retryPlayback(32_000L, failed)
        await { mutable.value.nowPlaying?.playbackAttemptId != failed.playbackAttemptId }
        val retried = requireNotNull(mutable.value.nowPlaying)
        assertEquals("https://media.invalid/rebuilt.m3u8", retried.url)
        assertEquals("new-file", retried.media.portalEpisodeId)
        assertEquals(listOf("new-file", "provider2"), retried.episodeQueue.map { it.portalEpisodeId })
        assertEquals("provider2", retried.nextEpisode?.portalEpisodeId)
        assertEquals(32_000L, retried.resumePositionMillis)
        assertNotEquals(failed.decoderSessionId, retried.decoderSessionId)
        assertEquals(0, retried.decoderRecoveryCount)
        assertEquals(3, requests.size) // season metadata, selected file detail, create_link
        assertTrue(requests.last(), "cmd=/media/file_new-file.mpg" in requests.last())
        assertNull(mutable.value.error)
    }

    @Test fun recentEpisodeOutsideTheCachedPageRefreshesTheSelectedEpisodeInsteadOfUsingItsSavedUrl() {
        val playing = start(PortalType.STALKER)
        val container = series.copy(command = "/media/container.mpg")
        val saved = playing.episodeQueue.last().copy(id = "show:1:2", command = "https://expired.invalid/old")
        val cache = EpisodeSeasonCache(playing.profileKey, series.id, 1, listOf(1),
            listOf(playing.media), hasMore = true, iptvEpisodes = listOf(playing.media))
        NikTvViewModel::class.java.getDeclaredField("episodeSeasonCaches").apply { isAccessible = true }
            .set(vm, listOf(cache))
        responseOverride = { request -> if ("action=create_link" in request)
            """{"js":{"cmd":"ffmpeg https://media.invalid/rebuilt.m3u8"}}"""
            else """{"js":{"data":[{"id":"current-file","is_episode":true,"series_number":2,
                "season_number":1,"name":"Episode 2","cmd":"/media/file_current-file.mpg"}],"total_items":1}}"""
        }
        mutable.value = mutable.value.copy(nowPlaying = null,
            playbackProgress = listOf(PlaybackProgress(providerProgressKey(playing.profileKey, saved,
                CatalogType.SERIES, container), 32_000, 600_000)))
        vm.openRecent(RecentItem(FavoriteKind.EPISODE, saved, series = container, profileKey = playing.profileKey))
        await { mutable.value.nowPlaying != null }
        assertEquals("current-file", mutable.value.nowPlaying?.media?.portalEpisodeId)
        assertEquals(listOf("provider1", "current-file"), mutable.value.nowPlaying?.episodeQueue?.map { it.portalEpisodeId })
        assertEquals("/media/file_current-file.mpg", mutable.value.nowPlaying?.media?.command)
        assertEquals(32_000L, mutable.value.nowPlaying?.resumePositionMillis)
        assertEquals(3, requests.size)
        assertNull(mutable.value.error)
    }

    @Test fun xtreamRetryRecoversAReplacedEpisodeWithoutChangingSeasonOrPosition() {
        val failed = start(PortalType.XTREAM)
        responseOverride = { """{"episodes":{"2":[{"id":"other","episode_num":1}],
            "1":[{"id":"replacement","episode_num":1,"container_extension":"mkv"}]}}""" }
        vm.retryPlayback(32_000L, failed)
        await { mutable.value.error != null || mutable.value.nowPlaying?.playbackAttemptId != failed.playbackAttemptId }
        assertNull(mutable.value.error)
        val resumed = requireNotNull(mutable.value.nowPlaying)
        assertEquals("replacement", resumed.media.id)
        assertTrue(resumed.url.endsWith("/replacement.mkv"))
        assertEquals(32_000L, resumed.resumePositionMillis)
        assertEquals(listOf("replacement", "2"), resumed.episodeQueue.map { it.id })
        assertEquals(1, requests.size)
    }

    @Test fun explicitProviderRetryResetsExhaustedDecoderSessionAndKeepsResumePosition() {
        val failed = start(PortalType.XTREAM)
        vm.retryPlayback(32_000L, failed)
        await { mutable.value.nowPlaying?.playbackAttemptId != failed.playbackAttemptId }
        val resumed = requireNotNull(mutable.value.nowPlaying)
        assertNotEquals(failed.decoderSessionId, resumed.decoderSessionId)
        assertEquals(0, resumed.decoderRecoveryCount)
        assertEquals(32_000L, resumed.resumePositionMillis)
        assertTrue(resumed.playWhenReady)
        assertEquals(failed.media.id, resumed.media.id)
        assertEquals("$root/series/fixture/fixture/1.mkv", resumed.url)
        assertEquals(1, requests.size)
        assertNull(mutable.value.error)
    }

    @Test fun automaticAuthorizationRefreshPreservesDecoderHistoryAndPausedIntent() {
        val failed = start(PortalType.XTREAM)
        vm.authenticatePortal = { mutable.value.session!!.copy(token = "new-token") }
        vm.retryPlaybackAfterAuthorizationFailure(32_000L, failed)
        await { mutable.value.nowPlaying?.playbackAttemptId != failed.playbackAttemptId }
        val resumed = requireNotNull(mutable.value.nowPlaying)
        assertEquals(failed.decoderSessionId, resumed.decoderSessionId)
        assertEquals(failed.decoderRecoveryCount, resumed.decoderRecoveryCount)
        assertEquals(1, resumed.authorizationRetryCount)
        assertEquals(32_000L, resumed.resumePositionMillis)
        assertFalse(resumed.playWhenReady)
        assertEquals(1, requests.size)
        assertNull(mutable.value.error)
    }

    @Test fun directPortalSwitchClearsOldPlayerBeforeAuthenticationAndKeepsBrowseDestination() {
        val old = start(PortalType.XTREAM)
        mutable.value = mutable.value.copy(homeOpen = true, discoverySurface = DashboardSurface.SERIES,
            playbackQueueScope = "old-portal-season", playbackQueuePage = 8,
            playbackQueueHasMore = true, playbackQueueLoadingMore = true)
        val target = mutable.value.session!!.profile.copy(portalUrl = "$root/other", portalType = PortalType.STALKER)
        val authentication = CompletableDeferred<PortalSession>()
        vm.authenticatePortal = { authentication.await() }

        vm.switchProfile(target)
        // Clearing must happen synchronously, before the activation coroutine or
        // a native player's late authorization/end-of-stream callback can run.
        assertNull(mutable.value.nowPlaying)
        assertNull(mutable.value.playbackQueueScope)
        assertEquals(1, mutable.value.playbackQueuePage)
        assertFalse(mutable.value.playbackQueueHasMore)
        assertFalse(mutable.value.playbackQueueLoadingMore)
        vm.retryPlayback(12_000L, old)
        vm.retryPlaybackAfterAuthorizationFailure(12_000L, old)
        vm.restartPlaybackDecoderSession(12_000L, old)
        vm.playNextEpisode()
        vm.playPreviousEpisode()
        assertNull(mutable.value.nowPlaying)
        assertEquals(0, requests.size)

        authentication.complete(PortalSession(target, "new-token", "$root/server/load.php", "", "", ""))
        await { mutable.value.session?.profile?.cacheKey() == target.cacheKey() }
        vm.viewModelScope.coroutineContext.cancelChildren()
        assertNull(mutable.value.nowPlaying)
        assertNull(mutable.value.playbackQueueScope)
        assertFalse(mutable.value.playbackQueueHasMore)
        assertEquals(DashboardSurface.SERIES, mutable.value.discoverySurface)
        assertTrue(mutable.value.homeOpen)
        assertNull(mutable.value.selectedSeries)
    }

    @Test fun selectingTheActivePortalKeepsItsPlayerAndQueue() {
        val playing = start(PortalType.XTREAM)
        vm.authenticatePortal = { awaitCancellation() }
        vm.switchProfile(mutable.value.session!!.profile)
        assertSame(playing, mutable.value.nowPlaying)
        assertEquals(playing.episodeQueue, mutable.value.nowPlaying?.episodeQueue)
        assertEquals(0, requests.size)
    }
}
