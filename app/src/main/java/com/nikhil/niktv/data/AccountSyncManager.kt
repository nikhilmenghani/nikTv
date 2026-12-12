package com.nikhil.niktv.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import org.json.JSONObject

data class AccountSyncState(
    val accountId: String? = null,
    val login: String? = null,
    val initialized: Boolean = false,
    val syncing: Boolean = false,
    val message: String = "Connect your GitHub account to get started.",
    val error: String? = null,
    val reconnectRequired: Boolean = false,
)

/** One connection/sync mutex also makes rotation, switching and disconnect atomic with uploads. */
class AccountSyncManager private constructor(context: Context) {
    private val context = context.applicationContext
    private val vault = AccountTokenVault(context)
    private val prefs = vault.preferences
    private val store = UserSyncStore.get(context)
    private val mutex = Mutex()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncRequests = AccountSyncRequests(syncScope) { accountId ->
        try { syncForAccount(accountId, requireRetry = false) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { mutex.withLock {
            if (prefs.getString("accountId", null) == accountId) failed(error)
        } }
    }
    private val mutableState = MutableStateFlow(AccountSyncState())
    val state: StateFlow<AccountSyncState> = mutableState.asStateFlow()
    private val profileSyncCache = ProfileSyncCache()
    private val debugPrefs = context.getSharedPreferences("niktv_debug_sync", Context.MODE_PRIVATE)
    private val mutablePullOnly = MutableStateFlow(debugPullOnlyEnabled(
        stored = debugPrefs.getBoolean("manual_pull_only", false)))
    val manualPullOnly: StateFlow<Boolean> = mutablePullOnly.asStateFlow()

    /** Device-only setting. Serialize mode changes with all uploads already in progress. */
    fun requestManualPullOnly(enabled: Boolean): Job = syncScope.launch { mutex.withLock {
        if (!com.nikhil.niktv.BuildConfig.DEBUG) return@withLock
        check(debugPrefs.edit().putBoolean("manual_pull_only", enabled).commit())
        mutablePullOnly.value = enabled
        prefs.getString("accountId", null)?.let { accountId -> runCatching { cancelWork(accountId) } }
        mutableState.value = mutableState.value.copy(error = null, message = if (enabled)
            "Manual pull only. Local edits will not upload." else "Normal sync. Local changes can upload on sync.")
    } }

    private fun automaticSyncAllowed() = !manualPullOnly.value && automaticAccountSyncEnabled()

    private fun githubTransport(token: String, readOnly: Boolean = manualPullOnly.value) = GitHubSyncTransport(token,
        commitMessage = currentDeviceSyncCommitMessage(context), profileCache = profileSyncCache,
        readOnly = readOnly)

    /** Restore the last successful local account without waiting for a network request. */
    suspend fun restoreCachedAccount(): AccountSyncState {
        awaitSetupRecovery(context)
        val live = mutableState.value
        if (live.accountId?.toLongOrNull()?.let { it > 0 } == true &&
            live.accountId == store.selectedAccount.value) return live
        return mutex.withLock {
            withContext(Dispatchers.IO) { restoreCachedAccountLocked(vault.token().isNotBlank()) }
        }
    }

    private suspend fun restoreCachedAccountLocked(tokenAvailable: Boolean): AccountSyncState {
        val accountId = prefs.getString("accountId", null)
        val login = prefs.getString("login", null)
        val restored = cachedAccountState(accountId, login,
            accountId != null && isInitialized(accountId),
            accountId != null && prefs.getBoolean("reconnect:$accountId", false), tokenAvailable)
        if (accountId == null) {
            // Authentication can be cleared before a process interruption. This only
            // deactivates selection; all account rows and queued changes remain intact.
            if (store.selectedAccount.value != null) store.disconnect()
        } else if (accountId.toLongOrNull()?.let { it > 0 } == true) {
            if (store.selectedAccount.value != accountId) store.selectAccount(accountId)
            RemoteCredentials.activateAccount(context, accountId, login.orEmpty())
            cancelLegacySyncWork(accountId)
        }
        mutableState.value = restored
        return restored
    }

    suspend fun connect(token: String) = mutex.withLock {
        awaitSetupRecovery(context)
        withContext(Dispatchers.IO) {
            if (token.isBlank()) {
                mutableState.value = mutableState.value.copy(error = "Enter a GitHub personal access token.")
                return@withContext
            }
            mutableState.value = mutableState.value.copy(syncing = true, error = null, message = "Validating GitHub token…")
            try {
                val transport = githubTransport(token.trim())
                val identity = transport.identity()
                val previous = prefs.getString("accountId", null)
                val previousToken = if (previous == identity.accountId) vault.token() else ""
                RemoteCredentials.activateAccount(context, identity.accountId, identity.login)
                RemoteCredentials.replaceAccountToken(context, previousToken, token.trim())
                if (previous != identity.accountId) {
                    previous?.let(::cancelWork)
                    store.selectAccount(identity.accountId)
                }
                GitHubBackupManager(context).adoptLegacyAccountSettings(identity.login)
                // Validated identity is saved even when the network interrupts bootstrap, but it is
                // never marked initialized until merge AND upload have succeeded.
                vault.save(token.trim(), identity.accountId, identity.login)
                mutableState.value = AccountSyncState(identity.accountId, identity.login,
                    initialized = isInitialized(identity.accountId), syncing = true, message = "Preparing private niktv-data repository…")
                val repository = transport.bootstrap(identity)
                if (manualPullOnly.value) {
                    val message = pullCaptured(transport, repository, identity.accountId, store.selectedScope.value)
                    successful(identity, message)
                } else {
                    transport.checkWrite(repository)
                    syncCaptured(transport, repository, identity.accountId)
                    successful(identity)
                }
            } catch (cancelled: CancellationException) { interrupted(); throw cancelled }
            catch (error: Exception) { failed(error) }
        }
    }

    suspend fun launchSync() = mutex.withLock {
        if (!automaticSyncAllowed()) return@withLock
        awaitSetupRecovery(context)
        withContext(Dispatchers.IO) {
            val token = vault.token()
            val cached = restoreCachedAccountLocked(token.isNotBlank())
            val accountId = cached.accountId ?: return@withContext
            if (accountId.toLongOrNull()?.let { it > 0 } != true || token.isBlank()) return@withContext
            mutableState.value = cached.copy(syncing = true, error = null, message = "Syncing account…")
            runSavedSync(accountId, token)
        }
    }

    suspend fun syncNow() {
        if (manualPullOnly.value) pullProfileNow(store.selectedScope.value) else syncForAccount(null)
    }

    /** Explicit UI requests belong to the account manager, so closing Settings or
     * recreating an Activity cannot interrupt an upload after it has started. */
    fun requestManualSync(): Job? = if (manualPullOnly.value) {
        val owner = store.selectedScope.value
        syncScope.launch { pullProfileNow(owner) }
    } else requestAccountSync()
    fun requestLaunchSync(): Job? = requestAutomaticSync()

    /** Password changes are durable before uploading; Dev pull-only behavior is preserved. */
    fun requestProfileSync(accountId: String): Job? = requestAutomaticSync(accountId)

    /** Opening a disabled person's editor reads only that person's managed settings. */
    internal suspend fun refreshManagedProfileIfDisabled(owner: UserScope, read: suspend () -> RemoteAccount = {
        val token = vault.token().ifBlank { throw IOException("Reconnect GitHub to load profile settings.") }
        val transport = githubTransport(token, readOnly = true)
        val identity = transport.identity()
        require(identity.accountId == owner.accountId) { "Reconnect the correct GitHub account." }
        transport.fetch(transport.bootstrap(identity), owner.accountId, setOf(owner.profileId))
    }) = withContext(Dispatchers.IO) {
        check(store.selectedAccount.value == owner.accountId) { "The account changed. Reopen profile settings." }
        if (owner.profileId in store.enabledProfileIds(owner.accountId)) return@withContext
        mutex.withLock {
            val accountId = owner.accountId
            fun checkOwner() = check(store.selectedAccount.value == accountId &&
                prefs.getString("accountId", null) == accountId) { "The account changed. Reopen profile settings." }
            if (prefs.getString("accountId", null) == null) return@withLock // local-only setup
            checkOwner()
            if (owner.profileId in store.enabledProfileIds(accountId)) return@withLock
            val cacheMarker = "managed-settings:$accountId:${owner.profileId}"
            val remote = try {
                if (prefs.getLong("retryAfter:$accountId", 0) > System.currentTimeMillis())
                    throw IOException("GitHub requested a pause.")
                read().document
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: IOException) {
                checkOwner()
                val cached = prefs.getBoolean(cacheMarker, false) ||
                    store.dao.profileRecords(accountId, owner.profileId).any { it.isManagedProfileConfiguration() } ||
                    store.pending(accountId).any { it.collection == "profile" && it.profileId == owner.profileId && !it.deleted }
                if (cached) return@withLock
                throw IOException("This device needs to download this profile's settings. Check the GitHub connection and retry.", error)
            }
            require(remote.accountId == accountId && remote.records.all { it.accountId == accountId })
            val rows = remote.records.filter { it.profileId == owner.profileId &&
                (it.isManagedProfileConfiguration() || it.collection == "profile" && it.recordId == owner.profileId) }
            store.withEditLock {
                checkOwner()
                if (rows.isNotEmpty()) store.merge(accountId, rows)
                check(store.dao.hasLiveRecord(accountId, owner.profileId, "profile", owner.profileId)) { "This profile is no longer available." }
                prefs.edit().putBoolean(cacheMarker, true).apply()
            }
        }
    }

    /** A missing cache must not let a second Dev device overwrite an existing Admin PIN. */
    suspend fun adminVerifierForUnlock(accountId: String): String? = mutex.withLock { withContext(Dispatchers.IO) {
        require(store.selectedAccount.value == accountId && prefs.getString("accountId", null) == accountId)
        store.observeAdminVerifier(accountId).first()?.let { return@withContext it }
        val token = vault.token()
        require(token.isNotBlank()) { "Connect GitHub in Dev to verify Admin setup." }
        val transport = githubTransport(token, readOnly = true)
        val identity = transport.identity()
        require(identity.accountId == accountId)
        val records = transport.fetchAdminAccess(transport.bootstrap(identity), accountId)
        require(store.selectedAccount.value == accountId)
        store.merge(accountId, records)
        store.observeAdminVerifier(accountId).first()
    } }

    /** Explicit Admin edits sync configuration even in Dev pull-only mode. History remains excluded. */
    fun requestAdminConfigurationSync(accountId: String): Job = syncScope.launch {
        mutex.withLock {
            if (store.selectedAccount.value != accountId || prefs.getString("accountId", null) != accountId) return@withLock
            withContext(Dispatchers.IO) {
                val token = vault.token()
                if (token.isBlank()) { failed(IllegalStateException("Reconnect GitHub to upload Admin changes.")); return@withContext }
                mutableState.value = mutableState.value.copy(syncing = true, error = null, message = "Syncing profile settings...")
                try {
                    val transport = githubTransport(token, readOnly = false)
                    val identity = transport.identity()
                    require(identity.accountId == accountId) { "Reconnect the correct GitHub account." }
                    val repository = transport.bootstrap(identity)
                    require(store.selectedAccount.value == accountId && prefs.getString("accountId", null) == accountId)
                    syncCaptured(transport, repository, accountId, managementOnly = true)
                    successful(identity, "Profile settings synced.")
                } catch (cancelled: CancellationException) { interrupted(); throw cancelled }
                catch (failure: Exception) { failed(failure) }
            }
        }
    }

    /** Read-only, including in Dev: a missing local password is not proof that GitHub has none. */
    internal suspend fun profileForPasswordCheck(accountId: String, profileId: String): UserProfile = mutex.withLock {
        withContext(Dispatchers.IO) {
            require(prefs.getString("accountId", null) == accountId && store.selectedAccount.value == accountId)
            fun missing(): Nothing = throw IllegalStateException("This profile is unavailable. Return to profiles and retry.")
            val local = store.profiles.first().firstOrNull { it.id == profileId } ?: missing()
            if (local.pinVerifier != null) return@withContext local
            val token = vault.token()
            require(token.isNotBlank()) { "Reconnect GitHub to check this profile's password." }
            val transport = githubTransport(token, readOnly = true)
            val identity = transport.identity()
            require(identity.accountId == accountId) { "Reconnect the correct GitHub account." }
            val repository = transport.bootstrap(identity)
            val roster = transport.fetchProfileRoster(repository, accountId)
            val remote = roster.firstOrNull { it.recordId == profileId } ?: missing()
            if (remote.deleted) missing()
            require(store.selectedAccount.value == accountId)
            store.merge(accountId, roster)
            store.profiles.first().firstOrNull { it.id == profileId } ?: missing()
        }
    }

    /** Called only after the episode's history mutation is durable. Never borrow a
     * different account's token if playback finishes while accounts are switching. */
    fun requestEpisodeSync(scope: UserScope): Job? = requestAutomaticSync(scope.accountId)

    fun requestPlaybackSync(scope: UserScope): Job? = requestAutomaticSync(scope.accountId)

    private fun requestAutomaticSync(accountId: String? = null): Job? =
        if (automaticSyncAllowed()) {
            if (com.nikhil.niktv.BuildConfig.DEBUG) android.util.Log.i("NikTvSyncTiming", "automatic_requested")
            requestAccountSync(accountId)
        } else null

    private fun requestAccountSync(expectedAccountId: String? = null): Job? {
        val capturedAccountId = prefs.getString("accountId", null)
            ?.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true } ?: return null
        if (expectedAccountId != null && expectedAccountId != capturedAccountId) return null
        return syncRequests.request(capturedAccountId)
    }

