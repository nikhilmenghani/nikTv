package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.OfflineDownloadInfo
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.OfflineMediaDownload
import org.junit.Assert.*
import org.junit.Test

class TorrentTransferListTest {
    @Test fun filtersIncludeQueuedAndKeepFailuresAccessible() {
        val states = OfflineDownloadStatus.entries.map { OfflineDownloadInfo(it) }
        assertEquals(states.size, states.count(TransferFilter.ALL::matches))
        assertEquals(2, states.count(TransferFilter.ACTIVE::matches))
        assertEquals(1, states.count(TransferFilter.PAUSED_ONLY::matches))
        assertEquals(1, states.count(TransferFilter.READY::matches))
    }

    @Test fun seriesExpandByIdentityThenSeasonAndEpisode() {
        fun episode(show: String, season: Int, episode: Int): OfflineMediaDownload {
            val series = MediaItem(show, "Same title", null, null)
            return OfflineMediaDownload(profileKey = "torrents", catalogType = CatalogType.SERIES, series = series,
                media = series.copy(id = "$show-$season-$episode", seasonNumber = season, episodeNumber = episode))
        }
        val entries = listOf(episode("a", 2, 1), episode("a", 1, 2), episode("b", 1, 1), episode("a", 1, 1))
        val rows = transferRows(TorrentPortalState(downloads = entries))
        assertEquals(2, groupedTransfers(rows, emptyList()).size)
        val open = groupedTransfers(rows, listOf("show:a", "show:a:season:1"))
        assertEquals(listOf("a-1-1","a-1-2"), open.mapNotNull { it.media?.media?.id })
        assertEquals(open.size, open.distinctBy { it.key }.size)
    }
}
