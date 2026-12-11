package com.nikhil.niktv.data

import android.content.Context
import android.util.AtomicFile
import androidx.work.*
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.torrent.TorrentOfflineDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.first
import kotlin.coroutines.resume
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable internal enum class SeriesDownloadBackend { IPTV, TORRENT }
@Serializable internal enum class SeriesDownloadState { QUEUED, ENUMERATING, DOWNLOADING, PAUSED, CANCELLED, COMPLETE, FAILED }
@Serializable internal enum class SeriesDownloadEpisodeState { QUEUED, DOWNLOADING, COMPLETE, FAILED }

@Serializable
internal data class SeriesDownloadEpisode(
    val media: MediaItem,
    val state: SeriesDownloadEpisodeState = SeriesDownloadEpisodeState.QUEUED,
    val requestId: String = "", val downloadId: Long = -1, val fileType: String = "",
    val bytes: Long = 0, val totalBytes: Long? = null, val outputUri: String? = null,
    val error: String? = null,
) {
    val key: String get() = media.id
    val handle: OfflineDownloadHandle? get() = requestId.takeIf(String::isNotBlank)?.let { OfflineDownloadHandle(it, downloadId, fileType) }
}

/** Transfer state is deliberately device-local. It never enters GitHub profile sync. */
@Serializable
internal data class SeriesDownloadJob(
    val id: String, val owner: UserScope, val backend: SeriesDownloadBackend,
    val portalKey: String, val title: String, val series: MediaItem,
    val torrentCard: DiscoveryCard? = null,
    val episodes: List<SeriesDownloadEpisode> = emptyList(),
    val manifestComplete: Boolean = false,
    val state: SeriesDownloadState = SeriesDownloadState.QUEUED,
    val generation: Long = 0,
    val error: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
) {
    val completedCount get() = episodes.count { it.state == SeriesDownloadEpisodeState.COMPLETE }
    val totalCount get() = episodes.size
    val progress: Float? get() = if (!manifestComplete || episodes.isEmpty()) null else
        ((completedCount + episodes.filter { it.state != SeriesDownloadEpisodeState.COMPLETE }.sumOf {
            it.totalBytes?.takeIf { total -> total > 0 }?.let { total -> (it.bytes.toDouble() / total).coerceIn(0.0, .99) } ?: 0.0
        }) * 100.0 / episodes.size).toFloat().coerceIn(0f, 100f)
    val runnable get() = state in setOf(SeriesDownloadState.QUEUED, SeriesDownloadState.ENUMERATING, SeriesDownloadState.DOWNLOADING)
}

internal fun orderedSeriesEpisodes(rows: List<MediaItem>): List<MediaItem> = rows.distinctBy { it.id }
    .sortedWith(compareBy<MediaItem> { it.seasonNumber ?: Int.MAX_VALUE }
        .thenBy { it.episodeNumber ?: Int.MAX_VALUE }.thenBy { it.id })

