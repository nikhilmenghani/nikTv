package com.nikhil.niktv.ui

import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class AlternatePlayerSwitchPolicyTest {
    private val stream = AlternateStream("moviebox:fixture", "MovieBox", "https://media.example.test/movie.mp4", format = "mp4")
    @Test fun nativeHeaderBridgeIsOnlyNeededForSupportedStreamsWithExtraHeaders() {
        assertFalse(alternateStreamNeedsHeaderBridge(stream))
        assertFalse(alternateStreamNeedsHeaderBridge(stream.copy(headers = mapOf("Referer" to "https://source.example.test/"))))
        assertTrue(alternateStreamNeedsHeaderBridge(stream.copy(headers = mapOf("Cookie" to "fixture=value"))))
        assertTrue(alternateStreamNeedsHeaderBridge(stream.copy(format = "hls", headers = mapOf("Origin" to "https://source.example.test"))))
        assertFalse(alternateStreamNeedsHeaderBridge(stream.copy(format = "dash", headers = mapOf("Cookie" to "fixture=value"))))
        assertFalse(alternateStreamNeedsHeaderBridge(stream.copy(vlcCompatible = false, headers = mapOf("Origin" to "https://source.example.test"))))
    }
    @Test fun guardedStreamsExplainTheUnavailablePlayerAndMpvRemainsAvailable() {
        val source = AlternatePlaybackSource(AlternateSourceTarget("Movie", false), listOf(stream.copy(vlcCompatible = false)), stream.id, "alternate:torrents")
        val playing = PlayingMedia(MediaItem("movie", "Movie", null, null), stream.url, CatalogType.MOVIES, alternateSource = source)
        assertTrue(playerEngineUnavailableReasons(playing).containsKey(PlaybackEngine.VLC))
        assertFalse(playerEngineUnavailableReasons(playing).containsKey(PlaybackEngine.MPV))
        assertTrue(playerEngineUnavailableReasons(playing.copy(alternateSource = source.copy(streams = listOf(stream)))).isEmpty())
    }
    @Test fun dpadSkipsUnavailableChoicesWithoutGettingTrappedInTheGrid() {
        val enabled = setOf(0, 1, 2, 4)
        assertEquals(4, playerPickerNeighbor(0, 3, 0, 1, enabled))
        assertEquals(1, playerPickerNeighbor(4, 3, 0, -1, enabled))
        assertNull(playerPickerNeighbor(4, 3, -1, 0, enabled))
        assertNull(playerPickerNeighbor(4, 3, 0, 1, enabled))
        assertEquals(2, playerPickerNeighbor(1, 3, 1, 0, enabled))
    }
}
