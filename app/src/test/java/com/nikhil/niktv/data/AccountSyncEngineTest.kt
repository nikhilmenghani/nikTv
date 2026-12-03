package com.nikhil.niktv.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AccountSyncEngineTest {
    @Test fun sportsSourceConfigurationSyncsForUnloadedProfilesWithoutViewingData() = runBlocking {
        val source = record("portable_preferences:sports_hub_v1|sources").copy(collection = "preferences", profileId = "disabled")
        val viewing = record("unloaded-history").copy(profileId = "disabled")
        val local = Local(source, viewing)
        val replica = EnabledProfileReplica(local, setOf("person"))
        assertEquals(listOf(source), replica.pending())
        val remoteSource = source.copy(revision = 2, mutationId = "another-device")
        replica.merge(listOf(remoteSource))
        assertEquals(remoteSource, local.records[source.recordId])
    }

    @Test fun adminConfigurationForDisabledProfilesSyncsInBothDirectionsWithoutViewingData() = runBlocking {
        val outbound = record("portable_preferences:profile_portal_access_v1|hidden").copy(collection = "preferences", profileId = "disabled")
        val incoming = record("portable_preferences:profile_browse_v1|layout").copy(collection = "preferences", profileId = "disabled")
        val association = record("portal-association").copy(collection = "portals", profileId = "disabled")
        val viewing = record("private-history").copy(profileId = "disabled")
        val preference = record("portable_preferences:iptv_pin_preferences|pins").copy(collection = "preferences", profileId = "disabled")
        val local = Local(outbound, viewing, preference)
        val server = Remote(incoming, association)
        synchronizeAccount("10", EnabledProfileReplica(local, emptySet()), server)
        assertTrue(local.records.containsKey(incoming.recordId))
        assertTrue(local.records.containsKey(association.recordId))
        assertTrue(server.document.records.contains(outbound))
        assertFalse(server.document.records.contains(viewing))
        assertFalse(server.document.records.contains(preference))
        assertEquals(setOf(viewing, preference), local.queue.toSet())
    }

    @Test fun disabledProfilesStayOnServerWithoutImportingOrUploadingTheirViewingData() = runBlocking {
        val cloud = record("cloud-disabled").copy(profileId = "disabled")
        val queued = record("local-disabled").copy(profileId = "disabled")
        val enabled = record("local-enabled")
        val profile = record("new-profile").copy(collection = "profile", profileId = "new")
        val local = Local(queued, enabled)
        val server = Remote(cloud, profile)
        synchronizeAccount("10", EnabledProfileReplica(local, setOf("person")), server)
        assertFalse(local.records.containsKey(cloud.recordId))
        assertTrue(local.records.containsKey(profile.recordId))
        assertEquals(setOf(cloud, enabled, profile), server.document.records.toSet())
        assertEquals(listOf(queued), local.queue)
        synchronizeAccount("10", EnabledProfileReplica(local, setOf("person", "disabled")), server)
        assertTrue(local.records.containsKey(cloud.recordId))
        assertTrue(server.document.records.contains(queued))
        assertTrue(local.queue.isEmpty())
    }

    @Test fun noEnabledProfilesStillDiscoversNewProfilesAndPreservesCloudData() = runBlocking {
        val cloud = record("history")
        val profile = record("profile").copy(collection = "profile")
        val local = Local()
        val server = Remote(cloud, profile)
        synchronizeAccount("10", EnabledProfileReplica(local, emptySet()), server)
        assertEquals(listOf(profile), local.records.values.toList())
        assertEquals(setOf(cloud, profile), server.document.records.toSet())
        assertEquals(0, server.writes)
    }
    @Test fun episodeTransitionPublishesNextEpisodeBeforeItsFirstProgressTick() = runBlocking {
        val previous = record("series-history").copy(payload = "{\"episode\":10}")
        val server = Remote(previous)
        val completed = record("episode-10").copy(collection = "progress", payload = "{\"action\":\"COMPLETED\"}")
        val next = previous.copy(revision = 2, mutationId = "episode-11-start", payload = "{\"episode\":11}")
        val watching = Local(completed, next)
        synchronizeAccount("10", watching, server)
        val otherDevice = Local(previous)
        synchronizeAccount("10", otherDevice, server)
        assertEquals(next, otherDevice.records.getValue("series-history"))
        assertEquals(completed, otherDevice.records.getValue("episode-10"))
        assertTrue(watching.queue.isEmpty())
    }

    private fun record(id: String, mutation: String = id, revision: Long = 1) =
        SyncRecord("10", "person", "history", id, "{}", revision, "device-a", mutation)

    private class Local(vararg initial: SyncRecord) : SyncLocalReplica {
        val records = initial.associateBy { it.recordId }.toMutableMap()
        val queue = initial.toMutableList()
        override suspend fun merge(records: List<SyncRecord>) { records.forEach { remote ->
            val old = this.records[remote.recordId]
            if (old == null || remote.newerThan(old)) this.records[remote.recordId] = remote
        } }
        override suspend fun prepare(emptyRemoteAccount: Boolean) = Unit
        override suspend fun snapshot() = records.values.toList()
        override suspend fun pending() = queue.toList()
        override suspend fun acknowledge(ids: Collection<String>) { queue.removeAll { it.mutationId in ids } }
    }
    private class Remote(vararg initial: SyncRecord) : SyncRemoteReplica {
        var document = AccountDocument(accountId = "10", records = initial.toList())
        var generation = 1
        var writes = 0
        var conflicts = 0
        var upgradeRequired = false
        var onUpload: (() -> Unit)? = null
        override suspend fun fetch() = RemoteAccount(document, generation.toString(), needsUpgrade = upgradeRequired)
        override suspend fun upload(document: AccountDocument, sha: String?) {
            onUpload?.invoke()
            if (conflicts > 0) {
                conflicts--; generation++
                throw SyncFailure("conflict", conflict = true)
            }
            check(sha == generation.toString())
            this.document = document; generation++; writes++; upgradeRequired = false
        }
    }

    @Test fun legacyFormatMigratesEvenWhenAllRecordsAlreadyMatch() = runBlocking {
        val local = Local(record("already-synced"))
        val server = Remote(record("already-synced")).apply { upgradeRequired = true }
        synchronizeAccount("10", local, server)
        assertEquals(1, server.writes)
        assertTrue(local.queue.isEmpty())
        synchronizeAccount("10", local, server)
        assertEquals(1, server.writes)
    }

    @Test fun twoDevicesKeepBothHistoriesAndOnlyChangedDocumentsUpload() = runBlocking {
        val server = Remote(record("server-movie"))
        val first = Local(record("first-device-movie"))
        synchronizeAccount("10", first, server)
        val second = Local(record("second-device-movie"))
        synchronizeAccount("10", second, server)
        synchronizeAccount("10", first, server)
        assertEquals(setOf("server-movie", "first-device-movie", "second-device-movie"), server.document.records.map { it.recordId }.toSet())
        assertEquals(2, server.writes)
        assertTrue(first.queue.isEmpty())
        assertEquals(3, first.records.size)
    }

    @Test fun staleShaRefetchesAndMergesConcurrentRemoteChanges() = runBlocking {
        val local = Local(record("local"))
        val server = Remote()
        server.conflicts = 1
        server.onUpload = {
            if (server.conflicts > 0) server.document = server.document.copy(records = listOf(record("concurrent")))
        }
        synchronizeAccount("10", local, server)
        assertEquals(setOf("local", "concurrent"), server.document.records.map { it.recordId }.toSet())
        assertTrue(local.queue.isEmpty())
        assertEquals(1, server.writes)
    }

    @Test fun onlyCapturedMutationsAreAcknowledgedAndOlderIncludedVersionsAreRetired() = runBlocking {
        val old = record("movie", "old")
        val current = record("movie", "current", 2)
        val local = Local(current).apply { queue.add(old) }
        val server = Remote()
        server.onUpload = {
            val late = record("movie", "late", 3)
            local.records[late.recordId] = late; local.queue.add(late)
        }
        synchronizeAccount("10", local, server)
        assertEquals(listOf("late"), local.queue.map { it.mutationId })
        assertEquals("current", server.document.records.single().mutationId)
    }

    @Test fun retryAfterAnUploadedButUnacknowledgedCommitIsIdempotent() = runBlocking {
        val value = record("movie")
        val local = Local(value)
        val server = Remote(value)
        synchronizeAccount("10", local, server)
        assertEquals(0, server.writes)
        assertTrue(local.queue.isEmpty())
    }

    @Test fun boundedConflictsLeavePendingDataIntact() = runBlocking {
        val local = Local(record("movie"))
        val server = Remote().apply { conflicts = 10 }
        try { synchronizeAccount("10", local, server); fail("Expected a bounded conflict failure") }
        catch (expected: SyncFailure) { assertTrue(expected.conflict) }
        assertEquals(6, server.conflicts)
        assertEquals(1, local.queue.size)
    }

    @Test fun foreignAccountDataCannotBeMergedOrUploaded() = runBlocking {
        val local = Local(record("local"))
        val server = Remote().apply { document = AccountDocument(accountId = "20", records = listOf(record("foreign").copy(accountId = "20"))) }
        try { synchronizeAccount("10", local, server); fail("Expected account isolation") }
        catch (_: IllegalArgumentException) { }
        assertEquals(setOf("local"), local.records.keys)
        assertEquals(0, server.writes)
    }

    @Test fun deletionTombstonesSurviveAnOldOfflineDevice() = runBlocking {
        val old = record("movie")
        val deletion = old.copy(mutationId = "deleted", revision = 2, deleted = true)
        val local = Local(old)
        val server = Remote(deletion)
        synchronizeAccount("10", local, server)
        assertTrue(local.records.getValue("movie").deleted)
        assertEquals(deletion, server.document.records.single())
        assertTrue(local.queue.isEmpty())
    }
}
