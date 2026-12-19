package com.nikhil.niktv.torrent

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.MediaItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TorrentDownloadControlTest {
    private val owner = UserScope("download-fixture-account", "download-fixture-profile")

    /** A Downloads row backed by a host file, without embedding host drive letters in Android URIs. */
    private fun exportUri(file: File): Uri {
        val row = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "1")
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "video/mp4"
            override fun insert(uri: Uri, values: ContentValues?) = row
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 1
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) =
                MatrixCursor(arrayOf(MediaStore.MediaColumns._ID)).apply { if (file.exists()) addRow(arrayOf(1)) }
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = if (file.delete()) 1 else 0
        }
        ShadowContentResolver.registerProviderInternal(requireNotNull(row.authority), provider)
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerOutputStreamSupplier(row) { file.outputStream() }
        return row
    }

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

    @Test fun retryShowsWhyItIsWaitingAndRetainsBytesUntilResumed() {
        val context = RuntimeEnvironment.getApplication()
        val job = saved()
        val request = TorrentOfflineDownloads.PREFIX + job.id
        TorrentOfflineDownloads.update(context, job.id, "queued", error = "Waiting to retry")
        val waiting = TorrentOfflineDownloads.info(context, request)
        assertEquals(OfflineDownloadStatus.QUEUED, waiting.status)
        assertEquals("Waiting to retry", waiting.retryMessage)
        assertEquals(750L, waiting.bytesDownloaded)
        TorrentOfflineDownloads.update(context, job.id, "downloading", bytes = 810, seeders = 15)
        val active = TorrentOfflineDownloads.info(context, request)
        assertNull(active.retryMessage)
        assertEquals(15, active.seeders)
        assertEquals(810L, active.bytesDownloaded)
    }

    @Test fun legacyDownloadKeepsItsTimestampAfterProgressAndReload() {
        val context = RuntimeEnvironment.getApplication()
        val old = saved()
        TorrentOfflineDownloads.update(context, old.id, "downloading", bytes = 900)
        val record = File(context.filesDir, "torrent_download_jobs/${old.id}.json")
        assertTrue(record.setLastModified(old.createdAtMillis + 60_000))
        val restored = requireNotNull(TorrentOfflineDownloads.load(context, old.id))
        assertEquals(900L, restored.bytes)
        assertEquals(old.createdAtMillis, restored.createdAtMillis)
    }

    @Test fun backgroundPackPersistsChoicesAndRejectsAStaleWorker() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val old = saved()
        val setup = TorrentDownloadSetup(false, null, null, null, false, null, null)
        val job = old.copy(setup = setup, fileIndex = -1, sizeBytes = 0, bytes = 0)
        TorrentOfflineDownloads.commitPreparation(context, old, job)
        val files = listOf(TorrentVideoFile(1, "Show.S02E02.mp4", 101), TorrentVideoFile(3, "Show.S02E03.mp4", 103))
        assertEquals(files.last(), setup.copy(season = 2, episode = 3).select(files))
        assertNull(finishTorrentSetup(context, job, files, null))
        val saved = requireNotNull(TorrentOfflineDownloads.load(context, job.id))
        assertEquals("paused", saved.state)
        assertTrue(TorrentOfflineDownloads.info(context, job.id).needsFile)
        val choice = requireNotNull(saved.setup).choices.last()
        assertEquals(files.last(), setup.copy(selected = choice).select(files))
        assertTrue(runCatching { setup.copy(selected = choice).select(files.take(1)) }.isFailure)
        assertTrue(runCatching { TorrentOfflineDownloads.commitPreparation(context, job, job) }.isFailure)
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
        val selected = parent.copy(episodes = listOf(SeriesDownloadEpisode(media, requestId = TorrentOfflineDownloads.PREFIX + job.id)))
        assertTrue(torrentSeriesChildMayRun(job, selected, owner.accountId))
        assertFalse(torrentSeriesChildMayRun(job.copy(id = UUID.randomUUID().toString()), selected, owner.accountId))
    }

    @Test fun orphanDiscoveryRetainsStoppedAndCancelledTombstonesWithoutCrossProfileLeak() {
        val parentId = UUID.randomUUID().toString()
        val old = saved("cancelled")
        val file = File(RuntimeEnvironment.getApplication().filesDir, "torrent_download_jobs/${old.id}.json")
        file.writeText(JSONObject(file.readText()).put("parentJobId", parentId).toString())
        assertEquals(listOf(old.id), TorrentOfflineDownloads.children(RuntimeEnvironment.getApplication(), parentId, owner).map { it.id })
        assertTrue(TorrentOfflineDownloads.children(RuntimeEnvironment.getApplication(), parentId, owner.copy(profileId = "other")).isEmpty())
    }

    @Test fun failedMovieResumesOnlyTheSamePayloadAndKeepsNinetyPercent() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val job = saved("failed")
        val file = TorrentVideoFile(job.fileIndex, job.fileName, job.sizeBytes)
        assertTrue(job.samePayload(job.source + "&dn=Video", file))
        assertFalse(job.samePayload(job.source, file.copy(index = 2)))
        assertFalse(job.samePayload(job.source.replace("1234", "5678"), file))
        val partial = File(context.filesDir, "torrent_partial/${job.id}/piece")
        partial.parentFile!!.mkdirs()
        partial.writeBytes(ByteArray(1800) { it.toByte() })
        val journal = File(context.filesDir, "torrent_download_jobs/${job.id}.json")
        journal.writeText(JSONObject(journal.readText()).put("bytes", 1800).toString())
        val original = partial.readBytes()
        var enqueued: TorrentDownloadJob? = null
        TorrentOfflineDownloads.resume(context, job.id, owner, scheduled = { false }, enqueue = { enqueued = it })
        val next = requireNotNull(enqueued)
        assertEquals(job.id, next.id)
        assertEquals(1800L, next.bytes)
        assertEquals("queued", next.state)
        assertNotEquals(job.workId, next.workId)
        assertArrayEquals(original, partial.readBytes())
    }

    @Test fun recoveryQueuesAMissingWorkerOnceAndKeepsItsPartial() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val job = saved("queued")
        val partial = File(context.filesDir, "torrent_partial/${job.id}/piece").apply { parentFile!!.mkdirs(); writeText("partial") }
        var scheduled: String? = null
        repeat(2) {
            TorrentOfflineDownloads.resume(context, job.id, owner, scheduled = { it == scheduled }, enqueue = { next ->
                assertNull(scheduled)
                assertNotEquals(job.workId, next.workId)
                assertEquals(next, TorrentOfflineDownloads.load(context, job.id))
                scheduled = next.workId
            })
        }
        val restored = requireNotNull(TorrentOfflineDownloads.load(context, job.id))
        assertEquals(scheduled, restored.workId)
        assertEquals(1, restored.generation.toInt())
        assertEquals(job.bytes, restored.bytes)
        assertEquals("partial", partial.readText())
        assertNull(TorrentOfflineDownloads.claim(context, job.id, job.generation))
    }

    @Test fun removalJournalsStopBeforeWaitingForWriterAndVerifiesFiles() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val parent = UUID.randomUUID().toString()
        val child = saved()
        val partial = File(context.filesDir, "torrent_partial/${child.id}/piece").apply { parentFile!!.mkdirs(); writeText("partial") }
        val output = File(context.filesDir, "torrent_downloads/${child.outputName}").apply { parentFile!!.mkdirs(); writeText("private") }
        val exported = File(context.filesDir, "${child.id}.mp4").apply { writeText("public") }
        val journal = File(context.filesDir, "torrent_download_jobs/${child.id}.json")
        journal.writeText(JSONObject(journal.readText()).put("parentJobId", parent)
            .put("outputUri", exportUri(exported).toString()).toString())
        assertNotNull(TorrentOfflineDownloads.claim(context, child.id))
        val stopped = CompletableDeferred<Unit>()
        val removing = async {
            TorrentOfflineDownloads.removeSeriesChild(context, child.id, parent, owner) { _, id ->
                assertEquals(child.workId, id)
                assertEquals("cancelled", TorrentOfflineDownloads.load(context, child.id)?.state)
                stopped.complete(Unit)
            }
        }
        stopped.await()
        try {
            assertTrue(exported.exists())
            assertTrue(output.exists())
            assertTrue(partial.exists())
            assertFalse(removing.isCompleted)
        } finally { TorrentOfflineDownloads.release(context, child.id, removePartial = false) }
        removing.await()
        assertFalse(exported.exists())
        assertFalse(output.exists())
        assertFalse(partial.exists())
        val removed = requireNotNull(TorrentOfflineDownloads.load(context, child.id))
        assertNull(removed.outputUri)
        assertEquals("", removed.source)
    }

    @Test fun failedDeleteKeepsOwnershipAndTheExportUriForRetry() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val child = saved("complete")
        val sibling = saved("complete")
        val parent = UUID.randomUUID().toString()
        val siblingJournal = File(context.filesDir, "torrent_download_jobs/${sibling.id}.json")
        siblingJournal.writeText(JSONObject(siblingJournal.readText()).put("parentJobId", parent).toString())
        val journal = File(context.filesDir, "torrent_download_jobs/${child.id}.json")
        val blocked = File(context.filesDir, "${child.id}-blocked").apply { mkdirs() }
        val nested = File(blocked, "fixture").apply { writeText("still owned") }
        val uri = exportUri(blocked).toString()
        journal.writeText(JSONObject(journal.readText()).put("parentJobId", parent).put("outputUri", uri).toString())
        assertTrue(runCatching {
            TorrentOfflineDownloads.removeForOwner(context, TorrentOfflineDownloads.PREFIX + child.id, owner.copy(profileId = "other"))
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching {
            TorrentOfflineDownloads.removeSeriesChild(context, child.id, parent, owner.copy(profileId = "other")) { _, _ -> error("Unrelated work") }
        }.exceptionOrNull() is IllegalArgumentException)
        assertEquals("complete", TorrentOfflineDownloads.load(context, child.id)?.state)
        TorrentOfflineDownloads.removeSeriesChild(context, sibling.id, parent, owner) { _, _ -> }
        assertTrue(runCatching {
            TorrentOfflineDownloads.removeSeriesChild(context, child.id, parent, owner) { _, _ -> }
        }.isFailure)
        val retry = TorrentOfflineDownloads.children(context, parent, owner)
        assertEquals(setOf(child.id, sibling.id), retry.map { it.id }.toSet())
        assertEquals(uri, retry.single { it.id == child.id }.outputUri)
        assertTrue(TorrentOfflineDownloads.jobs(context, owner).any { it.id == child.id && it.cleanupPending })
        assertFalse(TorrentOfflineDownloads.jobs(context, owner).any { it.id == sibling.id })
        assertTrue(nested.delete())
        retry.forEach { TorrentOfflineDownloads.removeSeriesChild(context, it.id, parent, owner) { _, _ -> } }
        assertFalse(blocked.exists())
        assertNull(TorrentOfflineDownloads.load(context, child.id)?.outputUri)
        assertFalse(TorrentOfflineDownloads.jobs(context, owner).any { it.id == child.id })
    }

    @Test
    fun pausingDuringPublicCopyRetainsVerifiedPrivateFileAndRemovesPartialExport() {
        val context = RuntimeEnvironment.getApplication()
        val child = saved("publishing")
        val journal = File(context.filesDir, "torrent_download_jobs/${child.id}.json")
        val size = 192 * 1024
        journal.writeText(JSONObject(journal.readText()).put("sizeBytes", size).toString())
        val verified = File(context.filesDir, "torrent_downloads/${child.outputName}")
            .apply { parentFile!!.mkdirs(); writeBytes(ByteArray(size) { 42 }) }
        var copied = 0L
        val publicFile = File(context.filesDir, "${child.id}-export.mp4")
        val uri = exportUri(publicFile).toString()
        val result = runCatching {
            TorrentOfflineDownloads.recoverCompleted(context, child) {
                val pending = requireNotNull(TorrentOfflineDownloads.load(context, child.id)?.outputUri)
                assertEquals(uri, pending)
                if (publicFile.length() > 0) {
                    copied = publicFile.length()
                    TorrentOfflineDownloads.persistControl(context, child.id, owner, "paused")
                    throw kotlinx.coroutines.CancellationException("Paused during export")
                }
            }
        }
        assertTrue(result.exceptionOrNull()?.stackTraceToString(), result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertTrue(copied in 1L until size.toLong())
        assertFalse(publicFile.exists())
        assertEquals(size.toLong(), verified.length())
        val paused = requireNotNull(TorrentOfflineDownloads.load(context, child.id))
        assertEquals("paused", paused.state)
        assertNull(paused.outputUri)
    }
}
