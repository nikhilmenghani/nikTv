package com.nikhil.niktv.data

import android.app.Application
import android.content.Context
import android.net.Uri
import com.nikhil.niktv.model.MediaItem
import kotlinx.coroutines.*
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE, shadows = [HostFileUriShadow::class])
class SeriesDownloadPublicationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun episodeStatusUsesLiveBytesOnlyForTheActiveGeneration() {
        val id = UUID.randomUUID().toString()
        val media = MediaItem("file", "Episode", null, null)
        val request = SeriesDownloadFiles.requestId(id, media.id)
        val owner = UserScope("account", "profile")
        val store = SeriesDownloadJobs.store(context)
        val episode = SeriesDownloadEpisode(media, SeriesDownloadEpisodeState.DOWNLOADING, request, bytes = 100, totalBytes = 500)
        val job = SeriesDownloadJob(id, owner, SeriesDownloadBackend.IPTV, "portal", "series", media,
            episodes = listOf(episode), manifestComplete = true, state = SeriesDownloadState.DOWNLOADING)
        store.put(job)
        try {
            SeriesDownloadJobs.reportProgress(id, job.generation, 0, 250, 500)
            assertEquals(250L, SeriesDownloadFiles.info(context, request).bytesDownloaded)
            store.put(job.copy(generation = job.generation + 1))
            assertEquals(100L, SeriesDownloadFiles.info(context, request).bytesDownloaded)
        } finally {
            SeriesDownloadJobs.clearProgress(id)
            store.remove(id, owner)
        }
    }

    @Test fun failedRemovalRetainsOwnershipAndRetryClearsItAfterDeletion() {
        val id = UUID.randomUUID().toString()
        val media = MediaItem("file", "Episode", null, null)
        val request = SeriesDownloadFiles.requestId(id, media.id)
        val directory = temporary.newFolder()
        val blocker = File(directory, "cannot-remove-directory-with-this-child").apply { writeText("fixture") }
        val uri = Uri.fromFile(directory).toString()
        val owner = UserScope("account", "profile")
        val store = SeriesDownloadJobs.store(context)
        store.put(SeriesDownloadJob(id, owner, SeriesDownloadBackend.IPTV, "portal", "series", media,
            episodes = listOf(SeriesDownloadEpisode(media, SeriesDownloadEpisodeState.COMPLETE, request, outputUri = uri)),
            manifestComplete = true, state = SeriesDownloadState.COMPLETE))
        try {
            assertTrue(runCatching { SeriesDownloadFiles.remove(context, request) }.isFailure)
            assertEquals(uri, store.get(id)!!.episodes.single().outputUri)
            assertTrue(blocker.delete())
            SeriesDownloadFiles.remove(context, request)
            assertNull(store.get(id)!!.episodes.single().outputUri)
            assertFalse(directory.exists())
        } finally { store.remove(id, owner) }
    }

    @Test fun legacyPublicationPreservesExistingFilesWithTheSameName() {
        val directory = "NikTV/" + UUID.randomUUID()
        val file = temporary.newFile().apply { writeText("first") }
        val first = SeriesDownloadFiles.publish(context, file, directory, "episode.mp4") {}
        try {
            file.writeText("second")
            val second = SeriesDownloadFiles.publish(context, file, directory, "episode.mp4") {}
            try {
                assertNotEquals(first, second)
                assertEquals("first", File(Uri.parse(first).path!!).readText())
                assertEquals("second", File(Uri.parse(second).path!!).readText())
            } finally { SeriesDownloadFiles.deleteUri(context, second) }
        } finally { SeriesDownloadFiles.deleteUri(context, first) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun cancellationBeforeHlsReachesMainFinishesWithoutOpeningTheOutput() {
        val main = StandardTestDispatcher()
        Dispatchers.setMain(main)
        try {
            val output = File(temporary.root, "episode.mp4")
            val transfer = CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.UNDISPATCHED) {
                OfflineHlsExporter.export(context, "http://127.0.0.1/unused", output, emptyMap(), "application/x-mpegURL")
            }
            transfer.cancel()
            main.scheduler.runCurrent()
            assertTrue("A cancelled export releases its caller before any transformer starts", transfer.isCompleted)
            assertFalse(output.exists())
        } finally { Dispatchers.resetMain() }
    }
}

/** Android expects POSIX absolute paths. Encode the host's drive letter as a file URI path
 * so Robolectric can reopen the same real file after its URI has been serialized. */
@Implements(Uri::class)
class HostFileUriShadow {
    companion object {
        @JvmStatic @Implementation
        fun fromFile(file: File): Uri = Uri.Builder().scheme("file").authority("").path(file.toURI().path).build()
    }
}