/** Atomic snapshots plus generation checks prevent a stopped worker from restarting a queue. */
internal class SeriesDownloadJobStore(private val directory: File) {
    companion object {
        private val lock = Any()
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private const val MAX_BYTES = 32L * 1024 * 1024
        private data class Cached(val modified: Long, val size: Long, val job: SeriesDownloadJob)
        private val cache = mutableMapOf<String, Cached>()
    }
    private fun file(id: String): AtomicFile {
        require(UUID.fromString(id).toString() == id)
        return AtomicFile(File(directory, "$id.json"))
    }
    fun get(id: String): SeriesDownloadJob? = synchronized(lock) {
        runCatching {
            val atomic = file(id)
            cache[atomic.baseFile.absolutePath]?.takeIf { it.modified == atomic.baseFile.lastModified() && it.size == atomic.baseFile.length() }
                ?.let { return@runCatching it.job }
            if (!atomic.baseFile.exists() && !File(atomic.baseFile.path + ".bak").exists()) return@runCatching null
            atomic.openRead().use { input ->
                require(input.channel.size() <= MAX_BYTES)
                json.decodeFromString<SeriesDownloadJob>(input.bufferedReader().readText()).also {
                    require(it.id == id)
                    cache[atomic.baseFile.absolutePath] = Cached(atomic.baseFile.lastModified(), atomic.baseFile.length(), it)
                }
            }
        }.getOrNull()
    }
    fun all(owner: UserScope): List<SeriesDownloadJob> = synchronized(lock) {
        directory.listFiles().orEmpty().filter { it.name.endsWith(".json") || it.name.endsWith(".json.bak") }
            .map { it.name.removeSuffix(".bak").removeSuffix(".json") }.distinct()
            .mapNotNull(::get).filter { it.owner == owner }.sortedByDescending { it.createdAtMillis }
    }
    fun put(job: SeriesDownloadJob) = synchronized(lock) {
        val bytes = json.encodeToString(job).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        check(directory.isDirectory || directory.mkdirs())
        val atomic = file(job.id)
        val output = atomic.startWrite()
        try { output.write(bytes); atomic.finishWrite(output) }
        catch (error: Throwable) { atomic.failWrite(output); throw error }
        cache[atomic.baseFile.absolutePath] = Cached(atomic.baseFile.lastModified(), atomic.baseFile.length(), job)
    }
    fun edit(id: String, owner: UserScope? = null, generation: Long? = null,
        change: (SeriesDownloadJob) -> SeriesDownloadJob): SeriesDownloadJob? = synchronized(lock) {
        val old = get(id) ?: return@synchronized null
        if (owner != null && old.owner != owner || generation != null && (old.generation != generation || !old.runnable)) return@synchronized null
        change(old).also { require(it.id == old.id && it.owner == old.owner); put(it) }
    }
    fun createOrReuse(job: SeriesDownloadJob): SeriesDownloadJob = synchronized(lock) {
        all(job.owner).firstOrNull { it.backend == job.backend && it.portalKey == job.portalKey && it.series.id == job.series.id }
            ?: job.also(::put)
    }
    fun remove(id: String, owner: UserScope) = synchronized(lock) {
        val job = get(id)?.takeIf { it.owner == owner } ?: return@synchronized
        val atomic = file(job.id)
        atomic.delete()
        cache.remove(atomic.baseFile.absolutePath)
    }
}

