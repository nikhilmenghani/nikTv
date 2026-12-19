package com.nikhil.niktv.torrent

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.work.*
import com.nikhil.niktv.data.*
import kotlinx.coroutines.*
import org.json.JSONObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class TorrentDownloadJob(
    val id: String, val identity: String, val title: String, val source: String,
    val fileIndex: Int, val fileName: String, val sizeBytes: Long, val owner: UserScope,
    val state: String = "queued", val bytes: Long = 0, val error: String? = null,
    val genericFile: Boolean = false, val outputUri: String? = null,
    val seeders: Int = 0, val leechers: Int = 0, val bytesPerSecond: Long = 0,
    val generation: Long = 0, val workId: String = id, val destinationPath: String = "NikTV",
    val publicationName: String? = null, val parentJobId: String? = null, val cleanupPending: Boolean = false,
    val setup: TorrentDownloadSetup? = null, val streamCacheKey: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val extension get() = fileName.substringAfterLast('.', if (genericFile) "bin" else "mp4").lowercase()
        .takeIf { it.matches(Regex("[a-z0-9]{1,12}")) } ?: "bin"
    val outputName get() = "$id.$extension"
}

/** Device-local ownership records. Source URLs never enter synced profile metadata or WorkData. */
internal fun TorrentDownloadJob.samePayload(input: String, file: TorrentVideoFile): Boolean {
    if (file.index != fileIndex || file.name != fileName || file.sizeBytes != sizeBytes) return false
    if (source == input) return true
    val hash = torrentMagnetHash(source) ?: return false
    return hash == torrentMagnetHash(input)
}

internal object TorrentOfflineDownloads {
    const val PREFIX = "torrent-download:"
    private val lock = Any()
    private val active = mutableMapOf<String, Long>()
    private val controls = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private val cancelled = mutableSetOf<String>()
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun enqueue(context: Context, identity: String, title: String, source: String,
        fileIndex: Int, fileName: String, sizeBytes: Long, owner: UserScope,
        genericFile: Boolean = false, destinationPath: String = "NikTV", publicationName: String? = null, parentJobId: String? = null,
        setup: TorrentDownloadSetup? = null,
        register: (suspend (OfflineDownloadHandle) -> Unit)? = null,
        seedPartial: ((File) -> Unit)? = null): OfflineDownloadHandle = withContext(Dispatchers.IO) {
        require(identity.isNotBlank() && identity.length <= 2048 && source.length <= 65536)
        val localFixture = com.nikhil.niktv.BuildConfig.DEBUG && context.packageName.endsWith(".regression") &&
            TorrentDownloadWorker.regressionOptions?.allowLocalDescriptor == true && Uri.parse(source).scheme == "file"
        require(localFixture || TorrentDescriptorStore.owns(context, source) || source.startsWith("magnet:?", true) || Uri.parse(source).scheme?.lowercase() in setOf("http", "https")) { "Choose a magnet or HTTPS torrent source" }
        require(fileName.isNotBlank() && fileName.length <= 4096 && (sizeBytes > 0 || setup != null && sizeBytes == 0L))
        val id = UUID.randomUUID()
        val job = TorrentDownloadJob(id.toString(), identity, title.take(200), source, fileIndex, fileName, sizeBytes, owner,
            genericFile = genericFile, destinationPath = validatedTorrentDownloadDirectory(destinationPath),
            publicationName = publicationName?.take(200), parentJobId = parentJobId?.let { requireNotNull(validId(it)) }, setup = setup)
        val handle = OfflineDownloadHandle(requestId = PREFIX + id, fileType = if (setup == null) job.extension.uppercase() else "")
        try {
            seedPartial?.invoke(File(context.filesDir, "torrent_partial/$id"))
            synchronized(lock) { save(context, job) }
            register?.invoke(handle)
        } catch (failure: Exception) {
            synchronized(lock) { AtomicFile(File(context.filesDir, "torrent_download_jobs/$id.json")).delete() }
            deletePartial(context, job.id)
            throw failure
        }
        try { schedule(context, job) }
        catch (error: Exception) {
            update(context, job.id, "failed", error = "Could not queue download", generation = job.generation)
            throw error
        }
        handle
    }

