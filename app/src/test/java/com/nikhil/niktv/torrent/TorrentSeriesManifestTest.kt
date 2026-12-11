package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class TorrentSeriesManifestTest {
    private fun episode(season: Int, number: Int) = TmdbEpisode(season, number, "Episode $number", null, "2000-01-01", null)

    @Test fun loadsEverySeasonOnceAndQueuesAscendingRegardlessOfUiSort() = runBlocking {
        val calls = mutableListOf<Int>()
        val manifest = torrentSeriesManifest(listOf(3, 1, 2, 1, 0)) { season ->
            calls += season
            listOf(episode(season, 3), episode(season, 1), episode(season, 1), episode(99, 2), episode(season, 0))
        }
        assertEquals(listOf(1, 2, 3), calls)
        assertEquals(listOf(1 to 1, 1 to 3, 2 to 1, 2 to 3, 3 to 1, 3 to 3),
            manifest.values.flatten().map { it.seasonNumber to it.episodeNumber })
    }

    @Test fun failureDoesNotReturnAnIncompleteManifestOrContinueCallingOtherSeasons() = runBlocking {
        val calls = mutableListOf<Int>()
        val result = runCatching { torrentSeriesManifest(listOf(1, 2, 3)) {
            calls += it
            if (it == 2) throw IOException("Fixture unavailable")
            listOf(episode(it, 1))
        } }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(listOf(1, 2), calls)
    }

    @Test fun emptyFutureSeasonsDoNotHideEarlierAvailableEpisodes() = runBlocking {
        val manifest = torrentSeriesManifest(listOf(1, 2)) { if (it == 1) listOf(episode(1, 1)) else emptyList() }
        assertEquals(1, manifest.values.flatten().size)
        assertEquals(listOf(1, 2), manifest.keys.toList())
        assertTrue(runCatching { torrentSeriesManifest(listOf(1)) { emptyList() } }.isFailure)
    }
}
