package com.nikhil.niktv.ui

import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.MediaItem
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class MediaDownloadBadgesTest {
    @Test fun cancelledOrRemovedOfflineJobsRemoveTheirBadges() = runBlocking {
        val owner = UserScope("fixture-offline", "one")
        val item = MediaItem("offline:1", "Movie", null, null)
        val entry = com.nikhil.niktv.model.OfflineMediaDownload(profileKey="fixture",catalogType=com.nikhil.niktv.model.CatalogType.MOVIES,
            media=item,sourceUrl="https://fixture.invalid/download")
        val info = com.nikhil.niktv.data.OfflineDownloadInfo(com.nikhil.niktv.data.OfflineDownloadStatus.DOWNLOADING,
            bytesDownloaded=50,totalBytes=100)
        MediaDownloadBadges.publishOffline(owner,listOf(entry),mapOf(entry.key to info))
        assertEquals("Downloading · 50%", MediaDownloadBadges.observe(owner,item).first()!!.label)
        MediaDownloadBadges.publishOffline(owner,emptyList(),emptyMap())
        assertNull(MediaDownloadBadges.observe(owner,item).first())
    }
    @Test fun percentageIsActualFileProgressAndUnknownTotalsAreNotInvented() {
        assertEquals("Downloading · 25%", mediaDownloadBadgeState(25,100).label)
        assertEquals("Preparing download", mediaDownloadBadgeState(10,0).label)
        assertEquals(0, mediaDownloadBadgeState(-10,100).percent)
        assertEquals("Downloaded", mediaDownloadBadgeState(101,100).label)
        assertEquals(50, mediaDownloadBadgeState(Long.MAX_VALUE/2,Long.MAX_VALUE).percent)
        assertEquals("Ready to play · 8%", mediaDownloadBadgeState(8,100,ready=true).label)
        assertEquals("Paused · 8%", mediaDownloadBadgeState(8,100,paused=true).label)
    }
    @Test fun activeAndNewestEpisodesRetainBadgesInLargeOfflineLibraries() = runBlocking {
        val owner = UserScope("large-library", "one")
        val entries = (300 downTo 1).map { n -> com.nikhil.niktv.model.OfflineMediaDownload(profileKey = "p",
            catalogType = com.nikhil.niktv.model.CatalogType.SERIES, media = MediaItem("$n", "Episode $n", null, null)) }
        val infos = entries.associate { it.key to com.nikhil.niktv.data.OfflineDownloadInfo(
            if (it == entries.last()) com.nikhil.niktv.data.OfflineDownloadStatus.DOWNLOADING
            else com.nikhil.niktv.data.OfflineDownloadStatus.COMPLETE, bytesDownloaded = 10, totalBytes = 100) }
        MediaDownloadBadges.publishOffline(owner, entries, infos)
        assertEquals("Downloaded", MediaDownloadBadges.observe(owner, entries.first().media).first()?.label)
        assertEquals("Downloading · 10%", MediaDownloadBadges.observe(owner, entries.last().media).first()?.label)
    }
    @Test fun sameEpisodeSharesProgressAcrossPortalsButNeverAcrossProfilesOrOtherEpisodes() = runBlocking {
        val owner = UserScope("fixture-download", "one")
        val item = MediaItem("torrent:episode:4", "Episode", null, null, externalTmdbId=42,seasonNumber=2,episodeNumber=4)
        val status = mediaDownloadBadgeState(33,100)
        MediaDownloadBadges.publish(owner,item,status,source="fixture-hash")
        assertEquals(status, MediaDownloadBadges.observe(owner,item.copy(id="iptv:4")).first())
        assertEquals(status, MediaDownloadBadges.observe(owner,null,source="fixture-hash").first())
        assertNull(MediaDownloadBadges.observe(owner.copy(profileId="two"),item).first())
        assertNull(MediaDownloadBadges.observe(owner,item.copy(episodeNumber=5)).first())
        MediaDownloadBadges.cached(owner,item,source="fixture-hash")
        assertEquals("Cached · 33%",MediaDownloadBadges.observe(owner,item).first()!!.label)
    }
}
