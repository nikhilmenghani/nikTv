package com.nikhil.niktv.torrent

import android.app.Application
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.GenreMarket
import com.nikhil.niktv.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TorrentDiscoveryPreferencesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val users get() = UserSyncStore.get(context)
    private fun owner(account: String = "711", type: UserProfileType = UserProfileType.GENERAL) =
        UserScope(account, UserSyncStore.defaultProfileId(account, type))
    @Before fun reset() = runBlocking {
        withContext(Dispatchers.IO) { users.db.clearAllTables() }
        users.disconnect(); users.selectAccount("711"); users.initializeDefaults("711"); users.selectProfile(owner().profileId)
        UserProfilePreferences.warm(context, owner())
    }

    @Test fun defaultsMatchEachTorrentSurfaceWithoutWritingIptvSettings() {
        assertEquals(HOME_SECTIONS, TorrentDiscoveryPreferences.defaults(DashboardSurface.HOME).sections)
        assertTrue(TorrentDiscoveryPreferences.defaults(DashboardSurface.MOVIES).sections.all { !it.series })
        assertTrue(TorrentDiscoveryPreferences.defaults(DashboardSurface.SERIES).sections.all { it.series })
        assertEquals(TorrentDiscoveryPreferences.defaults(DashboardSurface.HOME), TorrentDiscoveryPreferences.read(context, null, DashboardSurface.HOME))
        assertTrue(UserProfilePreferences.get(context, "home2_presentation", owner = owner()).all.isEmpty())
    }

    @Test fun emptySelectionAndVisibilitySwitchesAreIndependentPerSurfaceAndViewer() = runBlocking {
        val hidden = TorrentDiscoveryConfiguration(emptyList(), genres = false, providers = false)
        TorrentDiscoveryPreferences.save(context, owner(), DashboardSurface.MOVIES, hidden)
        assertEquals(hidden, TorrentDiscoveryPreferences.observe(context, owner(), DashboardSurface.MOVIES).first())
        assertEquals(HOME_SECTIONS, TorrentDiscoveryPreferences.read(context, owner(), DashboardSurface.HOME).sections)
        assertTrue(TorrentDiscoveryPreferences.read(context, owner(type = UserProfileType.KIDS), DashboardSurface.MOVIES).genres)
        users.selectAccount("712"); users.initializeDefaults("712"); UserProfilePreferences.warm(context, owner("712"))
        assertFalse(TorrentDiscoveryPreferences.read(context, owner("712"), DashboardSurface.MOVIES).sections.isEmpty())
    }

    @Test fun allSupportedCategoriesArePortableButWrongMediaTypesCannotLeakToMovies() = runBlocking {
        val chosen = TorrentDiscoveryConfiguration(listOf(TmdbHomeSection.ACTION, TmdbHomeSection.ACTION_SERIES,
            TmdbHomeSection.BOLLYWOOD_COMEDY, TmdbHomeSection.ACTION), genres = true, providers = false)
        TorrentDiscoveryPreferences.save(context, owner(), DashboardSurface.MOVIES, chosen)
        assertEquals(listOf(TmdbHomeSection.ACTION, TmdbHomeSection.BOLLYWOOD_COMEDY),
            TorrentDiscoveryPreferences.read(context, owner(), DashboardSurface.MOVIES).sections)
        val records = users.snapshot("711").filter { "torrent_discovery_v1|" in it.recordId }
        assertEquals(4, records.size)
        assertTrue(records.all { it.profileId == owner().profileId })
        assertFalse(records.any { "password" in it.payload || "portalUrl" in it.payload })
    }

    @Test fun genreMarketRowsAreIndependentlyPortablePerSurfaceAndProfile() = runBlocking {
        assertEquals(GenreMarket.entries.toSet(), TorrentDiscoveryPreferences.defaults(DashboardSurface.HOME).genreMarkets)
        val chosen = TorrentDiscoveryPreferences.defaults(DashboardSurface.MOVIES)
            .copy(genreMarkets = setOf(GenreMarket.BOLLYWOOD))
        TorrentDiscoveryPreferences.save(context, owner(), DashboardSurface.MOVIES, chosen)
        assertEquals(setOf(GenreMarket.BOLLYWOOD), TorrentDiscoveryPreferences.observe(context, owner(), DashboardSurface.MOVIES).first().genreMarkets)
        assertEquals(GenreMarket.entries.toSet(), TorrentDiscoveryPreferences.read(context, owner(), DashboardSurface.HOME).genreMarkets)
        assertEquals(GenreMarket.entries.toSet(), TorrentDiscoveryPreferences.read(context, owner(type = UserProfileType.KIDS), DashboardSurface.MOVIES).genreMarkets)
        val wire = users.snapshot("711").single { "torrent_discovery_v1|MOVIES:markets" in it.recordId }
        assertTrue("The explicit market selection is included in portable profile data", "BOLLYWOOD" in wire.payload)
        TorrentDiscoveryPreferences.save(context, owner(), DashboardSurface.MOVIES, chosen.copy(genreMarkets = emptySet()))
        assertTrue(TorrentDiscoveryPreferences.read(context, owner(), DashboardSurface.MOVIES).genreMarkets.isEmpty())
    }

    @Test fun atomicOfflineRegistrationPreservesOtherPortalsAndRejectsStaleWorkerUpdates() = runBlocking {
        val store = ProfileStore(context).scoped(owner())
        val iptv = OfflineMediaDownload(requestId = "iptv-request", profileKey = "iptv-private-profile", catalogType = CatalogType.MOVIES,
            media = MediaItem("movie-1", "IPTV movie", null, null))
        val torrent = iptv.copy(requestId = "torrent-request", profileKey = "torrents")
        store.saveOfflineDownloads(listOf(iptv))
        assertTrue(store.upsertOfflineDownload(torrent))
        assertEquals(2, store.offlineDownloads.first().size)
        val newer = torrent.copy(requestId = "new-request")
        assertTrue(store.upsertOfflineDownload(newer))
        assertFalse(store.upsertOfflineDownload(torrent.copy(downloadId = 33), expectedRequestId = torrent.requestId))
        assertFalse(store.removeOfflineDownload(torrent.key, requestId = torrent.requestId))
        assertEquals(newer.requestId, store.offlineDownloads.first().single { it.profileKey == "torrents" }.requestId)
        assertTrue(store.removeOfflineDownload(newer.key, requestId = newer.requestId))
        assertEquals(listOf(iptv), store.offlineDownloads.first())
        assertFalse(users.snapshot("711").any { "iptv-private-profile" in it.payload || "torrent-request" in it.payload })
    }

    @Test fun clearingAnEarlierSelectionPreservesNewEpisodesAndReplacedSystemDownloadHandles() = runBlocking {
        val store = ProfileStore(context).scoped(owner())
        val first = OfflineMediaDownload(downloadId = 5, requestId = "stable-media-key", profileKey = "portal",
            catalogType = CatalogType.SERIES, media = MediaItem("1", "First", null, null))
        val second = first.copy(media = first.media.copy(id = "2"), requestId = "second", downloadId = 6)
        val selected = listOf(first, second)
        store.saveOfflineDownloads(selected)
        val replaced = first.copy(downloadId = 7)
        val third = first.copy(media = first.media.copy(id = "3"), requestId = "third", downloadId = 8)
        store.upsertOfflineDownload(replaced)
        store.upsertOfflineDownload(third)
        assertFalse(store.upsertOfflineDownload(first, expectedRequestId = first.requestId, expectedDownloadId = 5))
        assertEquals(listOf(second), store.removeOfflineDownloads(selected, owner()))
        assertEquals(listOf(third, replaced), store.offlineDownloads.first())
    }

    @Test fun seriesEpisodeRegistrationCannotReplaceAnIndependentDownloadThatWonTheRace() = runBlocking {
        val store = ProfileStore(context).scoped(owner())
        val external = OfflineMediaDownload(downloadId = 5, requestId = "independent", profileKey = "portal",
            catalogType = CatalogType.SERIES, media = MediaItem("episode", "Episode", null, null))
        val parent = external.copy(downloadId = -1, requestId = "series-file:parent:episode")
        store.saveOfflineDownloads(listOf(external))
        assertFalse(store.registerSeriesEpisode(parent, owner()))
        assertEquals(listOf(external), store.offlineDownloads.first())
        assertTrue(store.removeOfflineDownload(external.key, external.requestId, owner()))
        assertTrue(store.registerSeriesEpisode(parent, owner()))
        val resumed = parent.copy(fileType = "MP4")
        assertTrue(store.registerSeriesEpisode(resumed, owner()))
        assertEquals(listOf(resumed), store.offlineDownloads.first())
    }

    @Test fun libraryClearAndRedownloadPreserveReferencesAcrossProfilesAndAccounts() = runBlocking {
        val mine = owner()
        val other = owner("712")
        users.initializeDefaults(other.accountId)
        val store = ProfileStore(context)
        val system = OfflineMediaDownload(downloadId = 8, requestId = "old-request", profileKey = "portal",
            catalogType = CatalogType.MOVIES, media = MediaItem("1", "First", null, null))
        val cached = system.copy(downloadId = -1, requestId = "cache-entry", media = system.media.copy(id = "2"))
        val mineOnly = cached.copy(requestId = "another-cache", media = system.media.copy(id = "3"))
        val remainingAlias = mineOnly.copy(media = system.media.copy(id = "4"))
        val replaced = system.copy(downloadId = 18)
        val sharedSystem = system.copy(requestId = "different-request")
        store.scoped(mine).saveOfflineDownloads(listOf(replaced, cached, mineOnly, remainingAlias))
        store.scoped(other).saveOfflineDownloads(listOf(sharedSystem, cached))
        val deleted = mutableListOf<OfflineMediaDownload>()
        store.deleteReplacedOfflineFile(system, mine) { deleted += it }
        assertTrue(deleted.isEmpty())
        assertEquals(listOf(cached, mineOnly), store.deleteOfflineFiles(listOf(system, cached, mineOnly), mine) { deleted += it })
        assertTrue(deleted.isEmpty())
        assertEquals(listOf(replaced, remainingAlias), store.scoped(mine).offlineDownloads.first())
        assertEquals(listOf(sharedSystem, cached), store.scoped(other).offlineDownloads.first())
        store.deleteOfflineFiles(listOf(sharedSystem, cached), other) { deleted += it }
        assertEquals(listOf(sharedSystem, cached), deleted)
        store.deleteOfflineFiles(listOf(remainingAlias), mine) { deleted += it }
        assertEquals(remainingAlias, deleted.last())
    }

    @Test fun failedPhysicalRemovalRetainsItsRowAndCommitsEarlierSuccessfulRemovals() = runBlocking {
        val store = ProfileStore(context)
        val first = OfflineMediaDownload(downloadId = 51, requestId = "first", profileKey = "portal",
            catalogType = CatalogType.MOVIES, media = MediaItem("a", "First", null, null))
        val second = first.copy(downloadId = 52, requestId = "second", media = first.media.copy(id = "b"))
        store.scoped(owner()).saveOfflineDownloads(listOf(first, second))
        val failure = runCatching {
            store.deleteOfflineFiles(listOf(first, second), owner()) { if (it == second) error("Storage unavailable") }
        }.exceptionOrNull()
        assertEquals("Storage unavailable", failure?.message)
        assertEquals(listOf(second), store.scoped(owner()).offlineDownloads.first())
    }

    @Test fun sharedLibraryWaitsForTorrentRemovalAndRetainsUnverifiedTransfers() = runBlocking {
        val id = java.util.UUID.randomUUID().toString()
        val request = TorrentOfflineDownloads.PREFIX + id
        val entry = OfflineMediaDownload(requestId = request, profileKey = TORRENT_OFFLINE_PROFILE,
            catalogType = CatalogType.MOVIES, media = MediaItem("torrent-file", "Fixture", null, null))
        val store = ProfileStore(context)
        store.scoped(owner()).saveOfflineDownloads(listOf(entry))
        val journal = java.io.File(context.filesDir, "torrent_download_jobs/$id.json").apply {
            parentFile!!.mkdirs()
            writeText("{")
        }
        try {
            assertTrue(runCatching { store.deleteOfflineFiles(listOf(entry), owner()) }.isFailure)
            assertEquals(listOf(entry), store.scoped(owner()).offlineDownloads.first())
            assertTrue(journal.delete())
            // Once the corrupt fixture is gone there are no owned payloads. A
            // retry can remove this stale library reference without scheduling work.
            assertEquals(listOf(entry), store.deleteOfflineFiles(listOf(entry), owner()))
            assertTrue(store.scoped(owner()).offlineDownloads.first().isEmpty())
        } finally { journal.delete() }
    }
}
