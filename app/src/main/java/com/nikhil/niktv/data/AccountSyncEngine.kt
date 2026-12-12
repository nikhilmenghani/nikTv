package com.nikhil.niktv.data

internal interface SyncLocalReplica {
    suspend fun merge(records: List<SyncRecord>)
    suspend fun prepare(emptyRemoteAccount: Boolean)
    suspend fun snapshot(): List<SyncRecord>
    suspend fun pending(): List<SyncRecord>
    suspend fun acknowledge(ids: Collection<String>)
}

internal interface SyncRemoteReplica {
    suspend fun fetch(): RemoteAccount
    suspend fun upload(document: AccountDocument, sha: String?)
}

private val managedPreferenceDomains = setOf("profile_portal_access_v1", "profile_browse_v1", "xtream_content_policy_v1",
    "niktv_playback_ui", "iptv_playback_quality", "sports_hub_v1", "iptv_search")

internal fun SyncRecord.isManagedProfileConfiguration(): Boolean =
    collection == "portals" || collection == "preferences" && recordId.startsWith("portable_preferences:") &&
        recordId.removePrefix("portable_preferences:").substringBefore('|') in managedPreferenceDomains

internal data class ProfileSyncSelection(val fullProfiles: Set<String>, val files: Set<String>)

internal fun ProfileSyncSelection.covers(required: ProfileSyncSelection) =
    fullProfiles.containsAll(required.fullProfiles) && files.containsAll(required.files)

internal fun changedProfileSelection(): Nothing =
    throw SyncFailure("Profile selection changed during sync. Changes are queued for retry.", retryable = true, conflict = true)

internal fun profileSyncSelection(enabled: Set<String>, pending: List<SyncRecord>, deletedProfiles: Set<String> = emptySet()): ProfileSyncSelection {
    val full = enabled.toMutableSet()
    val files = enabled.toMutableSet()
    for (record in pending) {
        if (record.profileId.isBlank()) continue
        if (record.deleted && (record.collection == "profile" || record.profileId in deletedProfiles)) {
            // A deletion must clear even cloud-only children of a disabled profile.
            full.add(record.profileId)
            files.add(record.profileId)
        } else if (record.isManagedProfileConfiguration()) files.add(record.profileId)
    }
    return ProfileSyncSelection(full, files)
}

internal suspend fun scopedSyncReplicas(enabled: () -> Set<String>, pending: suspend () -> List<SyncRecord>,
    deletedProfiles: suspend () -> Set<String> = { emptySet() },
    replicas: (Set<String>) -> Pair<SyncLocalReplica, SyncRemoteReplica>): Pair<SyncLocalReplica, SyncRemoteReplica> {
    val atFetch = enabled()
    suspend fun required(queued: List<SyncRecord>): ProfileSyncSelection {
        // A remotely received profile deletion has no local parent mutation.
        // Only a confirmed deleted parent can turn queued child cleanup into a full read.
        val needsRoster = queued.any { it.deleted && it.collection != "profile" && it.profileId.isNotBlank() && it.profileId !in atFetch }
        return profileSyncSelection(atFetch, queued, if (needsRoster) deletedProfiles() else emptySet())
    }
    val selection = required(pending())
    val (local, remote) = replicas(selection.files)
    suspend fun checkSelection(currentPending: List<SyncRecord>) {
        if (atFetch != enabled() || !selection.covers(required(currentPending))) changedProfileSelection()
    }
    val scoped = object : SyncLocalReplica by local {
        override suspend fun merge(records: List<SyncRecord>) {
            if (atFetch != enabled()) changedProfileSelection()
            local.merge(records)
        }
        override suspend fun pending() = local.pending().also { checkSelection(it) }
    }
    return EnabledProfileReplica(scoped, selection.fullProfiles, selection.files) to object : SyncRemoteReplica by remote {
        override suspend fun upload(document: AccountDocument, sha: String?) {
            checkSelection(pending())
            remote.upload(document, sha)
        }
    }
}

/** Skip local records whose remote partition we did not read. For a configuration-only
 * partition, carry its remote viewing data verbatim through any replacement upload. */