    internal suspend fun syncForAccount(expectedAccountId: String?, requireRetry: Boolean = expectedAccountId != null) = mutex.withLock {
        // Also guard requests queued before the device switched to pull-only mode.
        if (manualPullOnly.value || (requireRetry && !automaticSyncAllowed())) return@withLock
        awaitSetupRecovery(context)
        withContext(Dispatchers.IO) {
            val accountId = prefs.getString("accountId", null) ?: return@withContext
            if (expectedAccountId != null && expectedAccountId != accountId) return@withContext
            if (requireRetry && !retryNeeded(accountId)) return@withContext
            val token = vault.token()
            if (mutableState.value.accountId != accountId || store.selectedAccount.value != accountId) {
                restoreCachedAccountLocked(token.isNotBlank())
            }
            if (token.isBlank()) {
                restoreCachedAccountLocked(tokenAvailable = false)
                return@withContext
            }
            mutableState.value = mutableState.value.copy(syncing = true, error = null, message = "Syncing account…")
            runSavedSync(accountId, token)
        }
    }

    private suspend fun pullProfileNow(owner: UserScope?) = mutex.withLock {
        if (!com.nikhil.niktv.BuildConfig.DEBUG || !manualPullOnly.value) return@withLock
        awaitSetupRecovery(context)
        withContext(Dispatchers.IO) {
            val accountId = prefs.getString("accountId", null) ?: return@withContext
            if (owner != null && (owner.accountId != accountId || owner != store.selectedScope.value)) return@withContext
            val token = vault.token()
            if (token.isBlank()) { restoreCachedAccountLocked(false); return@withContext }
            mutableState.value = mutableState.value.copy(syncing = true, error = null, message = "Pulling server profile…")
            try {
                val transport = githubTransport(token)
                val identity = transport.identity()
                require(identity.accountId == accountId) { "The token belongs to another account. Reconnect before pulling." }
                val repository = transport.bootstrap(identity)
                val message = pullCaptured(transport, repository, accountId, owner)
                successful(identity, message)
            } catch (cancelled: CancellationException) { interrupted(); throw cancelled }
            catch (error: Exception) { failed(error) }
        }
    }

