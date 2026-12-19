package com.nikhil.niktv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.room.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import com.nikhil.niktv.model.PortalProfile
import com.nikhil.niktv.model.RecentItem
import com.nikhil.niktv.model.FavoriteKind
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.providerProgressKey
import java.util.UUID

@Serializable enum class UserProfileType { GENERAL, KIDS }
@Serializable data class UserProfile(
    val id: String,
    val name: String,
    val color: Long = 0xFFE50914,
    val avatar: String = "",
    val type: UserProfileType = UserProfileType.GENERAL,
    val pinVerifier: String? = null,
    /** Explicit account-owner requested copy, displayed only in debug Admin; private repo readers can read it. */
    val adminPinValue: String? = null,
    /** Null on legacy profiles until an administrator saves their update policy. */
    val enforceUpdates: Boolean? = null,
) {
    override fun toString(): String = "UserProfile(id=$id, name=$name, color=$color, avatar=$avatar, type=$type, pinVerifier=<redacted>, adminPinValue=<redacted>)"
}
/** Only enabled, live profiles participate. Null leaves the legacy device switch editable. */
internal fun managedUpdateEnforcement(enabledProfiles: List<UserProfile>, deviceDefault: Boolean): Boolean? {
    if (enabledProfiles.isEmpty()) return false
    if (enabledProfiles.none { it.enforceUpdates != null }) return null
    return enabledProfiles.any { it.enforceUpdates ?: deviceDefault }
}

@Serializable data class UserScope(val accountId: String, val profileId: String)
@Serializable enum class ViewerDestinationKind { PORTAL, SPORTS, OFFLINE, PLAYFY, TORRENTS, FLIXQUEST_LIVE }
/** A device navigation preference. Portal cache keys never enter the sync document. */
@Serializable data class ViewerDestination(val kind: ViewerDestinationKind, val portalKey: String = "")

/** The wire record has no authentication or device configuration. Lamport revisions, then device
 * and mutation IDs, provide a total ordering even when devices disagree about wall clock time. */
@Serializable
@Entity(tableName = "sync_records", primaryKeys = ["accountId", "profileId", "collection", "recordId"])
data class SyncRecord(
    val accountId: String,
    val profileId: String,
    val collection: String,
    val recordId: String,
    val payload: String,
    val revision: Long,
    val deviceId: String,
    val mutationId: String,
    val deleted: Boolean = false,
    val generation: Long = 0,
)

internal fun SyncRecord.newerThan(other: SyncRecord): Boolean =
    compareValuesBy(this, other, { it.generation }, { it.revision }, { it.deviceId }, { it.mutationId }) > 0

/** Prefer only unsent local viewing edits, never stale cached rows or deletions. */
internal fun prefersPendingViewing(local: SyncRecord, remote: SyncRecord, pending: Set<String>): Boolean =
    local.accountId == remote.accountId && local.profileId == remote.profileId &&
        local.collection == remote.collection && local.recordId == remote.recordId &&
        local.collection in setOf("history", "progress", "series") &&
        !local.deleted && !remote.deleted && local.generation == remote.generation &&
        local.mutationId in pending && local.payload != remote.payload && remote.newerThan(local)

@Entity(tableName = "sync_outbox")
data class SyncOutbox(@PrimaryKey val mutationId: String, val accountId: String, val record: String)
@Entity(tableName = "user_local_preferences", primaryKeys = ["accountId", "profileId", "name"])
@Serializable
data class UserLocalPreference(val accountId: String, val profileId: String, val name: String, val value: String)
@Entity(tableName = "portal_mappings", primaryKeys = ["accountId", "localKey"])
@Serializable
data class LocalPortalMapping(val accountId: String, val localKey: String, val portalId: String)