    private val streaming = mutableSetOf<String>()

    /** No worker, second swarm or second copy while playback owns the stream. */
    internal fun attachStream(context: Context, job: TorrentDownloadJob) = synchronized(lock) {
        require(job.streamCacheKey != null && job.state == "paused")
        val previous = load(context, job.id)
        if (previous != null && previous != job) return@synchronized false
        if (job.id in cancelled || !streaming.add(job.id)) return@synchronized false
        save(context, job)
        true
    }

    internal fun detachStream(id: String) = synchronized(lock) { streaming.remove(id) }

    internal fun recordStream(context: Context, job: TorrentDownloadJob, bytes: Long, verified: File?): Boolean = synchronized(lock) {
        val latest = load(context, job.id) ?: return@synchronized false
        if (latest.generation != job.generation || latest.state != "paused" || job.id !in streaming ||
            latest.streamCacheKey != job.streamCacheKey || job.id in cancelled) return@synchronized false
        if (verified != null) {
            TorrentStreamCache.promote(context, job, verified)
            save(context, latest.copy(state = "complete", bytes = job.sizeBytes))
            return@synchronized false
        }
        if (latest.bytes != bytes) save(context, latest.copy(bytes = bytes.coerceIn(0L, latest.sizeBytes)))
        true
    }

    fun info(context: Context, requestId: String): OfflineDownloadInfo {
        val job = load(context, requestId.removePrefix(PREFIX)) ?: return OfflineDownloadInfo(OfflineDownloadStatus.MISSING)
        if (synchronized(lock) { job.id in cancelled }) return OfflineDownloadInfo(OfflineDownloadStatus.FAILED)
        if (job.state == "complete") return if (completedUri(context, job) != null) OfflineDownloadInfo(OfflineDownloadStatus.COMPLETE, 100f, job.sizeBytes, job.sizeBytes)
            else OfflineDownloadInfo(OfflineDownloadStatus.MISSING)
        if (job.streamCacheKey != null && job.state == "paused") {
            val live = synchronized(lock) { job.id in streaming }
            val bytes = if (live || TorrentStreamCache.cachedFile(context, job) != null) job.bytes else 0L
            return OfflineDownloadInfo(if (live) OfflineDownloadStatus.DOWNLOADING else OfflineDownloadStatus.PAUSED,
                (bytes * 100.0 / job.sizeBytes).toFloat().coerceIn(0f, 99f), bytes, job.sizeBytes)
        }
        val state = when (job.state) {
            "failed", "cancelled", "stopped" -> OfflineDownloadStatus.FAILED
            "paused" -> OfflineDownloadStatus.PAUSED
            "downloading", "publishing" -> OfflineDownloadStatus.DOWNLOADING
            else -> OfflineDownloadStatus.QUEUED
        }
        if (job.setup != null) return job.preparationInfo(state)
        return OfflineDownloadInfo(state, (job.bytes.toDouble() * 100 / job.sizeBytes).toFloat().coerceIn(0f, 99f), job.bytes, job.sizeBytes,
            job.seeders, job.leechers, job.bytesPerSecond, retryMessage = job.error?.takeIf { state == OfflineDownloadStatus.QUEUED })
    }

    fun playableUri(context: Context, requestId: String): String? {
        val job = load(context, requestId.removePrefix(PREFIX)) ?: return null
        if (job.genericFile) return null
        return completedUri(context, job)
    }
    fun jobs(context: Context, owner: UserScope): List<TorrentDownloadJob> =
        File(context.filesDir, "torrent_download_jobs").listFiles().orEmpty()
            .filter { it.extension == "json" }
            .mapNotNull { load(context, it.nameWithoutExtension) }
            .filter { it.owner == owner && (it.state != "cancelled" || it.cleanupPending) }
            .sortedWith(compareByDescending<TorrentDownloadJob> { it.createdAtMillis }.thenBy { it.id })

