package com.nikhil.niktv.data

import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class EpisodeDownloadSelectionTest {
    private fun rows() = (1..3).flatMap { s -> (1..30).map { n -> MediaItem("$s:$n", "Episode $n", null, null, seasonNumber = s, episodeNumber = n) } }
    @Test fun rangesAndSinglesAreCanonicalAndSeasonScoped() {
        val selection = parseEpisodeDownloadSelection(2, " 23-27, 29,30,25 ")
        assertEquals(listOf(23,24,25,26,27,29,30), selection.numbers)
        assertEquals(selection.numbers, selection.select(rows()).map { it.episodeNumber })
        assertTrue(selection.select(rows()).all { it.seasonNumber == 2 })
        assertEquals(selection, Json.decodeFromString<EpisodeDownloadSelection>(Json.encodeToString(selection)))
    }
    @Test fun remainingIncludesCurrentEpisodeAndNoOtherSeason() {
        assertEquals((23..30).toList(), EpisodeDownloadSelection(2, fromEpisode = 23).select(rows()).map { it.episodeNumber })
    }
    @Test fun missingEpisodesFailInsteadOfDownloadingUnexpectedEpisodes() {
        assertTrue(runCatching { parseEpisodeDownloadSelection(2,"29-31").select(rows()) }.isFailure)
    }
    @Test fun malformedAndExcessiveRangesAreRejected() {
        listOf("", "0", "30-23", "23,,24", "1-9999999999999999", "1-10001", "-1", "2.5", "1-2-3").forEach {
            assertTrue(it, runCatching { parseEpisodeDownloadSelection(2,it) }.isFailure)
        }
    }
}
