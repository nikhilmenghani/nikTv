package com.nikhil.niktv.data

import android.app.Application
import com.nikhil.niktv.model.MediaItem
import kotlinx.coroutines.runBlocking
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
class SeriesPartialStorageTest {
    private val context get() = RuntimeEnvironment.getApplication()
    // Robolectric has no real Android allocated-block stat; inject measured fixture bytes.
    private fun measured(file: File): Long = if (!file.exists()) 0 else if (file.isDirectory) file.listFiles().orEmpty().sumOf(::measured) else file.length()
    private val owner = UserScope("partial-storage-account", "person")
    private fun job(state: SeriesDownloadState = SeriesDownloadState.PAUSED, scope: UserScope = owner,
        backend: SeriesDownloadBackend = SeriesDownloadBackend.IPTV): SeriesDownloadJob {
        val job = SeriesDownloadJob(UUID.randomUUID().toString(), scope, backend,
            if (backend == SeriesDownloadBackend.TORRENT) "torrents" else "iptv-fixture", "Fixture series",
            MediaItem("series", "Fixture", null, null), manifestComplete = true, state = state,
            episodes = listOf(SeriesDownloadEpisode(MediaItem("episode", "Episode", null, null), bytes = 8192)))
        SeriesDownloadJobs.store(context).put(job)
        File(context.filesDir, "series_partials/${job.id}/0.part").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(8192) { 1 }) }
        return job
    }

    @Test fun inventoryCountsPhysicalBytesOnlyForCapturedOwnerAndPortal() {
        val own = job()
        job(scope = owner.copy(profileId = "someone-else"))
        val torrent = job(backend = SeriesDownloadBackend.TORRENT)
        val files = ProfileStorage.seriesPartialFiles(context, owner, playbackActive = false, measure = ::measured)
        assertEquals(setOf(own.id, torrent.id), files.map { it.seriesJobId }.toSet())
        assertEquals(setOf(storagePortalId("iptv-fixture"), "torrents"), files.map { it.portal }.toSet())
        files.forEach { row ->
            assertEquals(measured(File(context.filesDir, "series_partials/${row.seriesJobId}")), row.bytes)
            assertFalse(row.inUse)
        }
    }

    @Test fun clearingPausedPartialsKeepsCompletedFilesAndResetsOnlyIncompleteProgress() = runBlocking {
        val job = job()
        val completed = File(context.filesDir, "completed-fixture.mp4").apply { writeText("saved video") }
        SeriesDownloadJobs.store(context).edit(job.id, owner) { it.copy(episodes = it.episodes +
            SeriesDownloadEpisode(MediaItem("done", "Saved", null, null), SeriesDownloadEpisodeState.COMPLETE,
                outputUri = android.net.Uri.fromFile(completed).toString(), bytes = completed.length())) }
        CatalogPlaybackActivity.playing = false
        assertTrue(ProfileStorage.clearSeriesPartial(context, job.id, owner))
        assertFalse(File(context.filesDir, "series_partials/${job.id}").exists())
        assertEquals("saved video", completed.readText())
        val saved = requireNotNull(SeriesDownloadJobs.store(context).get(job.id))
        assertEquals(0L, saved.episodes.first().bytes)
        assertEquals(SeriesDownloadEpisodeState.COMPLETE, saved.episodes.last().state)
        assertEquals(SeriesDownloadState.PAUSED, saved.state)
        assertTrue(ProfileStorage.seriesPartialFiles(context, owner, false).isEmpty())
    }

    @Test fun activeQueueAndClosingExecutionRemainProtectedFromCleanup() = runBlocking {
        CatalogPlaybackActivity.playing = false
        val active = job(SeriesDownloadState.DOWNLOADING)
        assertFalse(ProfileStorage.clearSeriesPartial(context, active.id, owner))
        val paused = job()
        val execution = SeriesDownloadRuntime.execution(paused.id)
        execution.lock()
        try {
            assertTrue(ProfileStorage.seriesPartialFiles(context, owner, false, ::measured).first { it.seriesJobId == paused.id }.inUse)
            assertFalse(ProfileStorage.clearSeriesPartial(context, paused.id, owner))
            assertTrue(File(context.filesDir, "series_partials/${paused.id}/0.part").exists())
        } finally { execution.unlock() }
    }

    @Test fun cleanupCannotDeleteAnotherProfilesPartials() = runBlocking {
        val job = job()
        val result = runCatching { ProfileStorage.clearSeriesPartial(context, job.id, owner.copy(profileId = "other")) }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertTrue(File(context.filesDir, "series_partials/${job.id}/0.part").exists())
    }
}