    /** Parent recovery includes paused/stopped/removal tombstones, even before onQueued journaled a handle. */
    fun children(context: Context, parentId: String, owner: UserScope): List<TorrentDownloadJob> {
        require(validId(parentId) != null)
        return File(context.filesDir, "torrent_download_jobs").listFiles().orEmpty()
            .filter { it.name.endsWith(".json") || it.name.endsWith(".json.bak") }
            .map { it.name.removeSuffix(".bak").removeSuffix(".json") }.distinct()
            .mapNotNull { load(context, it) }.filter { it.parentJobId == parentId && it.owner == owner }
    }

    /** A worker may never outlive its owning parent/account, including process-death recovery. */
    internal fun ensureParentActive(context: Context, job: TorrentDownloadJob) {
        val parentId = job.parentJobId ?: return
        val parent = SeriesDownloadJobs.store(context).get(parentId)
        if (torrentSeriesChildMayRun(job, parent, UserSyncStore.get(context).selectedAccount.value)) return
        synchronized(lock) {
            load(context, job.id)?.takeIf { it.generation == job.generation &&
                it.state !in setOf("complete", "cancelled", "paused", "stopped") }?.let {
                save(context, it.copy(state = if (parent?.state == SeriesDownloadState.CANCELLED) "stopped" else "paused",
                    generation = it.generation + 1, bytesPerSecond = 0, error = "Resume this series from Offline downloads."))
            }
        }
        throw CancellationException("The series download is no longer active")
    }

    fun files(context: Context, owner: UserScope): List<TorrentDownloadJob> = jobs(context, owner).filter { it.genericFile }

    fun storedBytes(context: Context, job: TorrentDownloadJob): Long =
        (if (job.outputUri != null && TorrentDownloadExport.exists(context, job.outputUri, job.sizeBytes)) job.sizeBytes else 0) +
        TorrentStreamCache.allocatedBytes(ownedOutput(context, job)) +
            TorrentStreamCache.allocatedBytes(File(context.filesDir, "torrent_partial/${job.id}"))

