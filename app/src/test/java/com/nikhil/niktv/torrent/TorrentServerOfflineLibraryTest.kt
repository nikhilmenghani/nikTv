package com.nikhil.niktv.torrent

import android.app.Application
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DiscoveryCard
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TorrentServerOfflineLibraryTest {
    @Test fun twoVersionsPersistAndRemovalKeepsTheOtherRequest() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val owner = UserScope("fixture-multi-account", "fixture-owner")
        val card = DiscoveryCard(73, false, "Fixture movie")
        suspend fun register(id: String, size: Long): com.nikhil.niktv.model.OfflineMediaDownload {
            val hash = id.repeat(40)
            val handle = OfflineDownloadHandle("torrent-download:$id", -1L, "MKV")
            return TorrentOfflineLibrary.register(context, owner, handle, card, null,
                TorrentVideoFile(0, "movie.mkv", size), hash, torrentVariant = torrentFileVariant(hash, "", 0))
        }
        val first = register("a", 1400000000L)
        val second = register("b", 4460000000L)
        val store = ProfileStore(context)
        val saved = store.scoped(owner).offlineDownloads
        assertEquals(setOf(first.key, second.key), saved.first().map { it.key }.toSet())
        store.removeOfflineDownloads(listOf(second), owner)
        assertEquals(first, saved.first().single())
    }

    @Test fun serverDownloadLeavesLegacyTorrentInPlace() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val owner = UserScope("legacy-fixture", "owner")
        val card = DiscoveryCard(26, false, "Movie")
        val old = TorrentOfflineLibrary.register(context, owner, OfflineDownloadHandle("torrent-download:legacy"),
            card, null, TorrentVideoFile(0, "old.mkv", 4000L), "c".repeat(40))
        val server = TorrentOfflineLibrary.register(context, owner, OfflineDownloadHandle("direct:fixture"),
            card, null, TorrentVideoFile(-1, "movie.mp4", 0L), null)
        assertNotEquals(server.key, old.key)
        val records = ProfileStore(context).scoped(owner).offlineDownloads.first()
        assertEquals(setOf(old, server), records.toSet())
    }

    @Test fun serverFilesKeepPlatformDownloadIdAndShareOfflineFirstIdentityWithTorrents() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val owner = UserScope("fixture-server-account", "fixture-owner")
        val card = DiscoveryCard(12, true, "Fixture series")
        val episode = TmdbEpisode(2, 3, "Third episode", null, "2000-01-01", null)
        val handle = OfflineDownloadHandle("niktv:fixture-system-download", 123L, "MP4")
        val entry = TorrentOfflineLibrary.register(context, owner, handle, card, episode,
            TorrentVideoFile(-1, "Fixture series S2E3.mp4", 0L), null)
        assertEquals(123L, entry.downloadId)
        assertEquals(handle.requestId, entry.requestId)
        assertTrue(torrentOfflineMatches(entry, card, episode))
        assertFalse(torrentOfflineMatches(entry, card, episode.copy(episodeNumber = 4)))
        val saved = TorrentOfflineLibrary.metadata(context, owner, entry)!!
        assertEquals(12, saved.tmdbId)
        assertEquals(2, saved.season)
        assertEquals(3, saved.episode)
        assertNull(saved.infoHash)
        assertTrue(entry.sourceUrl.isBlank())
        assertNull(TorrentOfflineLibrary.metadata(context, owner.copy(profileId = "another-owner"), entry))
    }
}