internal class EnabledProfileReplica(private val local: SyncLocalReplica, private val enabled: Set<String>,
    private val profileFiles: Set<String> = enabled) : SyncLocalReplica {
    private var excludedProfileRows = emptyList<SyncRecord>()
    private fun accepts(record: SyncRecord): Boolean = record.profileId.isBlank() || record.collection == "profile" ||
        record.profileId in enabled || record.profileId in profileFiles && record.isManagedProfileConfiguration()
    override suspend fun merge(records: List<SyncRecord>) {
        excludedProfileRows = records.filter { it.profileId.isNotBlank() && it.profileId !in enabled }
        local.merge(records.filter(::accepts))
    }
    override suspend fun prepare(emptyRemoteAccount: Boolean) = local.prepare(emptyRemoteAccount)
    private fun deferredDelete(record: SyncRecord) =
        record.collection == "profile" && record.deleted && record.profileId.isNotBlank() && record.profileId !in enabled
    override suspend fun snapshot(): List<SyncRecord> {
        val rows = local.snapshot()
        // A disabled profile can be deleted after the partition selection was
        // captured. Keep the original cloud snapshot until a full read can
        // tombstone its cloud-only children in the same commit as its identity.
        val deferred = rows.filter(::deferredDelete).mapTo(mutableSetOf()) { it.profileId }
        return rows.filter { accepts(it) && it.profileId !in deferred } +
            excludedProfileRows.filter { !accepts(it) || it.profileId in deferred }
    }
    override suspend fun pending(): List<SyncRecord> {
        val pending = local.pending()
        val deferred = pending.filter(::deferredDelete).mapTo(mutableSetOf()) { it.profileId }
        return pending.filter { accepts(it) && it.profileId !in deferred }
    }
    override suspend fun acknowledge(ids: Collection<String>) = local.acknowledge(ids)
}

/** The transport atomically publishes the account index and changed profile files. */
internal suspend fun synchronizeAccount(
    accountId: String,
    local: SyncLocalReplica,
    remote: SyncRemoteReplica,
    status: (String) -> Unit = {},
) = synchronizeAccount(accountId, { local to remote }, status)

internal suspend fun synchronizeAccount(
    accountId: String,
    replicas: suspend () -> Pair<SyncLocalReplica, SyncRemoteReplica>,
    status: (String) -> Unit = {},
) {
    repeat(4) { attempt ->
        status(if (attempt == 0) "Downloading and merging profiles…" else "Merging another device’s changes…")
        try {
            val (local, remote) = replicas()
            syncAccountAttempt(accountId, local, remote, status)
            return
        } catch (failure: SyncFailure) {
            if (!failure.conflict || attempt == 3) throw failure
        }
    }
}

private suspend fun syncAccountAttempt(accountId: String, local: SyncLocalReplica, remote: SyncRemoteReplica, status: (String) -> Unit) {
    val downloaded = remote.fetch()
    require(downloaded.document.accountId == accountId && downloaded.document.records.all { it.accountId == accountId }) {
        "Remote records belong to another account. Local data is preserved."
    }
    local.merge(downloaded.document.records)
    // A process may stop after committing defaults but before migration/upload. Remote
    // emptiness remains true on retry; the local initializer and import marker are idempotent.
    local.prepare(downloaded.emptyAccount)
    val pending = local.pending()
    val merged = local.snapshot()
    if (downloaded.needsUpgrade || downloaded.sha == null || downloaded.document.records.toSet() != merged.toSet()) {
        status("Uploading queued changes…")
        remote.upload(AccountDocument(accountId = accountId, records = merged), downloaded.sha)
    }
    // Superseded local mutations are represented by their successful uploaded winner too.
    // A new mutation arriving during HTTP is absent from this captured pending list.
    val winners = merged.associateBy { Triple(it.profileId, it.collection, it.recordId) }
    local.acknowledge(pending.filter { queued ->
        val winner = winners[Triple(queued.profileId, queued.collection, queued.recordId)]
        winner != null && (winner.mutationId == queued.mutationId || winner.newerThan(queued))
    }.map { it.mutationId })
}