    fun fileUri(context: Context, job: TorrentDownloadJob): Uri? {
        val saved = load(context, job.id) ?: return null
        if (saved.owner != job.owner) return null
        val uri = completedUri(context, saved)?.let(Uri::parse) ?: return null
        if (uri.scheme == "content") return uri
        val file = File(uri.path.orEmpty())
        return androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun remove(context: Context, requestId: String, onComplete: () -> Unit = {}) {
        val id = validId(requestId.removePrefix(PREFIX)) ?: return onComplete()
        val app = context.applicationContext
        cleanup.launch {
            try {
                removeOwned(app, id, parentId = null, owner = null)
            } catch (_: Exception) {
                // The tombstone retains the output URI for another cleanup attempt.
            } finally {
                onComplete()
            }
        }
    }

    /** Series deletion must report a failure before its parent gives up ownership. */
    suspend fun removeSeriesChild(context: Context, childId: String, parentId: String, owner: UserScope,
        cancelWork: (Context, String) -> Unit = ::cancelScheduledWork) =
        withContext(Dispatchers.IO) { removeOwned(context, childId, parentId, owner, cancelWork) }

    /** A profile library keeps its reference until the owned payload and export have been removed. */
    suspend fun removeForOwner(context: Context, requestId: String, owner: UserScope, unfinishedStreamOnly: Boolean = false) = withContext(Dispatchers.IO) {
        require(requestId.startsWith(PREFIX))
        removeOwned(context, requestId.removePrefix(PREFIX), parentId = null, owner = owner, unfinishedStreamOnly = unfinishedStreamOnly)
    }

    private fun cancelScheduledWork(context: Context, workId: String) {
        WorkManager.getInstance(context.applicationContext).cancelWorkById(UUID.fromString(workId)).result.get(10, TimeUnit.SECONDS)
    }

    private suspend fun removeOwned(context: Context, id: String, parentId: String?, owner: UserScope?,
        cancelWork: (Context, String) -> Unit = ::cancelScheduledWork, unfinishedStreamOnly: Boolean = false) {
        val control = controls.computeIfAbsent(requireNotNull(validId(id))) { kotlinx.coroutines.sync.Mutex() }
        control.lock()
        try {
            val job = synchronized(lock) {
                val current = load(context, id)
                if (parentId != null) require(current?.parentJobId == parentId) { "This download belongs to another series" }
                if (current == null) {
                    // A stale reference can be removed, but an unreadable journal or
                    // private payload still needs its ownership record recovered.
                    val journal = File(context.filesDir, "torrent_download_jobs/$id.json")
                    val outputs = File(context.filesDir, "torrent_downloads")
                    check(!journal.exists() && !File(journal.path + ".bak").exists() && !File(journal.path + ".new").exists() &&
                        !File(context.filesDir, "torrent_partial/$id").exists() &&
                        (!outputs.exists() || outputs.list()?.none { it.startsWith("$id.") } == true)) {
                        "Could not read the torrent download ownership record"
                    }
                    return
                }
                require(owner == null || current.owner == owner) { "This download belongs to another profile" }
                if (unfinishedStreamOnly) check(current.streamCacheKey != null &&
                    current.state in setOf("paused", "stopped") && current.id !in streaming) {
                    "This stream is active or has become an offline download."
                }
                current.copy(state = "cancelled", source = "", generation = current.generation + 1,
                    bytesPerSecond = 0, cleanupPending = true).also {
                    save(context, it)
                    cancelled.add(id)
                }
            }
            cancelWork(context, job.workId)
            awaitWriter(id)
            // A writer already inside publication can journal a failed cleanup
            // before releasing. Read its final URI after the drain.
            val stopped = requireNotNull(load(context, id))
            stopped.outputUri?.let { SeriesDownloadFiles.deleteUri(context, it) }
            if (job.streamCacheKey != null) {
                TorrentStreamCache.cancelPromotion(context, job)
                TorrentStreamCache.clearPlayedFile(context, "${job.owner.accountId}|${job.owner.profileId}",
                    job.streamCacheKey.substringAfterLast('_'), job.fileName, job.sizeBytes)
            }
            val output = ownedOutput(context, job)
            check(!output.exists() || output.delete()) { "Could not remove the offline download" }
            deletePartial(context, id)
            check(!File(context.filesDir, "torrent_partial/$id").exists()) { "Could not remove the partial download" }
            synchronized(lock) {
                save(context, stopped.copy(outputUri = null, bytes = 0, cleanupPending = false))
                cancelled.remove(id)
            }
        } finally { control.unlock() }
    }

    private suspend fun awaitWriter(id: String) {
        val drained = withTimeoutOrNull(60_000) {
            while (synchronized(lock) { id in active }) delay(25)
            true
        }
        check(drained == true) {
            "The torrent transfer is still closing. Try again."
        }
    }

    /** Pause/cancel retain verified pieces; removal is the separate destructive operation. */
    suspend fun pause(context: Context, requestId: String, owner: UserScope) = control(context, requestId, owner, "paused")
    suspend fun cancel(context: Context, requestId: String, owner: UserScope) = control(context, requestId, owner, "stopped")

    private suspend fun control(context: Context, requestId: String, owner: UserScope, state: String) = withContext(Dispatchers.IO) {
        val control = controls.computeIfAbsent(requireNotNull(validId(requestId.removePrefix(PREFIX)))) { kotlinx.coroutines.sync.Mutex() }
        control.lock()
        try {
            val job = persistControl(context, requestId, owner, state) ?: return@withContext
            cancelScheduledWork(context, job.workId)
        } finally { control.unlock() }
    }

    internal fun persistControl(context: Context, requestId: String, owner: UserScope, state: String): TorrentDownloadJob? = synchronized(lock) {
        require(state in setOf("paused", "stopped"))
        val current = owned(context, requestId, owner)
        if (current.state in setOf("complete", "cancelled")) return@synchronized null
        current.copy(state = state, generation = current.generation + 1, bytesPerSecond = 0).also { save(context, it) }
    }

    suspend fun resume(context: Context, requestId: String, owner: UserScope): Unit =
        resume(context, requestId, owner, scheduled = { workId ->
            val work = WorkManager.getInstance(context.applicationContext)
                .getWorkInfoById(UUID.fromString(workId)).get(10, TimeUnit.SECONDS)
            work != null && !work.state.isFinished
        }, enqueue = { schedule(context, it) })

    internal suspend fun resume(context: Context, requestId: String, owner: UserScope,
        scheduled: (String) -> Boolean, enqueue: (TorrentDownloadJob) -> Unit): Unit = withContext(Dispatchers.IO) {
        val control = controls.computeIfAbsent(requireNotNull(validId(requestId.removePrefix(PREFIX)))) { kotlinx.coroutines.sync.Mutex() }
        control.lock()
        try {
            val previous = synchronized(lock) { owned(context, requestId, owner) }
            if (previous.state in setOf("complete", "cancelled")) return@withContext
            check(previous.setup?.choices.isNullOrEmpty()) { "Choose a file first" }
            if (previous.state !in setOf("paused", "stopped", "failed")) {
                // A crash between saving the journal and enqueueing the work leaves
                // an apparently queued job with no worker. Keep a live attempt intact.
                if (scheduled(previous.workId)) return@withContext
            }
            // An old native engine must finish closing before the same cache can reopen.
            awaitWriter(previous.id)
            val next = synchronized(lock) {
                val current = owned(context, requestId, owner)
                if (current.generation != previous.generation || current.state in setOf("complete", "cancelled")) return@withContext
                if (current.streamCacheKey != null) TorrentStreamCache.cachedFile(context, current, take = true)
                current.copy(state = "queued", streamCacheKey = null, generation = current.generation + 1,
                    workId = UUID.randomUUID().toString(), error = null, bytesPerSecond = 0).also { save(context, it) }
            }
            try { enqueue(next) }
            catch (error: Exception) {
                synchronized(lock) { load(context, next.id)?.takeIf { it.generation == next.generation }
                    ?.let { save(context, it.copy(state = "paused", error = "Could not resume download")) } }
                throw error
            }
        } finally { control.unlock() }
    }

    private fun owned(context: Context, requestId: String, owner: UserScope): TorrentDownloadJob =
        requireNotNull(load(context, requestId.removePrefix(PREFIX))).also { require(it.owner == owner) { "Download belongs to another profile" } }

    private fun schedule(context: Context, job: TorrentDownloadJob) {
        val work = OneTimeWorkRequestBuilder<TorrentDownloadWorker>().setId(UUID.fromString(job.workId))
            .apply {
                if (job.parentJobId == null) setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            .setInputData(workDataOf(TorrentDownloadWorker.KEY_JOB to job.id, TorrentDownloadWorker.KEY_GENERATION to job.generation))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(com.nikhil.niktv.data.DownloadPolicy(context).network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context.applicationContext).enqueue(work).result.get(10, TimeUnit.SECONDS)
    }

    internal fun claim(context: Context, id: String, generation: Long? = null): TorrentDownloadJob? = synchronized(lock) {
        load(context, id)?.takeIf { it.generation == (generation ?: it.generation) &&
            it.state !in setOf("paused", "stopped", "cancelled") &&
            id !in cancelled && id !in active }?.also { active[id] = it.generation }
    }

    internal fun update(context: Context, id: String, state: String, bytes: Long = -1, error: String? = null,
        seeders: Int = 0, leechers: Int = 0, bytesPerSecond: Long = 0, generation: Long? = null) = synchronized(lock) {
        load(context, id)?.takeIf { torrentDownloadWorkerMayUpdate(it, generation ?: active[id] ?: it.generation) }?.let {
            save(context, it.copy(state = state, bytes = if (bytes < 0) it.bytes else bytes.coerceIn(0, it.sizeBytes), error = error,
                seeders = seeders, leechers = leechers, bytesPerSecond = bytesPerSecond))
        }
    }

    internal fun commitPreparation(context: Context, job: TorrentDownloadJob, next: TorrentDownloadJob) = synchronized(lock) {
        val current = load(context, job.id)
        if (current == null || !torrentDownloadWorkerMayUpdate(current, job.generation) || current.setup != job.setup)
            throw CancellationException("Preparation no longer active")
        save(context, next)
    }

    suspend fun chooseFile(context: Context, request: String, owner: UserScope, index: Int) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val job = owned(context, request, owner)
            val setup = requireNotNull(job.setup)
            check(job.state == "paused")
            val choice = setup.choices.single { it.index == index }
            save(context, job.copy(setup = setup.copy(selected = choice, choices = emptyList())))
        }
        resume(context, request, owner)
    }

