package com.nikhil.niktv.torrent

import android.app.Application
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DiscoveryCard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TorrentServerOfflineLibraryTest {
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
