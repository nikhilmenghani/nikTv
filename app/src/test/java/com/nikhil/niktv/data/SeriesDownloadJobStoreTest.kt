package com.nikhil.niktv.data

import android.app.Application
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class SeriesDownloadJobStoreTest {
    @Test fun episodeHandlesAndPartialsRemainBoundToTheirMediaAfterManifestInsertion() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val id = UUID.randomUUID().toString()
        val first = episode("first", 1, 1)
        val later = episode("later", 2, 1)
        val firstRequest = SeriesDownloadFiles.requestId(id, first.id)
        val laterRequest = SeriesDownloadFiles.requestId(id, later.id)
        assertNotEquals(firstRequest, laterRequest)
        val saved = job().copy(id = id, manifestComplete = true, state = SeriesDownloadState.DOWNLOADING,
            episodes = listOf(SeriesDownloadEpisode(first, requestId = firstRequest, bytes = 10, totalBytes = 100),
                SeriesDownloadEpisode(later, requestId = laterRequest, bytes = 30, totalBytes = 200)))
        val store = SeriesDownloadJobs.store(context)
        store.put(saved)
        val partial = SeriesDownloadFiles.partialFile(context, id, later.id)
        store.put(saved.copy(episodes = listOf(saved.episodes[0], SeriesDownloadEpisode(episode("inserted", 1, 2)), saved.episodes[1])))
        assertEquals(30L, SeriesDownloadFiles.info(context, laterRequest).bytesDownloaded)
        assertEquals(200L, SeriesDownloadFiles.info(context, laterRequest).totalBytes)
        assertEquals(partial, SeriesDownloadFiles.partialFile(context, id, later.id))
        assertNotEquals(partial, SeriesDownloadFiles.partialFile(context, id, "inserted"))
        store.remove(id, saved.owner)
    }
    @get:Rule val temporary = TemporaryFolder()
    private val owner = UserScope("101", "viewer-a")
    private fun series(id: String = "show") = MediaItem(id, "Fixture series", null, null)
    private fun episode(id: String, season: Int?, number: Int?) =
        MediaItem(id, "Episode $id", null, null, seasonNumber = season, episodeNumber = number)
    private fun job(owner: UserScope = this.owner, portal: String = "portal-a", series: MediaItem = series(),
        backend: SeriesDownloadBackend = SeriesDownloadBackend.IPTV) =
        SeriesDownloadJob(UUID.randomUUID().toString(), owner, backend, portal, series.title, series)

    @Test fun pauseAndCancelSurviveReopeningAndRejectLateWorkerCompletion() {
        val folder = temporary.newFolder()
        val store = SeriesDownloadJobStore(folder)
        val complete = SeriesDownloadEpisode(episode("s1e1", 1, 1), SeriesDownloadEpisodeState.COMPLETE,
            requestId = "saved-file", bytes = 100, totalBytes = 100, outputUri = "content://media/downloads/123")
        val pending = SeriesDownloadEpisode(episode("s1e2", 1, 2), SeriesDownloadEpisodeState.DOWNLOADING,
            requestId = "partial-file", bytes = 40, totalBytes = 100)
        val original = job().copy(state = SeriesDownloadState.DOWNLOADING,
            manifestComplete = true, episodes = listOf(complete, pending))
        store.put(original)
        val paused = requireNotNull(store.edit(original.id, owner) {
            it.copy(state = SeriesDownloadState.PAUSED, generation = it.generation + 1)
        })
        assertEquals(paused, SeriesDownloadJobStore(folder).get(original.id))
        var staleCallbackExecuted = false
        assertNull(store.edit(original.id, owner, original.generation) {
            staleCallbackExecuted = true
            it.copy(state = SeriesDownloadState.COMPLETE)
        })
        assertFalse("A stopped worker must not execute its mutation", staleCallbackExecuted)
        val cancelled = requireNotNull(store.edit(original.id, owner) {
            it.copy(state = SeriesDownloadState.CANCELLED, generation = it.generation + 1)
        })
        val reopened = requireNotNull(SeriesDownloadJobStore(folder).get(original.id))
        assertEquals(SeriesDownloadState.CANCELLED, reopened.state)
        assertEquals(cancelled.generation, reopened.generation)
        assertEquals(complete, reopened.episodes[0])
        assertEquals(40L, reopened.episodes[1].bytes)
        assertEquals("partial-file", reopened.episodes[1].requestId)
        assertNull(store.edit(original.id, owner, paused.generation) {
            staleCallbackExecuted = true; it.copy(state = SeriesDownloadState.DOWNLOADING)
        })
        assertFalse(staleCallbackExecuted)
    }

    @Test fun resumedGenerationAcceptsOnlyItsOwnWorkerAndKeepsCompletedEpisodes() {
        val store = SeriesDownloadJobStore(temporary.newFolder())
        val done = SeriesDownloadEpisode(episode("done", 1, 1), SeriesDownloadEpisodeState.COMPLETE,
            requestId = "downloaded", outputUri = "content://media/downloads/1", bytes = 80, totalBytes = 80)
        val paused = job().copy(state = SeriesDownloadState.PAUSED, generation = 5,
            episodes = listOf(done, SeriesDownloadEpisode(episode("next", 1, 2), bytes = 20, totalBytes = 100)))
        store.put(paused)
        val resumed = requireNotNull(store.edit(paused.id, owner) {
            it.copy(state = SeriesDownloadState.QUEUED, generation = it.generation + 1)
        })
        assertNull(store.edit(paused.id, owner, paused.generation) { it.copy(error = "old worker") })
        val updated = requireNotNull(store.edit(paused.id, owner, resumed.generation) {
            it.copy(state = SeriesDownloadState.DOWNLOADING)
        })
        assertEquals(6L, updated.generation)
        assertEquals(done, updated.episodes[0])
        assertEquals(20L, updated.episodes[1].bytes)
        assertNull(updated.error)
    }

    @Test fun viewingProfilesAndAccountsCannotReadOrMutateEachOthersQueues() {
        val store = SeriesDownloadJobStore(temporary.newFolder())
        val mine = job()
        val otherViewer = owner.copy(profileId = "viewer-b")
        val otherAccount = owner.copy(accountId = "102")
        val theirs = job(owner = otherViewer)
        val another = job(owner = otherAccount)
        listOf(mine, theirs, another).forEach(store::put)
        assertEquals(listOf(mine.id), store.all(owner).map { it.id })
        assertEquals(listOf(theirs.id), store.all(otherViewer).map { it.id })
        assertEquals(listOf(another.id), store.all(otherAccount).map { it.id })
        var mutationExecuted = false
        assertNull(store.edit(mine.id, otherViewer) { mutationExecuted = true; it.copy(state = SeriesDownloadState.CANCELLED) })
        assertNull(store.edit(mine.id, otherAccount) { mutationExecuted = true; it.copy(state = SeriesDownloadState.CANCELLED) })
        assertFalse(mutationExecuted)
        assertTrue(runCatching { store.edit(mine.id, owner) { it.copy(owner = otherViewer) } }.isFailure)
        assertEquals(mine, store.get(mine.id))
    }

    @Test fun startingTheSameSeriesReusesItsDurableQueueAcrossStoreInstances() {
        val folder = temporary.newFolder()
        val store = SeriesDownloadJobStore(folder)
        val existing = job().copy(state = SeriesDownloadState.PAUSED, generation = 2,
            episodes = listOf(SeriesDownloadEpisode(episode("episode", 1, 1), bytes = 400)))
        assertEquals(existing, store.createOrReuse(existing))
        val duplicate = job()
        assertNotEquals(existing.id, duplicate.id)
        assertEquals(existing, SeriesDownloadJobStore(folder).createOrReuse(duplicate))
        assertEquals(1, store.all(owner).size)
        val otherPortal = job(portal = "portal-b")
        val otherBackend = job(backend = SeriesDownloadBackend.TORRENT)
        assertEquals(otherPortal, store.createOrReuse(otherPortal))
        assertEquals(otherBackend, store.createOrReuse(otherBackend))
        assertEquals(3, store.all(owner).size)
    }

    @Test fun completeManifestOrdersAllSeasonsBeforeUnknownOrdinalsAndDeduplicatesIds() {
        val rows = listOf(episode("s2e2", 2, 2), episode("unknown", null, null),
            episode("s1e2", 1, 2), episode("s2e1", 2, 1), episode("s1e1", 1, 1),
            episode("s1e2", 1, 2))
        assertEquals(listOf("s1e1", "s1e2", "s2e1", "s2e2", "unknown"), orderedSeriesEpisodes(rows).map { it.id })
    }

    @Test fun generatedPathsAreStableOrganizedAndRejectTraversal() {
        val directory = SeriesDownloadPaths.relativeDirectory(owner, SeriesDownloadBackend.IPTV,
            "../A/B\\C: Series?", "show-id", 2)
        assertTrue(directory, directory.startsWith("NikTV/Profile-"))
        assertTrue(directory, directory.contains("/IPTV/"))
        assertTrue(directory, directory.endsWith("/Season 02"))
        assertEquals(directory, SeriesDownloadPaths.validateDirectory(directory))
        assertEquals(directory, SeriesDownloadPaths.relativeDirectory(owner, SeriesDownloadBackend.IPTV,
            "../A/B\\C: Series?", "show-id", 2))
        assertNotEquals(directory, SeriesDownloadPaths.relativeDirectory(owner.copy(profileId = "other"),
            SeriesDownloadBackend.IPTV, "../A/B\\C: Series?", "show-id", 2))
        val name = SeriesDownloadPaths.episodeName(episode("stable-id", 2, 3).copy(title = "../Episode: title?"), "mkv")
        assertTrue(name, name.startsWith("S02E03 - "))
        assertTrue(name, name.endsWith(".mkv"))
        assertEquals(name, File(name).name)
        assertFalse(name.contains('/') || name.contains('\\') || name.contains(':') || name.contains('?'))
        for (invalid in listOf("../NikTV", "/NikTV", "NikTV/../other", "NikTV/./other", "NikTV//other",
            "NikTV/C:/files", "NikTV\\other", "NikTV/", "NikTV/path\nother")) {
            assertTrue("Reject $invalid", runCatching { SeriesDownloadPaths.validateDirectory(invalid) }.isFailure)
        }
    }

    @Test fun corruptOrMismatchedSnapshotsCannotBecomeAnotherJob() {
        val folder = temporary.newFolder()
        val store = SeriesDownloadJobStore(folder)
        val saved = job()
        store.put(saved)
        val differentId = UUID.randomUUID().toString()
        File(folder, "$differentId.json").writeText(File(folder, "${saved.id}.json").readText())
        assertNull("A snapshot cannot impersonate the ID in its filename", store.get(differentId))
        File(folder, "${saved.id}.json").writeText("{broken")
        assertNull(store.get(saved.id))
        assertTrue(store.all(owner).isEmpty())
        assertNull(store.get("../escape"))
        assertTrue(runCatching { store.put(saved.copy(id = "../escape")) }.isFailure)
    }

    @Test fun overallProgressIncludesCurrentEpisodeBytesWithoutClaimingIncompleteFilesAreReady() {
        val job = job().copy(manifestComplete = true, episodes = listOf(
            SeriesDownloadEpisode(episode("done", 1, 1), SeriesDownloadEpisodeState.COMPLETE, bytes = 100, totalBytes = 100),
            SeriesDownloadEpisode(episode("current", 1, 2), SeriesDownloadEpisodeState.DOWNLOADING, bytes = 50, totalBytes = 100)))
        assertEquals(1, job.completedCount)
        assertEquals(2, job.totalCount)
        assertEquals(75f, requireNotNull(job.progress), .001f)
        assertNull(job.copy(manifestComplete = false).progress)
        assertEquals(50f, requireNotNull(job.copy(episodes = job.episodes.mapIndexed { index, row ->
            if (index == 1) row.copy(totalBytes = null) else row
        }).progress), .001f)
    }
}
