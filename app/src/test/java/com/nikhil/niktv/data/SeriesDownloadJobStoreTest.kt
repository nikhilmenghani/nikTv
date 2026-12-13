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
    @Test fun selectionsHaveIndependentQueuesAndSurvivePersistence() {
        val store = SeriesDownloadJobStore(temporary.newFolder())
        val full = store.createOrReuse(job())
        val choice = parseEpisodeDownloadSelection(2, "23-27,29,30")
        val partial = store.createOrReuse(job().copy(selection = choice))
        assertNotEquals(full.id, partial.id)
        assertEquals(choice, store.get(partial.id)?.selection)
        assertEquals(partial.id, store.createOrReuse(job().copy(selection = parseEpisodeDownloadSelection(2,"30,29,23-27"))).id)
        assertNotEquals(partial.id, store.createOrReuse(job().copy(selection = EpisodeDownloadSelection(2, fromEpisode = 23))).id)
    }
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

    @Test fun episodeUpdatesAppendSmallRecordsAndRecoverOnlyTheLastDurablePrefix() {
        val folder = temporary.newFolder()
        val store = SeriesDownloadJobStore(folder)
        val saved = job().copy(manifestComplete = true, state = SeriesDownloadState.DOWNLOADING,
            episodes = (1..1000).map { SeriesDownloadEpisode(episode("e$it", 1, it)) })
        store.put(saved)
        val snapshot = File(folder, "${saved.id}.json")
        val baseline = snapshot.readBytes()
        val records = File(folder, "${saved.id}.rows")
        store.editEpisode(saved.id, 0, 998) { it.copy(requestId = "transfer", state = SeriesDownloadEpisodeState.DOWNLOADING) }
        store.editEpisode(saved.id, 0, 999) { it.copy(bytes = 123, outputUri = "content://downloads/999") }
        assertArrayEquals("Single-row writes must leave the large baseline untouched", baseline, snapshot.readBytes())
        assertTrue(records.length() < baseline.size / 100)
        // Crash after writing a record's length but before its entire body was written.
        records.appendBytes(byteArrayOf(0, 0, 0, 45, 1, 2))
        val cold = temporary.newFolder()
        snapshot.copyTo(File(cold, snapshot.name))
        records.copyTo(File(cold, records.name))
        val restarted = SeriesDownloadJobStore(cold)
        val recovered = requireNotNull(restarted.get(saved.id))
        assertEquals("transfer", recovered.episodes[998].requestId)
        assertEquals("content://downloads/999", recovered.episodes[999].outputUri)
        restarted.editEpisode(saved.id, 0, 999) { it.copy(bytes = 456) }
        val secondCold = temporary.newFolder()
        cold.listFiles()!!.forEach { it.copyTo(File(secondCold, it.name)) }
        assertEquals(456L, SeriesDownloadJobStore(secondCold).get(saved.id)?.episodes?.last()?.bytes)
    }

    @Test fun checkpointReplacementRejectsOldJournalEvenIfProcessDiesBeforeCleanup() {
        val folder = temporary.newFolder()
        val store = SeriesDownloadJobStore(folder)
        val saved = job().copy(episodes = listOf(SeriesDownloadEpisode(episode("first", 1, 1))))
        store.put(saved)
        store.editEpisode(saved.id, 0, 0) { it.copy(requestId = "stale", bytes = 152) }
        val journal = File(folder, "${saved.id}.rows")
        val stale = journal.readBytes()
        val replacement = saved.copy(episodes = listOf(SeriesDownloadEpisode(episode("new", 1, 1))), generation = 1)
        store.put(replacement)
        val cold = temporary.newFolder()
        File(folder, "${saved.id}.json").copyTo(File(cold, "${saved.id}.json"))
        File(cold, journal.name).writeBytes(stale)
        val restarted = SeriesDownloadJobStore(cold)
        assertEquals(replacement, restarted.get(saved.id))
        assertNull(restarted.editEpisode(saved.id, 0, 0) { error("A stopped generation cannot rewrite the journal") })
        val updated = requireNotNull(restarted.editEpisode(saved.id, 1, 0) { it.copy(bytes = 47) })
        assertEquals("", updated.episodes.single().requestId)
        assertEquals(47L, updated.episodes.single().bytes)
    }

    @Test fun refreshingKeepsSavedEpisodesRemovedFromTheProviderAndReuseDoesNotConferOwnership() {
        val original = job()
        val old = SeriesDownloadEpisode(episode("delisted", 1, 1), SeriesDownloadEpisodeState.COMPLETE,
            requestId = SeriesDownloadFiles.requestId(original.id, "delisted"), outputUri = "content://download/1")
        val borrowed = SeriesDownloadEpisode(episode("mine", 2, 1), SeriesDownloadEpisodeState.COMPLETE,
            requestId = "system-download", downloadId = 232, outputUri = "content://download/232")
        val refreshed = refreshSeriesManifest(listOf(borrowed.media, episode("new", 1, 2)), listOf(old), { true }) {
            if (it.id == borrowed.key) borrowed else null
        }
        assertEquals(listOf("delisted", "new", "mine"), refreshed.map { it.key })
        assertEquals(old, refreshed.first())
        assertEquals(borrowed, refreshed.last())
        assertTrue(original.ownsIptvEpisode(old))
        assertFalse(original.ownsIptvEpisode(borrowed))
        assertFalse(job().ownsIptvEpisode(old))
    }

    @Test fun progressCannotMoveToAnotherEpisodeAfterRestartOrManifestInsertion() {
        val row = SeriesDownloadEpisode(episode("old", 1, 2), SeriesDownloadEpisodeState.DOWNLOADING)
        val old = job().copy(episodes = listOf(row), generation = 5)
        try {
            SeriesDownloadJobs.reportProgress(old.id, 5, 0, 520, 1000)
            assertEquals(520L, SeriesDownloadJobs.live(old).episodes.single().bytes)
            val new = old.copy(generation = 6, episodes = listOf(row.copy(media = episode("new", 1, 1)), row))
            assertSame(new, SeriesDownloadJobs.live(new))
            val complete = old.copy(episodes = listOf(row.copy(state = SeriesDownloadEpisodeState.COMPLETE)))
            assertSame(complete, SeriesDownloadJobs.live(complete))
        } finally { SeriesDownloadJobs.clearProgress(old.id) }
    }

    @Test fun recoveringTheSchedulingWindowIsIdempotentAndHonorsStopsAndGenerationChanges() {
        val store = SeriesDownloadJobStore(temporary.newFolder())
        val pending = job().copy(schedulingPending = true)
        store.put(pending)
        var enqueues = 0
        reconcileSeriesSchedule(store, pending, { false }, { enqueues++ })
        assertEquals(1, enqueues)
        assertFalse(requireNotNull(store.get(pending.id)).schedulingPending)
        reconcileSeriesSchedule(store, pending, { error("acknowledged") }, { error("duplicate") })
        val next = pending.copy(generation = 1)
        store.put(next)
        reconcileSeriesSchedule(store, pending, { error("superseded generation") }, { error("stale") })
        // Already scheduled, with a process death before acknowledgement reached disk.
        reconcileSeriesSchedule(store, next, { true }, { error("would replace the active matching worker") })
        assertFalse(requireNotNull(store.get(next.id)).schedulingPending)
        val paused = next.copy(state = SeriesDownloadState.PAUSED)
        store.put(paused)
        reconcileSeriesSchedule(store, next, { error("paused") }, { error("must not restart") })
        assertEquals(paused, store.get(next.id))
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
        val longName = SeriesDownloadPaths.episodeName(episode("long", 22, 54).copy(title = "日本語🎬".repeat(60)), "mkv")
        assertTrue(longName.toByteArray(Charsets.UTF_8).size <= 255)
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