    private suspend fun pullCaptured(transport: GitHubSyncTransport, repository: SyncRepository,
        accountId: String, owner: UserScope?): String {
        val downloaded = transport.fetch(repository, accountId, setOfNotNull(owner?.profileId))
        require(downloaded.document.accountId == accountId && downloaded.document.records.all { it.accountId == accountId }) {
            "Remote records belong to another account. Local data is preserved."
        }
        if (owner == null) {
            // On the chooser, refresh only the roster so a profile can be selected first.
            store.merge(accountId, downloaded.document.records.filter { it.collection == "profile" })
            return "Profiles downloaded. Select a profile, then pull it in Settings. No changes uploaded."
        }
        store.replaceProfileFromRemote(owner, downloaded.document.records)
        return "Profile replaced with server copy. No changes uploaded."
    }

    private suspend fun runSavedSync(accountId: String, token: String) {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        if (com.nikhil.niktv.BuildConfig.DEBUG) android.util.Log.i("NikTvSyncTiming", "network_sync_started")
        try {
            val until = prefs.getLong("retryAfter:$accountId", 0)
            if (until > System.currentTimeMillis()) throw SyncFailure("GitHub requested a pause. Changes are saved locally and will retry automatically.", retryable = true, retryAfterMillis = until - System.currentTimeMillis())
            val transport = githubTransport(token)
            val identity = transport.identity()
            if (identity.accountId != accountId) throw SyncFailure("The saved token belongs to a different GitHub account. Reconnect to switch accounts safely.", reconnect = true)
            RemoteCredentials.activateAccount(context, identity.accountId, identity.login)
            val repository = transport.bootstrap(identity)
            if (!isInitialized(accountId)) transport.checkWrite(repository)
            syncCaptured(transport, repository, accountId)
            successful(identity)
        } catch (cancelled: CancellationException) { interrupted(); throw cancelled }
        catch (error: Exception) { failed(error) }
        finally {
            if (com.nikhil.niktv.BuildConfig.DEBUG) android.util.Log.i("NikTvSyncTiming",
                "network_sync_finished elapsedMs=${android.os.SystemClock.elapsedRealtime() - startedAt}")
        }
    }