internal object SeriesDownloadPaths {
    private fun suffix(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        .take(6).joinToString("") { "%02x".format(it) }
    fun safeName(value: String): String = value.replace(Regex("[\\p{Cntrl}\\\\/:*?\"<>|]"), "_")
        .trim().trim('.').take(80).ifBlank { "Series" }
    fun relativeDirectory(owner: UserScope, backend: SeriesDownloadBackend, title: String, id: String, season: Int?): String =
        "NikTV/Profile-${suffix("${owner.accountId}|${owner.profileId}")}/${if (backend == SeriesDownloadBackend.IPTV) "IPTV" else "Torrents"}/" +
            "${safeName(title)}-${suffix(id)}/Season ${"%02d".format(season ?: 1)}"
    fun episodeName(media: MediaItem, extension: String): String =
        "S%02dE%02d - %s-%s.%s".format(media.seasonNumber ?: 1, media.episodeNumber ?: 0,
            safeName(media.title), suffix(media.id), extension.takeIf { it.matches(Regex("[a-z0-9]{1,12}")) } ?: "mp4")
    fun validateDirectory(value: String): String {
        require(value.length <= 512 && value.startsWith("NikTV/"))
        require(value.split('/').all { it.isNotBlank() && it != "." && it != ".." &&
            it.none { c -> c.isISOControl() || c in "\\:*?\"<>|" } })
        return value
    }
}

internal object SeriesDownloadJobs {
    private data class Progress(val bytes: Long, val total: Long?)
    private val progress = java.util.concurrent.ConcurrentHashMap<String, Progress>()
    fun reportProgress(id: String, index: Int, bytes: Long, total: Long?) { progress["$id:$index"] = Progress(bytes, total) }
    private fun live(job: SeriesDownloadJob) = job.copy(episodes = job.episodes.mapIndexed { index, ep ->
        if (ep.state != SeriesDownloadEpisodeState.COMPLETE) progress["${job.id}:$index"]?.let { ep.copy(bytes = it.bytes, totalBytes = it.total) } ?: ep else ep
    })
    fun store(context: Context) = SeriesDownloadJobStore(File(context.filesDir, "series_download_jobs"))
    suspend fun jobs(context: Context, owner: UserScope): List<SeriesDownloadJob> = withContext(Dispatchers.IO) { store(context).all(owner).map(::live) }
    suspend fun enqueueIptv(context: Context, owner: UserScope, portalKey: String, series: MediaItem): String =
        enqueue(context, SeriesDownloadJob(UUID.randomUUID().toString(), owner, SeriesDownloadBackend.IPTV,
            portalKey, series.title, seriesDownloadMediaSnapshot(series)))
    suspend fun enqueueTorrent(context: Context, owner: UserScope, card: DiscoveryCard): String {
        require(card.series && !card.adult)
        return enqueue(context, SeriesDownloadJob(UUID.randomUUID().toString(), owner, SeriesDownloadBackend.TORRENT,
            "torrents", card.title, card.media, torrentCard = card))
    }
    private suspend fun enqueue(context: Context, candidate: SeriesDownloadJob): String = withContext(Dispatchers.IO) {
        require(candidate.portalKey.isNotBlank())
        val existing = store(context).createOrReuse(candidate)
        SeriesDownloadRuntime.control(existing.id).withLock {
            val latest = requireNotNull(store(context).get(existing.id))
            val job = if (latest.runnable) latest else requireNotNull(store(context).edit(latest.id, latest.owner) {
                it.copy(state = SeriesDownloadState.QUEUED, generation = it.generation + 1, error = null,
                    // An explicit new download after completion also discovers
                    // newly released episodes, reusing already saved files.
                    manifestComplete = if (it.state == SeriesDownloadState.COMPLETE) false else it.manifestComplete,
                    episodes = it.episodes.map { ep -> if (ep.state == SeriesDownloadEpisodeState.COMPLETE) ep else
                        ep.copy(state = SeriesDownloadEpisodeState.QUEUED, error = null) })
            })
            try { schedule(context, job, if (latest.runnable) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE) }
            catch (failure: Exception) {
                store(context).edit(job.id, job.owner, job.generation) { it.copy(state = SeriesDownloadState.FAILED, error = "Could not queue this series. Try again.") }
                throw failure
            }
            job.id
        }
    }
    suspend fun pause(context: Context, id: String, owner: UserScope) = stop(context, id, owner, SeriesDownloadState.PAUSED)
    suspend fun cancel(context: Context, id: String, owner: UserScope) = stop(context, id, owner, SeriesDownloadState.CANCELLED)
    private suspend fun stop(context: Context, id: String, owner: UserScope, state: SeriesDownloadState) = withContext(Dispatchers.IO) {
        SeriesDownloadRuntime.control(id).withLock { stopLocked(context, id, owner, state) }
    }
    private suspend fun stopLocked(context: Context, id: String, owner: UserScope, state: SeriesDownloadState) {
        val job = store(context).edit(id, owner) {
            if (it.state == SeriesDownloadState.COMPLETE) it else it.copy(state = state, generation = it.generation + 1, error = null)
        } ?: return
        WorkManager.getInstance(context).cancelUniqueWork(workName(id)).result.get(10, TimeUnit.SECONDS)
        TorrentOfflineDownloads.children(context, job.id, owner).filter { it.state !in setOf("complete", "cancelled") }.forEach { child ->
            val request = TorrentOfflineDownloads.PREFIX + child.id
            if (state == SeriesDownloadState.CANCELLED) TorrentOfflineDownloads.cancel(context, request, owner)
            else TorrentOfflineDownloads.pause(context, request, owner)
        }
    }
    suspend fun resume(context: Context, id: String, owner: UserScope) = withContext(Dispatchers.IO) { SeriesDownloadRuntime.control(id).withLock {
        val existing = store(context).get(id)?.takeIf { it.owner == owner } ?: return@withLock
        if (existing.runnable || existing.state == SeriesDownloadState.COMPLETE) return@withLock
        val job = store(context).edit(id, owner) {
            if (it.state == SeriesDownloadState.COMPLETE || it.runnable) it else it.copy(state = SeriesDownloadState.QUEUED,
                generation = it.generation + 1, error = null,
                episodes = it.episodes.map { ep -> if (ep.state == SeriesDownloadEpisodeState.COMPLETE) ep else ep.copy(state = SeriesDownloadEpisodeState.QUEUED, error = null) })
        } ?: return@withLock
        if (job.runnable) try { schedule(context, job, ExistingWorkPolicy.REPLACE) }
        catch (failure: Exception) {
            store(context).edit(id, owner, job.generation) { it.copy(state = SeriesDownloadState.FAILED, error = "Could not resume this series. Try again.") }
            throw failure
        }
    } }
    suspend fun delete(context: Context, id: String, owner: UserScope) = withContext(Dispatchers.IO) {
        SeriesDownloadRuntime.control(id).withLock {
            val owned = store(context).get(id)?.takeIf { it.owner == owner } ?: return@withLock
            stopLocked(context, id, owner, SeriesDownloadState.CANCELLED)
            SeriesDownloadRuntime.execution(id).withLock {
                val latest = store(context).get(id)?.takeIf { it.owner == owner } ?: return@withLock
                val library = ProfileStore(context).scoped(owner).offlineDownloads.first()
                val children = (TorrentOfflineDownloads.children(context, id, owner) + latest.episodes.mapNotNull { episode ->
                    episode.requestId.takeIf { it.startsWith(TorrentOfflineDownloads.PREFIX) }
                        ?.let { TorrentOfflineDownloads.load(context, it.removePrefix(TorrentOfflineDownloads.PREFIX)) }
                }).filter { it.owner == owner }.distinctBy { it.id }
                children.forEach { child ->
                    kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
                        TorrentOfflineDownloads.remove(context, TorrentOfflineDownloads.PREFIX + child.id) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                    }
                    check(child.outputUri?.let { !SeriesDownloadFiles.containsUri(context, it) } != false &&
                        !File(context.filesDir, "torrent_partial/${child.id}").exists() &&
                        !File(context.filesDir, "torrent_downloads/${child.outputName}").exists()) {
                        "The torrent transfer is still closing or a file could not be deleted. Try deleting again."
                    }
                }
                latest.episodes.forEach { episode ->
                    if (!episode.requestId.startsWith(TorrentOfflineDownloads.PREFIX))
                        episode.outputUri?.let { SeriesDownloadFiles.deleteUri(context, it) }
                    library.filter { it.requestId == episode.requestId }.forEach { entry ->
                        ProfileStore(context).removeOfflineDownload(entry.key, entry.requestId, owner)
                    }
                }
                library.filter { it.requestId.removePrefix(TorrentOfflineDownloads.PREFIX) in children.map { child -> child.id } }.forEach { entry ->
                    ProfileStore(context).removeOfflineDownload(entry.key, entry.requestId, owner)
                }
                val root = File(context.filesDir, "series_partials").canonicalFile
                val target = File(root, id).canonicalFile
                require(target.parentFile == root && owned.id == id)
                if (target.exists()) check(target.deleteRecursively()) { "Could not remove the partial episodes" }
                store(context).remove(id, owner)
                progress.keys.removeIf { it.startsWith("$id:") }
            }
        }
    }
    private fun workName(id: String) = "series-download-$id"
    private fun schedule(context: Context, job: SeriesDownloadJob, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<SeriesDownloadWorker>()
            .setInputData(workDataOf("series_job" to job.id, "generation" to job.generation))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(workName(job.id), policy, request).result.get(10, TimeUnit.SECONDS)
    }
}

/** Control operations serialize separately from the worker's full close/publication lifetime. */
internal object SeriesDownloadRuntime {
    private val controls = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val executions = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    fun control(id: String) = controls.getOrPut(id) { Mutex() }
    fun execution(id: String) = executions.getOrPut(id) { Mutex() }
}
