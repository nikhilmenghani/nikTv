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

    private fun source(label: String) = TorrentSource("", label, "", null, 0, 5, null, "fixture",
        detailUrl = "https://fixture.invalid/$label")

    @Test fun skipsUnavailableAndWrongSeasonCandidatesAndKeepsTheExactEpisode() = runBlocking {
        val candidates = listOf(source("unavailable"), source("wrong-season"), source("matching"))
        val resolved = candidates.last().copy(infoHash = "a".repeat(40))
        val previousSeason = TorrentVideoFile(0, "Show.S01E03.mkv", 90_000)
        val otherEpisode = TorrentVideoFile(1, "Show.S02E04.mkv", 60_000)
        val requested = TorrentVideoFile(2, "Show.S02E03.mkv", 9_000)
        val attempts = mutableListOf<TorrentSource>()
        val choice = selectTorrentSeriesSource(candidates, episode(2, 3)) { candidate ->
            attempts += candidate
            when (candidate) {
                candidates[0] -> throw IOException("No metadata")
                candidates[1] -> TorrentSeriesSourceMetadata(candidate, listOf(previousSeason), null)
                else -> TorrentSeriesSourceMetadata(resolved, listOf(previousSeason, otherEpisode, requested), resolved.infoHash)
            }
        }
        assertEquals(candidates, attempts)
        assertEquals(TorrentSeriesSelection(resolved, requested, resolved.infoHash), choice)
    }

    @Test fun cancellationDuringCandidatePreparationDoesNotOpenAnotherTorrent() = runBlocking {
        val attempts = mutableListOf<TorrentSource>()
        val first = source("first")
        val outcome = runCatching {
            selectTorrentSeriesSource(listOf(first, source("second")), episode(1, 1)) {
                attempts += it
                throw kotlinx.coroutines.CancellationException("Stopped")
            }
        }
        assertTrue(outcome.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals(listOf(first), attempts)
    }
}
