package com.nikhil.niktv.ui

import com.nikhil.niktv.discovery.components.*

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.discovery.DiscoveryDetails
import com.nikhil.niktv.discovery.DiscoveryEpisode
import com.nikhil.niktv.discovery.DiscoverySeriesEpisodes
import com.nikhil.niktv.discovery.DiscoveryState
import com.nikhil.niktv.discovery.DiscoveryCache
import com.nikhil.niktv.data.providerSeriesTmdbTitle
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlaybackProgress
import com.nikhil.niktv.model.SeriesStartSeason
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import kotlin.math.roundToInt

/** Isolated season/episode remote navigation: no providers, playback or normal app data. */
class SeriesEpisodeNavigationDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private var currentHost: androidx.activity.ComponentActivity? = null
    private var lastFocusRead = "No focus target queried"
    private var lastLabelRefresh = "No cached label change observed"

    @Test fun syncedEpisodeNewerThanIptvHeadDoesNotOpenManualLookup() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val series = MediaItem("ahead-history", "Synced history fixture", null, null)
        val profile = com.nikhil.niktv.model.PortalProfile("Fixture", "https://fixture.invalid", "00:00:00:00:00:01")
        val session = com.nikhil.niktv.model.PortalSession(profile, "fixture", "https://fixture.invalid/portal.php", "", "", "")
        fun episode(n: Int) = MediaItem("provider-$n", "Episode $n", null, null, seasonNumber = 49, episodeNumber = n)
        val played = episode(4889).copy(id = "synced-source-4889")
        runBlocking { DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")).write(
            "provider-presentation-v1:SERIES:null:${providerSeriesTmdbTitle(series.title)}", "[]") }
        val model = mutableStateOf(NikTvState(selectedSeries = series, savedProfile = profile, session = session,
            selectedType = CatalogType.SERIES, selectedSeriesSeason = 49, availableSeriesSeasons = listOf(49),
            items = (4810..4885).map(::episode), episodeHasMore = true, episodePage = 3,
            recentlyPlayed = listOf(com.nikhil.niktv.model.RecentItem(com.nikhil.niktv.model.FavoriteKind.SERIES,
                series, series, played, profileKey = profile.cacheKey())),
            useTmdbEpisodeMetadata = false, restoring = false, homeOpen = false))
        val lookupCalls = AtomicInteger()
        val committedCount = AtomicInteger()
        val activity = startHost(landscape = true)
        try {
            instrumentation.setInTouchMode(false)
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val value = model.value
                DiscoverySeriesContent(value, play = {}, closeSeries = {}, toggleFavorite = {}, toggleSeriesWatch = {},
                    loadSeriesSeason = {}, setUseTmdbEpisodeMetadata = {}, refreshTmdbEpisodeCache = {},
                    downloadForOffline = { _, _, _ -> }, removeOfflineDownload = { _, _ -> }, openSearch = {},
                    openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {},
                    goToEpisode = { lookupCalls.incrementAndGet() })
                SideEffect { committedCount.set(value.items.size) }
            } } }
            await("Missing synced history leaves loaded IPTV episodes usable") { focused("Episode 4885") }
            assertEquals("Opening cannot scan older pages for a newer episode", 0, lookupCalls.get())
            NavigationAuditEvidence.capture("synced-episode-ahead-of-iptv")
            instrumentation.runOnMainSync { model.value = model.value.copy(items = (4810..4889).map(::episode)) }
            await("New head arrives") { committedCount.get() == 80 }
            awaitRenderedFocusedBounds(activity, "Episode 4885")
            assertTrue("Arrival does not steal the user's established focus", focused("Episode 4885"))
            assertEquals(0, lookupCalls.get())
        } finally { finishHost(activity) }
    }

    @Test fun cachedEpisodeStatusInStandardAndEasyLayouts() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val series = MediaItem("cached-refresh", "Series preview", null, null)
        val profile = com.nikhil.niktv.model.PortalProfile("Fixture", "https://fixture.invalid", "00:00:00:00:00:01")
        val session = com.nikhil.niktv.model.PortalSession(profile, "fixture", "https://fixture.invalid/portal.php", "", "", "")
        runBlocking { DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")).write(
            "provider-presentation-v1:SERIES:null:${providerSeriesTmdbTitle(series.title)}", "[]") }
        val chapters = (1..8).map { MediaItem("e$it", "Chapter $it", null, null, seasonNumber = 1, episodeNumber = it) }
        for (easy in listOf(false, true)) {
            val activity = startHost()
            val model = mutableStateOf(NikTvState(selectedSeries = series, savedProfile = profile, session = session,
                selectedType = CatalogType.SERIES, selectedSeriesSeason = 1, availableSeriesSeasons = listOf(1),
                items = chapters,
                recentlyPlayed = listOf(com.nikhil.niktv.model.RecentItem(com.nikhil.niktv.model.FavoriteKind.SERIES,
                    series, series, chapters[6], profileKey = profile.cacheKey())),
                watchedSeries = listOf(com.nikhil.niktv.model.WatchedSeries(profile.cacheKey(), series,
                    newEpisodes = chapters.takeLast(3))),
                playbackProgress = listOf(PlaybackProgress("SERIES:e7", 60_000, 780_000),
                    PlaybackProgress("SERIES:e6", 180_000, 420_000), PlaybackProgress("SERIES:e5", 420_000, 420_000)),
                refreshingEpisodeSeries = setOf("${profile.cacheKey()}|${series.id}"),
                useTmdbEpisodeMetadata = false, restoring = false, homeOpen = false))
            try {
                instrumentation.setInTouchMode(true)
                instrumentation.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                    if (easy) com.nikhil.niktv.discovery.EasySeriesPage(model.value, series, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, { _, _, _ -> })
                    else DiscoverySeriesContent(model.value, play = {}, closeSeries = {}, toggleFavorite = {},
                        toggleSeriesWatch = {}, loadSeriesSeason = {}, setUseTmdbEpisodeMetadata = {},
                        refreshTmdbEpisodeCache = {}, downloadForOffline = { _, _, _ -> }, removeOfflineDownload = { _, _ -> },
                        openSearch = {}, openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {})
                } } }
                await("Cached episodes show an explicit provider check") { label("Checking for new episodes…") != null }
                instrumentation.waitForIdleSync()
                SystemClock.sleep(350)
                NavigationAuditEvidence.capture("episodes-checking-$easy")
                await("New and last watched are distinct") {
                    label("New") != null && label("Last watched · 12 min left") != null
                }
                if (easy) await("Earlier progress and completion remain visible") {
                    label("4 min left") != null && label("Watched") != null
                }
                val season = bounds(requireNotNull(label("Season 1")))
                instrumentation.runOnMainSync { model.value = model.value.copy(refreshingEpisodeSeries = emptySet(), episodeLoadingMore = true) }
                await("Paging has a distinct status") { label("Loading more episodes…") != null }
                instrumentation.runOnMainSync { model.value = model.value.copy(episodeLoadingMore = false, refreshingEpisodeSeries = setOf("other|cached-refresh")) }
                await("Other profiles do not show this status") {
                    label("Checking for new episodes…") == null && label("Loading more episodes…") == null
                }
                assertEquals("Toolbar must stay put", season, bounds(requireNotNull(label("Season 1"))))
            } finally { finishHost(activity) }
        }
    }

    @Test fun continueWatchingEntryAndDelayedRefreshKeepTheUsersEpisode() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        for (listView in listOf(true, false)) {
            runBlocking { com.nikhil.niktv.data.SeriesEpisodeViewPreferences.setListView(context, null, listView).await() }
            val series = MediaItem("fixture-refresh-$listView", "Series preview", null, null)
            val profile = com.nikhil.niktv.model.PortalProfile("Fixture", "https://fixture.invalid", "00:00:00:00:00:01")
            val session = com.nikhil.niktv.model.PortalSession(profile, "fixture", "https://fixture.invalid/portal.php", "", "", "")
            // Exercise the badge on bright artwork beside a tile with no image.
            val light = java.io.File(context.cacheDir, "bright-episode.png")
            light.outputStream().use { output ->
                val bitmap = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                bitmap.recycle()
            }
            fun episode(n: Int) = MediaItem("refresh-$n", "Refresh episode $n",
                light.toURI().toString().takeIf { n == 7 }, null, seasonNumber = 1, episodeNumber = n)
            val played = episode(7)
            val refreshKey = "${profile.cacheKey()}|${series.id}"
            runBlocking { DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")).write(
                "provider-presentation-v1:SERIES:null:${providerSeriesTmdbTitle(series.title)}", "[]") }
            val model = mutableStateOf(NikTvState(selectedSeries = series, savedProfile = profile, session = session,
                selectedType = CatalogType.SERIES, selectedSeriesSeason = 1, availableSeriesSeasons = listOf(1),
                recentlyPlayed = listOf(com.nikhil.niktv.model.RecentItem(com.nikhil.niktv.model.FavoriteKind.SERIES,
                    series, series, played, profileKey = profile.cacheKey())),
                playbackProgress = listOf(PlaybackProgress("SERIES:${played.id}", 60_000, 780_000),
                    PlaybackProgress("SERIES:${episode(6).id}", 180_000, 420_000),
                    PlaybackProgress("SERIES:${episode(5).id}", 420_000, 420_000)),
                watchedSeries = listOf(com.nikhil.niktv.model.WatchedSeries(profile.cacheKey(), series,
                    newEpisodes = listOf(episode(8)))),
                playbackReturnFocusId = played.id, loading = true, refreshingEpisodeSeries = setOf(refreshKey),
                useTmdbEpisodeMetadata = false, restoring = false, homeOpen = false))
            val events = CopyOnWriteArrayList<String>()
            val composedEpisodeCount = AtomicInteger()
            val activity = startHost(landscape = true)
            try {
                await("Saved-episode remote entry uses a genuine wide window") {
                    val config = activity.resources.configuration
                    val pixels = activity.resources.displayMetrics
                    config.screenWidthDp > config.screenHeightDp && pixels.widthPixels > pixels.heightPixels
                }
                val configuration = activity.resources.configuration
                val listColumns = seriesEpisodeListColumns(configuration.smallestScreenWidthDp,
                    configuration.screenWidthDp, context.isTvLikeDevice(configuration))
                // The intended neighbour can be outside the lazy viewport.
                // Choose the key for this configured layout, then require real
                // navigation to compose, reveal and focus that exact episode.
                val previousEpisodeDirection = if (listView && listColumns == 1)
                    KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_LEFT
                instrumentation.setInTouchMode(false)
                instrumentation.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                    CompositionLocalProvider(com.nikhil.niktv.discovery.LocalDiscoveryNavigationTrace provides { events.add(it); diagnostic(it) }) {
                        val renderedModel = model.value
                        DiscoverySeriesContent(renderedModel, play = { fail("Focus must not start playback") }, closeSeries = {},
                            toggleFavorite = {}, toggleSeriesWatch = {}, loadSeriesSeason = {}, setUseTmdbEpisodeMetadata = {},
                            refreshTmdbEpisodeCache = {}, downloadForOffline = { _, _, _ -> }, removeOfflineDownload = { _, _ -> },
                            openSearch = {}, openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {})
                        SideEffect { composedEpisodeCount.set(renderedModel.items.size) }
                    }
                } } }
                await("Initial load has a visible label") { label("Loading episodes…") != null }
                instrumentation.runOnMainSync { model.value = model.value.copy(items = (1..12).map(::episode), loading = false) }
                await("Continue Watching focuses the last-played episode after loading") { focused(played.title) }
                key(previousEpisodeDirection)
                await("The user can select a different episode while refresh runs") { focused(episode(8).title) }
                events.clear()
                instrumentation.runOnMainSync { model.value = model.value.copy(items = (1..13).map(::episode)) }
                await("Inserted episode state is composed") { composedEpisodeCount.get() == 13 }
                awaitRenderedFocusedBounds(activity, episode(8).title)
                assertTrue("An inserted episode does not steal focus: $events", focused(episode(8).title))
                assertFalse("The focused tile stays mounted: $events", events.any { it.contains("id=refresh-8 hasFocus=false") })
                assertNotNull("Background refresh remains visible without replacing the cards", label("Checking for new episodes…"))
                NavigationAuditEvidence.capture("continue-watching-refresh-$listView")
                assertNotNull("The focused new episode keeps its badge", label("New"))
                assertNotNull("Resume progress survives inserting episodes",
                    label(if (listView) "Last watched · 12 min left" else "Last watched\n12 min left"))
                events.clear()
                instrumentation.runOnMainSync { model.value = model.value.copy(items = (1..15).map {
                    episode(it).let { item -> if (it == 8) item.copy(title = "Refresh episode 8 updated") else item }
                }, refreshingEpisodeSeries = emptySet()) }
                await("Metadata and multiple inserts preserve the actual selected episode") { focused("Refresh episode 8 updated") }
                await("Progress clears when refresh finishes") { label("Updating IPTV episodes") == null && label("Checking for new episodes…") == null }
                assertFalse("Completion cannot detach the selection or fall back: $events", events.any { it.contains("id=refresh-8 hasFocus=false") })
                // Keep using the same real layout's direction; the adjacent
                // episode may need lazy composition as navigation reveals it.
                key(previousEpisodeDirection)
                await("Navigation continues from the preserved episode") { focused(episode(9).title) }
                if (!context.isTvLikeDevice(configuration)) {
                    // Compare the watched and untouched states with identical artwork.
                    instrumentation.runOnMainSync {
                        model.value = model.value.copy(items = model.value.items.map { it.copy(logo = null) })
                    }
                    val next = if (previousEpisodeDirection == KeyEvent.KEYCODE_DPAD_UP)
                        KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT
                    if (listView && listColumns == 2) {
                        // With 15 items, 9 and 7 share a column in consecutive rows.
                        key(KeyEvent.KEYCODE_DPAD_DOWN)
                    } else {
                        key(next)
                        await("Return to the new episode") { focused("Refresh episode 8 updated") }
                        key(next)
                    }
                    await("The last watched tile is reachable") { focused(played.title) }
                    awaitRenderedFocusedBounds(activity, played.title)
                    fun hasRemoteFrame(): Boolean {
                        val tile = generateSequence(label(played.title)) { it.parent }.firstOrNull { it.isClickable }
                            ?: error("Missing episode card")
                        val rect = bounds(tile)
                        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                        try {
                            return (0..(activity.resources.displayMetrics.density * 2).toInt()).any { offset ->
                                val pixel = bitmap.getPixel(rect.centerX(), rect.top + offset)
                                android.graphics.Color.red(pixel) > 180 && android.graphics.Color.green(pixel) > 180 &&
                                    android.graphics.Color.blue(pixel) > 180
                            }
                        } finally { bitmap.recycle() }
                    }
                    await("Remote input shows the episode focus frame") { hasRemoteFrame() }
                    NavigationAuditEvidence.capture("episode-remote-$listView")
                    // Use actual touchscreen input so Compose also sees the change in input mode.
                    val title = bounds(requireNotNull(label(series.title)))
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                            title.exactCenterX(), title.exactCenterY(), 0)
                        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) }
                        finally { event.recycle() }
                    }
                    await("Touch input hides the remote focus frame") {
                        activity.window.decorView.isInTouchMode && !hasRemoteFrame()
                    }
                    NavigationAuditEvidence.capture("episode-touch-$listView")
                }
            } finally { finishHost(activity) }
        }
    }

    @Test fun listViewSelectedInOneSeriesCarriesToAnotherSeriesFromOtherSource() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val users = com.nikhil.niktv.data.UserSyncStore.get(context)
        val previousAccount = users.selectedAccount.value
        val previousScope = users.selectedScope.value
        val account = "9${SystemClock.uptimeMillis()}"
        val viewer = runBlocking {
            users.selectAccount(account)
            users.createProfile("Episode layout QA").also { users.setProfileEnabled(it.id, true); users.selectProfile(it.id) }
        }
        val owner = com.nikhil.niktv.data.UserScope(account, viewer.id)
        // A portrait phone correctly defaults to List. This scenario explicitly
        // starts in Grid, then verifies the user's List choice survives sources.
        runBlocking { com.nikhil.niktv.data.SeriesEpisodeViewPreferences.setListView(context, owner, false).await() }
        val providerTitle = MediaItem("layout-provider", "Other IPTV series", null, null)
        val tmdbTitle = DiscoveryCard(123467, true, "First TMDB series", date = "2020-01-01")
        val first = DiscoveryState(profile = "layout-fixture", detail = tmdbTitle,
            details = DiscoveryDetails(tmdbTitle, seasons = listOf(1)), season = 1,
            episodes = (1..3).map { DiscoveryEpisode(1, it, "TMDB layout episode $it", "") })
        val next = NikTvState(selectedSeries = providerTitle, selectedType = CatalogType.SERIES,
            selectedSeriesSeason = 1, availableSeriesSeasons = listOf(1), items = (1..3).map {
                MediaItem("layout-episode-$it", "IPTV layout episode $it", null, null, seasonNumber = 1, episodeNumber = it)
            },
            restoring = false, homeOpen = false, useTmdbEpisodeMetadata = false)
        val showProvider = mutableStateOf(false)
        fun activate(text: String) {
            var node: AccessibilityNodeInfo? = null
            await("$text is available") {
                node = generateSequence(label(text)) { it.parent }.firstOrNull { it.isClickable }
                node != null
            }
            assertTrue(node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                if (!showProvider.value) DiscoverySeriesEpisodes(first, SeriesStartSeason.FIRST, remember { FocusRequester() },
                    loadSeason = {}, play = { _, _, _ -> }, download = { _, _, _ -> }, onFocus = {}, up = { false }, down = { false },
                    modifier = Modifier.fillMaxSize(), header = { toolbar -> toolbar() })
                else DiscoverySeriesContent(next, play = {}, closeSeries = {}, toggleFavorite = {}, toggleSeriesWatch = {},
                    loadSeriesSeason = {}, setUseTmdbEpisodeMetadata = {}, refreshTmdbEpisodeCache = {},
                    downloadForOffline = { _, _, _ -> }, removeOfflineDownload = { _, _ -> }, openSearch = {}, openSettings = {},
                    refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {})
            } } }
            await("The first series starts in a poster row") {
                val latest = label("TMDB layout episode 3")?.let(::bounds)
                val other = label("TMDB layout episode 2")?.let(::bounds)
                latest != null && other != null && latest.left != other.left && latest.top == other.top
            }
            activate("Episode options")
            activate("List view")
            await("First title saves List view and closes its view picker") {
                com.nikhil.niktv.data.SeriesEpisodeViewPreferences.listView(context, owner, defaultListView = false) &&
                    label("List view") == null
            }
            instrumentation.runOnMainSync { showProvider.value = true }
            await("The IPTV title opens with episodes in more than one row") {
                val latest = label("IPTV layout episode 3")?.let(::bounds)
                val earlier = (1..2).mapNotNull { label("IPTV layout episode $it")?.let(::bounds) }
                latest != null && !latest.isEmpty && earlier.any { !it.isEmpty && it.top > latest.top }
            }
            NavigationAuditEvidence.capture("series-list-view-inherited")
        } finally {
            finishHost(activity)
            runBlocking {
                users.deleteProfile(viewer.id)
                if (previousAccount == null) users.disconnect() else users.selectAccount(previousAccount)
                previousScope?.let { users.selectProfile(it.profileId) }
            }
        }
    }

    @Test fun loadingPopupFocusesCancelAfterTouchAndKeepsItAcrossProgressUpdates() {
        for (touch in listOf(false, true)) {
            val activity = startHost()
            val progress = mutableStateOf(EpisodeDestinationState("fixture", "series", 1, 1, null, 20, 1))
            val visible = mutableStateOf(true)
            var canceled = false
            try {
                instrumentation.setInTouchMode(touch)
                instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        Text("Underlying episode screen")
                        if (visible.value) EpisodeDestinationDialog(progress.value,
                            cancel = { canceled = true; visible.value = false }, retry = { fail("Cancel must be the default action") })
                    }
                } } }
                await("Cancel takes initial focus, touch=$touch") { focused("Cancel") }
                instrumentation.runOnMainSync { progress.value = progress.value.copy(loaded = 500, page = 25) }
                await("Progress updates retain Cancel focus, touch=$touch") {
                    label("500 episodes loaded · page 25") != null && focused("Cancel")
                }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("OK immediately cancels the operation, touch=$touch") { canceled && label("Cancel") == null }
            } finally { finishHost(activity) }
        }
    }

    @Test fun earliestSortLoadsMissingProviderPagesBeforeFocusingTheTrueFirstEpisode() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val series = MediaItem("fixture-paged-sort", "Fixture paged sort", null, null)
        val profile = com.nikhil.niktv.model.PortalProfile("Fixture", "https://fixture.invalid", "00:00:00:00:00:01")
        val session = com.nikhil.niktv.model.PortalSession(profile, "fixture", "https://fixture.invalid/portal.php", "", "", "")
        fun episode(n: Int) = MediaItem("paged-$n", "Paged episode $n", null, null, seasonNumber = 1, episodeNumber = n)
        runBlocking { DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")).write(
            "provider-presentation-v1:SERIES:null:${providerSeriesTmdbTitle(series.title)}", "[]") }
        val model = mutableStateOf(NikTvState(selectedSeries = series, savedProfile = profile, session = session,
            selectedType = CatalogType.SERIES, selectedSeriesSeason = 1, availableSeriesSeasons = listOf(1),
            items = (481..520).map(::episode), episodeHasMore = true, useTmdbEpisodeMetadata = false,
            restoring = false, homeOpen = false))
        val requests = CopyOnWriteArrayList<Int?>()
        val showingSeries = mutableStateOf(true)
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                if (showingSeries.value) pages.SaveableStateProvider("series-details") {
                DiscoverySeriesContent(model.value, play = { fail("Sort must not play") }, closeSeries = {},
                    toggleFavorite = {}, toggleSeriesWatch = {}, loadSeriesSeason = {}, setUseTmdbEpisodeMetadata = {},
                    refreshTmdbEpisodeCache = {}, downloadForOffline = { _, _, _ -> }, removeOfflineDownload = { _, _ -> },
                    openSearch = {}, openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {},
                    goToEpisode = { number -> requests.add(number); model.value = model.value.copy(
                        episodeDestination = EpisodeDestinationState(profile.cacheKey(), series.id, 1, 1, number, 40, 1)) },
                    cancelEpisodeDestination = { model.value = model.value.copy(episodeDestination = null) })
                }
            } } }
            await("Fixture starts on Play latest") { activity.hasWindowFocus() && focused("Play latest") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Hero Down enters the episode rail") { focused("Paged episode 520") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Episode Up reaches the episode toolbar") { focused("Episode options") || focused("Search episodes") }
            if (focused("Search episodes")) key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("The shared sort and view control remains reachable") { focused("Episode options") }
            chooseSort("Latest first", "Earliest first")
            await("Earliest sort shows progress and a focused cancel action") { requests.size == 1 &&
                label("Finding the earliest episode") != null && label("40 episodes loaded · page 1") != null && focused("Cancel") }
            assertNull(requests.single())
            assertFalse("A loaded-only minimum must not take focus during the fetch", focused("Paged episode 481"))
            instrumentation.runOnMainSync { model.value = model.value.copy(items = (1..520).map(::episode),
                episodeHasMore = false, episodeDestination = model.value.episodeDestination!!.copy(
                    running = false, loaded = 520, page = 26, focusId = "paged-1")) }
            await("Completed load and sort focuses real episode 1") { focused("Paged episode 1") }
            assertTrue("Complete first episode stays visible", label("Paged episode 1")?.isVisibleToUser == true)
            // Simulate leaving the composition for playback after a completed bulk load.
            instrumentation.runOnMainSync { showingSeries.value = false }
            await("Series composition is removed while playback is open") { label("Paged episode 1") == null }
            instrumentation.runOnMainSync {
                model.value = model.value.copy(playbackReturnFocusId = "paged-250", recentlyPlayed = listOf(
                    com.nikhil.niktv.model.RecentItem(com.nikhil.niktv.model.FavoriteKind.SERIES, series,
                        lastPlayed = episode(250), profileKey = profile.cacheKey())))
                showingSeries.value = true
            }
            await("Playback return restores middle episode, not the old earliest jump") { focused("Paged episode 250") }
            assertTrue("Played episode is visible", label("Paged episode 250")?.isVisibleToUser == true)
            assertTrue("Played episode is marked as last watched", label("Last watched")?.isVisibleToUser == true)
            assertTrue("Episode identity remains separate from its watched badge",
                label("S1 · E250")?.isVisibleToUser == true || label("S1:E250")?.isVisibleToUser == true)
            assertEquals("Returning must reuse all 520 cached episodes", 520, model.value.items.size)
            assertEquals("Returning must not request another bulk load", 1, requests.size)
            fun activate(text: String) {
                var node = label(text)
                repeat(8) { if (node?.isClickable != true) node = node?.parent }
                assertTrue("Action is available: $text", node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            }
            fun keyboardVisible() = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
            instrumentation.setInTouchMode(true)
            activate("Search episodes")
            await("Search opens from the middle episode") { find { it.isEditable } != null }
            await("Search receives the keyboard") { keyboardVisible() }
            instrumentation.runOnMainSync {
                val input = activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                input.hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            }
            await("IME dismissal closes search and retains its stable origin") {
                !keyboardVisible() && find { it.isEditable } == null && focused("Search episodes")
            }
            activate("Search episodes")
            await("Explicit activation reopens the editor with the keyboard") { find { it.isEditable } != null && keyboardVisible() }
            val field = requireNotNull(find { it.isEditable })
            val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "250") }
            assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
            await("The query is entered before submitting") { find { it.isEditable && it.text?.toString() == "250" } != null }
            // The keyboard covers the episode rail in a short window. Submit
            // through the production IME Search action to reveal retained results.
            assertTrue("Search IME action is available", requireNotNull(find { it.isEditable })
                .performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id))
            await("Submitting search hides the keyboard and shows only the matched cached episode") {
                !keyboardVisible() && label("Paged episode 250")?.isVisibleToUser == true &&
                    label("Paged episode 249") == null && label("Paged episode 251") == null
            }
            assertEquals("Local query keeps all cached episodes", 520, model.value.items.size)
            assertEquals("Local query makes no additional provider load", 1, requests.size)
            key(KeyEvent.KEYCODE_BACK)
            await("Back closes the retained query and preserves Search focus") {
                find { it.isEditable } == null && focused("Search episodes") && !keyboardVisible()
            }
            activate("Search episodes")
            await("Search reopens the retained query for editing with the keyboard") {
                find { it.isEditable && it.text?.toString() == "250" } != null && keyboardVisible()
            }
        } finally { finishHost(activity) }
    }

    @Test fun phoneEpisodeSearchReturnsFocusWhenKeyboardHidesAndCanReopen() {
        val series = MediaItem("phone-search-series", "Phone search series", null, null)
        val state = NikTvState(selectedSeries = series, selectedType = CatalogType.SERIES,
            items = (1..520).map { MediaItem("phone-$it", "Phone episode $it", null, null, seasonNumber = 1, episodeNumber = it) },
            selectedSeriesSeason = 1, availableSeriesSeasons = listOf(1), playbackReturnFocusId = "phone-250",
            useTmdbEpisodeMetadata = false, restoring = false, homeOpen = false)
        val activity = startHost()
        fun activate(text: String) {
            var node = label(text)
            repeat(8) { if (node?.isClickable != true) node = node?.parent }
            assertTrue("Action is available: $text", node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }
        fun keyboardVisible() = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
            ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val phone = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply {
                    screenWidthDp = 400; screenHeightDp = 800; smallestScreenWidthDp = 400
                    orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT
                }
                CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides phone) {
                    DiscoverySeriesContent(state, play = { fail("Search must not play") }, closeSeries = {},
                        toggleFavorite = {}, toggleSeriesWatch = {}, loadSeriesSeason = {}, setUseTmdbEpisodeMetadata = {},
                        refreshTmdbEpisodeCache = {}, downloadForOffline = { _, _, _ -> }, removeOfflineDownload = { _, _ -> },
                        openSearch = {}, openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {})
                }
            } } }
            await("Phone restores middle episode") { focused("Phone episode 250") }
            instrumentation.setInTouchMode(true)
            activate("Search episodes")
            await("Phone search opens with keyboard") { find { it.isEditable } != null && keyboardVisible() }
            instrumentation.runOnMainSync {
                (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            }
            await("IME dismissal closes transient search and returns to its trigger") {
                !keyboardVisible() && find { it.isEditable } == null && focused("Search episodes")
            }
            activate("Search episodes")
            await("Phone search opens again with keyboard") { find { it.isEditable } != null && keyboardVisible() }
            activate("Close episode search")
            await("Explicit close returns to the same trigger") {
                find { it.isEditable } == null && focused("Search episodes")
            }
        } finally { finishHost(activity) }
    }

    @Test fun goToEpisodeMenuOpensNumberEntryWithoutAutomaticallyOpeningTheKeyboard() {
        val activity = startHost()
        val sort = FocusRequester()
        val choices = CopyOnWriteArrayList<Int>()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                Box(Modifier.fillMaxSize().padding(24.dp)) {
                    val search = remember { FocusRequester() }
                    val layout = remember { FocusRequester() }
                    SeriesEpisodeToolbar(season = { Text("Episodes") }, count = "520 episodes", compact = false,
                        newestFirst = true, onNewestFirst = {}, listView = true, onListView = {}, searchOpen = false,
                        onSearch = {}, searchField = {}, searchRequester = search, sortRequester = sort,
                        layoutRequester = layout, onGoToEpisode = { choices.add(it) })
                }
            } } }
            await("Standalone toolbar is attached") { activity.hasWindowFocus() && label("520 episodes") != null }
            instrumentation.runOnMainSync { sort.requestFocus() }
            await("Sort has remote focus") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Latest first initially has popup focus") { focused("Latest first") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Earliest first is accessible") { focused("Earliest first") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Go to episode is accessible") { focused("Go to episode…") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Number entry opens with Cancel visible") { label("Episode number") != null && label("Cancel")?.isVisibleToUser == true }
            assertFalse("Entry focus alone must not open a keyboard", instrumentation.uiAutomation.windows.any {
                it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD })
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Explicit activation makes the number field editable") {
                find { node -> node.isEditable && node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT } } != null
            }
            key(KeyEvent.KEYCODE_3)
            await("First remote digit reaches the field") { find { it.isEditable && it.text?.toString() == "3" } != null }
            key(KeyEvent.KEYCODE_7)
            await("Remote number input reaches the field") { find { it.isEditable && it.text?.toString() == "37" } != null }
            key(KeyEvent.KEYCODE_BACK)
            var go = label("Go")
            await("Go is ready after hiding the keyboard") { go = label("Go"); go != null }
            while (go != null && !go!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)) go = go!!.parent
            await("Go dispatches the requested exact episode") { choices.toList() == listOf(37) }
        } finally { finishHost(activity) }
    }

    @Test fun selectedLastSeasonIsVisibleWhenTheOuterPageClipsTheSidebar() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val entry = remember { FocusRequester() }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height((context.resources.configuration.screenHeightDp - 150).dp))
                    Row(Modifier.height(620.dp)) {
                        SeriesSeasonSidebar((1..49).toList(), 49, mapOf(49 to "42 episodes"), entry,
                            {}, {}, {}, Modifier.width(156.dp).fillMaxHeight())
                        Text("Loaded season 49 episodes", Modifier.padding(start = 16.dp, top = 10.dp))
                    }
                }
            } } }
            await("Selected season 49 is visible above the clipped sidebar bottom") { label("Season 49")?.isVisibleToUser == true }
            assertTrue("Previous season remains visible alongside the selected season", label("Season 48")?.isVisibleToUser == true)
        } finally { finishHost(activity) }
    }

    @Test fun lastSeasonShowsNeighboursInsteadOfAnEmptySidebar() {
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val entry = remember { FocusRequester() }
                SeriesSeasonSidebar((1..10).toList(), 10, (1..10).associateWith { "24 episodes" }, entry,
                    {}, {}, {}, Modifier.width(156.dp).height(340.dp))
            } } }
            await("Last season and its neighbours are visible") {
                label("Season 10")?.isVisibleToUser == true && label("Season 9")?.isVisibleToUser == true &&
                    label("Season 8")?.isVisibleToUser == true
            }
        } finally { finishHost(activity) }
    }

    @Test fun shortSeasonListStartsAtTheFirstSeasonWhenAllFit() {
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val entry = remember { FocusRequester() }
                SeriesSeasonSidebar((1..3).toList(), 3, emptyMap(), entry,
                    {}, {}, {}, Modifier.width(156.dp).height(340.dp))
            } } }
            await("Every season remains visible") { (1..3).all { label("Season $it")?.isVisibleToUser == true } }
        } finally { finishHost(activity) }
    }

    @Test fun seasonRightEntersEpisodesAndRestoresAnOffscreenSelection() = fixture(posterRow = true) { seasons, plays ->
        // The wide layout now uses a season dropdown above a horizontal poster row.
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Down enters the first episode") { focused("Fixture episode 30") }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        await("Left reaches selected Season 1") { focused("Season 1") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Season choices open") { label("Choose season") != null && focused("Season 1") }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Season 2 may focus without selecting it") { focused("Season 2") }
        key(KeyEvent.KEYCODE_BACK)
        await("Back preserves the selected season") { currentHost?.hasWindowFocus() == true && label("Choose season") == null && focused("Season 1") }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Down returns to the first episode") { focused("Fixture episode 30") }
        for (number in 29 downTo 18) {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Episode $number receives remote focus") { focused("Fixture episode $number") }
        }
        key(KeyEvent.KEYCODE_DPAD_UP)
        await("Up enters the toolbar") { focused("Episode options") }
        repeat(3) {
            val episodeList = find { node -> node.isScrollable && bounds(node).width() > 300 &&
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD in node.actionList }
            if (episodeList != null) {
                assertTrue(episodeList.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))
                Thread.sleep(400)
            }
        }
        await("Remembered episode has left the visible list") { label("Fixture episode 18")?.isVisibleToUser != true }
        assertTrue("Scrolling episodes retains toolbar focus", focused("Episode options"))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Down reveals and restores the remembered offscreen episode") { focused("Fixture episode 18") }
        assertEquals(listOf(1), seasons.toList())
        assertTrue("Navigation never starts playback", plays.isEmpty())
    }

    @Test fun gridSeasonDownEntersEpisodesAndUpReturnsToSelectedSeason() = fixture { seasons, plays ->
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("Sort follows Search") { focused("Sort episodes") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("List layout follows Sort") { focused("Episode list view") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("Grid layout is reachable") { focused("Episode grid view") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Layout toggle retains focus on the opposite layout button") { focused("Episode list view") }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Grid toolbar Down enters the selected season") { focused("Season 1") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("Grid seasons navigate horizontally without changing selection") { focused("Season 2") }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Season Down enters current grid episodes") { focused("Fixture episode 30") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("Next grid episode is reachable") { focused("Fixture episode 29") }
        key(KeyEvent.KEYCODE_DPAD_UP)
        await("Episode Up returns to selected season") { focused("Season 1") }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Season Down restores remembered grid episode") { focused("Fixture episode 29") }
        assertEquals(listOf(1), seasons.toList())
        assertTrue("Changing layouts never starts playback", plays.isEmpty())
    }

    @Test fun sortingFiveHundredTmdbListEpisodesFocusesTheNewFirstEpisode() = verifyLargeTmdbSort(grid = false)

    @Test fun sortingFiveHundredTmdbGridEpisodesFocusesTheNewFirstEpisode() = verifyLargeTmdbSort(grid = true)

    private fun verifyLargeTmdbSort(grid: Boolean) = fixture(episodeCount = 500) { seasons, plays ->
        if (grid) {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Sort follows Search") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("List layout follows Sort") { focused("Episode list view") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Grid layout is reachable") { focused("Episode grid view") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Grid retains layout toggle focus") { focused("Episode list view") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Grid toolbar Down reaches Season 1") { focused("Season 1") }
        }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Initial latest episode receives focus") { focused("Fixture episode 500") }

        fun reachSort() {
            key(KeyEvent.KEYCODE_DPAD_UP)
            if (grid) {
                await("Grid episode Up reaches Season 1") { focused("Season 1") }
                key(KeyEvent.KEYCODE_DPAD_UP)
            }
            await("First episode can return to Search toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Sort action receives focus") { focused("Sort episodes") }
        }

        reachSort()
        chooseSort("Latest first", "Earliest first")
        await("Earliest sort focuses the first episode, not old episode 500") { focused("Fixture episode 1") }
        assertTrue("First sorted episode is visible", label("Fixture episode 1")?.isVisibleToUser == true)
        await("Reordering a large season scrolls to its beginning") { label("Fixture episode 500")?.isVisibleToUser != true }
        if (grid) {
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Earliest grid episode Up reaches season") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
        } else {
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Earliest list episode Left reaches season") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        await("Season re-entry retains new first episode after sorting") { focused("Fixture episode 1") }

        reachSort()
        chooseSort("Earliest first", "Latest first")
        await("Latest sort focuses new first episode 500") { focused("Fixture episode 500") }
        assertTrue("Latest sorted episode is visible", label("Fixture episode 500")?.isVisibleToUser == true)
        await("Latest sorting also resets the viewport") { label("Fixture episode 1")?.isVisibleToUser != true }
        reachSort()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Sort popup starts on selected order") { focused("Latest first") }
        key(KeyEvent.KEYCODE_BACK)
        await("Dismissing without selecting restores the Sort button") { focused("Sort episodes") && label("Earliest first") == null }
        assertEquals("Sorting remains local to the loaded season", listOf(1), seasons.toList())
        assertTrue("Sorting never starts playback", plays.isEmpty())
    }

    @Test fun sortingFiveHundredProviderEpisodesResetsFocusAndScroll() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression")) { "Run only against the isolated regression package" }
        val configuration = context.resources.configuration
        check(configuration.smallestScreenWidthDp >= 600 || context.isTvLikeDevice(configuration)) { "Use a tablet or TV" }
        val series = MediaItem("fixture-provider-sort-series", "Fixture provider sort series", null, null)
        val episodes = (1..500).map { number -> MediaItem("provider-sort-$number", "Provider sort episode $number", null, null,
            seasonNumber = 2, episodeNumber = number) }
        runBlocking {
            DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")).write(
                "provider-presentation-v1:SERIES:null:${providerSeriesTmdbTitle(series.title)}", "[]")
        }
        val state = NikTvState(selectedSeries = series, selectedType = CatalogType.SERIES,
            items = episodes.reversed(), availableSeriesSeasons = listOf(1, 2), selectedSeriesSeason = 2,
            useTmdbEpisodeMetadata = false, restoring = false, homeOpen = false)
        val actions = CopyOnWriteArrayList<String>()
        val plays = CopyOnWriteArrayList<String>()
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                DiscoverySeriesContent(state, play = { plays.add(it.id) }, closeSeries = {},
                    toggleFavorite = {}, toggleSeriesWatch = {}, loadSeriesSeason = { actions.add("season") },
                    setUseTmdbEpisodeMetadata = {}, refreshTmdbEpisodeCache = {},
                    downloadForOffline = { _, _, _ -> actions.add("download") }, removeOfflineDownload = { _, _ -> },
                    openSearch = {}, openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {},
                    openTmdbMovie = {}, openTmdbSeries = {})
            } } }
            await("Provider sort fixture begins on Play latest") { activity.hasWindowFocus() && focused("Play latest") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Provider hero Down directly reaches Sort") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Initial provider episode 500 receives focus") { focused("Provider sort episode 500") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Provider Left reaches Season 2") { focused("Season 2") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Season 2 Up reaches Season 1") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Season Up reaches Sort") { focused("Sort episodes") }
            chooseSort("Latest first", "Earliest first")
            await("Provider earliest sort focuses episode 1") { focused("Provider sort episode 1") }
            await("Provider sort resets its nested viewport") { label("Provider sort episode 500")?.isVisibleToUser != true }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Earliest episode Up returns to Sort") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Earliest order exposes Start series in the hero") { focused("Start series") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Start series plays true episode 1 despite descending provider order") { plays.toList() == listOf("provider-sort-1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Primary action returns directly to Sort") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Sort re-enters the earliest episode") { focused("Provider sort episode 1") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Sorted provider episode Left reaches Season 2") { focused("Season 2") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Provider season re-entry retains new first episode") { focused("Provider sort episode 1") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Return to season before reversing sort") { focused("Season 2") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Return through Season 1 before reversing sort") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Sort is reachable again") { focused("Sort episodes") }
            chooseSort("Earliest first", "Latest first")
            await("Provider latest sort focuses episode 500") { focused("Provider sort episode 500") }
            await("Reversing provider order resets the viewport") { label("Provider sort episode 1")?.isVisibleToUser != true }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Latest provider episode Left reaches Season 2") { focused("Season 2") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Return through Season 1 before dismissing sort") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Sort is reachable for dismissal") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Provider sort popup focuses current order") { focused("Latest first") }
            key(KeyEvent.KEYCODE_BACK)
            await("Provider sort dismissal returns to Sort") { focused("Sort episodes") && label("Earliest first") == null }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Latest order restores Play latest in the hero") { focused("Play latest") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Play latest targets episode 500 in the same season") { plays.toList() == listOf("provider-sort-1", "provider-sort-500") }
            assertTrue("Sorting performs no provider loads or downloads", actions.isEmpty())
        } finally { finishHost(activity) }
    }

    private fun chooseSort(current: String, target: String) {
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Sort popup focuses current order: $current") { focused(current) }
        if (current != target) {
            key(if (target == "Earliest first") KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
            await("Requested sort option is focused: $target") { focused(target) }
        }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    @Test fun providerSecondSeasonRightEntersNestedEpisodesWithoutMovingTheOuterRow() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression")) { "Run only against the isolated regression package" }
        val config = context.resources.configuration
        check(config.smallestScreenWidthDp >= 600 || context.isTvLikeDevice(config)) { "Use a tablet or TV for wide season navigation" }
        val series = MediaItem("fixture-provider-series", "Fixture provider series", null, null,
            description = "A fixture synopsis with full series information.")
        val episodes = (1..12).map { number -> MediaItem("fixture-provider-$number", "Provider episode $number", null, null,
            description = "Fixture synopsis for episode $number", seasonNumber = 2, episodeNumber = number) }
        val progress = episodes.map { episode ->
            val titleKey = episode.title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')
            PlaybackProgress("progress-v2||SERIES|series:${series.id}|s:2|e:${episode.episodeNumber}|$titleKey|fixture", 60_000, 180_000,
                updatedAtMillis = episode.episodeNumber!!.toLong())
        }
        // Header presentation normally resolves TMDB. A fresh negative public
        // metadata cache makes this fixture deterministic without any network.
        runBlocking {
            DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")).write(
                "provider-presentation-v1:SERIES:null:${providerSeriesTmdbTitle(series.title)}", "[]")
        }
        val state = NikTvState(selectedSeries = series, selectedType = CatalogType.SERIES,
            items = episodes, availableSeriesSeasons = listOf(1, 2), selectedSeriesSeason = 2,
            playbackProgress = progress, useTmdbEpisodeMetadata = false, restoring = false, homeOpen = false)
        val seasons = CopyOnWriteArrayList<Int>()
        val plays = CopyOnWriteArrayList<String>()
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                CompositionLocalProvider(com.nikhil.niktv.discovery.LocalDiscoveryNavigationTrace provides ::diagnostic) {
                DiscoverySeriesContent(state, play = { plays.add(it.id) }, closeSeries = {},
                    toggleFavorite = {}, toggleSeriesWatch = {}, loadSeriesSeason = { seasons.add(it) },
                    setUseTmdbEpisodeMetadata = {}, refreshTmdbEpisodeCache = {},
                    downloadForOffline = { _, _, _ -> fail("Navigation must not download") },
                    removeOfflineDownload = { _, _ -> }, openSearch = {}, openSettings = {},
                    refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {})
                }
            } } }
            await("Provider fixture owns input and starts on Resume") {
                activity.hasWindowFocus() && focused("Resume") && label("More info") != null
            }
            // Hero actions share one row. Vertical navigation must not bounce
            // through controls that are beside the primary action.
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches My List beside Resume") { focused("My List") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Watch trailer beside My List") { focused("Watch trailer") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches More info beside Watch trailer") { focused("More info") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Related beside More info") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left returns to More info") { focused("More info") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Info Down directly reaches Sort") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Provider Down reaches first episode") { focused("Provider episode 12") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Provider Left returns selected second season") { focused("Season 2") }
            val seasonTop = bounds(checkNotNull(label("Season 2"))).top
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right from second and final season reaches an episode") { focused("Provider episode 12") }
            assertEquals("Sideways focus transfer must not move the containing episode row", seasonTop, bounds(checkNotNull(label("Season 2"))).top)
            for (number in 11 downTo 3) {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Provider episode $number is reachable") { focused("Provider episode $number") }
            }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Provider episode Left restores Season 2") { focused("Season 2") }
            val sidebar = bounds(checkNotNull(label("Season 2")))
            val episodeList = find { it.isScrollable && bounds(it).left > sidebar.right }
            assertNotNull("Provider nested list has a separate scroll action", episodeList)
            // E3 lies outside even the tablet's taller initial viewport.
            repeat(6) {
                if (label("Provider episode 3")?.isVisibleToUser == true) {
                    find { it.isScrollable && bounds(it).left > sidebar.right }
                        ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    Thread.sleep(350)
                }
            }
            await("Remembered provider episode leaves the visible list") { label("Provider episode 3")?.isVisibleToUser != true }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right restores the remembered offscreen provider episode") { focused("Provider episode 3") }
            for (number in 4..12) {
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Up reaches provider episode $number") { focused("Provider episode $number") }
            }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("First episode Up reaches Sort") { focused("Sort episodes") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Sort Up restores the last focused hero action") { focused("More info") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Related remains beside More info in the hero row") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Related Up directly reaches Back without a same-row loop") { focused("Back") }
            assertTrue("Changing focus never selects a different provider season", seasons.isEmpty())
            assertTrue("Changing focus never starts playback", plays.isEmpty())
        } finally { finishHost(activity) }
    }

    private fun selectListLayout(list: Boolean = true) {
        val context = instrumentation.targetContext
        runBlocking { com.nikhil.niktv.data.SeriesEpisodeViewPreferences.setListView(context,
            com.nikhil.niktv.data.UserSyncStore.get(context).selectedScope.value, list).await() }
    }

    private fun traverseEpisodeList(prefix: String, count: Int) {
        val context = instrumentation.targetContext
        val cfg = context.resources.configuration
        val columns = seriesEpisodeListColumns(cfg.smallestScreenWidthDp, cfg.screenWidthDp, context.isTvLikeDevice(cfg))
        var index = 0
        fun step(keyCode: Int, next: Int) {
            key(keyCode); index = next
            await("$prefix ${count - index} remains focused and visible") {
                focused("$prefix ${count - index}") && label("$prefix ${count - index}")?.isVisibleToUser == true
            }
        }
        fun move(target: Int) {
            while (index % columns > 0) step(KeyEvent.KEYCODE_DPAD_LEFT, index - 1)
            while (index / columns < target / columns) step(KeyEvent.KEYCODE_DPAD_DOWN, (index + columns).coerceAtMost(count - 1))
            while (index / columns > target / columns) step(KeyEvent.KEYCODE_DPAD_UP, index - columns)
            while (index < target) step(KeyEvent.KEYCODE_DPAD_RIGHT, index + 1)
        }
        for (target in 1 until count) move(target)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("The final row never wraps to a header", focused("$prefix 1"))
        NavigationAuditEvidence.capture("$prefix-scrolled-end")
        for (target in count - 2 downTo 0) move(target)
        NavigationAuditEvidence.capture("$prefix-scrolled-return")
    }

    private fun traverseEpisodeRail(prefix: String, count: Int) {
        for (number in count - 1 downTo 1) {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reveals $prefix $number without losing focus") { focused("$prefix $number") && label("$prefix $number")?.isVisibleToUser == true }
        }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("The last poster exits to the fixed episode controls") { focused("Episode options") }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Episode controls restore the poster at the end of the rail") { focused("$prefix 1") }
        for (number in 2..count) {
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left restores $prefix $number") { focused("$prefix $number") }
        }
        NavigationAuditEvidence.capture("$prefix-poster-rail-return")
    }

    @Test fun tmdbPosterRailTraversesEveryOffscreenEpisodeInBothDirections() {
        selectListLayout(false)
        fixture(episodeCount = 45) { seasons, plays ->
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("The TMDB poster rail receives episode 45") { focused("Fixture episode 45") }
            traverseEpisodeRail("Fixture episode", 45)
            assertEquals(listOf(1), seasons.toList())
            assertTrue(plays.isEmpty())
        }
    }

    @Test fun tmdbListTraversesEveryOffscreenEpisodeInBothDirections() {
        selectListLayout()
        fixture(episodeCount = 45) { seasons, plays ->
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Episode 45 receives initial list focus") { focused("Fixture episode 45") }
            traverseEpisodeList("Fixture episode", 45)
            assertEquals("Focus movement does not fetch other seasons", listOf(1), seasons.toList())
            assertTrue("Focus movement does not play", plays.isEmpty())
        }
    }

    @Test fun providerListTraversesEveryOffscreenEpisodeInBothDirections() = providerEpisodeTraversal(true)
    @Test fun providerPosterRailTraversesEveryOffscreenEpisodeInBothDirections() = providerEpisodeTraversal(false)

    private fun providerEpisodeTraversal(list: Boolean) {
        val context = instrumentation.targetContext
        selectListLayout(list)
        org.junit.Assume.assumeTrue(context.resources.configuration.smallestScreenWidthDp >= 600)
        val series = MediaItem("provider-traversal-series", "Provider traversal fixture", null, null)
        val episodes = (1..45).map { MediaItem("provider-traversal-$it", "Provider traversal episode $it", null, null,
            seasonNumber = 1, episodeNumber = it) }
        runBlocking { DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")).write(
            "provider-presentation-v1:SERIES:null:${providerSeriesTmdbTitle(series.title)}", "[]") }
        val state = NikTvState(selectedSeries = series, selectedType = CatalogType.SERIES, items = episodes,
            availableSeriesSeasons = listOf(1, 2), selectedSeriesSeason = 1, useTmdbEpisodeMetadata = false,
            restoring = false, homeOpen = false)
        val activity = startHost()
        val plays = CopyOnWriteArrayList<String>()
        val seasons = CopyOnWriteArrayList<Int>()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                DiscoverySeriesContent(state, play = { plays.add(it.id) }, closeSeries = {},
                    toggleFavorite = {}, toggleSeriesWatch = {}, loadSeriesSeason = { seasons.add(it) },
                    setUseTmdbEpisodeMetadata = {}, refreshTmdbEpisodeCache = {},
                    downloadForOffline = { _, _, _ -> fail("Focus must not download") }, removeOfflineDownload = { _, _ -> },
                    openSearch = {}, openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {},
                    openTmdbMovie = {}, openTmdbSeries = {})
            } } }
            await("Provider header owns Play latest") { focused("Play latest") }
            NavigationAuditEvidence.capture("provider-series-traversal-header")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Provider Play Down enters the episode pane") { focused("Provider traversal episode 45") }
            if (list) traverseEpisodeList("Provider traversal episode", 45)
            else traverseEpisodeRail("Provider traversal episode", 45)
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Provider episode Left returns to Season 1") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Season Down restores the remembered provider episode") { focused("Provider traversal episode 45") }
            assertTrue("Focus alone does not reload a provider season", seasons.isEmpty())
            assertTrue("Focus alone does not play a provider episode", plays.isEmpty())
        } finally { finishHost(activity) }
    }

    @Test fun tmdbEmptyAndFailedSeasonsExposeRemoteRecoveryControls() {
        val context = instrumentation.targetContext
        org.junit.Assume.assumeTrue(context.resources.configuration.smallestScreenWidthDp >= 600)
        val card = DiscoveryCard(0, true, "Empty TMDB season fixture")
        val retryLabel = "Could not load episodes. Retry"
        val model = mutableStateOf(DiscoveryState(profile = "fixture-only", detail = card,
            details = DiscoveryDetails(card, seasons = listOf(1, 2)), season = 1,
            episodes = emptyList(), errors = mapOf("season" to retryLabel)))
        val loads = CopyOnWriteArrayList<Int>()
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                com.nikhil.niktv.discovery.DiscoverySeriesDetailScreen(model.value,
                    NikTvState(restoring = false), loadSeason = { season ->
                        loads.add(season)
                        model.value = model.value.copy(season = season, errors = emptyMap())
                    }, play = { _, _, _ -> fail("Recovery must not play") }, download = { _, _, _ -> },
                    close = {}, favorite = {}, openMovie = {}, openSeries = {})
            } } }
            await("Back remains available while Play has no episode") { label("Back") != null }
            var back = label("Back")
            while (back != null && !back.isFocusable) back = back.parent
            assertTrue(back?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Back Down skips disabled Play and reaches header tools") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Tools Up also skips disabled Play and returns to Back") { focused("Back") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Back re-enters enabled header tools") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Tools Down reaches episode recovery toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Toolbar Down reaches the visible Retry action") { focused(retryLabel) }
            NavigationAuditEvidence.capture("tmdb-season-error-recovery")
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Retry Up returns to toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Retry invokes only the selected season and retains a surviving focus target") {
                loads.toList() == listOf(1) && focused("Search episodes") && label(retryLabel) == null
            }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Valid empty season directs Down to the season sidebar") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Another season is reachable without loading it on focus") { focused("Season 2") }
            assertEquals(listOf(1), loads.toList())
            NavigationAuditEvidence.capture("tmdb-empty-season-recovery")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selecting a different season invokes its recovery load") { loads.toList() == listOf(1, 2) }
        } finally { finishHost(activity) }
    }

    @Test fun tmdbPhoneEmptyAndFailedSeasonsExposeDropdownAndBackRecovery() {
        val card = DiscoveryCard(0, true, "Phone empty season fixture")
        val retry = "Could not load episodes. Retry"
        val model = mutableStateOf(DiscoveryState(profile = "fixture-only", detail = card,
            details = DiscoveryDetails(card, seasons = listOf(1, 2)), season = 1,
            errors = mapOf("season" to retry)))
        val loads = CopyOnWriteArrayList<Int>()
        val activity = startHost()
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val phone = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply {
                    screenWidthDp = 400; screenHeightDp = 800; smallestScreenWidthDp = 400
                    orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT
                }
                CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides phone) {
                    com.nikhil.niktv.discovery.DiscoverySeriesDetailScreen(model.value, NikTvState(restoring = false),
                        loadSeason = { season -> loads.add(season); model.value = model.value.copy(season = season, errors = emptyMap()) },
                        play = { _, _, _ -> fail("Recovery must not play") }, download = { _, _, _ -> },
                        close = {}, favorite = {}, openMovie = {}, openSeries = {})
                }
            } } }
            await("Phone Back is rendered") { label("Back") != null }
            var back = label("Back")
            while (back != null && !back.isFocusable) back = back.parent
            assertTrue(back?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Phone Back Down skips unavailable Play and reaches the first enabled compact action") { focused("Add to My List") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Phone compact actions expose Watch trailer") { focused("Watch trailer") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Phone compact actions skip unavailable Cast and reach Related") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Phone header enters the season dropdown") { focused("Season 1") }
            var search = label("Search episodes")
            while (search != null && !search.isFocusable) search = search.parent
            assertTrue(search?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Phone toolbar reaches season Retry") { focused(retry) }
            NavigationAuditEvidence.capture("tmdb-phone-season-error-recovery")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Phone Retry preserves toolbar focus") { loads.toList() == listOf(1) && focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Empty phone season directs Down to dropdown") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Dropdown selects current season on entry") { focused("Season 1") && label("Season 2") != null }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Dropdown exposes another season without loading on focus") { focused("Season 2") }
            assertEquals(listOf(1), loads.toList())
            NavigationAuditEvidence.capture("tmdb-phone-empty-season-dropdown")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Dropdown selection loads another season") { loads.toList() == listOf(1, 2) }
            // The menu callback precedes its popup-window dismissal. Wait for
            // the host's input window and surviving toolbar before focusing it.
            await("Season selection returns input focus to the episode toolbar window") {
                if (!activity.hasWindowFocus() || label("Search episodes") == null) false
                else if (focused("Search episodes")) true
                else {
                    var toolbar = label("Search episodes")
                    while (toolbar != null && !toolbar.isFocusable) toolbar = toolbar.parent
                    toolbar?.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    focused("Search episodes")
                }
            }
            NavigationAuditEvidence.capture("tmdb-phone-empty-season-selected")
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Empty phone episode pane Up restores its enabled Related origin") { focused("Related") }
        } finally { finishHost(activity) }
    }

    @Test fun tmdbEpisodeSearchRestoresTriggerAndKeepsDpadNavigationAfterReopening() {
        val card = DiscoveryCard(0, true, "Phone TMDB search fixture")
        val state = DiscoveryState(profile = "fixture-only", detail = card,
            details = DiscoveryDetails(card, seasons = listOf(1)), season = 1,
            episodes = (1..35).map { DiscoveryEpisode(1, it, "Phone TMDB episode $it") })
        val activity = startHost()
        fun activate(text: String) {
            var node = label(text)
            while (node != null && !node.isClickable) node = node.parent
            assertTrue("Action is available: $text", node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }
        fun keyboardVisible() = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
            ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
        try {
            instrumentation.setInTouchMode(true)
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                val phone = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply {
                    screenWidthDp = 400; screenHeightDp = 800; smallestScreenWidthDp = 400
                    orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT
                }
                CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides phone) {
                    DiscoverySeriesEpisodes(state, SeriesStartSeason.FIRST, remember { FocusRequester() },
                        loadSeason = {}, play = { _, _, _ -> fail("Search must not play") }, download = { _, _, _ -> },
                        onFocus = {}, up = { false }, down = { false }, modifier = Modifier.fillMaxSize())
                }
            } } }
            await("Search is available") { label("Search episodes") != null }
            activate("Search episodes")
            await("Explicit episode search focuses the field and opens keyboard") { find { it.isEditable } != null && keyboardVisible() }
            NavigationAuditEvidence.capture("tmdb-phone-episode-search-keyboard")
            instrumentation.runOnMainSync {
                (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            }
            await("Keyboard dismissal restores the TMDB search trigger") {
                !keyboardVisible() && find { it.isEditable } == null && focused("Search episodes")
            }
            NavigationAuditEvidence.capture("tmdb-phone-episode-search-keyboard-dismissed")
            activate("Search episodes")
            await("TMDB search reopens with its keyboard") { find { it.isEditable } != null && keyboardVisible() }
            val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "15") }
            assertTrue(find { it.isEditable }!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
            await("Local search filters after reopening") { label("1 match in loaded episodes") != null }
            instrumentation.setInTouchMode(false)
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Field Up reaches the search button above it") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            // D-pad navigation deliberately keeps the editor read-only until OK.
            await("Toolbar Down reaches the expanded field") { focused("15") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Field Down enters the filtered episode") { focused("Phone TMDB episode 15") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("First episode Up returns to the field above it") { focused("15") }
            NavigationAuditEvidence.capture("tmdb-phone-episode-search-dpad-restored")
            instrumentation.runOnMainSync {
                (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            }
            await("Keyboard is hidden before the explicit search Back") { !keyboardVisible() }
            key(KeyEvent.KEYCODE_BACK)
            await("Back explicitly closes search") { label("Clear episode search") == null && focused("Search episodes") }
            activate("Search episodes")
            await("Search can be reopened with its previous query") { find { it.isEditable && it.text?.toString() == "15" } != null }
            activate("Clear episode search")
            await("Clear empties the query without closing search") { find { it.isEditable && it.text?.toString().orEmpty().isEmpty() } != null }
            activate("Close episode search")
            await("The separate close action collapses search") { find { it.isEditable } == null }
        } finally { finishHost(activity) }
    }

    @Test fun tmdbDetailHeaderAndEpisodesHaveCompleteVerticalRemotePathsInShortViewport() {
        val context = instrumentation.targetContext
        org.junit.Assume.assumeTrue(context.resources.configuration.smallestScreenWidthDp >= 600)
        val activity = startHost()
        val card = DiscoveryCard(0, true, "TMDB detail viewport fixture", overview = "A long synopsis for the detail viewport. ".repeat(20))
        val state = DiscoveryState(profile = "fixture-only", detail = card,
            details = DiscoveryDetails(card, seasons = listOf(1, 2)), season = 1,
            episodes = (1..45).map { DiscoveryEpisode(1, it, "Viewport episode $it", overview = "Fixture episode synopsis") })
        try {
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme {
                Box(Modifier.fillMaxWidth().height(480.dp)) {
                    com.nikhil.niktv.discovery.DiscoverySeriesDetailScreen(state,
                        NikTvState(savedProfile = com.nikhil.niktv.model.PortalProfile("Viewport", "https://fixture.invalid", ""), restoring = false),
                        loadSeason = {}, play = { _, _, _ -> fail("Navigation must not play") }, download = { _, _, _ -> },
                        close = {}, favorite = {}, openMovie = {}, openSeries = {})
                }
            } } }
            await("Play latest receives initial focus") { focused("Play latest") }
            NavigationAuditEvidence.capture("tmdb-short-viewport-series-header")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Play Down directly enters the episode toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Episode toolbar Down reaches episode 45") { focused("Viewport episode 45") }
            NavigationAuditEvidence.capture("tmdb-short-viewport-series-episode-pane")
            val fullyVisible = (1..45).count { number -> label("Viewport episode $number")?.let { node ->
                if (!node.isVisibleToUser) false else {
                    var owner = node
                    while (!owner.isClickable && owner.parent != null) owner = owner.parent
                    val rect = bounds(owner)
                    val screen = android.graphics.Rect(0, 0, context.resources.displayMetrics.widthPixels,
                        (480 * context.resources.displayMetrics.density).toInt())
                    screen.contains(rect)
                }
            } == true }
            assertTrue("Episode browsing exposes at least three full records in a 480dp viewport (actual=$fullyVisible)", fullyVisible >= 3)
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("First episode Up restores toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Toolbar Up directly restores the hero action") { focused("Play latest") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("My List is reachable beside Play") { focused("My List") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Watch trailer is reachable beside My List") { focused("Watch trailer") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("More info is reachable beside Watch trailer") { focused("More info") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Synopsis opens with Close focused") { focused("Close") }
            key(KeyEvent.KEYCODE_BACK)
            await("Closing synopsis restores its Info action") { label("Close") == null && focused("More info") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Info Down directly reaches the episode toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Episode toolbar restores Info as its origin") { focused("More info") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Related is reachable beside Info") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Related expands from its hero action") { focused("Hide related") }
            key(KeyEvent.KEYCODE_BACK)
            await("Back collapses Related and retains its action") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Collapsed Related Down reaches the episode toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Episode toolbar restores Related as its origin") { focused("Related") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Related Left restores Info") { focused("More info") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Info Left restores Watch trailer") { focused("Watch trailer") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Trailer Down reaches the episode toolbar") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Trailer entry returns to Play instead of a stale Related action") { focused("Play latest") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Play Up restores Back") { focused("Back") }
        } finally { finishHost(activity) }
    }

    private fun fixture(episodeCount: Int = 30, posterRow: Boolean = false, test: (CopyOnWriteArrayList<Int>, CopyOnWriteArrayList<Int>) -> Unit) {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression")) { "Run only against the isolated regression package" }
        val config = context.resources.configuration
        check(config.smallestScreenWidthDp >= 600 || context.isTvLikeDevice(config)) { "Use a tablet or TV for wide season navigation" }
        val activity = startHost()
        val seasons = CopyOnWriteArrayList<Int>()
        val plays = CopyOnWriteArrayList<Int>()
        if (posterRow) runBlocking { com.nikhil.niktv.data.SeriesEpisodeViewPreferences.setListView(context, null, false).await() }
        val card = DiscoveryCard(123456, true, "Fixture series", date = "2020-01-01")
        val state = DiscoveryState(profile = "fixture-only", detail = card,
            details = DiscoveryDetails(card, seasons = listOf(1, 2), seasonEpisodeCounts = mapOf(1 to episodeCount, 2 to 20)),
            season = 1, episodes = (1..episodeCount).map { DiscoveryEpisode(1, it, "Fixture episode $it", "Fixture synopsis $it") })
        val entry = FocusRequester()
        try {
            instrumentation.runOnMainSync { activity.setContent {
                MaterialTheme {
                    val stableState = remember { state }
                    Box(Modifier.fillMaxSize()) {
                        DiscoverySeriesEpisodes(stableState, SeriesStartSeason.FIRST, entry,
                            loadSeason = { seasons.add(it) }, play = { _, _, episode -> plays.add(episode) },
                            download = { _, _, _ -> fail("Navigation must not download") },
                            onFocus = {}, up = { false }, down = { false }, header = { toolbar -> toolbar() })
                    }
                }
            } }
            await("Fixture owns the input window") { activity.hasWindowFocus() && label("Fixture episode $episodeCount") != null }
            await("Selected season receives initial remote focus") {
                if (!focused("Season 1")) instrumentation.runOnMainSync { entry.requestFocus() }
                focused("Season 1")
            }
            await("Initial season callback completes") { seasons.isNotEmpty() }
            test(seasons, plays)
        } finally { finishHost(activity) }
    }

    private fun startHost(landscape: Boolean = false): androidx.activity.ComponentActivity {
        val context = instrumentation.targetContext
        val hostClass = if (landscape) LandscapeSearchFixtureHostActivity::class.java else PlaybackFixtureHostActivity::class.java
        val activity = instrumentation.startActivitySync(Intent(context, hostClass)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as androidx.activity.ComponentActivity
        currentHost = activity
        instrumentation.setInTouchMode(false)
        // An empty ComponentActivity need not have a focused content window yet.
        // Each fixture waits for its own rendered content after setContent.
        diagnostic("Host created; windowFocused=${activity.hasWindowFocus()}")
        return activity
    }

    private fun finishHost(activity: androidx.activity.ComponentActivity) {
        // Cleanup must not replace an earlier navigation assertion with a
        // lifecycle-timing failure. The next host launch clears this test task.
        runCatching {
            instrumentation.runOnMainSync { activity.finish() }
        }.onFailure { diagnostic("Fixture cleanup: ${it.javaClass.simpleName}") }
        currentHost = null
    }

    private fun key(code: Int) = instrumentation.sendKeyDownUpSync(code)
    /** A refreshing spinner never becomes globally idle on Fire OS. Observe real
     * rendered frames and the selected card instead, with a finite deadline. */
    private fun awaitRenderedFocusedBounds(activity: androidx.activity.ComponentActivity, title: String) {
        val deadline = SystemClock.uptimeMillis() + 8_000L
        var previous: Rect? = null
        var stableFrames = 0
        val samples = ArrayDeque<String>()
        while (SystemClock.uptimeMillis() < deadline) {
            val drawn = CountDownLatch(1)
            var observer: android.view.ViewTreeObserver? = null
            val listener = android.view.ViewTreeObserver.OnPreDrawListener { drawn.countDown(); true }
            instrumentation.runOnMainSync {
                val decor = activity.window.decorView
                observer = decor.viewTreeObserver
                observer!!.addOnPreDrawListener(listener)
                decor.postInvalidateOnAnimation()
            }
            val rendered = try {
                drawn.await((deadline - SystemClock.uptimeMillis()).coerceIn(1L, 1_000L), TimeUnit.MILLISECONDS)
            } finally {
                instrumentation.runOnMainSync {
                    observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener)
                }
            }
            // A full API-30 accessibility-tree refresh takes multiple IPCs per
            // node. Sampling that tree can consume seconds per frame despite
            // correct UI focus. Read this active Compose owner's live geometry.
            var current: Rect? = null
            if (rendered) instrumentation.runOnMainSync {
                fun visit(view: android.view.View) {
                    if (view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                        .firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Focused) == true &&
                            (title in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title }) }
                        ?.boundsInWindow?.let { current = Rect(it.left.roundToInt(), it.top.roundToInt(),
                            it.right.roundToInt(), it.bottom.roundToInt()).takeUnless { box -> box.isEmpty } }
                    if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                }
                if (activity.hasWindowFocus()) visit(activity.window.decorView)
            }
            stableFrames = if (current != null && current == previous) stableFrames + 1 else if (current != null) 1 else 0
            previous = current
            samples += "rendered=$rendered bounds=$current stableFrames=$stableFrames"
            if (samples.size > 12) samples.removeFirst()
            if (stableFrames >= 8) return
        }
        fail("Focused episode '$title' did not retain stable bounds across rendered frames: $samples; $lastFocusRead")
    }
    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
    private fun label(value: String) = find { it.text?.toString() == value || it.contentDescription?.toString() == value }
    private fun focused(value: String): Boolean {
        val tree = root()
        // Fire OS has no public UiAutomation.clearCache(). Refresh the actual
        // queried owners rather than trusting an earlier virtual-node snapshot;
        // refresh=false must not discard a still-valid original snapshot.
        tree?.refresh()
        val current = tree?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        current?.refresh()
        val currentOwner = current?.let { generateSequence(it) { node -> node.parent }.firstOrNull { it.isClickable } ?: it }
        return find { node ->
            if (node.text?.toString() != value && node.contentDescription?.toString() != value) false
            else {
                val owner = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: node
                val before = owner.isFocused
                val refreshed = owner.refresh()
                lastFocusRead = "target=$value before=$before refreshed=$refreshed after=${owner.isFocused} " +
                    "matchesInputOwner=${owner == currentOwner} focusable=${owner.isFocusable} visible=${owner.isVisibleToUser}"
                owner.isFocused || owner == currentOwner
            }
        } != null
    }
    private fun root(): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        return instrumentation.uiAutomation.rootInActiveWindow
    }
    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (android.os.Build.VERSION.SDK_INT < 33) {
                // Owner focus alone is not enough: API-30 cached children can
                // retain the previous title after a real metadata redraw. Read
                // current node data before matching, preserving a valid snapshot
                // if a virtual node declines refresh.
                val before = node.text?.toString()
                val refreshed = node.refresh()
                val after = node.text?.toString()
                if (before != after) lastLabelRefresh = "before=$before after=$after refreshed=$refreshed"
            }
            if (predicate(node)) return node
            for (index in 0 until node.childCount) walk(node.getChild(index))?.let { return it }
            return null
        }
        val root = root()
        if (root?.packageName?.toString() != instrumentation.targetContext.packageName) return null
        return walk(root)
    }
    private fun await(message: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < until) {
            if (condition()) return
            Thread.sleep(40)
        }
        val root = instrumentation.uiAutomation.rootInActiveWindow
        val targetPackage = instrumentation.targetContext.packageName
        diagnostic("Failed: $message; window=${root?.packageName}; hostFocused=${currentHost?.hasWindowFocus()}")
        diagnostic("Last native focus read: $lastFocusRead")
        diagnostic("Last native label refresh: $lastLabelRefresh")
        if (root?.packageName?.toString() == targetPackage) {
            val focused = find { it.isFocused }
            fun labels(node: AccessibilityNodeInfo?, result: MutableList<String>) {
                if (node == null || result.size >= 35) return
                node.text?.toString()?.takeIf(String::isNotBlank)?.let(result::add)
                node.contentDescription?.toString()?.takeIf(String::isNotBlank)?.let(result::add)
                for (index in 0 until node.childCount) labels(node.getChild(index), result)
            }
            val focusedLabels = mutableListOf<String>()
            labels(focused, focusedLabels)
            val visibleLabels = mutableListOf<String>()
            labels(root, visibleLabels)
            diagnostic("Focused fixture labels: $focusedLabels; bounds=${focused?.let(::bounds)}")
            diagnostic("Visible fixture labels: $visibleLabels")
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            try { java.io.File(instrumentation.targetContext.externalCacheDir, "episode-navigation-failure.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            } } finally { bitmap.recycle() }
        }
        NavigationAuditEvidence.capture("episode-navigation-failure")
        fail(message)
    }

    private fun diagnostic(message: String) {
        println("Series navigation: $message")
        instrumentation.sendStatus(2, android.os.Bundle().apply { putString("stream", "\nSeries navigation: $message\n") })
    }
}
