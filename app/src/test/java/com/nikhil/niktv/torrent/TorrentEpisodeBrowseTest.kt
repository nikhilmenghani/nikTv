package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import org.junit.Assert.*
import org.junit.Test

class TorrentEpisodeBrowseTest {
    private fun episode(number: Int, season: Int = 1, name: String = "Episode $number", overview: String? = null) =
        TmdbEpisode(season, number, name, overview, "2025-01-01", null)

    @Test fun aLongSeasonSortsNumericallyWithoutMutatingTheTmdbSequence() {
        val original = (1..4886).map { episode(it) }
        val descending = torrentVisibleEpisodes(original, "", true, TorrentEpisodeFilter.ALL, emptySet())
        assertEquals(4886, descending.first().episodeNumber)
        assertEquals(1, descending.last().episodeNumber)
        assertEquals(1, original.first().episodeNumber)
        assertEquals(original, torrentVisibleEpisodes(original, "", false, TorrentEpisodeFilter.ALL, emptySet()))
    }

    @Test fun episodeNumberTitleAndOverviewAreSearchableLocally() {
        val rows = listOf(episode(1, name = "Festival", overview = "The society celebrates"), episode(22))
        assertEquals(listOf(22), torrentVisibleEpisodes(rows, "22", false, TorrentEpisodeFilter.ALL, emptySet()).map { it.episodeNumber })
        assertEquals(listOf(1), torrentVisibleEpisodes(rows, "festival", false, TorrentEpisodeFilter.ALL, emptySet()).map { it.episodeNumber })
        assertEquals(listOf(1), torrentVisibleEpisodes(rows, "society", false, TorrentEpisodeFilter.ALL, emptySet()).map { it.episodeNumber })
    }

    @Test fun downloadedFilterUsesBothSeasonAndEpisodeAndCombinesWithSearch() {
        val rows = listOf(episode(2, 1), episode(2, 2), episode(3, 2))
        val downloaded = setOf(2 to 2, 2 to 3)
        assertEquals(listOf(2 to 2), torrentVisibleEpisodes(rows, "2", false,
            TorrentEpisodeFilter.DOWNLOADED, downloaded).map { it.seasonNumber to it.episodeNumber })
        assertTrue(torrentVisibleEpisodes(rows, "", true, TorrentEpisodeFilter.DOWNLOADED, emptySet()).isEmpty())
        assertEquals(3, torrentVisibleEpisodes(rows, "", true, TorrentEpisodeFilter.ALL, emptySet()).size)
    }
}
