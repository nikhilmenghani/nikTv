package com.nikhil.niktv.data

import android.content.Context
import android.util.AtomicFile
import androidx.work.*
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class ManagedTransfer(
    val id: String, val owner: UserScope, val title: String, val url: String,
    val headers: Map<String, String>, val extension: String, val mime: String?,
    val portal: String? = null, val videoId: String? = null, val cricketId: String? = null,
    val region: String? = null, val version: String? = null,
    val listing: com.nikhil.niktv.sports.CricketListing? = null,
    val generation: Long = 0, val status: String = "QUEUED", val output: String? = null,
    val bytes: Long = 0, val total: Long? = null, val message: String? = null
) {
    val request get() = ManagedDownloads.PREFIX + id
    override fun toString() = "ManagedTransfer($id, $status)"
}

/** New jobs only. Legacy Android/Media3 and HLS export IDs keep their original owners. */
internal object ManagedDownloads {
    const val PREFIX = "transfer:"
    private val live = ConcurrentHashMap<String, OfflineDownloadInfo>()
    fun folder(context: Context, id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(context.noBackupFilesDir, "offline_jobs/$id")
    }
    private fun file(context: Context, id: String) = AtomicFile(File(folder(context, id), "job.json"))
    @Synchronized fun read(context: Context, id: String): ManagedTransfer? {
        val bytes = try { file(context, id).readFully() } catch (_: java.io.FileNotFoundException) { return null }
        return Json.decodeFromString<ManagedTransfer>(bytes.decodeToString()).also { require(it.id == id) }
    }
    @Synchronized private fun save(context: Context, job: ManagedTransfer) {
        val target = file(context, job.id)
        val out = target.startWrite()
        try { out.write(Json.encodeToString(job).toByteArray()); target.finishWrite(out) }
        catch (failure: Throwable) { target.failWrite(out); throw failure }
    }
    @Synchronized fun update(context: Context, job: ManagedTransfer, change: (ManagedTransfer) -> ManagedTransfer) {
        val old = read(context, job.id)?.takeIf { it.generation == job.generation }
            ?: throw CancellationException("Download stopped")
        save(context, change(old))
    }
    fun enqueue(context: Context, job: ManagedTransfer): OfflineDownloadHandle {
        check(!folder(context, job.id).exists())
        save(context, job)
        try { schedule(context, job) }
        catch (failure: Exception) {
            // The caller has no handle to clean up if scheduling fails.
            runCatching { remove(context, job.request) }
            throw failure
        }
        return OfflineDownloadHandle(job.request, fileType = job.extension.uppercase())
    }
    private fun schedule(context: Context, job: ManagedTransfer) {
        val work = OneTimeWorkRequestBuilder<ManagedDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(DownloadPolicy(context).network).build())
            .setInputData(workDataOf("id" to job.id, "generation" to job.generation, "created" to System.currentTimeMillis()))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        try {
            WorkManager.getInstance(context).enqueueUniqueWork(job.request, ExistingWorkPolicy.REPLACE, work)
                .result.get(15, TimeUnit.SECONDS)
        } catch (failure: Exception) {
            update(context, job) { it.copy(status = "FAILED", message = "Could not start. Resume to retry.") }
            throw failure
        }
    }
    fun info(context: Context, request: String): OfflineDownloadInfo {
        val id = request.removePrefix(PREFIX)
        val job = read(context, id) ?: return OfflineDownloadInfo(OfflineDownloadStatus.MISSING)
        val state = OfflineDownloadStatus.valueOf(job.status)
        if (state == OfflineDownloadStatus.COMPLETE && (job.output == null ||
                !SeriesDownloadFiles.exists(context, job.output, job.total))) return OfflineDownloadInfo(OfflineDownloadStatus.MISSING)
        if (state == OfflineDownloadStatus.DOWNLOADING) live[id]?.let { return it }
        return OfflineDownloadInfo(state, job.total?.takeIf { it > 0 }?.let { job.bytes * 100f / it },
            job.bytes, job.total, retryMessage = job.message)
    }
    fun uri(context: Context, request: String): String? =
        read(context, request.removePrefix(PREFIX))?.let { job ->
            job.output?.takeIf { job.status == "COMPLETE" && SeriesDownloadFiles.exists(context, it, job.total) }
        }
    fun report(id: String, info: OfflineDownloadInfo) { live[id] = info }
    fun clear(id: String) = live.remove(id)

    suspend fun control(context: Context, request: String, owner: UserScope, resume: Boolean) = withContext(Dispatchers.IO) {
        val id = request.removePrefix(PREFIX)
        SeriesDownloadRuntime.control(id).withLock {
            val old = requireNotNull(read(context, id))
            require(old.owner == owner && old.status != "COMPLETE")
            val progress = live[id]
            val next = old.copy(generation = old.generation + 1, status = if (resume) "QUEUED" else "PAUSED",
                bytes = progress?.bytesDownloaded ?: old.bytes, total = progress?.totalBytes ?: old.total, message = null)
            update(context, old) { check(it.status != "COMPLETE"); next.copy(output = it.output) }
            WorkManager.getInstance(context).cancelUniqueWork(request).result.get(15, TimeUnit.SECONDS)
            SeriesDownloadRuntime.execution(id).withLock {
                if (resume) schedule(context, next)
            }
        }
    }
    fun remove(context: Context, request: String) = runBlocking(Dispatchers.IO) {
        val id = request.removePrefix(PREFIX)
        SeriesDownloadRuntime.control(id).withLock {
            val job = read(context, id) ?: return@withLock
            update(context, job) { it.copy(generation = it.generation + 1, status = "PAUSED") }
            WorkManager.getInstance(context).cancelUniqueWork(request).result.get(15, TimeUnit.SECONDS)
            SeriesDownloadRuntime.execution(id).withLock {
                read(context, id)?.output?.let { SeriesDownloadFiles.deleteUri(context, it) }
                check(folder(context, id).deleteRecursively())
            }
        }
    }
}
