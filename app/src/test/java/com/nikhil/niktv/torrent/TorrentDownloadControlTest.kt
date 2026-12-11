package com.nikhil.niktv.torrent

import android.app.Application
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.MediaItem
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TorrentDownloadControlTest {
    private val owner = UserScope("download-fixture-account", "download-fixture-profile")

    private fun saved(state: String = "downloading"): TorrentDownloadJob {
        val context = RuntimeEnvironment.getApplication()
        val id = UUID.randomUUID().toString()
        // Write the old schema to prove defaulted fields remain readable.
        val json = JSONObject().put("identity", "episode:2:3").put("title", "Fixture")
            .put("source", "magnet:?xt=urn:btih:1234567890123456789012345678901234567890")
            .put("fileIndex", 0).put("fileName", "Series.S02E03.mp4").put("sizeBytes", 2000)
            .put("accountId", owner.accountId).put("profileId", owner.profileId).put("state", state)
            .put("bytes", 750)
        File(context.filesDir, "torrent_download_jobs/$id.json").apply { parentFile!!.mkdirs(); writeText(json.toString()) }
        return requireNotNull(TorrentOfflineDownloads.load(context, id))
    }

    @Test fun pausePersistsAndRejectsLateProgressOrCompletionWithoutDeletingPayload() {
        val context = RuntimeEnvironment.getApplication()
        val old = saved()
        val partial = File(context.filesDir, "torrent_partial/${old.id}/piece").apply { parentFile!!.mkdirs(); writeText("verified") }
        assertEquals(old.id, old.workId)
        assertEquals("NikTV", old.destinationPath)
        val paused = requireNotNull(TorrentOfflineDownloads.persistControl(context, old.id, owner, "paused"))
        assertEquals(1L, paused.generation)
        assertFalse(torrentDownloadWorkerMayUpdate(paused, old.generation))
        assertFalse(torrentDownloadWorkerMayPublish(paused, old.generation))
        TorrentOfflineDownloads.update(context, old.id, "downloading", 1900, generation = old.generation)
        val reloaded = requireNotNull(TorrentOfflineDownloads.load(context, old.id))
        assertEquals("paused", reloaded.state)
        assertEquals(750L, reloaded.bytes)
        assertEquals(old.source, reloaded.source)
        assertEquals(OfflineDownloadStatus.PAUSED, TorrentOfflineDownloads.info(context, old.id).status)
        assertNull(TorrentOfflineDownloads.claim(context, old.id))
        assertEquals("verified", partial.readText())
    }

    @Test fun cancelIsResumableAndCannotModifyCompletedEpisodes() {
        val context = RuntimeEnvironment.getApplication()
        val old = saved()
        val stopped = requireNotNull(TorrentOfflineDownloads.persistControl(context, old.id, owner, "stopped"))
        assertEquals(old.source, stopped.source)
        assertEquals(old.bytes, stopped.bytes)
        assertFalse(torrentDownloadWorkerMayPublish(stopped, stopped.generation))
        val complete = saved("complete")
        assertNull(TorrentOfflineDownloads.persistControl(context, complete.id, owner, "stopped"))
        assertEquals("complete", TorrentOfflineDownloads.load(context, complete.id)?.state)
    }

    @Test fun oldWorkerCannotModifyResumedGeneration() {
        val job = saved().copy(generation = 4, state = "queued")
        assertFalse(torrentDownloadWorkerMayUpdate(job, 2))
        assertTrue(torrentDownloadWorkerMayUpdate(job, 4))
        assertTrue(torrentDownloadWorkerMayPublish(job, 4))
        assertFalse(torrentDownloadWorkerMayUpdate(job.copy(state = "complete"), 4))
    }

    @Test(expected = IllegalArgumentException::class)
    fun controlsCannotTouchAnotherProfilesDownload() {
        val old = saved()
        TorrentOfflineDownloads.persistControl(RuntimeEnvironment.getApplication(), old.id,
            owner.copy(profileId = "other"), "paused")
    }

    @Test fun organizedDirectoriesRemainInsideNiktvWithoutTraversal() {
        val folder = "NikTV/person/Torrents/Fixture-123/Season 02"
        assertEquals(folder, validatedTorrentDownloadDirectory(folder))
        for (invalid in listOf("../NikTV", "/NikTV", "NikTV/../other", "NikTV//other", "NikTV/C:/files", "NikTV\\other", "NikTV/")) {
            assertTrue(invalid, runCatching { validatedTorrentDownloadDirectory(invalid) }.isFailure)
        }
    }

    @Test fun seriesChildCannotStartOrPublishAfterParentPauseCancelAccountChangeOrRemoval() {
        val parentId = UUID.randomUUID().toString()
        val job = saved().copy(parentJobId = parentId)
        val media = MediaItem(job.identity, "Fixture episode", null, null)
        val parent = SeriesDownloadJob(parentId, owner, SeriesDownloadBackend.TORRENT, "torrents", "Fixture",
            MediaItem("series", "Fixture", null, null), episodes = listOf(SeriesDownloadEpisode(media)), manifestComplete = true)
        assertTrue(torrentSeriesChildMayRun(job, parent, owner.accountId))
        assertFalse(torrentSeriesChildMayRun(job, null, owner.accountId))
        for (state in listOf(SeriesDownloadState.PAUSED, SeriesDownloadState.CANCELLED, SeriesDownloadState.FAILED, SeriesDownloadState.COMPLETE))
            assertFalse(torrentSeriesChildMayRun(job, parent.copy(state = state), owner.accountId))
        assertFalse(torrentSeriesChildMayRun(job, parent, "another-account"))
        assertFalse(torrentSeriesChildMayRun(job, parent.copy(owner = owner.copy(profileId = "another")), owner.accountId))
        assertFalse(torrentSeriesChildMayRun(job, parent.copy(episodes = emptyList()), owner.accountId))
    }

    @Test fun orphanDiscoveryRetainsStoppedAndCancelledTombstonesWithoutCrossProfileLeak() {
        val parentId = UUID.randomUUID().toString()
        val old = saved("cancelled")
        val file = File(RuntimeEnvironment.getApplication().filesDir, "torrent_download_jobs/${old.id}.json")
        file.writeText(JSONObject(file.readText()).put("parentJobId", parentId).toString())
        assertEquals(listOf(old.id), TorrentOfflineDownloads.children(RuntimeEnvironment.getApplication(), parentId, owner).map { it.id })
        assertTrue(TorrentOfflineDownloads.children(RuntimeEnvironment.getApplication(), parentId, owner.copy(profileId = "other")).isEmpty())
    }
}
