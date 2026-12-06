package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class, manifest = Config.NONE)
class TorrentEpisodeMetadataCacheTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun episode(number: Int, name: String = "Episode $number", still: String? = null) =
        TmdbEpisode(1, number, name, "Description $number", "2000-01-01", still)

    @Test fun largeSeasonUsesOneBulkRequestAndSurvivesRecreationWithFullMetadata() = runBlocking {
        val directory = temporary.newFolder()
        val rows = (1..4886).map { episode(it) }
        var requests = 0
        val first = TorrentEpisodeMetadataCache(directory) { 1000L }
        assertEquals(rows, first.season(13926, 1) { requests++; rows })
        val reopened = TorrentEpisodeMetadataCache(directory) { 2000L }
        assertEquals(rows, reopened.season(13926, 1) { error("A fresh cached season must not request TMDB") })
        assertEquals(1, requests)
        assertEquals("Description 4886", reopened.season(13926, 1) { error("cached") }.last().overview)
    }

    @Test fun fallbackIsPerEpisodeKeepsOrderAndNeverOverwritesGoodFieldsWithSparseResponse() = runBlocking {
        val cache = TorrentEpisodeMetadataCache(temporary.newFolder()) { 1000L }
        val rows = listOf(episode(1, "Original title", "original.jpg"), episode(2), episode(3))
        cache.season(10, 1) { rows }
        val enriched = cache.episode(10, rows[1]) { rows[1].copy(name = "Second episode", stillUrl = "second.jpg") }
        assertEquals("Second episode", enriched?.name)
        assertEquals("second.jpg", enriched?.stillUrl)
        cache.episode(10, rows[0], force = true) { episode(1).copy(overview = null, airDate = null) }
        val saved = cache.season(10, 1) { error("cached") }
        assertEquals(listOf(1, 2, 3), saved.map { it.episodeNumber })
        assertEquals(rows[0], saved[0])
        assertEquals(enriched, saved[1])
        assertEquals(rows[2], saved[2])
    }

    @Test fun missingMetadataIsCachedAndManualRefreshBypassesTheMiss() = runBlocking {
        val directory = temporary.newFolder()
        val row = episode(4886)
        val cache = TorrentEpisodeMetadataCache(directory) { 1000L }
        cache.season(10, 1) { listOf(row) }
        var requests = 0
        cache.episode(10, row) { requests++; row }
        assertFalse(cache.canProbe(10, row))
        val reopened = TorrentEpisodeMetadataCache(directory) { 2000L }
        assertFalse("A persisted miss must survive recreation", reopened.canProbe(10, row))
        reopened.episode(10, row) { error("A known miss must not be retried on every opening") }
        val refreshed = reopened.episode(10, row, force = true) { requests++; row.copy(stillUrl = "new.jpg") }
        assertEquals(2, requests)
        assertEquals("new.jpg", refreshed?.stillUrl)
        assertEquals("new.jpg", TorrentEpisodeMetadataCache(directory) { 3000L }
            .season(10, 1) { error("cached") }.single().stillUrl)
    }

    @Test fun failedEpisodeDoesNotBlockOthersAndHasShortRetryBackoff() = runBlocking {
        var now = 1000L
        val cache = TorrentEpisodeMetadataCache(temporary.newFolder()) { now }
        val rows = listOf(episode(1), episode(2))
        cache.season(10, 1) { rows }
        assertEquals(rows[0], cache.episode(10, rows[0]) { error("Temporary failure") })
        assertFalse(cache.canProbe(10, rows[0]))
        assertEquals("image.jpg", cache.episode(10, rows[1]) { rows[1].copy(stillUrl = "image.jpg") }?.stillUrl)
        now += 10 * 60_000L
        assertTrue(cache.canProbe(10, rows[0]))
        assertFalse(cache.canProbe(10, rows[1]))
    }

    @Test fun overlappingSeasonRequestsShareOneFetchAndStaleCacheWorksWhenOffline() = runBlocking {
        var now = 1000L
        val cache = TorrentEpisodeMetadataCache(temporary.newFolder()) { now }
        var requests = 0
        val results = (1..3).map { async { cache.season(10, 1) { requests++; delay(10); listOf(episode(1)) } } }.awaitAll()
        assertTrue(results.all { it == results[0] })
        assertEquals(1, requests)
        now += 7 * 60 * 60_000L
        assertEquals(results[0], cache.season(10, 1) { error("Offline") })
    }

    @Test fun wrongEpisodeFallbackIsIgnoredAndSeasonKeysCannotCollide() = runBlocking {
        val cache = TorrentEpisodeMetadataCache(temporary.newFolder()) { 1000L }
        val row = episode(1)
        cache.season(10, 1) { listOf(row) }
        assertEquals(row, cache.episode(10, row) { episode(2, "Wrong episode", "wrong.jpg") })
        assertTrue(cache.canProbe(11, row))
        assertTrue(cache.canProbe(10, row.copy(seasonNumber = 2)))
        assertFalse(torrentEpisodeNeedsMetadata(episode(1, "Named episode", "image.jpg")))
        assertTrue(torrentEpisodeNeedsMetadata(row))
    }
}