    internal fun recoverCompleted(context: Context, job: TorrentDownloadJob, checkActive: () -> Unit = {}): String? {
        val latest = load(context, job.id) ?: return null
        if (!torrentDownloadWorkerMayPublish(latest, job.generation) || synchronized(lock) { job.id in cancelled }) return null
        if (latest.state == "complete" && latest.outputUri != null) return completedUri(context, latest)
        val file = ownedOutput(context, latest)
        if (!file.isFile || file.length() != latest.sizeBytes) return null
        return exportCompleted(context, latest, file, checkActive)
    }

    internal fun publish(context: Context, job: TorrentDownloadJob, verified: File, checkActive: () -> Unit): String {
      ensureParentActive(context, job)
      val output = synchronized(lock) {
        check(job.id !in cancelled && load(context, job.id)?.let { torrentDownloadWorkerMayUpdate(it, job.generation) } == true) { "Download paused or cancelled" }
        val partial = File(context.filesDir, "torrent_partial/${job.id}").canonicalFile
        require(verified.canonicalPath.startsWith(partial.path + File.separator) && verified.isFile && verified.length() == job.sizeBytes)
        val output = ownedOutput(context, job)
        output.parentFile?.mkdirs()
        check(!output.exists() && verified.renameTo(output)) { "Could not finish the offline video" }
        save(context, job.copy(state = "publishing", bytes = job.sizeBytes, error = null))
        output
      }
      return exportCompleted(context, job, output, checkActive)
    }