@Dao
interface UserSyncDao {
    @Query("SELECT * FROM sync_records WHERE accountId = :accountId") suspend fun records(accountId: String): List<SyncRecord>
    @Query("SELECT * FROM sync_records WHERE accountId=:accountId AND profileId=:profileId AND collection=:collection AND recordId=:recordId")
    suspend fun record(accountId: String, profileId: String, collection: String, recordId: String): SyncRecord?
    @Query("SELECT COALESCE(MAX(revision), 0) FROM sync_records WHERE accountId=:accountId")
    suspend fun maxRevision(accountId: String): Long
    @Query("SELECT * FROM sync_records WHERE accountId=:accountId AND profileId=:profileId")
    suspend fun profileRecords(accountId: String, profileId: String): List<SyncRecord>
    @Query("SELECT * FROM sync_records WHERE accountId=:accountId AND (profileId='' OR collection='profile')")
    suspend fun rosterRecords(accountId: String): List<SyncRecord>
    @Query("SELECT recordId FROM sync_records WHERE accountId=:accountId AND collection='profile' AND deleted=1")
    suspend fun deletedProfileIds(accountId: String): List<String>
    @Query("SELECT * FROM sync_records WHERE accountId=:accountId AND profileId IN (:profileIds) AND profileId!='' AND collection!='profile'")
    suspend fun profileContents(accountId: String, profileIds: List<String>): List<SyncRecord>
    @Query("SELECT recordId FROM sync_records WHERE accountId=:accountId AND collection='profile' AND deleted=0")
    suspend fun liveProfileIds(accountId: String): List<String>
    @Query("""SELECT EXISTS(SELECT 1 FROM sync_records WHERE accountId=:accountId AND profileId=:profileId
        AND collection=:collection AND recordId=:recordId AND deleted=0)""")
    suspend fun hasLiveRecord(accountId: String, profileId: String, collection: String, recordId: String): Boolean
    @Query("SELECT * FROM sync_records WHERE accountId = :accountId") fun observeRecords(accountId: String): Flow<List<SyncRecord>>
    @Query("SELECT payload FROM sync_records WHERE accountId=:accountId AND collection='profile' AND deleted=0")
    fun profilePayloads(accountId: String): Flow<List<String>>
    @Query("SELECT payload FROM sync_records WHERE accountId=:accountId AND collection='profile' AND recordId=:recordId AND deleted=0")
    suspend fun profilePayloadsById(accountId: String, recordId: String): List<String>
    @Query("SELECT recordId FROM sync_records WHERE accountId=:accountId AND profileId=:profileId AND collection='portals' AND deleted=0")
    fun observePortalIds(accountId: String, profileId: String): Flow<List<String>>
    @Query("""SELECT m.localKey FROM portal_mappings m JOIN sync_records r
        ON r.accountId = m.accountId AND r.recordId = m.portalId
        WHERE m.accountId = :accountId AND r.profileId = :profileId AND r.collection = 'portals' AND r.deleted = 0
        ORDER BY m.localKey""")
    fun observeAssignedPortalKeys(accountId: String, profileId: String): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(record: SyncRecord)
    @Query("DELETE FROM sync_records WHERE accountId=:accountId AND profileId=:profileId") suspend fun deleteProfileRecords(accountId: String, profileId: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun enqueue(entry: SyncOutbox)
    @Query("SELECT * FROM sync_outbox WHERE accountId = :accountId") suspend fun pending(accountId: String): List<SyncOutbox>
    @Query("SELECT COUNT(*) FROM sync_outbox WHERE accountId = :accountId") fun observePendingCount(accountId: String): Flow<Int>
    @Query("DELETE FROM sync_outbox WHERE accountId = :accountId AND mutationId IN (:ids)") suspend fun acknowledge(accountId: String, ids: List<String>)
    @Query("SELECT * FROM user_local_preferences WHERE accountId=:accountId AND profileId=:profileId") suspend fun preferences(accountId: String, profileId: String): List<UserLocalPreference>
    @Query("SELECT value FROM user_local_preferences WHERE accountId=:accountId AND profileId=:profileId AND name=:name") suspend fun preferenceValue(accountId: String, profileId: String, name: String): String?
    @Query("SELECT * FROM user_local_preferences WHERE accountId=:accountId AND profileId=:profileId AND name IN (:names)")
    suspend fun preferenceRows(accountId: String, profileId: String, names: List<String>): List<UserLocalPreference>
    @Query("SELECT * FROM user_local_preferences WHERE accountId=:accountId AND profileId=:profileId AND name IN (:names)")
    fun observePreferenceRows(accountId: String, profileId: String, names: List<String>): Flow<List<UserLocalPreference>>
    @Query("SELECT * FROM user_local_preferences WHERE accountId=:accountId") suspend fun allPreferences(accountId: String): List<UserLocalPreference>
    @Query("SELECT value FROM user_local_preferences WHERE name = :name AND (:accountId IS NULL OR accountId != :accountId OR profileId != :profileId)")
    suspend fun otherProfilePreferenceValues(name: String, accountId: String?, profileId: String?): List<String>
    @Query("SELECT * FROM user_local_preferences WHERE accountId=:accountId AND profileId=:profileId") fun observePreferences(accountId: String, profileId: String): Flow<List<UserLocalPreference>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPreference(value: UserLocalPreference)
    @Query("DELETE FROM user_local_preferences WHERE accountId=:accountId AND profileId=:profileId AND name=:name") suspend fun deletePreference(accountId: String, profileId: String, name: String)
    @Query("SELECT * FROM portal_mappings WHERE accountId=:accountId") suspend fun mappings(accountId: String): List<LocalPortalMapping>
    @Query("SELECT portalId FROM portal_mappings WHERE accountId=:accountId AND localKey=:localKey LIMIT 1") suspend fun portalId(accountId: String, localKey: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMapping(value: LocalPortalMapping)
}

@Database(entities = [SyncRecord::class, SyncOutbox::class, UserLocalPreference::class, LocalPortalMapping::class], version = 1, exportSchema = true)
abstract class UserSyncDatabase : RoomDatabase() { abstract fun syncDao(): UserSyncDao }

/** Account data and the durable mutation queue share a Room transaction. Device-owned portal
 * credentials/sessions and caches remain in their existing local stores. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserSyncStore private constructor(private val context: Context) {
    /** Acquire, run and release on IO. A synchronous preferences caller on the UI thread
     * must never wait for a lock whose holder needs a UI continuation to release it. */
    private class EditOwner(val store: UserSyncStore) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<EditOwner>
    }
    internal suspend fun <T> withEditLock(action: suspend () -> T): T {
        if (kotlinx.coroutines.currentCoroutineContext()[EditOwner]?.store === this) return action()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO + EditOwner(this)) {
            editMutex.withLock {
                val result = action()
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    UserProfilePreferences.refreshCached(context, this@UserSyncStore)
                }
                result
            }
        }

    }

    internal val db = Room.databaseBuilder(context, UserSyncDatabase::class.java, "niktv-users.db").build()
    internal val dao = db.syncDao()
    internal val editMutex = Mutex()
    private val local = context.getSharedPreferences("niktv_user_selection", Context.MODE_PRIVATE)
    private val deviceId: String = local.getString("device_id", null) ?: UUID.randomUUID().toString().also {
        local.edit().putString("device_id", it).commit()
    }
    private val account = MutableStateFlow(local.getString("account", null))
    // The account gate validates remembered selections after restoring authentication/data.
    private val scope = MutableStateFlow<UserScope?>(null)
    val selectedScope: StateFlow<UserScope?> = scope.asStateFlow()
    val selectedAccount: StateFlow<String?> = account.asStateFlow()
    private val enabledRevision = MutableStateFlow(0)
    fun enabledProfileIds(accountId: String): Set<String> = local.getStringSet("enabled_profiles_$accountId", emptySet()).orEmpty().toSet()
    fun hasProfileVisibilityConfiguration(accountId: String): Boolean = local.contains("enabled_profiles_$accountId")
    /** Loading one registered person opts only that person's viewing data into sync. */
    suspend fun enableExistingProfileForViewing(profileId: String) = withEditLock {
        val accountId = requireNotNull(account.value)
        require(isLiveProfile(UserScope(accountId, profileId))) { "This profile is no longer available." }
        val ids = enabledProfileIds(accountId)
        if (profileId !in ids) {
            check(local.edit().putStringSet("enabled_profiles_$accountId", ids + profileId).commit())
            enabledRevision.value += 1
        }
    }
    val enabledProfiles: Flow<Set<String>> = combine(account, enabledRevision) { id, _ ->
        id?.let(::enabledProfileIds).orEmpty()
    }
    suspend fun setProfileEnabled(profileId: String, enabled: Boolean) = withEditLock {
        val accountId = requireNotNull(account.value)
        require(isLiveProfile(UserScope(accountId, profileId)))
        val ids = enabledProfileIds(accountId).toMutableSet()
        if (enabled) ids.add(profileId) else ids.remove(profileId)
        check(local.edit().putStringSet("enabled_profiles_$accountId", ids).commit())
        enabledRevision.value += 1
        if (!enabled && scope.value?.profileId == profileId) clearSelection()
    }
    val pendingChanges: Flow<Int> = account.flatMapLatest { id -> if (id == null) flowOf(0) else dao.observePendingCount(id) }.distinctUntilChanged()
    val profiles: Flow<List<UserProfile>> = account.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else dao.profilePayloads(id).distinctUntilChanged().map { payloads ->
            payloads.mapNotNull { runCatching { json.decodeFromString<UserProfile>(it) }.getOrNull() }
                .sortedWith(compareBy<UserProfile> { if (it.type == UserProfileType.GENERAL) 0 else 1 }.thenBy { it.name })
        }
    }.distinctUntilChanged()

    suspend fun selectAccount(accountId: String) = withEditLock {
        require(accountId.toLongOrNull() != null) { "A numeric GitHub account ID is required." }
        if (account.value == accountId) return@withEditLock
        local.edit().putString("account", accountId).commit()
        account.value = accountId
        // The gate decides whether to restore this account's validated local selection.
        scope.value = null
    }
    suspend fun selectProfile(profileId: String) = withEditLock {
        val accountId = requireNotNull(account.value) { "Connect an account first." }
        require(isLiveProfile(UserScope(accountId, profileId))) { "This profile no longer exists. Sync and select another profile." }
        require(account.value == accountId) { "The connected account changed. Select a profile again." }
        local.edit().putString("profile_$accountId", profileId).commit()
        scope.value = UserScope(accountId, profileId)
    }
    suspend fun rememberedProfileId(accountId: String): String? = withEditLock {
        val id = local.getString("profile_$accountId", null) ?: return@withEditLock null
        if (isLiveProfile(UserScope(accountId, id))) id else {
            forgetViewer(UserScope(accountId, id))
            null
        }
    }
    suspend fun rememberDestination(owner: UserScope, destination: ViewerDestination) = withEditLock {
        require(destination.kind != ViewerDestinationKind.PORTAL || destination.portalKey.isNotBlank()) { "A portal destination needs a local portal key." }
        if (!isLiveProfile(owner)) { forgetViewer(owner); return@withEditLock }
        local.edit().apply {
            putString(destinationKey(owner), json.encodeToString(destination))
            if (destination.kind == ViewerDestinationKind.PORTAL) putString(portalKey(owner), destination.portalKey)
        }.commit()
        Unit
    }
    suspend fun rememberedDestination(owner: UserScope): ViewerDestination? = withEditLock {
        if (!isLiveProfile(owner)) { forgetViewer(owner); return@withEditLock null }
        val saved = local.getString(destinationKey(owner), null) ?: return@withEditLock null
        val destination = runCatching { json.decodeFromString<ViewerDestination>(saved) }.getOrNull()
        if (destination == null || destination.kind == ViewerDestinationKind.PORTAL && destination.portalKey.isBlank()) {
            local.edit().remove(destinationKey(owner)).commit()
            null
        } else destination
    }
    suspend fun rememberedPortalKey(owner: UserScope): String? = withEditLock {
        if (!isLiveProfile(owner)) { forgetViewer(owner); return@withEditLock null }
        local.getString(portalKey(owner), null)?.takeIf { it.isNotBlank() }
    }
    private fun destinationKey(owner: UserScope) = "destination_${owner.accountId}_${owner.profileId}"
    private fun portalKey(owner: UserScope) = "portal_${owner.accountId}_${owner.profileId}"
    private suspend fun isLiveProfile(owner: UserScope): Boolean =
        owner.accountId.toLongOrNull() != null && runCatching { UUID.fromString(owner.profileId) }.isSuccess &&
            dao.profilePayloadsById(owner.accountId, owner.profileId).any {
                runCatching { json.decodeFromString<UserProfile>(it).id == owner.profileId }.getOrDefault(false) }
    private fun forgetViewer(owner: UserScope, deleted: Boolean = false) {
        val enabled = if (deleted) enabledProfileIds(owner.accountId) else emptySet()
        val removeFromSync = owner.profileId in enabled
        local.edit().apply {
            if (local.getString("profile_${owner.accountId}", null) == owner.profileId) remove("profile_${owner.accountId}")
            if (removeFromSync) putStringSet("enabled_profiles_${owner.accountId}", enabled - owner.profileId)
            remove(destinationKey(owner)); remove(portalKey(owner))
        }.commit()
        if (removeFromSync) enabledRevision.value += 1
        if (scope.value == owner) scope.value = null
    }
    fun clearSelection() { scope.value = null }
    fun disconnect() { scope.value = null; account.value = null; local.edit().remove("account").commit() }

    /** Deterministic IDs and a retained account marker make simultaneous empty setup idempotent.
     * Profile tombstones count as existing accounts, so deleted defaults are never recreated. */
    suspend fun initializeDefaults(accountId: String) = db.withTransaction {
        val records = dao.records(accountId)
        if (records.any { it.collection == "profile" || it.collection == "account" && it.recordId == DEFAULTS_MARKER }) return@withTransaction
        val family = UserProfile(defaultProfileId(accountId, UserProfileType.GENERAL), "Family", 0xFFE50914, "F", UserProfileType.GENERAL)
        val kids = UserProfile(defaultProfileId(accountId, UserProfileType.KIDS), "Kids", 0xFF27AE60, "K", UserProfileType.KIDS)
        listOf(family, kids).forEach { mutate(UserScope(accountId, it.id), "profile", it.id, json.encodeToString(it)) }
        mutate(UserScope(accountId, ""), "account", DEFAULTS_MARKER, "{\"initialized\":true}")
    }
    suspend fun createProfile(name: String, type: UserProfileType = UserProfileType.GENERAL, color: Long = 0xFF3F51B5, avatar: String = ""): UserProfile {
        val profile = UserProfile(UUID.randomUUID().toString(), name.trim().also { require(it.isNotEmpty()) }, color, avatar, type)
        updateProfile(profile)
        return profile
    }
    suspend fun updateProfile(profile: UserProfile, adminEnforcement: Boolean? = null) {
        require(profile.name.isNotBlank()) { "Enter a profile name." }
        UUID.fromString(profile.id)
        val accountId = requireNotNull(account.value)
        db.withTransaction {
            val row = dao.record(accountId, profile.id, "profile", profile.id)
            require(row?.deleted != true) { "This profile was deleted on another device. Create a new profile to continue." }
            val existing = row?.let { json.decodeFromString<UserProfile>(it.payload) }
            // Ordinary profile edits must not overwrite a newer PIN from another screen/device.
            mutate(UserScope(accountId, profile.id), "profile", profile.id,
                json.encodeToString(profile.copy(name = profile.name.trim(),
                    enforceUpdates = adminEnforcement ?: existing?.enforceUpdates,
                    pinVerifier = existing?.pinVerifier ?: profile.pinVerifier,
                    adminPinValue = if (existing?.pinVerifier != null) existing.adminPinValue else
                        profile.adminPinValue?.takeIf { ProfilePin.matchesStored(profile.pinVerifier, it) })))
        }
    }
    suspend fun setProfilePin(profileId: String, verifier: String, onlyIfUnset: Boolean = false, adminPinValue: String? = null): UserProfile = withEditLock {
        require(Regex("v1:[0-9a-f]{32}:[0-9a-f]{64}").matches(verifier))
        require(adminPinValue == null || ProfilePin.matchesStored(verifier, adminPinValue)) { "PIN copy does not match its verifier." }
        val accountId = requireNotNull(account.value)
        db.withTransaction {
            val row = requireNotNull(dao.record(accountId, profileId, "profile", profileId)?.takeUnless { it.deleted }) { "This profile is no longer available." }
            val current = json.decodeFromString<UserProfile>(row.payload)
            check(!onlyIfUnset || current.pinVerifier == null) { "This profile's password has changed. Reopen the profile." }
            val updated = current.copy(pinVerifier = verifier, adminPinValue = adminPinValue)
            mutate(UserScope(accountId, profileId), "profile", profileId, json.encodeToString(updated))
            updated
        }
    }
    suspend fun deleteProfile(profileId: String) = withEditLock {
        val accountId = requireNotNull(account.value)
        db.withTransaction {
            dao.profileRecords(accountId, profileId).filterNot { it.deleted }.forEach {
                mutate(UserScope(accountId, profileId), it.collection, it.recordId, it.payload, deleted = true)
            }
        }
        forgetViewer(UserScope(accountId, profileId), deleted = true)
    }
    private suspend fun scopedRecords(accountId: String, profileIds: Set<String>?, roster: List<SyncRecord>? = null): List<SyncRecord> {
        if (profileIds == null) return dao.records(accountId)
        return buildList {
            addAll(roster ?: dao.rosterRecords(accountId))
            profileIds.chunked(400).forEach { addAll(dao.profileContents(accountId, it)) }
        }
    }

    suspend fun snapshot(accountId: String, profileIds: Set<String>? = null): List<SyncRecord> = withEditLock { db.withTransaction {
        val records = scopedRecords(accountId, profileIds)
        val maps = dao.mappings(accountId)
        var redacted = false
        records.groupBy { it.profileId }.forEach { (id, owned) ->
            if (id.isBlank() || profileIds != null && id !in profileIds) return@forEach
            val owner = UserScope(accountId, id)
            if (redactPrivateViewing(owner, maps, privateViewingKeys(owner, maps), owned)) redacted = true
        }
        if (redacted) scopedRecords(accountId, profileIds) else records
    } }
    suspend fun backupLocalPreferences(accountId: String): List<UserLocalPreference> = withEditLock { db.withTransaction {
        dao.allPreferences(accountId).filter { it.name !in setOf("offline_media_downloads", "private_viewing_keys") }.map { row ->
            val values = portableBackupValuesLocked(UserScope(accountId, row.profileId), mapOf(row.name to row.value))
            row.copy(value = values.getValue(row.name))
        }
    } }

    internal suspend fun portableBackupValues(owner: UserScope?, values: Map<String, String>): Map<String, String> =
        withEditLock { db.withTransaction { portableBackupValuesLocked(owner, values) } }

    private suspend fun portableBackupValuesLocked(owner: UserScope?, values: Map<String, String>): Map<String, String> {
        val maps = owner?.let { dao.mappings(it.accountId) }.orEmpty()
        val keys = owner?.let { privateViewingKeys(it, maps, history = listOfNotNull(values["recently_played"])) }.orEmpty()
        return values.filterKeys { it != "private_viewing_keys" }.mapValues { (name, raw) ->
            if (name !in setOf("recently_played", "playback_progress", "recommendation_progress_v1")) raw
            else runCatching { JsonArray(json.parseToJsonElement(raw).jsonArray.filterNot { privateViewingEntry(name, it, maps, keys) }).toString() }.getOrDefault(raw)
        }
    }
    internal suspend fun <T> backupTransaction(block: suspend () -> T): T = withEditLock { db.withTransaction { block() } }

    internal fun validateBackup(records: List<SyncRecord>, preferences: List<UserLocalPreference>, mappings: List<LocalPortalMapping>) {
        mappings.forEach { require(it.localKey.isNotBlank()); UUID.fromString(it.portalId) }
        preferences.forEach { UUID.fromString(it.profileId); require(it.name.isNotBlank()) }
        records.forEach {
            if (it.profileId.isNotBlank()) UUID.fromString(it.profileId)
            require(it.recordId.isNotBlank() && it.collection.isNotBlank() && it.revision >= 0 && it.generation >= 0 && it.payload.length <= 1_000_000)
            json.parseToJsonElement(it.payload)
        }
    }

    suspend fun backupPortalMappings(accountId: String): List<LocalPortalMapping> = dao.mappings(accountId)
    suspend fun restoreLocalBackup(accountId: String, preferences: List<UserLocalPreference>, mappings: List<LocalPortalMapping>) = withEditLock { db.withTransaction {
        require(preferences.all { it.accountId == accountId } && mappings.all { it.accountId == accountId }) { "This backup belongs to another account." }
        mappings.forEach { UUID.fromString(it.portalId); dao.putMapping(it) }
        preferences.filter { it.name in SCOPED_KEYS && it.name !in setOf("offline_media_downloads", "private_viewing_keys") }.forEach { dao.putPreference(it) }
    } }
    suspend fun restoreBackupRecords(accountId: String, records: List<SyncRecord>) = withEditLock { db.withTransaction {
        require(records.all { it.accountId == accountId }) { "This backup belongs to another account." }
        records.forEach { item -> mutate(UserScope(accountId, item.profileId), item.collection, item.recordId, item.payload, item.deleted) }
        records.map { it.profileId }.distinct().filter { it.isNotBlank() }.forEach { rebuildPreferences(UserScope(accountId, it), dao.profileRecords(accountId, it)) }
    } }
    suspend fun pending(accountId: String): List<SyncRecord> = dao.pending(accountId).map { json.decodeFromString(it.record) }
    suspend fun acknowledge(accountId: String, mutationIds: Collection<String>) {
        mutationIds.chunked(400).forEach { dao.acknowledge(accountId, it) }
    }

    /** Explicit remote-wins replacement, including removal of local-only test mutations.
     * Device credentials, downloads, portal mappings and other viewers stay on this device. */
    internal suspend fun replaceProfileFromRemote(owner: UserScope, records: List<SyncRecord>) = withEditLock { db.withTransaction {
        require(scope.value == owner) { "The selected profile changed. Pull again for the current profile." }
        require(records.all { it.accountId == owner.accountId }) { "Remote data belongs to another account." }
        val incoming = records.filter { it.profileId == owner.profileId }
        require(incoming.any { it.collection == "profile" && it.recordId == owner.profileId }) {
            "This profile has no server copy. Local data is preserved."
        }
        require(incoming.all { it.revision >= 0 && it.generation >= 0 && it.payload.length <= 1_000_000 }) { "Invalid sync record." }
        val maps = dao.mappings(owner.accountId)
        val privateKeys = privateViewingKeys(owner, maps, incoming)
        val deletedProfile = incoming.any { it.collection == "profile" && it.recordId == owner.profileId && it.deleted }
        val queued = pending(owner.accountId).filter { it.profileId == owner.profileId }.map { it.mutationId }
        dao.deleteProfileRecords(owner.accountId, owner.profileId)
        incoming.forEach { record ->
            // A read-only pull must never enqueue privacy cleanup for a later upload.
            dao.put(if (!record.deleted && (deletedProfile && record.collection != "profile" || privateViewingRecord(record, maps, privateKeys)))
                record.copy(payload = "{}", deleted = true) else record)
        }
        acknowledge(owner.accountId, queued)
        rebuildPreferences(owner, dao.profileRecords(owner.accountId, owner.profileId), preserveDeviceOnly = false)
        if (deletedProfile) forgetViewer(owner, deleted = true)
    } }
    suspend fun merge(accountId: String, records: List<SyncRecord>) = withEditLock { db.withTransaction {
        require(records.all { it.accountId == accountId }) { "Remote data belongs to another account." }
        val roster = dao.rosterRecords(accountId)
        val contentOwners = buildSet {
            roster.filter { it.collection == "profile" && it.deleted }.forEach { add(it.recordId) }
            records.filter { it.profileId.isNotBlank() && (it.collection != "profile" || it.deleted) }.forEach { add(it.profileId) }
        }
        val current = scopedRecords(accountId, contentOwners, roster)
            .associateBy { Triple(it.profileId, it.collection, it.recordId) }.toMutableMap()
        val queuedBeforeMerge = pending(accountId)
        val pendingIds = queuedBeforeMerge.mapTo(mutableSetOf()) { it.mutationId }
        var revision = maxOf(dao.maxRevision(accountId), records.maxOfOrNull { it.revision } ?: 0L)
        val affected = mutableSetOf<UserScope>()
        val remoteWinners = mutableMapOf<Triple<String, String, String>, SyncRecord>()
        val maps = dao.mappings(accountId)
        val privateKeys = records.filter { it.profileId in contentOwners }.groupBy { it.profileId }.mapValues { (profileId, incoming) ->
            privateViewingKeys(UserScope(accountId, profileId), maps, incoming)
        }
        records.forEach { incoming ->
            require(incoming.revision >= 0 && incoming.generation >= 0 && incoming.payload.length <= 1_000_000) { "Invalid sync record." }
            val key = Triple(incoming.profileId, incoming.collection, incoming.recordId)
            if (remoteWinners[key]?.newerThan(incoming) != true) remoteWinners[key] = incoming
            val old = current[key]
            val remote = if (!incoming.deleted && privateViewingRecord(incoming, maps, privateKeys[incoming.profileId].orEmpty())) {
                if (old?.deleted == true && old.payload == "{}" && old.newerThan(incoming)) return@forEach
                // Never import another device's private viewing. Publish only an empty
                // deletion marker to remove an entry uploaded by an older app version.
                incoming.copy(payload = "{}", deleted = true, generation = incoming.generation + 1,
                    revision = ++revision, deviceId = deviceId, mutationId = UUID.randomUUID().toString()).also {
                    dao.enqueue(SyncOutbox(it.mutationId, accountId, json.encodeToString(it)))
                }
            } else incoming
            if (old != null && old.collection == "profile" && !old.deleted && !remote.deleted) {
                val winner = if (remote.newerThan(old)) remote else old
                val other = if (winner === remote) old else remote
                // No supported action removes a profile PIN. An older client or stale
                // metadata edit without that field must not erase a known password.
                val winnerPayload = json.parseToJsonElement(winner.payload).jsonObject
                val otherPayload = json.parseToJsonElement(other.payload).jsonObject
                val otherPin = otherPayload["pinVerifier"]
                    ?.takeIf { it is JsonPrimitive && it.isString && it.content.isNotBlank() }
                val winnerPin = winnerPayload["pinVerifier"]?.takeUnless { it == JsonNull }
                val restorePin = winnerPin == null && otherPin != null
                val otherValue = otherPayload["adminPinValue"]?.takeUnless { it == JsonNull }
                // A PIN copy belongs only to its matching verifier, never a different winning PIN.
                val restoreValue = otherValue != null && (restorePin || winnerPin == otherPin) &&
                    winnerPayload["adminPinValue"].let { it == null || it == JsonNull }
                // Older clients rewrite profile metadata without the Admin policy.
                val policy = otherPayload["enforceUpdates"]?.takeUnless { it == JsonNull }
                val restorePolicy = policy != null && winnerPayload["enforceUpdates"].let { it == null || it == JsonNull }
                if (restorePin || restoreValue || restorePolicy) {
                    var payload = winnerPayload.toMap()
                    if (restorePolicy) payload = payload + ("enforceUpdates" to requireNotNull(policy))
                    if (restorePin) payload = (payload - "adminPinValue") + ("pinVerifier" to requireNotNull(otherPin))
                    if (restoreValue) payload = payload + ("adminPinValue" to requireNotNull(otherValue))
                    val restored = winner.copy(payload = JsonObject(payload).toString(),
                        revision = ++revision, deviceId = deviceId, mutationId = UUID.randomUUID().toString())
                    dao.put(restored)
                    dao.enqueue(SyncOutbox(restored.mutationId, accountId, json.encodeToString(restored)))
                    current[key] = restored
                    affected += UserScope(accountId, restored.profileId)
                    return@forEach
                }
            }
            if (old != null && prefersPendingViewing(old, remote, pendingIds)) {
                // Rebase the uploading device's unsent viewing action after observing
                // the remote revision. Persist winner + outbox atomically for retries.
                val rebased = old.copy(payload = retainSyncedArtwork(json.parseToJsonElement(old.payload),
                    json.parseToJsonElement(remote.payload)).toString(), revision = ++revision, mutationId = UUID.randomUUID().toString())
                dao.put(rebased)
                dao.enqueue(SyncOutbox(rebased.mutationId, accountId, json.encodeToString(rebased)))
                current[key] = rebased
                if (rebased.payload != old.payload) affected += UserScope(accountId, old.profileId)
                return@forEach
            }
            if (old != null && !old.deleted && !remote.deleted && (old.collection in setOf("history", "favorites", "series") ||
                old.collection == "preferences" && torrentLibraryArtworkPreference(old.payload) && torrentLibraryArtworkPreference(remote.payload))) {
                val winner = if (remote.newerThan(old)) remote else old
                val other = if (winner === remote) old else remote
                val payload = json.parseToJsonElement(winner.payload)
                val retained = retainSyncedArtwork(payload, json.parseToJsonElement(other.payload))
                if (retained != payload) {
                    val repaired = winner.copy(payload = retained.toString(), revision = ++revision,
                        deviceId = deviceId, mutationId = UUID.randomUUID().toString())
                    dao.put(repaired)
                    dao.enqueue(SyncOutbox(repaired.mutationId, accountId, json.encodeToString(repaired)))
                    current[key] = repaired
                    affected += UserScope(accountId, repaired.profileId)
                    return@forEach
                }
            }
            if (old == null || remote.newerThan(old)) {
                dao.put(remote); current[key] = remote
                affected += UserScope(accountId, remote.profileId)
            }
        }
        val deletedProfiles = current.values.filter { it.collection == "profile" && it.deleted }.mapTo(mutableSetOf()) { it.recordId }
        // Another device can create a completely new child before seeing the profile deletion.
        // Apply the winning parent after the batch, regardless of the order of its records.
        if (deletedProfiles.isNotEmpty()) {
            current.entries.forEach { entry ->
                val child = entry.value
                if (child.profileId in deletedProfiles && child.collection != "profile" && !child.deleted) {
                    val removed = child.copy(payload = "{}", deleted = true, generation = child.generation + 1,
                        revision = ++revision, deviceId = deviceId, mutationId = UUID.randomUUID().toString())
                    dao.put(removed)
                    dao.enqueue(SyncOutbox(removed.mutationId, accountId, json.encodeToString(removed)))
                    entry.setValue(removed)
                    affected += UserScope(accountId, child.profileId)
                }
            }
        }
        // A validated remote winner proves older queued mutations for that same record are
        // superseded. Do not discard unrelated mutations or anything newer than the download.
        val superseded = queuedBeforeMerge.mapNotNull { pending ->
            val downloaded = remoteWinners[Triple(pending.profileId, pending.collection, pending.recordId)]
            if (downloaded != null && (downloaded.mutationId == pending.mutationId || downloaded.newerThan(pending))) pending.mutationId else null
        }
        superseded.chunked(400).forEach { dao.acknowledge(accountId, it) }
        if (affected.isNotEmpty()) {
            val byProfile = current.values.groupBy { it.profileId }
            affected.filter { it.profileId in contentOwners }.forEach { rebuildPreferences(it, byProfile[it.profileId].orEmpty()) }
        }
        deletedProfiles.forEach { forgetViewer(UserScope(accountId, it), deleted = true) }
    } }

    fun observeAdminVerifier(accountId: String) = dao.observeRecords(accountId).map { rows ->
        rows.firstOrNull { it.profileId.isBlank() && it.collection == "account" && it.recordId == "admin-access" && !it.deleted }
            ?.let { runCatching { Json.parseToJsonElement(it.payload).jsonObject["verifier"]?.jsonPrimitive?.content }.getOrNull() }
    }
    suspend fun setAdminVerifier(verifier: String) = withEditLock { db.withTransaction {
        require(Regex("v1:[0-9a-f]{32}:[0-9a-f]{64}").matches(verifier))
        val id = requireNotNull(account.value)
        mutate(UserScope(id, ""), "account", "admin-access", JsonObject(mapOf("verifier" to JsonPrimitive(verifier))).toString())
    } }

    internal suspend fun mutate(owner: UserScope, collection: String, recordId: String, payload: String, deleted: Boolean = false) {
        val revision = dao.maxRevision(owner.accountId) + 1L
        val prior = dao.record(owner.accountId, owner.profileId, collection, recordId)
        val generation = (prior?.generation ?: 0L) + if (prior != null && prior.deleted != deleted) 1L else 0L
        val record = SyncRecord(owner.accountId, owner.profileId, collection, recordId, payload, revision, deviceId, UUID.randomUUID().toString(), deleted, generation)
        dao.put(record)
        dao.enqueue(SyncOutbox(record.mutationId, owner.accountId, json.encodeToString(record)))
    }

    suspend fun registerPortal(accountId: String, profile: PortalProfile): String {
        val key = profile.cacheKey()
        // Playback asks for this identity on every episode. An existing mapping is
        // read-only: avoid queuing behind profile/sync edits and rebuilding the
        // complete preferences cache before the next stream can start.
        dao.portalId(accountId, key)?.let { return it }
        return withEditLock {
            db.withTransaction {
                dao.portalId(accountId, key) ?: run {
                    // Only built-in remotely provisioned slots have a universal identity. Editable names,
                    // usernames, MACs and URLs never determine a shared portal identity.
                    val configured = when (profile.portalType.name) {
                        "STALKER" -> RemoteCredentials.get("NIKTV_DEFAULT_PORTAL_URL").ifBlank { RemoteCredentials.get("NIKTV_DEFAULT_PORTAL") }
                        else -> RemoteCredentials.get("NIKTV_XTREAM_PORTAL_URL")
                    }
                    val builtin = configured.isNotBlank() && profile.portalUrl.trimEnd('/') == configured.trimEnd('/')
                    val id = if (builtin) stableUuid("niktv:$accountId:portal:${profile.portalType}") else UUID.randomUUID().toString()
                    dao.putMapping(LocalPortalMapping(accountId, key, id))
                    val records = dao.records(accountId)
                    records.filter { it.profileId.isNotBlank() && (it.payload.contains("portal:$id") || it.recordId.contains("portal:$id")) }
                        .map { it.profileId }.distinct().forEach { rebuildPreferences(UserScope(accountId, it), records) }
                    id
                }
            }
        }
    }
    suspend fun associatePortal(owner: UserScope, profile: PortalProfile) {
        val portalId = registerPortal(owner.accountId, profile)
        db.withTransaction {
            if (dao.record(owner.accountId, owner.profileId, "profile", owner.profileId)?.deleted == true) return@withTransaction
            if (dao.hasLiveRecord(owner.accountId, owner.profileId, "portals", portalId)) return@withTransaction
            mutate(owner, "portals", portalId, buildJsonObject {
                put("id", portalId); put("type", profile.portalType.name); put("name", profile.portalType.name.lowercase().replaceFirstChar { it.uppercase() })
                put("configuration", "device-private-configuration")
            }.toString())
        }
    }
    suspend fun removePortal(owner: UserScope, profile: PortalProfile) {
        val id = registerPortal(owner.accountId, profile)
        db.withTransaction { mutate(owner, "portals", id, "{}", true) }
    }
    fun portalAssociations(owner: UserScope): Flow<Set<String>> =
        dao.observePortalIds(owner.accountId, owner.profileId).map { it.toSet() }.distinctUntilChanged()
    suspend fun hasPortalAssociation(owner: UserScope, profile: PortalProfile): Boolean {
        val id = registerPortal(owner.accountId, profile)
        return dao.hasLiveRecord(owner.accountId, owner.profileId, "portals", id)
    }
    suspend fun mapPortal(owner: UserScope, portalId: String, profile: PortalProfile) {
        UUID.fromString(portalId)
        withEditLock { db.withTransaction {
            dao.putMapping(LocalPortalMapping(owner.accountId, profile.cacheKey(), portalId))
            rebuildPreferences(owner, dao.profileRecords(owner.accountId, owner.profileId))
        } }
    }
    internal suspend fun project(base: Preferences, owner: UserScope): Preferences = project(accountPreferences(base, owner.accountId), dao.preferences(owner.accountId, owner.profileId))
    internal fun accountPreferences(base: Preferences, accountId: String): Preferences = base.toMutablePreferences().apply {
        ACCOUNT_KEYS.forEach { name ->
            remove(stringPreferencesKey(name))
            base[stringPreferencesKey("account_${accountId}_$name")]?.let { this[stringPreferencesKey(name)] = it }
        }
    }.toPreferences()
    internal fun project(base: Preferences, values: List<UserLocalPreference>): Preferences = base.toMutablePreferences().apply {
        SCOPED_KEYS.forEach { remove(stringPreferencesKey(it)) }
        values.forEach { this[stringPreferencesKey(it.name)] = it.value }
    }.toPreferences()

    /** A transformed local snapshot and every record-level outbox change commit atomically. */
    internal suspend fun persist(owner: UserScope, before: Preferences, after: Preferences) = db.withTransaction {
        // Late playback callbacks can still hold a removed profile's immutable scope. Keep the
        // deletion authoritative and discard those writes instead of resurrecting child rows.
        if (dao.record(owner.accountId, owner.profileId, "profile", owner.profileId)?.deleted == true) return@withTransaction
        val maps = dao.mappings(owner.accountId)
        val privateKeys = privateViewingKeys(owner, maps, history = listOfNotNull(
            before[stringPreferencesKey("recently_played")], after[stringPreferencesKey("recently_played")]))
        SCOPED_KEYS.forEach { name ->
            val key = stringPreferencesKey(name)
            if (before[key] == after[key]) return@forEach
            val value = after[key]
            if (value == null) dao.deletePreference(owner.accountId, owner.profileId, name)
            else dao.putPreference(UserLocalPreference(owner.accountId, owner.profileId, name, value))
            if (name in LOCAL_ONLY_KEYS) return@forEach
            val oldEntries = entries(name, before[key], maps, privateKeys)
            val newEntries = entries(name, value, maps, privateKeys)
            val collection = collection(name)
            (oldEntries.keys + newEntries.keys).forEach { id ->
                if (oldEntries[id] != newEntries[id]) {
                    mutate(owner, collection, id, newEntries[id] ?: oldEntries.getValue(id), deleted = id !in newEntries)
                }
            }
        }
        redactPrivateViewing(owner, maps, privateKeys)
        Unit
    }

    internal suspend fun importPreferences(owner: UserScope, source: Preferences, migrationId: String) = withEditLock { db.withTransaction {
        if (dao.record(owner.accountId, "", "account", migrationId) != null) return@withTransaction
        val before = project(source, emptyList())
        val after = before.toMutablePreferences().apply {
            SCOPED_KEYS.forEach { name -> source[stringPreferencesKey(name)]?.let { this[stringPreferencesKey(name)] = it } }
        }
        persist(owner, before, after)
        mutate(UserScope(owner.accountId, ""), "account", migrationId, "{\"imported\":true}")
    } }

    private suspend fun rebuildPreferences(owner: UserScope, records: List<SyncRecord>, preserveDeviceOnly: Boolean = true) {
        val maps = dao.mappings(owner.accountId)
        val privateKeys = privateViewingKeys(owner, maps)
        val localPreferences = dao.preferences(owner.accountId, owner.profileId).associate { it.name to it.value }
        val grouped = records.filter { it.profileId == owner.profileId && !it.deleted && it.collection !in setOf("profile", "portals", "account") }
            .mapNotNull { runCatching { json.parseToJsonElement(it.payload).jsonObject }.getOrNull() }
            .groupBy { it["preference"]?.jsonPrimitive?.content.orEmpty() }
        SCOPED_KEYS.filterNot { it in LOCAL_ONLY_KEYS }.forEach { name ->
            val values = grouped[name].orEmpty()
            val value = when {
                name in LIST_KEYS -> {
                    val previous = runCatching { json.parseToJsonElement(localPreferences[name].orEmpty()).jsonArray }.getOrNull().orEmpty()
                    fun identity(item: JsonElement): String? = entries(name, JsonArray(listOf(item)).toString(), maps, privateKeys).keys.singleOrNull()
                    val indexed = previous.mapNotNull { item -> identity(item)?.let { it to item } }.toMap()
                    val restored = values.mapNotNull { value -> restoreLocal(value["entry"] ?: JsonNull, maps)?.let { item -> mergeLocalMediaMetadata(item, indexed[identity(item)]) } }
                    // Legacy v2/title keys and still-unmapped portal records stay on this device.
                    // They are never used as shared identity or discarded by unrelated sync.
                    val deviceOnly = if (preserveDeviceOnly) previous.filter { identity(it) == null } else emptyList()
                    if (restored.isEmpty() && deviceOnly.isEmpty()) null else JsonArray(restored + deviceOnly).toString()
                }
                values.isEmpty() -> null
                name in MAP_KEYS -> JsonObject(values.associate { restoreLocalText(it["mapKey"]!!.jsonPrimitive.content, maps) to (restoreLocal(it["entry"] ?: JsonNull, maps) ?: JsonNull) }).toString()
                else -> values.first()["entry"]?.jsonPrimitive?.content
            }
            if (value == null) dao.deletePreference(owner.accountId, owner.profileId, name)
            else dao.putPreference(UserLocalPreference(owner.accountId, owner.profileId, name, value))
        }
    }

    /** Register from the captured player before its first progress write. History
     * persistence can still be in flight when the initial player callback arrives. */
    internal suspend fun rememberPrivateViewing(owner: UserScope, recent: RecentItem) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val entry = json.encodeToJsonElement(recent)
            if (!privateHistory(entry, emptyList())) return@withContext
            withEditLock { db.withTransaction {
                privateViewingKeys(owner, dao.mappings(owner.accountId), history = listOf("[$entry]"))
            } }
            Unit
        }

    private fun privateHistory(entry: JsonElement, maps: List<LocalPortalMapping>): Boolean {
        val recent = runCatching { json.decodeFromJsonElement<RecentItem>(restoreLocal(entry, maps) ?: entry) }.getOrNull() ?: return false
        val type = when (recent.kind) {
            FavoriteKind.CHANNEL -> CatalogType.LIVE_TV
            FavoriteKind.MOVIE -> CatalogType.MOVIES
            else -> CatalogType.SERIES
        }
        return adultContentLabel(recent.categoryTitle.orEmpty()) ||
            listOfNotNull(recent.media, recent.lastPlayed, recent.series).any { item ->
                item.isAdult || adultContentLabel(item.title) ||
                    ParentalControls.adultCategory(context, recent.profileKey, type, item.portalCategoryId)
            }
    }

    /** Deny-list is device/profile-local and survives history clearing and category refresh. */
    private suspend fun privateViewingKeys(owner: UserScope, maps: List<LocalPortalMapping>,
        records: List<SyncRecord> = emptyList(), history: List<String> = emptyList()): Set<String> {
        val preferences = dao.preferenceRows(owner.accountId, owner.profileId, listOf("private_viewing_keys", "recently_played")).associate { it.name to it.value }
        val keys = runCatching { json.decodeFromString<Set<String>>(preferences["private_viewing_keys"].orEmpty()) }.getOrDefault(emptySet()).toMutableSet()
        val entries = (history + listOfNotNull(preferences["recently_played"]))
            .flatMap { runCatching { json.parseToJsonElement(it).jsonArray.toList() }.getOrDefault(emptyList()) } +
            records.filter { it.collection == "history" && !it.deleted }.mapNotNull {
                runCatching { json.parseToJsonElement(it.payload).jsonObject["entry"] }.getOrNull()
            }
        entries.filter { privateHistory(it, maps) }.forEach { entry ->
            val recent = json.decodeFromJsonElement<RecentItem>(restoreLocal(entry, maps) ?: entry)
            val type = when (recent.kind) {
                FavoriteKind.CHANNEL -> CatalogType.LIVE_TV
                FavoriteKind.MOVIE -> CatalogType.MOVIES
                else -> CatalogType.SERIES
            }
            keys += portableText(providerProgressKey(recent.profileKey, recent.lastPlayed ?: recent.media, type,
                if (type == CatalogType.SERIES) recent.series ?: recent.media else null), maps)
        }
        if (keys.isNotEmpty()) {
            val encoded = JsonArray(keys.sorted().map { JsonPrimitive(it) }).toString()
            if (preferences["private_viewing_keys"] != encoded) dao.putPreference(UserLocalPreference(
                owner.accountId, owner.profileId, "private_viewing_keys", encoded))
        }
        return keys
    }

    private fun privateViewingRecord(record: SyncRecord, maps: List<LocalPortalMapping>, keys: Set<String>): Boolean {
        val value = runCatching { json.parseToJsonElement(record.payload).jsonObject }.getOrNull() ?: return false
        val name = value["preference"]?.jsonPrimitive?.content
        val entry = value["entry"] ?: return false
        return name == "recently_played" && privateHistory(entry, maps) ||
            name in setOf("playback_progress", "recommendation_progress_v1") &&
            (entry as? JsonObject)?.get("key")?.jsonPrimitive?.content?.let { it in keys } == true
    }

    private suspend fun redactPrivateViewing(owner: UserScope, maps: List<LocalPortalMapping>, keys: Set<String>,
        records: List<SyncRecord>? = null): Boolean {
        val owned = records ?: dao.profileRecords(owner.accountId, owner.profileId)
        val protectedRecords = owned.filter { !it.deleted && privateViewingRecord(it, maps, keys) }
        protectedRecords.forEach { mutate(owner, it.collection, it.recordId, "{}", deleted = true) }
        return protectedRecords.isNotEmpty()
    }

    private fun privateViewingEntry(name: String, item: JsonElement, maps: List<LocalPortalMapping>, keys: Set<String>): Boolean =
        name == "recently_played" && privateHistory(item, maps) ||
            name in setOf("playback_progress", "recommendation_progress_v1") &&
            (item as? JsonObject)?.get("key")?.jsonPrimitive?.content?.let { portableText(it, maps) in keys } == true

    private fun entries(name: String, raw: String?, maps: List<LocalPortalMapping>, privateKeys: Set<String> = emptySet()): Map<String, String> {
        if (raw == null) return emptyMap()
        val value = runCatching { json.parseToJsonElement(raw) }.getOrElse { JsonPrimitive(raw) }
        fun wrap(entry: JsonElement, mapKey: String? = null): String = buildJsonObject {
            put("preference", name)
            if (mapKey != null) put("mapKey", portableText(mapKey, maps))
            put("entry", portable(entry, maps))
        }.toString()
        return when {
            name in LIST_KEYS && value is JsonArray -> value.filterNot { privateViewingEntry(name, it, maps, privateKeys) }.associate { item ->
                val obj = item as? JsonObject
                val localKey = when {
                    obj == null -> item.toString()
                    obj["key"] != null -> obj.getValue("key").jsonPrimitive.content
                    obj["media"] != null -> buildString {
                        val media = obj.getValue("media").jsonObject
                        append(obj["profileKey"]?.jsonPrimitive?.content.orEmpty()); append('|')
                        append(obj["kind"]?.jsonPrimitive?.content.orEmpty()); append('|')
                        append(media["id"]?.jsonPrimitive?.content.orEmpty())
                        if (obj["kind"]?.jsonPrimitive?.content == "EPISODE") {
                            append("|series:"); append((obj["series"] as? JsonObject)?.get("id")?.jsonPrimitive?.content.orEmpty())
                            append("|s:"); append(media["seasonNumber"])
                            append("|e:"); append(media["episodeNumber"])
                        }
                    }
                    obj["series"] != null -> "${obj["profileKey"]?.jsonPrimitive?.content.orEmpty()}|${obj["series"]?.jsonObject?.get("id")?.jsonPrimitive?.content.orEmpty()}"
                    else -> item.toString()
                }
                "$name:${portableText(localKey, maps)}" to wrap(item)
            }.filter { (id, payload) ->
                val unscopedLegacyProgress = name in setOf("playback_progress", "recommendation_progress_v1") &&
                    com.nikhil.niktv.model.CatalogType.entries.any { id.startsWith("$name:${it.name}:") }
                !unscopedLegacyProgress && !id.contains("progress-v2|") && !payload.contains("unmapped:local-only")
            }
            name in MAP_KEYS && value is JsonObject -> value.map { (id, item) -> "$name:${portableText(id, maps)}" to wrap(item, id) }.toMap().filterValues { !it.contains("unmapped:local-only") }
            else -> mapOf(name to wrap(JsonPrimitive(raw)))
        }
    }

    private fun portableText(value: String, maps: List<LocalPortalMapping>): String {
        var result = value
        maps.sortedByDescending { it.localKey.length }.forEach { result = result.replace(it.localKey, "portal:${it.portalId}") }
        // Unmapped credential-bearing identities remain device-only rather than being published.
        return if (result.contains("catalog-v5|") || result.contains("://") || Regex("(?i)(token=|password=|mac=)").containsMatchIn(result)) "unmapped:local-only" else result
    }
    private fun portable(value: JsonElement, maps: List<LocalPortalMapping>): JsonElement = when (value) {
        is JsonArray -> JsonArray(value.map { portable(it, maps) })
        is JsonObject -> JsonObject(value.filterKeys { it !in SECRET_FIELDS }.mapValues { (name, item) ->
            if (name in IDENTITY_FIELDS && item is JsonPrimitive && item.isString) JsonPrimitive(portableText(item.content, maps))
            else if (name == "logo" && portablePublicArtwork(item)) item
            else if (name in URL_FIELDS) JsonNull else portable(item, maps)
        })
        is JsonPrimitive -> if (value.isString && (value.content.contains("://") || Regex("(?i)(token=|password=|mac=)").containsMatchIn(value.content))) JsonNull else value
        else -> value
    }
    private fun restoreLocalText(value: String, maps: List<LocalPortalMapping>): String {
        var result = value
        maps.forEach { result = result.replace("portal:${it.portalId}", it.localKey) }
        return result
    }
    private fun restoreLocal(value: JsonElement, maps: List<LocalPortalMapping>): JsonElement? = when (value) {
        is JsonObject -> JsonObject(value.mapValues { (name, item) ->
            if (name in IDENTITY_FIELDS && item is JsonPrimitive && item.isString) JsonPrimitive(restoreLocalText(item.content, maps))
            else restoreLocal(item, maps) ?: JsonNull
        })
        is JsonArray -> JsonArray(value.mapNotNull { restoreLocal(it, maps) })
        else -> value
    }
    private fun mergeLocalMediaMetadata(remote: JsonElement, local: JsonElement?): JsonElement = when {
        // A history record is keyed by series, but its nested lastPlayed changes
        // episodes. Never combine that new identity with the old local command,
        // headers or DRM after the portable snapshot stripped those fields.
        remote is JsonObject && local is JsonObject && mediaIdentityChanged(remote, local) -> remote
        remote is JsonObject && local is JsonObject -> {
            val media = remote["id"] is JsonPrimitive && local["id"] is JsonPrimitive
            val preserved = SECRET_FIELDS + if (media) MEDIA_METADATA_FIELDS else emptySet()
            JsonObject((remote.keys + local.keys.filter { it in preserved }).associateWith { name ->
                val incoming = remote[name]
                val cached = local[name]
                when {
                    incoming == null -> cached ?: JsonNull
                    name in URL_FIELDS && incoming == JsonNull -> cached ?: incoming
                    // Default/unknown fields are often omitted by another device's
                    // serializer. They must not erase a locally resolved stream format,
                    // provider reference or confirmed artwork identity for the same item.
                    media && name in MEDIA_METADATA_FIELDS && missingMediaMetadata(incoming) -> cached ?: incoming
                    else -> mergeLocalMediaMetadata(incoming, cached)
                }
            })
        }
        else -> remote
    }
    private fun missingMediaMetadata(value: JsonElement): Boolean = value == JsonNull ||
        value is JsonPrimitive && value.isString && value.content.isBlank() || value is JsonArray && value.isEmpty()
    private fun mediaIdentityChanged(remote: JsonObject, local: JsonObject): Boolean {
        if (remote["id"] !is JsonPrimitive || local["id"] !is JsonPrimitive) return false
        return listOf("id", "seasonNumber", "episodeNumber", "portalSeasonId", "portalEpisodeId", "externalTmdbId").any { name ->
            val incoming = (remote[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            val cached = (local[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            incoming != null && cached != null && incoming != cached
        }
    }
    private fun collection(name: String): String = when (name) {
        "favorites" -> "favorites"; "recently_played" -> "history"; "playback_progress" -> "progress"; "watched_series" -> "series"; else -> "preferences"
    }

    companion object {
        private val instances = mutableMapOf<String, UserSyncStore>()
        @Synchronized fun get(context: Context): UserSyncStore = instances.getOrPut(context.applicationContext.filesDir.absolutePath) { UserSyncStore(context.applicationContext) }
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        const val DEFAULTS_MARKER = "defaults-initialized"
        fun defaultProfileId(accountId: String, type: UserProfileType): String = stableUuid("niktv:$accountId:default:$type")
        private fun stableUuid(value: String): String = UUID.nameUUIDFromBytes(value.toByteArray(Charsets.UTF_8)).toString()
        internal val LIST_KEYS = setOf("favorites", "saved_playback_combinations", "recently_played", "playback_progress", "watched_series", "recent_searches", "requested_recommendations_v1", "recommendation_progress_v1")
        internal val MAP_KEYS = setOf("category_filters", "remembered_series_seasons", "browse_layouts", "tmdb_dashboard_sections", "dismissed_recommendations_v1", "portable_preferences")
        internal val LOCAL_ONLY_KEYS = setOf("offline_media_downloads", "local_user_preferences", "private_viewing_keys")
        internal val SCOPED_KEYS = LIST_KEYS + MAP_KEYS + LOCAL_ONLY_KEYS + "series_start_season"
        internal val ACCOUNT_KEYS = setOf("saved_profiles", "saved_sessions", "active_profile", "active_session", "active_profile_identity", "playback_urls", "tmdb_iptv_mappings", "paged_search_results", "episode_season_caches")
        private val SECRET_FIELDS = setOf("password", "token", "macAddress", "serialNumber", "username", "storageIdentity", "usesConfiguredStalkerDefaults", "portalUrl", "sourceUrl", "url", "endpointUrl", "streamRequestHeaders", "streamDrm", "alternateTarget")
        private val URL_FIELDS = setOf("command", "logo", "licenseUri")
        private val MEDIA_METADATA_FIELDS = URL_FIELDS + setOf("description", "externalTmdbId", "streamType",
            "seasonNumber", "episodeNumber", "portalSeasonId", "portalEpisodeId", "portalCategoryId",
            "channelNumber", "epgChannelId", "catchupAvailable", "episodeAirDate", "episodeAddedAtMillis",
            "vodSeriesContainer", "cast", "contentLanguage", "contentGenres")
        private val IDENTITY_FIELDS = setOf("profileKey", "key")
    }
}

/** Projects the selected user into the old typed DataStore API. Existing callers retain their
 * serialized names; viewing mutations are redirected into transactional Room records/outbox. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class UserScopedPreferences(
    private val base: DataStore<Preferences>,
    private val users: UserSyncStore,
    private val fixedScope: UserScope? = null,
) : DataStore<Preferences> {
    private fun owner(): UserScope? = fixedScope ?: users.selectedScope.value
    override val data: Flow<Preferences> = if (fixedScope != null) {
        combine(base.data, users.dao.observePreferences(fixedScope.accountId, fixedScope.profileId)) { raw, scoped -> users.project(users.accountPreferences(raw, fixedScope.accountId), scoped) }
    } else combine(users.selectedScope, users.selectedAccount) { selected, account -> selected to account }.flatMapLatest { (selected, account) ->
        when {
            selected != null -> combine(base.data, users.dao.observePreferences(selected.accountId, selected.profileId)) { raw, scoped -> users.project(users.accountPreferences(raw, selected.accountId), scoped) }
            account != null -> base.data.map { raw -> users.project(users.accountPreferences(raw, account), emptyList()) }
            else -> base.data
        }
    }
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = updateOwnedData({ true }, transform)
    internal suspend fun updateOwnedData(owns: () -> Boolean, transform: suspend (Preferences) -> Preferences): Preferences {
        val captured = owner()
        val capturedAccount = captured?.accountId ?: users.selectedAccount.value
        if (capturedAccount == null) return base.updateData { before ->
            if (!owns()) throw kotlinx.coroutines.CancellationException("Portal changed")
            transform(before).also { if (!owns()) throw kotlinx.coroutines.CancellationException("Portal changed") }
        }
        return users.withEditLock {
            val raw = base.data.first()
            val before = if (captured == null) users.project(users.accountPreferences(raw, capturedAccount), emptyList()) else users.project(raw, captured)
            val after = transform(before)
            if (captured != null) users.persist(captured, before, after)
            base.updateData { latest ->
                if (!owns()) throw kotlinx.coroutines.CancellationException("Portal changed")
                latest.toMutablePreferences().apply {
                (before.asMap().keys + after.asMap().keys).filter { it.name !in UserSyncStore.SCOPED_KEYS && before.asMap()[it] != after.asMap()[it] }.forEach { key ->
                    val value = after.asMap()[key]
                    val target = if (key.name in UserSyncStore.ACCOUNT_KEYS) "account_${capturedAccount}_${key.name}" else key.name
                    if (value == null) remove(stringPreferencesKey(target))
                    else when (value) { is String -> this[stringPreferencesKey(target)] = value; is Int -> this[intPreferencesKey(target)] = value }
                }
            }.toPreferences() }
            after
        }
    }
}
