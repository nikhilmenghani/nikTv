package com.nikhil.niktv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesEpisodeEntryFocusTest {
    @Test fun `synced history ahead of provider head never scans older pages on entry`() {
        fun episode(id: String, n: Int, season: Int = 49) = com.nikhil.niktv.model.MediaItem(id, "Episode $n", null, null,
            seasonNumber = season, episodeNumber = n)
        val cached = (4810..4885).map { episode("provider:$it", it) }
        assertNull(automaticEpisodeLookupNumber(episode("synced:4889", 4889), cached))
        // The same ordinal already loaded under a different source ID needs no lookup.
        assertNull(automaticEpisodeLookupNumber(episode("alternate:4876", 4876), cached))
        // Older missing history can still be found on later pages.
        assertEquals(4805, automaticEpisodeLookupNumber(episode("synced:4805", 4805), cached))
        assertNull(automaticEpisodeLookupNumber(episode("other-season", 4805, 48), cached))
        assertNull(automaticEpisodeLookupNumber(episode("empty", 4805), emptyList()))
    }
    @Test fun `next episode updates return focus while same item retries preserve their originating tile`() {
        assertEquals("episode-2", latestPlaybackReturnFocusId("episode-1", "episode-1", "episode-2"))
        assertEquals("episode-3", latestPlaybackReturnFocusId("episode-2", "episode-2", "episode-3"))
        assertEquals("tmdb-origin", latestPlaybackReturnFocusId("tmdb-origin", "movie", "movie"))
        assertEquals("tmdb-origin", latestPlaybackReturnFocusId(null, null, "movie", "tmdb-origin"))
    }
    @Test fun `alternate return maps only unique exact provider episode coordinates`() {
        fun episode(id: String, season: Int, number: Int) = com.nikhil.niktv.model.MediaItem(id, "Episode", null, null,
            seasonNumber = season, episodeNumber = number)
        val played = episode("alternate-3", 2, 3)
        val rows = listOf(episode("provider-1", 1, 3), episode("provider-2", 2, 3))
        assertEquals("provider-2", providerEpisodeReturnFocusId("alternate-3", played, rows))
        assertEquals("provider-1", providerEpisodeReturnFocusId("provider-1", played, rows))
        assertEquals("unrelated", providerEpisodeReturnFocusId("unrelated", played, rows))
        assertEquals("alternate-3", providerEpisodeReturnFocusId("alternate-3", played, rows + episode("duplicate", 2, 3)))
    }

    private val episodes = listOf("latest", "previous", "earliest")

    @Test fun `alternate return id never hides loaded episodes or leaves failed load in skeleton`() {
        val target = seriesEpisodeEntryFocusTarget(episodes, false, "series:alternate:1:435", false)
        assertEquals(false, seriesEpisodePanelLoading(false, episodes, target))
        val empty = seriesEpisodeEntryFocusTarget(emptyList(), false, "series:alternate:1:435", false)
        assertEquals(false, seriesEpisodePanelLoading(false, emptyList(), empty))
        assertEquals(true, seriesEpisodePanelLoading(true, emptyList(), SeriesEpisodeEntryFocus.Loading))
    }

    @Test fun `fresh entry waits inside episode screen then chooses topmost episode`() {
        assertEquals(SeriesEpisodeEntryFocus.Loading,
            seriesEpisodeEntryFocusTarget(emptyList(), true, null, true))
        assertEquals(SeriesEpisodeEntryFocus.Episode(0, "latest"),
            seriesEpisodeEntryFocusTarget(episodes, false, null, true))
    }

    @Test fun `playback return restores selected episode rather than first row`() {
        assertEquals(SeriesEpisodeEntryFocus.Episode(1, "previous"),
            seriesEpisodeEntryFocusTarget(episodes, false, "previous", false))
    }

    @Test fun `returning episode is not replaced by first while provider is loading`() {
        assertEquals(SeriesEpisodeEntryFocus.Loading,
            seriesEpisodeEntryFocusTarget(listOf("latest"), true, "previous", false))
        assertEquals(SeriesEpisodeEntryFocus.Episode(1, "previous"),
            seriesEpisodeEntryFocusTarget(episodes, false, "previous", false))
    }

    @Test fun `removed returning episode falls back to topmost only after loading finishes`() {
        assertEquals(SeriesEpisodeEntryFocus.Episode(0, "latest"),
            seriesEpisodeEntryFocusTarget(episodes, false, "removed", false))
    }

    @Test fun `empty or failed load retains accessible back target`() {
        assertEquals(SeriesEpisodeEntryFocus.Back,
            seriesEpisodeEntryFocusTarget(emptyList(), false, null, true))
        assertEquals(SeriesEpisodeEntryFocus.Back,
            seriesEpisodeEntryFocusTarget(emptyList(), false, "missing", false))
    }

    @Test fun `background refresh and sorting do not move an established episode selection`() {
        assertNull(seriesEpisodeEntryFocusTarget(episodes.reversed(), false, null, false))
        assertNull(seriesEpisodeEntryFocusTarget(emptyList(), true, null, false))
    }
}