    /** Keep the verified private copy until the public URI and completion record are durable. */
    private fun exportCompleted(context: Context, job: TorrentDownloadJob, file: File, checkActive: () -> Unit): String {
        var pendingUri = job.outputUri
        try {
            val uri = TorrentDownloadExport.publish(context, job, file, checkActive) { pending -> synchronized(lock) {
                pendingUri = pending
                ensureParentActive(context, job)
                val latest = requireNotNull(load(context, job.id))
                check(torrentDownloadWorkerMayPublish(latest, job.generation) && job.id !in cancelled) { "Download paused or cancelled" }
                save(context, latest.copy(state = "publishing", outputUri = pending, bytes = job.sizeBytes))
            } }
            synchronized(lock) {
                checkActive()
                ensureParentActive(context, job)
                val latest = requireNotNull(load(context, job.id))
                check(torrentDownloadWorkerMayPublish(latest, job.generation) && job.id !in cancelled) { "Download paused or cancelled" }
                save(context, latest.copy(state = "complete", outputUri = uri, bytes = job.sizeBytes,
                    error = null, seeders = 0, leechers = 0, bytesPerSecond = 0))
                file.delete()
            }
            return uri
        } catch (error: Throwable) {
            val remaining = pendingUri?.takeUnless { runCatching { SeriesDownloadFiles.deleteUri(context, it) }.isSuccess }
            synchronized(lock) { load(context, job.id)?.let { save(context, it.copy(outputUri = remaining,
                state = if (job.state == "complete" && torrentDownloadWorkerMayPublish(it, job.generation)) "complete" else it.state)) } }
            throw error
        }
    }

    fun migrateCompleted(context: Context, owner: UserScope) {
        jobs(context, owner).filter { (it.state == "complete" && it.outputUri == null && it.streamCacheKey == null) ||
            (it.state == "publishing" && it.source.isBlank()) }.forEach { job ->
            val claimed = claim(context, job.id) ?: return@forEach
            try { runCatching { recoverCompleted(context, claimed) } }
            finally { release(context, claimed.id, removePartial = false) }
        }
    }

    private fun completedUri(context: Context, job: TorrentDownloadJob): String? {
        if (job.state != "complete") return null
        job.outputUri?.let { return it.takeIf { TorrentDownloadExport.exists(context, it, job.sizeBytes) } }
        if (job.streamCacheKey != null) return TorrentStreamCache.offlineFile(context, job)?.let { Uri.fromFile(it).toString() }
        return ownedOutput(context, job).takeIf { it.isFile && it.length() == job.sizeBytes }?.let { Uri.fromFile(it).toString() }
    }

