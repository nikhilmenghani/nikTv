package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.ui.alternateTargetFor
import org.junit.Assert.*
import org.junit.Test

class TorrentAlternateSourcesTest {
    @Test fun episodeActionsResolveTheExactCurrentRowAndRejectAnotherSeriesOrSeason() {
        val card = DiscoveryCard(8630, true, "Series")
        val first = TmdbEpisode(1, 1, "Episode 1", null, null, null)
        val latest = first.copy(episodeNumber = 4886, name = "Latest metadata")
        val request = torrentAlternateRequest(card, latest.copy(name = "Old metadata"))
        assertEquals(latest, torrentEpisodeForRequest(card, listOf(first, latest), request))
        assertNull(torrentEpisodeForRequest(card.copy(id = 9), listOf(latest), request))
        assertNull(torrentEpisodeForRequest(card, listOf(latest.copy(seasonNumber = 2)), request))
        assertNull(torrentEpisodeForRequest(card, listOf(latest), torrentAlternateRequest(card)))
        assertNull(torrentEpisodeForRequest(card.copy(series = false), listOf(latest), request))
    }
    @Test fun alternateProgressRetainsTorrentLibraryIdentityAndLatestEpisodeWithoutSignedLinks() {
        val card = DiscoveryCard(1396, true, "Breaking Bad", date = "2008-01-20")
        val episode = TmdbEpisode(2, 9, "4 Days Out", null, "2009-05-03", null)
        val request = torrentAlternateRequest(card, episode)
        val target = alternateTargetFor(request)
        val stream = com.nikhil.niktv.data.AlternateStream("hd", "1080p", "https://private.invalid/signed?token=private", height = 1080)
        val playing = com.nikhil.niktv.model.PlayingMedia(request.item, stream.url, CatalogType.SERIES,
            series = card.media, alternateSource = com.nikhil.niktv.model.AlternatePlaybackSource(
                target = target, streams = listOf(stream), selectedId = stream.id, profileKey = "alternate:torrents"))
        val entry = requireNotNull(torrentAlternateProgressEntry(playing, card, 42000, 1800000))
        assertEquals(torrentLibraryKey(1396, true), entry.key)
        assertEquals(2, entry.season)
        assertEquals(9, entry.episode)
        assertEquals(42000L, entry.positionMillis)
        assertEquals(card.title, entry.title)
        assertFalse(entry.toString().contains("private"))
        assertNull(torrentAlternateProgressEntry(playing.copy(alternateSource = playing.alternateSource!!.copy(profileKey = "iptv")), card, 42000, 1800000))
    }

    @Test fun movieTilePreservesExactMetadataWithoutATorrentSource() {
        val card = DiscoveryCard(603, false, "The Matrix", date = "1999-03-30", adult = false)
        val request = torrentAlternateRequest(card)
        val target = alternateTargetFor(request)
        assertEquals(CatalogType.MOVIES, request.type)
        assertEquals("The Matrix", target.title)
        assertEquals(603, target.tmdbId)
        assertEquals(1999, target.year)
        assertNull(request.item.command)
        assertNull(request.series)
        assertFalse(target.series)
    }

    @Test fun seriesTileAsksForEpisodeButExactEpisodeTileRetainsItsIdentity() {
        val card = DiscoveryCard(1396, true, "Breaking Bad", date = "2008-01-20")
        val series = torrentAlternateRequest(card)
        assertEquals(CatalogType.SERIES, series.type)
        assertNull(series.episode)
        assertEquals("Breaking Bad", series.series?.title)
        val episode = TmdbEpisode(2, 9, "4 Days Out", null, "2009-05-03", null)
        val request = torrentAlternateRequest(card, episode)
        val target = alternateTargetFor(request)
        assertEquals(1396, target.tmdbId)
        assertEquals(2008, target.year)
        assertEquals("Breaking Bad", target.title)
        assertEquals(2, target.season)
        assertEquals(9, target.episode)
        assertEquals("4 Days Out", request.item.title)
        assertNull(request.item.command)
    }

    @Test fun savedManualEntryDoesNotLeakItsMagnetFileNameOrInfoHash() {
        val entry = TorrentLibraryEntry("manual:private-hash", title = "Movie", infoHash = "private-hash",
            fileName = "private/video.mp4", sizeBytes = 12345, date = "2020-01-01")
        val request = torrentAlternateRequest(entry)
        assertNull(request.item.command)
        assertEquals("Movie", alternateTargetFor(request).title)
        assertEquals(2020, request.releaseYear)
        assertFalse(request.toString().contains("private"))
        assertNull(request.item.externalTmdbId)
    }

    @Test fun torrentSearchResultUsesMetadataInsteadOfStartingTheZeroSeedTorrent() {
        val source = TorrentSource("private-hash", "Movie (2020)", "magnet:?xt=urn:btih:private-hash",
            "https://torrent.invalid/file.torrent", 1234, 0, "1080p", "Fixture")
        val request = requireNotNull(torrentAlternateRequest(source, null, null, false))
        assertFalse(source.playable)
        assertEquals("Movie (2020)", request.item.title)
        assertNull(request.item.command)
        assertFalse(request.toString().contains("magnet:"))
        assertFalse(request.toString().contains("private-hash"))
        assertEquals(2020, alternateTargetFor(request).year)
    }
}
