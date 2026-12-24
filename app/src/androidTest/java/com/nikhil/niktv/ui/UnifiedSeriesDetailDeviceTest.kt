package com.nikhil.niktv.ui

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.discovery.components.DiscoverySeriesContent
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Production routes and controls, with only local artwork/metadata and no playback. */
class UnifiedSeriesDetailDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        ins.uiAutomation.clearCache(); val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { n ?: return; result += n; repeat(n.childCount) { visit(n.getChild(it)) } }
        visit(ins.uiAutomation.rootInActiveWindow); return result
    }
    private fun contains(n: AccessibilityNodeInfo, label: String): Boolean =
        n.text?.toString() == label || n.contentDescription?.toString() == label ||
            (0 until n.childCount).any { n.getChild(it)?.let { contains(it, label) } == true }
    private fun action(label: String): AccessibilityNodeInfo? {
        var node = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
        while (node != null && !node.isClickable) node = node.parent
        return node
    }
    private fun focused(label: String) = nodes().any { it.isFocused && contains(it, label) }
    private fun bounds(label: String) = Rect().also { requireNotNull(action(label)) { "Missing $label" }.getBoundsInScreen(it) }
    private fun await(label: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10000
        while (SystemClock.uptimeMillis() < end) { ins.waitForIdleSync(); if (test()) return; SystemClock.sleep(30) }
        NavigationAuditEvidence.capture("unified-series-failure"); assertTrue(label, test())
    }
    @Test fun wideSeriesRoutesShareHeroPosterAndToolbarGeometry() = verify(false)
    @Test fun phoneSeriesRoutesShareCompactHeroAndEpisodeControls() = verify(true)
    @Test fun televisionSeriesRoutesShareHeroPosterAndToolbarGeometry() = verify(false, television = true)
    @Test fun torrentBackFromRelatedReturnsToSeriesOptions() = verify(false, relatedOnly = true)
    @Test fun torrentPhoneBackFromRelatedReturnsToSeriesOptions() = verify(true, relatedOnly = true)

    @Test fun manualSeasonWinsOverWatchedEpisodeOnPhone() = verify(true, switchSeason = true)
    @Test fun manualSeasonWinsOverWatchedEpisodeOnWideScreen() = verify(false, switchSeason = true)

    private fun verify(phone: Boolean, television: Boolean = false, relatedOnly: Boolean = false, switchSeason: Boolean = false) {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val artwork = File(context.cacheDir, "series-local-art.png")
        val bitmap = Bitmap.createBitmap(480, 320, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.rgb(64, 106, 128))
        artwork.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        val uri = artwork.toURI().toString()
        val card = DiscoveryCard(912345, true, "Taarak Mehta Ka Ooltah Chashmah", "A local series description.",
            poster = uri, backdrop = uri, date = "2008-07-28", genres = listOf("Comedy"), runtime = 22)
        val details = DiscoveryDetails(card, seasons = listOf(49, 50))
        val relatedCard = card.copy(id = 912346, title = "Another series")
        val episodes = (1..12).map { DiscoveryEpisode(49, it, "Chapter $it", "Local episode description.", "2026-01-01", uri) }
        val source = object : DiscoveryDataSource {
            override suspend fun providerDetails(item: MediaItem, type: CatalogType, stale: (DiscoveryDetails) -> Unit) = details
            override suspend fun feed(section: TmdbHomeSection, stale: (List<DiscoveryCard>) -> Unit) = emptyList<DiscoveryCard>()
            override suspend fun details(card: DiscoveryCard, stale: (DiscoveryDetails) -> Unit) = details.copy(card = card)
            override suspend fun related(card: DiscoveryCard) = if (relatedOnly) listOf(relatedCard) else emptyList()
            override suspend fun collection(id: Int) = emptyList<DiscoveryCard>()
            override suspend fun reviews(card: DiscoveryCard) = emptyList<DiscoveryReview>()
            override suspend fun episodes(card: DiscoveryCard, season: Int) = episodes
        }
        val profile = PortalProfile("Fixture", "https://fixture.invalid", "00:00:00:00:00:01")
        val series = card.media.copy(id = "fixture-series")
        val mediaEpisodes = episodes.map { MediaItem("fixture-${it.number}", it.title, uri, null,
            description = it.overview, seasonNumber = 49, episodeNumber = it.number, episodeAirDate = it.date) }
        val played = mediaEpisodes.last()
        val progress = PlaybackProgress(providerProgressKey(profile.cacheKey(), played, CatalogType.SERIES, series), 300000, 1320000, 1)
        val app = NikTvState(selectedSeries = series, savedProfile = profile,
            session = PortalSession(profile, "fixture", "https://fixture.invalid/portal.php", "", "", ""),
            selectedType = CatalogType.SERIES, selectedSeriesSeason = 49, availableSeriesSeasons = listOf(49, 50),
            items = mediaEpisodes, recentlyPlayed = listOf(RecentItem(FavoriteKind.SERIES, series, series, played, profileKey = profile.cacheKey())),
            playbackProgress = listOf(progress), playbackReturnFocusId = played.id,
            useTmdbEpisodeMetadata = false, restoring = false, homeOpen = false)
        val discovery = DiscoveryState(profile = profile.cacheKey(), detail = card, details = details, episodes = episodes, season = 49)
        var reference: List<Rect>? = null
        var listReference: Rect? = null
        val portals = if (switchSeason) listOf("IPTV") else if (relatedOnly) listOf("Torrent") else listOf("IPTV", "TMDB", "Torrent")
        var provider by mutableStateOf(app)
        val requests = java.util.concurrent.CopyOnWriteArrayList<Int>()
        for (portal in portals) {
            val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
            lateinit var model: TorrentPortalViewModel
            try {
                if (host.resources.configuration.smallestScreenWidthDp < 600) {
                    ins.runOnMainSync { host.requestedOrientation = if (phone) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                    await("Physical orientation is ready") { (host.resources.configuration.screenWidthDp < host.resources.configuration.screenHeightDp) == phone }
                }
                runBlocking { com.nikhil.niktv.data.SeriesEpisodeViewPreferences.setListView(context, null, phone).await() }
                await("Fixture activity owns its window before keyboard mode") {
                    var ready = false; ins.runOnMainSync { ready = host.window.decorView.hasWindowFocus() }; ready
                }
                ins.setInTouchMode(false)
                ins.runOnMainSync {
                    model = TorrentPortalViewModel(context.applicationContext as Application) { _, _, _, _ -> error("No catalogue requests") }
                    model.viewModelScope.coroutineContext[Job]!!.cancelChildren()
                    model.detailSeasonsLookup = { listOf(7) }
                    model.detailEpisodesLookup = { _, number -> listOf(TmdbEpisode(number, 1, "Related episode", "A chapter", "2020-01-01", uri)) }
                    @Suppress("UNCHECKED_CAST")
                    val data = TorrentPortalViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
                        .get(model) as MutableStateFlow<TorrentPortalState>
                    data.value = TorrentPortalState(title = card, seasons = listOf(49, 50), season = 49,
                        episodes = episodes.map { TmdbEpisode(it.season, it.number, it.title, it.overview, it.date, it.still) },
                        library = TorrentLibraryState(continueWatching = listOf(TorrentLibraryEntry("tmdb-tv:${card.id}",
                            tmdbId = card.id, title = card.title, series = true, season = 49, episode = 12,
                            positionMillis = 300000, durationMillis = 1320000))),
                        returnFocus = if (relatedOnly) "series-options" else "episode:49:12")
                    host.setContent { MaterialTheme(colorScheme = NikColors) {
                        val input = androidx.compose.ui.platform.LocalInputModeManager.current
                        LaunchedEffect(Unit) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                        val config = Configuration(LocalConfiguration.current).apply {
                            if (phone) { screenWidthDp = 390; screenHeightDp = 800; smallestScreenWidthDp = 390 }
                            if (television) uiMode = Configuration.UI_MODE_TYPE_TELEVISION
                        }
                        CompositionLocalProvider(LocalConfiguration provides config) {
                            Box(if (phone) Modifier.widthIn(max = 390.dp).fillMaxSize() else Modifier.fillMaxSize()) {
                                when (portal) {
                                    "IPTV" -> DiscoverySeriesContent(provider, play = { fail("No playback expected") }, closeSeries = {},
                                        toggleFavorite = {}, toggleSeriesWatch = {}, loadSeriesSeason = { season ->
                                            requests += season
                                            provider = app.copy(selectedSeriesSeason = season, items = emptyList(), loading = true)
                                        }, setUseTmdbEpisodeMetadata = {},
                                        refreshTmdbEpisodeCache = {}, downloadForOffline = { _, _, _ -> }, removeOfflineDownload = { _, _ -> },
                                        openSearch = {}, openSettings = {}, refreshCatalog = {}, loadMoreEpisodes = {}, openTmdbMovie = {}, openTmdbSeries = {}, metadataSource = source)
                                    "TMDB" -> DiscoverySeriesDetailScreen(discovery, app, {}, { _, _, _ -> fail("No playback expected") },
                                        { _, _, _ -> }, {}, {}, {}, {}, metadataSource = source)
                                    else -> TorrentPortalScreen(model, "Fixture", {}, {}, seriesMetadataSource = source)
                                }
                            }
                        }
                    } }
                }
                if (relatedOnly) {
                    await("Series options ready") { focused("Series options") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Options sheet has input") { focused("Open magnet or torrent") }
                    navigateSheetDpadTo("Related")
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Related sheet and poster ready") { focused("Close Related") && action(relatedCard.title) != null }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Related title focused") { focused(relatedCard.title) }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Related title opened") { model.state.value.title == relatedCard && focused("Season 7") }
                    val events = java.util.concurrent.CopyOnWriteArrayList<String>()
                    ins.uiAutomation.setOnAccessibilityEventListener { event ->
                        if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                            event.contentDescription?.let { events += it.toString() }
                            event.text.forEach { events += it.toString() }
                        }
                    }
                    try {
                        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        await("Back reaches the parent Series options") {
                            model.state.value.title == card && focused("Series options") && action("Chapter 12") != null
                        }
                        NavigationAuditEvidence.capture("torrent-related-return-${if (phone) "phone" else "wide"}")
                        assertTrue("No unrelated focus while returning: $events", events.none {
                            it in setOf("Back", "Search", "Season 49", "Resume", "Episode options")
                        })
                    } finally { ins.uiAutomation.setOnAccessibilityEventListener(null) }
                    continue
                }
                await("$portal restores the watched episode") { focused("Chapter 12") }
                if (switchSeason) {
                    fun click(label: String) {
                        await("Can reach $label") { action(label) != null }
                        assertTrue(action(label)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    }
                    click("Season 49")
                    click("Season 50")
                    await("First selection starts loading") { requests.isNotEmpty() }
                    ins.runOnMainSync {
                        if (provider.selectedSeriesSeason == 50) {
                            provider = provider.copy(loading = false, items = listOf(
                                played.copy(id = "season-50-4901", seasonNumber = 50, episodeNumber = 4901, title = "New chapter")))
                        }
                    }
                    await("New season renders or an unexpected load occurs") {
                        requests.size > 1 || action("New chapter") != null
                    }
                    ins.waitForIdleSync()
                    assertEquals("Only the requested season should load", listOf(50), requests.toList())
                    assertEquals(50, provider.selectedSeriesSeason)
                    continue
                }
                await("$portal renders matching toolbar") { action("Search episodes") != null && action("Episode options") != null }
                NavigationAuditEvidence.capture("unified-series-entry-${if (phone) "phone" else if (television) "tv" else "wide"}-$portal")
                ins.runOnMainSync {
                    val geometry = StringBuilder()
                    fun visit(view: android.view.View) {
                        if (view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                            .firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let { node ->
                                var info: androidx.compose.ui.layout.LayoutInfo? = node.layoutInfo
                                repeat(20) {
                                    info?.let { current -> geometry.appendLine("size=${current.coordinates.size} bounds=${current.coordinates.boundsInWindow()}"); info = current.parentInfo }
                                }
                            }
                        if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                    }
                    visit(host.window.decorView)
                    File(context.cacheDir, "navigation-audit/geometry-$portal.txt").writeText(geometry.toString())
                }
                if (!phone) {
                    val current = listOf(bounds("Resume"), bounds("Season 49"), bounds("Search episodes"), bounds("Chapter 12"))
                    reference?.let { expected -> current.zip(expected).forEachIndexed { i, (actual, baseline) ->
                        assertTrue("$portal control $i width matches IPTV: $actual vs $baseline", kotlin.math.abs(actual.width() - baseline.width()) <= 3)
                        assertTrue("$portal control $i height matches IPTV: $actual vs $baseline", kotlin.math.abs(actual.height() - baseline.height()) <= 3)
                    } } ?: run { reference = current }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("$portal moves to the next episode in the rail") { focused("Chapter 11") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                    await("$portal reaches Episode options") { focused("Episode options") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("$portal restores its selected episode from the toolbar") { focused("Chapter 11") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                    await("$portal opens layout options from the toolbar") { focused("Episode options") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    navigateSheetDpadTo("List view")
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("$portal commits List view") {
                        focused("Episode options") && action("Chapter 11")?.let {
                            val rect = Rect(); it.getBoundsInScreen(rect); rect.width() > current.last().width() * 2
                        } == true
                    }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("$portal restores its episode after switching layout") { focused("Chapter 11") }
                    val listCard = bounds("Chapter 11")
                    listReference?.let {
                        assertTrue("$portal List width matches IPTV: $listCard vs $it", kotlin.math.abs(listCard.width() - it.width()) <= 3)
                        assertTrue("$portal List height matches IPTV: $listCard vs $it", kotlin.math.abs(listCard.height() - it.height()) <= 3)
                    } ?: run { listReference = listCard }

                }
                NavigationAuditEvidence.capture("unified-series-${if (phone) "phone" else if (television) "tv" else "wide"}-$portal")
            } finally {
                ins.runOnMainSync { runCatching { model.viewModelScope.coroutineContext[Job]!!.cancelChildren() }; host.finish() }
            }
        }
        ins.setInTouchMode(true)
    }
}
