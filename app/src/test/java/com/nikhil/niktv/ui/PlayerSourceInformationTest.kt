package com.nikhil.niktv.ui

import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class PlayerSourceInformationTest {
    private val movie = PlayingMedia(MediaItem("movie", "Movie", null, null),
        "https://private.invalid/secret-token", CatalogType.MOVIES)

    @Test fun sourceUsesTheActiveServerAfterSwitchingAndNeverTheSignedUrl() {
        val links = listOf(AlternateStream("moviebox:1", "1080p · MovieBox", "https://private.invalid/one"),
            AlternateStream("flixquest:other:2", "720p · Other server", "https://private.invalid/two"))
        val source = AlternatePlaybackSource(AlternateSourceTarget("Movie", false), links, links[0].id, "private-profile")
        assertEquals("Source · 1080p · MovieBox", playerSourceInformation(movie.copy(alternateSource = source)))
        assertEquals("Source · 720p · Other server", playerSourceInformation(movie.copy(alternateSource = source.copy(selectedId = links[1].id))))
        assertFalse(playerSourceInformation(movie).contains("private"))
    }

    @Test fun offlineExternalAndIptvHaveReadableSources() {
        assertEquals("Source · Offline download", playerSourceInformation(movie.copy(offlinePlayback = true)))
        assertEquals("Source · Opened file or link", playerSourceInformation(movie.copy(externalPlayback = true)))
        assertEquals("Source · Xtream IPTV", playerSourceInformation(movie.copy(logicalPortalId = "builtin:xtream")))
        assertEquals("Source · Stalker IPTV", playerSourceInformation(movie.copy(logicalPortalId = "builtin:stalker")))
    }
}