    private suspend fun syncCaptured(transport: GitHubSyncTransport, repository: SyncRepository, accountId: String, managementOnly: Boolean = false) {
        if (managementOnly) require(store.selectedAccount.value == accountId)
        else if (store.selectedAccount.value != accountId) store.selectAccount(accountId)
        fun replicas(files: Set<String>): Pair<SyncLocalReplica, SyncRemoteReplica> {
            val local = object : SyncLocalReplica {
                override suspend fun merge(records: List<SyncRecord>) = store.merge(accountId, records)
                override suspend fun prepare(emptyRemoteAccount: Boolean) {
                    if (managementOnly) return
                    if (emptyRemoteAccount) store.initializeDefaults(accountId)
                    ProfileStore(context).migrateLegacy(accountId, assignToFamily = emptyRemoteAccount)
                    ProfileStore(context).migrateLegacyPlaybackTiming(accountId)
                    syncConfigurationReference(accountId, repository.owner)
                }
                override suspend fun snapshot() = store.snapshot(accountId, files)
                override suspend fun pending() = store.pending(accountId)
                override suspend fun acknowledge(ids: Collection<String>) = store.acknowledge(accountId, ids)
            }
            val remote = object : SyncRemoteReplica {
                override suspend fun fetch() = transport.fetch(repository, accountId, files)
                override suspend fun upload(document: AccountDocument, sha: String?) = transport.upload(repository, document, sha)
            }
            return local to remote
        }
        synchronizeAccount(accountId, replicas = {
            scopedSyncReplicas({ if (managementOnly) emptySet() else store.enabledProfileIds(accountId) },
                { store.pending(accountId) }, { store.dao.deletedProfileIds(accountId).toSet() }, ::replicas)
        }) { message -> mutableState.value = mutableState.value.copy(message = message) }
    }
    private suspend fun syncConfigurationReference(accountId: String, login: String) {
        val existing = store.dao.record(accountId, "", "account", "configuration-reference")?.takeUnless { it.deleted }
        if (existing == null && RemoteCredentials.configured(context) && RemoteCredentials.owner(context).equals(login, ignoreCase = true)) {
            val reference = JSONObject().put("owner", RemoteCredentials.owner(context))
                .put("repository", RemoteCredentials.repository(context)).put("path", RemoteCredentials.filePath(context)).toString()
            store.db.withTransaction { store.mutate(UserScope(accountId, ""), "account", "configuration-reference", reference) }
        } else if (existing != null && !RemoteCredentials.configured(context)) {
            // This only supplies a reference to the existing private configuration mechanism.
            // Credentials themselves remain encrypted on-device and are never part of sync.
            val reference = runCatching { JSONObject(existing.payload) }.getOrNull() ?: return
            val owner = reference.optString("owner")
            val repository = reference.optString("repository")
            val path = reference.optString("path")
            if (owner.isBlank() || repository.isBlank() || path.isBlank()) return
            runCatching {
                RemoteCredentials.saveConnection(context, vault.token(), owner, repository, path)
                RemoteCredentials.refresh(context, force = true)
            }.onFailure { if (it is CancellationException) throw it }
        }
    }
    private fun successful(identity: SyncIdentity, message: String = "Up to date") {
        check(prefs.edit().putBoolean("initialized:${identity.accountId}", true)
            .putBoolean("reconnect:${identity.accountId}", false).remove("retryAfter:${identity.accountId}")
            .putBoolean("retryNeeded:${identity.accountId}", false)
            .putLong("lastSync:${identity.accountId}", System.currentTimeMillis()).commit())
        mutableState.value = AccountSyncState(identity.accountId, identity.login, initialized = true, message = message)
        cancelLegacySyncWork(identity.accountId)
    }

