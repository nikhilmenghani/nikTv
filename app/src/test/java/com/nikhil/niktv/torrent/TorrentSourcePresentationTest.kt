package com.nikhil.niktv.torrent

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.data.ProfilePortalAccess
import com.nikhil.niktv.data.UserProfilePreferences
import com.nikhil.niktv.data.UserProfileType
import com.nikhil.niktv.data.UserSyncStore
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.ui.AlternateAutoplayOutcome
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class TorrentSourcePresentationTest {
    @Test fun torrentShortcutSearchesWatchedEpisodeWithoutAutoplay() = runTest(scheduler) {
        model.detailSeasonsLookup = { listOf(1) }
        model.detailEpisodesLookup = { _, _ -> listOf(episode) }
        model.open(DiscoveryCard(8630, true, "Series"), preferAlternate = false,
            initialEpisode = episode, startPlayback = true)
        model.state.first { it.sources?.pending == setOf("Fixture") }
        assertEquals(episode, data.value.episode)
        assertTrue(data.value.sourcesOpen)
        assertEquals(1, torrentCalls)
        assertEquals(0, alternateCalls)
        assertNull(data.value.playing)
        pending.complete(TorrentSearchSnapshot(listOf(source)))
        scheduler.runCurrent()
        assertNull(data.value.playing)
    }

    @Test fun playShortcutWithoutHistoryStartsTheFirstEpisode() = runTest(scheduler) {
        model.detailSeasonsLookup = { listOf(1) }
        model.detailEpisodesLookup = { _, _ ->
            listOf(2, 1).map { TmdbEpisode(1, it, "Episode $it", null, null, null) }
        }
        model.open(DiscoveryCard(8630, true, "Series"), startPlayback = true)
        model.state.first { it.episode?.episodeNumber == 1 && it.loading == null }
        assertEquals(1, alternateCalls)
        assertEquals(0, torrentCalls)
    }

    @Test fun openLibraryDetailsRestoresSavedSeasonEpisodeAndFocusWithoutSourceSearch() = runTest(scheduler) {
        val entry = TorrentLibraryEntry("tmdb-tv:1668", tmdbId = 1668, title = "Friends", series = true,
            season = 5, episode = 10, episodeName = "Saved title", positionMillis = 300_000, durationMillis = 1_333_000)
        var seasonRequests = 0
        model.detailSeasonsLookup = { (1..10).toList() }
        model.detailEpisodesLookup = { _, season ->
            seasonRequests++; assertEquals(5, season)
            (1..24).map { TmdbEpisode(5, it, "Loaded episode $it", null, null, null) }
        }
        data.value = data.value.copy(library = TorrentLibraryState(continueWatching = listOf(entry)))
        model.openLibraryDetails(entry, "home:continue-watching")
        assertEquals(5, data.value.season)
        assertEquals(10, data.value.episode!!.episodeNumber)
        assertEquals("episode:5:10", data.value.returnFocus)
        model.state.first { it.loading == null && it.episodes.size == 24 }
        assertEquals(1, seasonRequests)
        assertEquals("Loaded episode 10", data.value.episode!!.name)
        assertEquals("episode:5:10", data.value.returnFocus)
        assertEquals(0, alternateCalls)
        assertEquals(0, torrentCalls)
        assertNull(data.value.playing)
        assertEquals(entry, data.value.library.continueWatching.single())
    }

    @Test fun openingSavedDetailsKeepsTheWatchedEpisodeEvenIfMetadataOmitsItsRow() = runTest(scheduler) {
        val entry = TorrentLibraryEntry("tmdb-tv:1669", tmdbId = 1669, title = "Series", series = true, season = 5, episode = 10)
        model.detailSeasonsLookup = { listOf(1, 5) }
        model.detailEpisodesLookup = { _, _ -> listOf(TmdbEpisode(5, 1, "First", null, null, null)) }
        model.openLibraryDetails(entry)
        model.state.first { it.loading == null && it.episodes.size == 2 }
        assertTrue(data.value.episodes.any { it.seasonNumber == 5 && it.episodeNumber == 10 })
        assertEquals("episode:5:10", data.value.returnFocus)
        assertEquals(0, alternateCalls)
    }
    private val scheduler = TestCoroutineScheduler()
    private lateinit var model: TorrentPortalViewModel
    private lateinit var data: MutableStateFlow<TorrentPortalState>
    private val episode = TmdbEpisode(1, 1423, "Episode 1423", null, null, null)
    private var torrentCalls = 0
    private var alternateCalls = 0
    private lateinit var finishAlternate: (AlternateAutoplayOutcome) -> Unit
    private val pending = CompletableDeferred<TorrentSearchSnapshot>()
    private val source = TorrentSource("fixture", "Episode file", "magnet:?xt=urn:btih:fixture",
        null, 1234, 10, "1080p", "Fixture")

    @Before fun setup() {
        // Match the real portal entry. Anonymous viewers cannot open torrent titles.
        val app = RuntimeEnvironment.getApplication()
        val users = UserSyncStore.get(app)
        runBlocking {
            val account = "8630"
            users.selectAccount(account)
            users.initializeDefaults(account)
            users.selectProfile(UserSyncStore.defaultProfileId(account, UserProfileType.GENERAL))
            val owner = requireNotNull(users.selectedScope.value)
            UserProfilePreferences.warm(app, owner)
            ProfilePortalAccess.setAllowed(app, owner, ProfilePortalAccess.TORRENTS, true)
        }
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
        model = TorrentPortalViewModel(app)
        model.viewModelScope.coroutineContext[Job]!!.cancelChildren()
        @Suppress("UNCHECKED_CAST")
        data = TorrentPortalViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
            .get(model) as MutableStateFlow<TorrentPortalState>
        data.value = TorrentPortalState(title = DiscoveryCard(8630, true, "Series"), season = 1,
            seasons = listOf(1), episodes = listOf(episode))
        model.alternateStarter = { _, completion -> alternateCalls++; finishAlternate = completion }
        model.torrentSourcesLookup = { _, _, update ->
            torrentCalls++
            update(TorrentSearchSnapshot(pending = setOf("Fixture")))
            pending.await()
        }
    }
    @After fun cleanup() {
        model.viewModelScope.cancel()
        pending.cancel()
        Dispatchers.resetMain()
        runBlocking { UserSyncStore.get(RuntimeEnvironment.getApplication()).disconnect() }
    }
    @Test fun browsingWatchedMovieOpensDetailsAndWaitsForSources() = runTest(scheduler) {
        val movie = DiscoveryCard(88, false, "Film", date = "2020-01-01")
        val saved = torrentLibraryEntry(movie, null, TorrentVideoFile(2, "film.mkv", 90000),
            "a".repeat(40), 25000, 80000)
        data.value = TorrentPortalState(library = TorrentLibraryState(continueWatching = listOf(saved)),
            sourcesOpen = true, selectedSource = source)
        model.reopenTorrent = { error("Only Continue Watching should reopen a saved source") }
        model.open(movie, "home:trending:${movie.key}")
        scheduler.runCurrent()
        assertEquals(movie, data.value.title)
        assertNull(data.value.selectedSource)
        assertFalse(data.value.sourcesOpen)
        assertEquals(0, alternateCalls)
        assertEquals(0, torrentCalls)
        assertNull(data.value.error)
        assertEquals(saved, data.value.library.continueWatching.single())
        model.showTorrentSources()
        scheduler.runCurrent()
        assertTrue(data.value.sourcesOpen)
        assertEquals(1, torrentCalls)
        assertEquals(0, alternateCalls)
    }

    @Test fun explicitTorrentActionFromAnotherTileStillOpensItsSourcePicker() = runTest(scheduler) {
        val movie = DiscoveryCard(89, false, "Other film", date = "2020-01-01")
        data.value = TorrentPortalState(titles = listOf(movie))
        model.searchTorrents(torrentAlternateRequest(movie))
        scheduler.runCurrent()
        assertEquals(movie, data.value.title)
        assertTrue(data.value.sourcesOpen)
        assertEquals(1, torrentCalls)
        assertEquals(0, alternateCalls)
    }

    @Test fun continueMovieReopensChosenMagnetAndOnlyOffersSearchOnRequest() = runTest(scheduler) {
        val hash = "a".repeat(40)
        val saved = torrentLibraryEntry(DiscoveryCard(88, false, "Film"), null,
            TorrentVideoFile(2, "folder/film.mkv", 90000), hash, 25000, 80000)
        val app = RuntimeEnvironment.getApplication()
        val owner = requireNotNull(UserSyncStore.get(app).selectedScope.value)
        val magnet = "magnet:?xt=urn:btih:$hash&dn=original"
        TorrentLibraryStore.rememberSource(app, owner, saved.key, magnet)
        val opened = mutableListOf<String>()
        model.reopenTorrent = { opened.add(it); throw java.io.IOException("Fixture unavailable") }
        model.resumeLibrary(saved)
        model.state.first { it.loading == null }
        assertEquals(listOf(magnet), opened)
        assertEquals("Fixture unavailable", data.value.error)
        assertEquals(0, alternateCalls)
        assertEquals(0, torrentCalls)
        model.chooseAfterFailure()
        scheduler.runCurrent()
        assertEquals(0, alternateCalls)
        assertEquals(1, torrentCalls)
        assertTrue(data.value.sourcesOpen)
    }

    @Test fun continueEpisodeUsesSyncedHashAndIgnoresStaleLocalMagnet() = runTest(scheduler) {
        val hash = "b".repeat(40)
        val saved = torrentLibraryEntry(data.value.title, episode,
            TorrentVideoFile(2, "pack/ep.mkv", 90000), hash, 25000, 80000)
        val app = RuntimeEnvironment.getApplication()
        val owner = requireNotNull(UserSyncStore.get(app).selectedScope.value)
        TorrentLibraryStore.rememberSource(app, owner, saved.key, torrentMagnet("c".repeat(40), "Old"))
        model.detailSeasonsLookup = { listOf(1) }
        model.detailEpisodesLookup = { _, _ -> listOf(episode) }
        var reopened: String? = null
        model.reopenTorrent = { reopened = it }
        model.resumeLibrary(saved)
        model.state.first { it.loading == null }
        assertEquals(hash, torrentMagnetHash(reopened.orEmpty()))
        assertEquals(episode.episodeNumber, data.value.episode?.episodeNumber)
        assertEquals(0, alternateCalls)
        assertEquals(0, torrentCalls)
    }

    @Test fun alternateSearchAndCancellationNeverCreateATorrentResultsPage() = runTest(scheduler) {
        model.episode(episode)
        model.state.first { it.loading == null }
        assertEquals(1, alternateCalls)
        assertEquals(0, torrentCalls)
        assertNull(data.value.sources)
        assertFalse(data.value.sourcesOpen)
        assertEquals(listOf(episode), data.value.episodes)
        finishAlternate(AlternateAutoplayOutcome.CANCELLED)
        assertNull(data.value.sources)
        assertFalse(data.value.sourcesOpen)
        assertEquals(0, torrentCalls)
    }
    @Test fun exhaustedServersOpenTorrentSheetAndDismissReopenDoesNotRepeatLookup() = runTest(scheduler) {
        model.episode(episode)
        model.state.first { it.loading == null }
        finishAlternate(AlternateAutoplayOutcome.UNAVAILABLE)
        model.state.first { it.sources?.pending == setOf("Fixture") }
        assertEquals(1, torrentCalls)
        assertTrue(data.value.sourcesOpen)
        assertEquals(setOf("Fixture"), data.value.sources!!.pending)
        assertTrue(model.back())
        assertFalse(data.value.sourcesOpen)
        assertEquals(episode, data.value.episode)
        assertEquals("episode:1:1423", data.value.returnFocus)
        val result = TorrentSearchSnapshot(listOf(source))
        pending.complete(result); scheduler.runCurrent()
        assertFalse(data.value.sourcesOpen)
        assertEquals(result, data.value.sources)
        model.showTorrentSources()
        assertTrue(data.value.sourcesOpen)
        assertEquals(1, torrentCalls)
        assertEquals(listOf(episode), data.value.episodes)
    }
    @Test fun explicitTorrentSearchOpensOnlyItsSheetAndRefreshIsExplicit() {
        model.episode(episode, preferAlternate = false); scheduler.runCurrent()
        assertEquals(0, alternateCalls)
        assertEquals(1, torrentCalls)
        assertTrue(data.value.sourcesOpen)
        pending.complete(TorrentSearchSnapshot(listOf(source))); scheduler.runCurrent()
        model.dismissTorrentSources(); model.showTorrentSources(); scheduler.runCurrent()
        assertEquals(1, torrentCalls)
        model.torrentSources(); scheduler.runCurrent()
        assertEquals(2, torrentCalls)
    }
    @Test fun anotherEpisodeStartsWithCleanServerStateInsteadOfOldTorrentResults() = runTest(scheduler) {
        data.value = data.value.copy(episode = episode, sources = TorrentSearchSnapshot(listOf(source)), sourcesOpen = true)
        model.episode(episode.copy(episodeNumber = 1424))
        model.state.first { it.loading == null }
        assertNull(data.value.sources)
        assertFalse(data.value.sourcesOpen)
        assertEquals(1424, data.value.episode!!.episodeNumber)
        assertEquals(1, alternateCalls)
        assertEquals(0, torrentCalls)
    }

    @Test fun backingOutOfRelatedSeriesRestoresOptionsAndPartialResultsWithoutAutoplay() {
        val parent = data.value.title
        val partial = TorrentSearchSnapshot(listOf(source), pending = setOf("Still searching"))
        data.value = data.value.copy(episode = episode, sources = partial, selectedSource = source)
        model.detailSeasonsLookup = { emptyList() }
        model.openRelated(DiscoveryCard(99, true, "Related series", date = "2020-01-01"))
        scheduler.runCurrent()
        assertEquals(99, data.value.title?.id)
        assertTrue(model.back())
        scheduler.runCurrent()
        assertEquals(parent, data.value.title)
        assertEquals("series-options", data.value.returnFocus)
        assertEquals(episode, data.value.episode)
        assertEquals(partial, data.value.sources)
        assertEquals(source, data.value.selectedSource)
        assertTrue(data.value.sourceSearchStopped)
        assertFalse(data.value.sourcesOpen)
        assertEquals(0, alternateCalls)
        assertEquals(0, torrentCalls)
    }

    @Test fun backingOutOfRelatedTitleKeepsMovieSourcesAsTheMovieTarget() {
        data.value = TorrentPortalState(title = DiscoveryCard(100, false, "Movie"))
        model.detailSeasonsLookup = { emptyList() }
        model.openRelated(DiscoveryCard(101, true, "Show", date = "2020-01-01"))
        scheduler.runCurrent()
        assertTrue(model.back())
        assertEquals("movie-sources", data.value.returnFocus)
        assertEquals(100, data.value.title?.id)
    }
}
