package com.nikhil.niktv.ui

import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class PlayingSourceDownloadTest {
    @Test fun downloadUsesTheActiveQualityAndHeadersRatherThanTheFirstLink() {
        val low = AlternateStream("low", "720p", "https://fixture.invalid/low.mp4", height = 720)
        val selected = AlternateStream("chosen", "1080p · MovieBox", "https://fixture.invalid/chosen.mp4",
            headers = mapOf("Referer" to "https://fixture.invalid/"), format = "mp4", height = 1080)
        val playing = PlayingMedia(MediaItem("movie", "Movie", null, null), selected.url, CatalogType.MOVIES,
            alternateSource = AlternatePlaybackSource(AlternateSourceTarget("Movie", false), listOf(low, selected), selected.id, "portal"))
        assertEquals(selected, playingDownloadStream(playing))
        assertEquals(selected.headers, playingDownloadStream(playing)!!.headers)
        assertNull(playingDownloadStream(playing.copy(alternateSource = playing.alternateSource!!.copy(selectedId = "missing"))))
        assertNull(playingDownloadStream(playing.copy(alternateSource = playing.alternateSource!!.copy(
            streams = listOf(selected.copy(route = AlternatePlaybackRoute.VIDY_EMBEDDED))))))
    }

    @Test fun torrentOfflineEntryMatchesCanonicalMovieAndExactSeriesEpisode() {
        val media = MediaItem("provider", "Episode", null, null, externalTmdbId = 42, seasonNumber = 5, episodeNumber = 10)
        val target = AlternateSourceTarget("Friends", true, tmdbId = 42, season = 5, episode = 10)
        val playing = PlayingMedia(media, "https://fixture.invalid/movie.mp4", CatalogType.SERIES,
            alternateSource = AlternatePlaybackSource(target, emptyList(), "", "alternate:torrents"), profileKey = "alternate:torrents")
        val entry = OfflineMediaDownload(profileKey = "torrents", catalogType = CatalogType.SERIES, media = media.copy(id = "canonical"))
        assertTrue(playerOfflineEntryMatches(entry, playing))
        assertFalse(playerOfflineEntryMatches(entry.copy(media = entry.media.copy(episodeNumber = 11)), playing))
        assertFalse(playerOfflineEntryMatches(entry.copy(profileKey = "other"), playing))
    }
}