    private fun interrupted() {
        mutableState.value = mutableState.value.copy(syncing = false, message = "Sync interrupted. Local changes remain queued.")
    }

    private fun failed(error: Exception) {
        val failure = error as? SyncFailure
        val accountId = prefs.getString("accountId", null)
        val reconnect = failure?.reconnect == true
        val retryable = isRetryableSyncError(error)
        if (accountId != null && reconnect) prefs.edit().putBoolean("reconnect:$accountId", true).commit()
        if (accountId != null) prefs.edit().putBoolean("retryNeeded:$accountId", retryable).commit()
        if (accountId != null && failure?.retryAfterMillis != null && failure.retryAfterMillis > 0) {
            prefs.edit().putLong("retryAfter:$accountId", System.currentTimeMillis() + failure.retryAfterMillis).commit()
        }
        // Never display IOException messages containing URLs or provider credentials.
        val message = when {
            failure != null -> failure.message
            error is IOException -> "Could not reach GitHub. Check your connection and retry. Your changes are saved locally."
            error is IllegalArgumentException || error is IllegalStateException -> error.message?.takeIf { !it.contains("://") } ?: "Could not complete account setup. Retry after checking your connection."
            else -> "Could not complete sync. Your local data is preserved. Retry or reconnect."
        }
        mutableState.value = mutableState.value.copy(syncing = false, error = message,
            message = if (accountId != null && isInitialized(accountId)) "Local data available" else "Setup incomplete",
            initialized = accountId != null && isInitialized(accountId), reconnectRequired = reconnect ||
                accountId?.let { prefs.getBoolean("reconnect:$it", false) } == true)
        if (accountId != null && retryable) requestSync("retry")
    }

