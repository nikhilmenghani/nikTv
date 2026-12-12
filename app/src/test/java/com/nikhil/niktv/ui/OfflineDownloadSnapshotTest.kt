package com.nikhil.niktv.ui

import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OfflineDownloadSnapshotTest {
    private val entry = OfflineMediaDownload(profileKey = "fixture", catalogType = CatalogType.MOVIES,
        media = MediaItem("fixture", "Fixture", null, null))
    @Test fun oneQueryPerEntryAndTerminalTransitionsAreIncluded() = runBlocking {
        var calls = 0
        val downloading = OfflineDownloadStatusReader().read(listOf(entry, entry)) {
            calls++; OfflineDownloadInfo(OfflineDownloadStatus.DOWNLOADING, 20f)
        }
        val completed = OfflineDownloadStatusReader().read(listOf(entry)) {
            calls++; OfflineDownloadInfo(OfflineDownloadStatus.COMPLETE, 100f)
        }
        assertEquals(2, calls)
        assertEquals(20f, downloading[entry.key]?.percent)
        assertEquals(OfflineDownloadStatus.COMPLETE, completed[entry.key]?.status)
    }
    @Test fun removingEntriesClearsTheirSnapshots() = runBlocking {
        val result = OfflineDownloadStatusReader().read(emptyList()) { error("No query expected") }
        assertTrue(result.isEmpty())
    }

    @Test fun portalsShareTheCurrentViewersStatusAndCannotReadAnotherViewersStatus() {
        val owner = UserScope("fixture-account", "viewer-a")
        val infos = mapOf(entry.key to OfflineDownloadInfo(OfflineDownloadStatus.COMPLETE))
        val snapshot = ViewerDownloadSnapshot(owner, infos)
        assertSame(infos, snapshot.forViewer(owner))
        assertTrue(snapshot.forViewer(owner.copy(profileId = "viewer-b")).isEmpty())
        assertTrue(snapshot.forViewer(null).isEmpty())
    }

    @Test fun onlyActiveDownloadsNeedTheFastPollingInterval() {
        fun interval(vararg statuses: OfflineDownloadStatus) =
            offlineStatusPollDelay(statuses.map { OfflineDownloadInfo(it) })
        assertEquals(60_000L, interval(OfflineDownloadStatus.FAILED, OfflineDownloadStatus.MISSING, OfflineDownloadStatus.COMPLETE))
        assertEquals(5_000L, interval(OfflineDownloadStatus.PAUSED, OfflineDownloadStatus.COMPLETE))
        assertEquals(2_000L, interval(OfflineDownloadStatus.PAUSED, OfflineDownloadStatus.DOWNLOADING))
        assertEquals(2_000L, interval(OfflineDownloadStatus.QUEUED))
    }

    @Test fun inaccessibleFileDoesNotStopStatusUpdatesForTheRestOfTheLibrary() = runBlocking {
        val other = entry.copy(media = entry.media.copy(id = "next"))
        val reader = OfflineDownloadStatusReader()
        val snapshot = reader.read(listOf(entry, other)) {
            if (it == entry) throw SecurityException("fixture: URI permission revoked")
            OfflineDownloadInfo(OfflineDownloadStatus.DOWNLOADING)
        }
        assertEquals(OfflineDownloadStatus.FAILED, snapshot[entry.key]?.status)
        assertEquals(OfflineDownloadStatus.DOWNLOADING, snapshot[other.key]?.status)
        assertEquals(OfflineDownloadStatus.COMPLETE, reader.read(listOf(entry)) {
            OfflineDownloadInfo(OfflineDownloadStatus.COMPLETE)
        }[entry.key]?.status)
    }

    @Test fun oneActiveEpisodeDoesNotReopenThousandsOfFinishedFilesOnEveryTick() = runBlocking {
        var time = 0L
        val reader = OfflineDownloadStatusReader { time }
        val saved = (1..4_886).map { entry.copy(media = entry.media.copy(id = "episode-$it"), requestId = "file-$it") }
        val all = saved + entry
        var calls = 0
        val query: (OfflineMediaDownload) -> OfflineDownloadInfo = {
            calls++
            OfflineDownloadInfo(if (it == entry) OfflineDownloadStatus.DOWNLOADING else OfflineDownloadStatus.COMPLETE)
        }
        reader.read(all, query)
        assertEquals(4_887, calls)
        time += 2_000
        reader.read(all, query)
        assertEquals(4_888, calls)
        val replaced = saved.first().copy(downloadId = 99)
        reader.read(listOf(replaced), query)
        assertEquals(4_889, calls)
        time += OfflineDownloadStatusReader.COMPLETE_RECHECK_MS
        assertEquals(OfflineDownloadStatus.MISSING, reader.read(listOf(replaced)) {
            OfflineDownloadInfo(OfflineDownloadStatus.MISSING)
        }[replaced.key]?.status)
        reader.read(listOf(saved.last()), query)
        assertEquals("Removed entries must leave the reader cache", 4_890, calls)
    }
}