    internal fun release(context: Context, id: String, removePartial: Boolean) = synchronized(lock) {
        active.remove(id)
        if (removePartial || id in cancelled || load(context, id)?.state == "cancelled") deletePartial(context, id)
    }

    private fun ownedOutput(context: Context, job: TorrentDownloadJob): File = File(context.filesDir, "torrent_downloads/${job.outputName}")
    private fun deletePartial(context: Context, id: String) {
        if (validId(id) == null) return
        val root = File(context.filesDir, "torrent_partial").canonicalFile
        File(root, id).canonicalFile.takeIf { it.parentFile == root }?.deleteRecursively()
    }
    private fun validId(id: String): String? = runCatching { UUID.fromString(id).toString().takeIf { it == id } }.getOrNull()
    internal fun load(context: Context, id: String): TorrentDownloadJob? = synchronized(lock) {
        validId(id) ?: return null
        runCatching {
            val record = AtomicFile(File(context.filesDir, "torrent_download_jobs/$id.json"))
            val json = JSONObject(record.openRead().bufferedReader().use { it.readText() })
            // Older records have no creation time. Freeze their current order on the next write.
            val createdAt = json.optLong("createdAtMillis").takeIf { it > 0 } ?: record.baseFile.lastModified()
            TorrentDownloadJob(id, json.getString("identity"), json.getString("title"), json.getString("source"),
                json.getInt("fileIndex"), json.getString("fileName"), json.getLong("sizeBytes"),
                UserScope(json.getString("accountId"), json.getString("profileId")), json.optString("state", "queued"), json.optLong("bytes"), json.optString("error").takeIf(String::isNotBlank),
                json.optBoolean("genericFile", false), json.optString("outputUri").takeIf(String::isNotBlank),
                json.optInt("seeders"), json.optInt("leechers"), json.optLong("bytesPerSecond"),
                json.optLong("generation"), json.optString("workId", id),
                validatedTorrentDownloadDirectory(json.optString("destinationPath", "NikTV")),
                json.optString("publicationName").takeIf(String::isNotBlank),
                json.optString("parentJobId").takeIf(String::isNotBlank)?.let { requireNotNull(validId(it)) },
                json.optBoolean("cleanupPending"), json.optString("setup").takeIf(String::isNotBlank)
                    ?.let { Json.decodeFromString<TorrentDownloadSetup>(it) },
                json.optString("streamCacheKey").takeIf(String::isNotBlank), createdAt)
        }.getOrNull()
    }
    private fun save(context: Context, job: TorrentDownloadJob) {
        require(validId(job.id) != null)
        val root = File(context.filesDir, "torrent_download_jobs").apply { mkdirs() }
        val atomic = AtomicFile(File(root, "${job.id}.json"))
        val json = JSONObject().put("identity", job.identity).put("title", job.title).put("source", job.source)
            .put("createdAtMillis", job.createdAtMillis)
            .put("fileIndex", job.fileIndex).put("fileName", job.fileName).put("sizeBytes", job.sizeBytes)
            .put("accountId", job.owner.accountId).put("profileId", job.owner.profileId).put("state", job.state)
            .put("bytes", job.bytes).put("error", job.error.orEmpty()).put("genericFile", job.genericFile)
            .put("outputUri", job.outputUri.orEmpty()).put("seeders", job.seeders).put("leechers", job.leechers)
            .put("bytesPerSecond", job.bytesPerSecond).put("generation", job.generation)
            .put("workId", job.workId).put("destinationPath", job.destinationPath)
            .put("publicationName", job.publicationName.orEmpty()).put("parentJobId", job.parentJobId.orEmpty())
            .put("cleanupPending", job.cleanupPending).put("streamCacheKey", job.streamCacheKey.orEmpty())
        job.setup?.let { json.put("setup", Json.encodeToString(it)) }
        val output = atomic.startWrite()
        try { output.write(json.toString().toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
        catch (error: Throwable) { atomic.failWrite(output); throw error }
    }
}