    suspend fun disconnect() = mutex.withLock {
        withContext(Dispatchers.IO) {
            prefs.getString("accountId", null)?.let(::cancelWork)
            vault.clear()
            store.disconnect()
            RemoteCredentials.disconnect(context)
            mutableState.value = AccountSyncState(message = "Disconnected. Connect to restore your account’s local and remote profiles.")
        }
    }

    /** Ordinary changes remain local until app opening or manual sync. Only a transient
     * failure of an explicitly started sync may arrange its own network-constrained retry. */
    fun requestSync(reason: String, immediate: Boolean = false) {
        if (!automaticSyncAllowed() || !allowsScheduledSync(reason)) return
        val accountId = prefs.getString("accountId", null) ?: return
        if (!retryNeeded(accountId) || !prefs.contains("ciphertext") || prefs.getBoolean("reconnect:$accountId", false)) return
        val request = OneTimeWorkRequestBuilder<AccountSyncWorker>()
            .setInputData(workDataOf("accountId" to accountId, "trigger" to "retry")).addTag(tag(accountId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(accountSyncRetryDelay(prefs.getLong("retryAfter:$accountId", 0), System.currentTimeMillis()), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork("niktv-sync-retry:$accountId", ExistingWorkPolicy.KEEP, request)
    }

    private fun cancelLegacySyncWork(accountId: String) {
        runCatching {
            val work = WorkManager.getInstance(context)
            if (!automaticSyncAllowed()) work.cancelUniqueWork("niktv-sync-retry:$accountId")
            listOf("periodic", "progress", "edits", "flush", "catchup").forEach {
                work.cancelUniqueWork("niktv-sync-$it:$accountId")
            }
        }
    }

    internal fun authenticatedAccount(): String? = prefs.getString("accountId", null)
    internal suspend fun hasPending(accountId: String): Boolean {
        val enabled = store.enabledProfileIds(accountId)
        return store.pending(accountId).any { it.profileId.isBlank() || it.collection == "profile" || it.profileId in enabled }
    }
    internal fun retryNeeded(accountId: String): Boolean = prefs.getBoolean("retryNeeded:$accountId", false)
    private fun isInitialized(accountId: String) = prefs.getBoolean("initialized:$accountId", false)
    private fun cancelWork(accountId: String) {
        WorkManager.getInstance(context).cancelAllWorkByTag(tag(accountId))
        WorkManager.getInstance(context).cancelUniqueWork("niktv-github-settings-backup")
    }
    private fun tag(accountId: String) = "niktv-account:$accountId"

    companion object {
        @Volatile private var instance: AccountSyncManager? = null
        fun get(context: Context): AccountSyncManager = instance ?: synchronized(this) {
            instance ?: AccountSyncManager(context).also { instance = it }
        }
    }
}

class AccountSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Older periodic/playback jobs may survive an upgrade. They cannot initiate sync.
        if (!automaticAccountSyncEnabled()) return Result.success()
        if (inputData.getString("trigger") != "retry") return Result.success()
        awaitSetupRecovery(applicationContext)
        val manager = AccountSyncManager.get(applicationContext)
        val accountId = inputData.getString("accountId") ?: return Result.success()
        if (accountId != manager.authenticatedAccount() || !manager.retryNeeded(accountId)) return Result.success()
        manager.syncForAccount(accountId)
        return if (!manager.state.value.reconnectRequired && manager.retryNeeded(accountId)) Result.retry() else Result.success()
    }
}

/** Distribution identity also excludes performance Dev builds, whose debugger flag is disabled. */
internal fun automaticAccountSyncEnabled(applicationId: String = com.nikhil.niktv.BuildConfig.APPLICATION_ID,
    diagnosticOptIn: Boolean = com.nikhil.niktv.BuildConfig.DEBUG && com.nikhil.niktv.BuildConfig.PLAYBACK_SYNC_DIAGNOSTICS): Boolean =
    applicationId == "com.nikhil.niktv" || (diagnosticOptIn && applicationId == "com.nikhil.niktv.debug")

internal fun allowsScheduledSync(reason: String): Boolean = reason == "retry"

internal fun accountSyncRetryDelay(deadline: Long, now: Long): Long = maxOf(30_000L, deadline - now)

internal fun isRetryableSyncError(error: Exception): Boolean = when (error) {
    is SyncFailure -> error.retryable && !error.reconnect
    is IOException -> true
    else -> false
}

internal fun debugPullOnlyEnabled(debug: Boolean = com.nikhil.niktv.BuildConfig.DEBUG, stored: Boolean): Boolean = debug && stored

internal fun cachedAccountState(accountId: String?, login: String?, initialized: Boolean,
    reconnect: Boolean, tokenAvailable: Boolean): AccountSyncState {
    if (accountId == null) return AccountSyncState()
    if (accountId.toLongOrNull()?.let { it > 0 } != true) return AccountSyncState(
        reconnectRequired = true, error = "Reconnect to restore your saved account. Local data is preserved.")
    val needsReconnect = reconnect || !tokenAvailable
    return AccountSyncState(accountId, login, initialized = initialized,
        message = when {
            needsReconnect -> "Reconnect to GitHub. Local data is preserved."
            initialized -> "Local data available"
            else -> "Setup incomplete. Retry to finish connecting your account."
        },
        error = when {
            !tokenAvailable -> "Your saved token could not be opened. Reconnect to keep using this account."
            reconnect -> "Your GitHub connection needs attention. Reconnect to continue syncing."
            else -> null
        }, reconnectRequired = needsReconnect)
}
