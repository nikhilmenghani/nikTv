@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.nikhil.niktv.data

import android.content.Context
import android.util.AtomicFile
import androidx.work.*
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.OfflineMediaDownload
import com.nikhil.niktv.torrent.TorrentOfflineDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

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
    @EncodeDefault val createdAtMillis: Long = System.currentTimeMillis(),
    val schedulingPending: Boolean = false,
    val selection: EpisodeDownloadSelection? = null,
) {
    // Identifies the baseline for per-episode journal records. Legacy snapshots have no journal.
    internal var checkpointId: String = ""
    // Library and playback callers share this index for the immutable manifest snapshot.
    val episodeIndexesByRequest: Map<String, Int> by lazy {
        buildMap {
            episodes.forEachIndexed { index, episode ->
                if (episode.requestId.isNotEmpty()) put(episode.requestId, index)
            }
        }
    }
    val completedCount get() = episodes.count { it.state == SeriesDownloadEpisodeState.COMPLETE }
    val totalCount get() = episodes.size
    val progress: Float? get() = if (!manifestComplete || episodes.isEmpty()) null else
        (episodes.sumOf {
            if (it.state == SeriesDownloadEpisodeState.COMPLETE) 1.0 else
                it.totalBytes?.takeIf { total -> total > 0 }?.let { total -> (it.bytes.toDouble() / total).coerceIn(0.0, .99) } ?: 0.0
        } * 100.0 / episodes.size).toFloat().coerceIn(0f, 100f)
    val runnable get() = state == SeriesDownloadState.QUEUED || state == SeriesDownloadState.ENUMERATING || state == SeriesDownloadState.DOWNLOADING
}

internal fun orderedSeriesEpisodes(rows: List<MediaItem>): List<MediaItem> = rows.distinctBy { it.id }
    .sortedWith(compareBy<MediaItem> { it.seasonNumber ?: Int.MAX_VALUE }
        .thenBy { it.episodeNumber ?: Int.MAX_VALUE }.thenBy { it.id })

internal fun SeriesDownloadJob.ownsIptvEpisode(episode: SeriesDownloadEpisode): Boolean =
    backend == SeriesDownloadBackend.IPTV && episode.requestId.startsWith("${SeriesDownloadFiles.PREFIX}$id:")

internal suspend fun ProfileStore.registerSeriesEpisode(item: OfflineMediaDownload, owner: UserScope): Boolean =
    upsertOfflineDownload(item, owner, onlyIfAbsent = true) ||
        upsertOfflineDownload(item, owner, expectedRequestId = item.requestId, expectedDownloadId = item.downloadId)

/** A provider refresh may omit an episode that is already in the viewer's local library. */
internal fun refreshSeriesManifest(rows: List<MediaItem>, previous: List<SeriesDownloadEpisode>,
    playable: (SeriesDownloadEpisode) -> Boolean, library: (MediaItem) -> SeriesDownloadEpisode?): List<SeriesDownloadEpisode> {
    val saved = previous.associateBy { it.key }
    return orderedSeriesEpisodes(rows + previous.filter { it.state == SeriesDownloadEpisodeState.COMPLETE }.map { it.media }).map { row ->
        val episode = saved[row.id]
        when {
            episode?.state == SeriesDownloadEpisodeState.COMPLETE && playable(episode) -> episode
            else -> library(row) ?: episode?.copy(state = SeriesDownloadEpisodeState.QUEUED, error = null)
                ?: SeriesDownloadEpisode(seriesDownloadMediaSnapshot(row))
        }
    }
}

/** Atomic snapshots plus generation checks prevent a stopped worker from restarting a queue. */
internal class SeriesDownloadJobStore(private val directory: File) {
    companion object {
        private val lock = Any()
        private val json = Json { ignoreUnknownKeys = true }
        private const val MAX_BYTES = 32L * 1024 * 1024
        @Serializable private data class EpisodeChange(val index: Int, val episode: SeriesDownloadEpisode)
        private data class Cached(val modified: Long, val size: Long, val checkpoint: String, val journalEnd: Long, val job: SeriesDownloadJob)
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
                val saved = json.decodeFromString<SeriesDownloadJob>(input.bufferedReader().readText())
                require(saved.id == id)
                val restored = restore(atomic.baseFile, saved)
                cache[atomic.baseFile.absolutePath] = restored
                restored.job
            }
        }.getOrNull()
    }
    private fun journal(id: String) = File(directory, "$id.rows")
    private fun checksum(bytes: ByteArray) = CRC32().apply { update(bytes) }.value.toInt()
    private fun restore(base: File, saved: SeriesDownloadJob): Cached {
        val snapshot = Cached(base.lastModified(), base.length(), saved.checkpointId, 0, saved)
        val rows = journal(saved.id)
        // The header is a UUID encoded by writeUTF. A torn header or a journal left
        // by an earlier checkpoint cannot contribute records to this snapshot.
        if (saved.checkpointId.isEmpty() || rows.length() < 38) return snapshot
        return RandomAccessFile(rows, "r").use { input ->
            if (input.readUTF() != saved.checkpointId) return@use snapshot
            var end = input.filePointer
            val episodes = saved.episodes.toMutableList()
            while (input.length() - end >= Int.SIZE_BYTES) {
                val size = input.readInt()
                require(size.toLong() in 1..MAX_BYTES)
                if (input.length() - input.filePointer < size.toLong() + Int.SIZE_BYTES) break
                val bytes = ByteArray(size)
                input.readFully(bytes)
                if (input.readInt() != checksum(bytes)) {
                    check(input.filePointer == input.length()) { "An earlier episode journal entry is damaged" }
                    break
                }
                val change = json.decodeFromString<EpisodeChange>(bytes.toString(Charsets.UTF_8))
                require(episodes[change.index].key == change.episode.key)
                episodes[change.index] = change.episode
                end = input.filePointer
            }
            snapshot.copy(journalEnd = end, job = saved.copy(episodes = episodes))
        }
    }
    fun all(owner: UserScope): List<SeriesDownloadJob> = synchronized(lock) {
        directory.listFiles().orEmpty().filter { it.name.endsWith(".json") || it.name.endsWith(".json.bak") }
            .map { it.name.removeSuffix(".bak").removeSuffix(".json") }.distinct()
            .mapNotNull(::get).filter { it.owner == owner }.sortedByDescending { it.createdAtMillis }
    }
    fun put(job: SeriesDownloadJob): Unit = synchronized(lock) {
        val checkpoint = UUID.randomUUID().toString()
        val bytes = json.encodeToString(job.copy().apply { checkpointId = checkpoint }).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        check(directory.isDirectory || directory.mkdirs())
        val atomic = file(job.id)
        val output = atomic.startWrite()
        try { output.write(bytes); atomic.finishWrite(output) }
        catch (error: Throwable) { atomic.failWrite(output); throw error }
        cache[atomic.baseFile.absolutePath] = Cached(atomic.baseFile.lastModified(), atomic.baseFile.length(), checkpoint, 0, job)
        journal(job.id).delete()
    }
    fun edit(id: String, owner: UserScope? = null, generation: Long? = null,
        change: (SeriesDownloadJob) -> SeriesDownloadJob): SeriesDownloadJob? = synchronized(lock) {
        val old = get(id) ?: return@synchronized null
        if (owner != null && old.owner != owner || generation != null && (old.generation != generation || !old.runnable)) return@synchronized null
        change(old).also { require(it.id == old.id && it.owner == old.owner); if (it !== old) put(it) }
    }
    fun editEpisode(id: String, generation: Long, index: Int,
        change: (SeriesDownloadEpisode) -> SeriesDownloadEpisode): SeriesDownloadJob? = synchronized(lock) {
        val old = get(id)?.takeIf { it.runnable && it.generation == generation } ?: return@synchronized null
        val previous = old.episodes[index]
        val episode = change(previous)
        require(episode.media == previous.media)
        val next = old.copy(episodes = old.episodes.toMutableList().also { it[index] = episode })
        val path = file(id).baseFile.absolutePath
        val baseline = cache.getValue(path)
        if (baseline.checkpoint.isEmpty() || baseline.journalEnd >= maxOf(256 * 1024L, baseline.size)) {
            put(next)
        } else {
            val bytes = json.encodeToString(EpisodeChange(index, episode)).toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_BYTES)
            RandomAccessFile(journal(id), "rw").use { output ->
                output.setLength(baseline.journalEnd) // Discard an interrupted last append.
                output.seek(baseline.journalEnd)
                if (baseline.journalEnd == 0L) output.writeUTF(baseline.checkpoint)
                output.writeInt(bytes.size)
                output.write(bytes)
                output.writeInt(checksum(bytes))
                output.fd.sync()
                cache[path] = baseline.copy(journalEnd = output.filePointer, job = next)
            }
        }
        next
    }
    fun createOrReuse(job: SeriesDownloadJob): SeriesDownloadJob = synchronized(lock) {
        all(job.owner).firstOrNull { it.backend == job.backend && it.portalKey == job.portalKey && it.series.id == job.series.id && it.selection == job.selection }
            ?: job.also(::put)
    }
    fun remove(id: String, owner: UserScope) = synchronized(lock) {
        val job = get(id)?.takeIf { it.owner == owner } ?: return@synchronized
        val atomic = file(job.id)
        atomic.delete()
        check(!atomic.baseFile.exists() && !File(atomic.baseFile.path + ".bak").exists()) { "Could not remove the series download record" }
        journal(job.id).delete()
        cache.remove(atomic.baseFile.absolutePath)
    }
}

internal object SeriesDownloadPaths {
    private fun suffix(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        .take(6).joinToString("") { "%02x".format(it) }
    fun safeName(value: String): String {
        val clean = value.replace(Regex("[\\p{Cntrl}\\\\/:*?\"<>|]"), "_").trim().trim('.')
        var end = 0
        var bytes = 0
        while (end < clean.length && end < 80) {
            val code = clean.codePointAt(end)
            bytes += when { code < 0x80 -> 1; code < 0x800 -> 2; code <= 0xffff -> 3; else -> 4 }
            if (bytes > 180) break
            end += Character.charCount(code)
        }
        return clean.substring(0, end).ifBlank { "Series" }
    }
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
    private data class Progress(val generation: Long, val index: Int, val bytes: Long, val total: Long?)
    private val progress = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<Int, Progress>>()
    fun reportProgress(id: String, generation: Long, index: Int, bytes: Long, total: Long?) {
        progress.computeIfAbsent(id) { java.util.concurrent.ConcurrentHashMap() }[index] = Progress(generation, index, bytes, total)
    }
    fun clearProgress(id: String, index: Int? = null) {
        if (index == null) progress.remove(id) else progress[id]?.remove(index)
    }
    fun liveEpisode(job: SeriesDownloadJob, index: Int): SeriesDownloadEpisode {
        val episode = job.episodes[index]
        val update = progress[job.id]?.get(index)
        return if (episode.state == SeriesDownloadEpisodeState.DOWNLOADING && update != null && update.generation == job.generation)
            episode.copy(bytes = update.bytes, totalBytes = update.total) else episode
    }
    internal fun live(job: SeriesDownloadJob): SeriesDownloadJob {
        val updates = progress[job.id]?.values?.filter { it.generation == job.generation &&
            job.episodes.getOrNull(it.index)?.state == SeriesDownloadEpisodeState.DOWNLOADING }.orEmpty()
        if (updates.isEmpty()) return job
        val episodes = job.episodes.toMutableList()
        updates.forEach { value -> episodes[value.index] = episodes[value.index].copy(bytes = value.bytes, totalBytes = value.total) }
        return job.copy(episodes = episodes)
    }
    fun store(context: Context) = SeriesDownloadJobStore(File(context.filesDir, "series_download_jobs"))
    suspend fun jobs(context: Context, owner: UserScope): List<SeriesDownloadJob> = withContext(Dispatchers.IO) { store(context).all(owner).map(::live) }
    suspend fun enqueueIptv(context: Context, owner: UserScope, portalKey: String, series: MediaItem, selection: EpisodeDownloadSelection? = null): String =
        enqueue(context, SeriesDownloadJob(UUID.randomUUID().toString(), owner, SeriesDownloadBackend.IPTV,
            portalKey, series.title, seriesDownloadMediaSnapshot(series), selection = selection))
    suspend fun enqueueTorrent(context: Context, owner: UserScope, card: DiscoveryCard, selection: EpisodeDownloadSelection? = null): String {
        require(card.series && !card.adult)
        return enqueue(context, SeriesDownloadJob(UUID.randomUUID().toString(), owner, SeriesDownloadBackend.TORRENT,
            "torrents", card.title, card.media, torrentCard = card, selection = selection))
    }
    private suspend fun enqueue(context: Context, candidate: SeriesDownloadJob): String = withContext(Dispatchers.IO) {
        require(candidate.portalKey.isNotBlank())
        val queueTitle = candidate.selection?.let { choice ->
            val episodes = choice.fromEpisode?.let { "E$it onward" }
                ?: "Episodes ${choice.numbers.take(8).joinToString()}${if (choice.numbers.size > 8) "…" else ""}"
            "${candidate.title} · S${choice.season} · $episodes"
        } ?: candidate.title
        val existing = store(context).createOrReuse(candidate.copy(title = queueTitle, schedulingPending = true))
        SeriesDownloadRuntime.control(existing.id).withLock {
            val latest = requireNotNull(store(context).get(existing.id))
            val job = if (latest.runnable) latest else requireNotNull(store(context).edit(latest.id, latest.owner) {
                it.copy(state = SeriesDownloadState.QUEUED, generation = it.generation + 1, error = null, schedulingPending = true,
                    // An explicit new download after completion also discovers
                    // newly released episodes, reusing already saved files.
                    manifestComplete = if (it.state == SeriesDownloadState.COMPLETE) false else it.manifestComplete,
                    episodes = it.episodes.map { ep -> if (ep.state == SeriesDownloadEpisodeState.COMPLETE) ep else
                        ep.copy(state = SeriesDownloadEpisodeState.QUEUED, error = null) })
            })
            try {
                if (job.schedulingPending) ensureScheduled(context, job)
                else schedule(context, job, ExistingWorkPolicy.KEEP)
            }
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
    private suspend fun stopLocked(context: Context, id: String, owner: UserScope, state: SeriesDownloadState, deleting: Boolean = false) {
        val job = store(context).edit(id, owner) {
            if (it.state == SeriesDownloadState.COMPLETE && !deleting) it else
                live(it).copy(state = state, generation = it.generation + 1, error = null, schedulingPending = false)
        } ?: return
        WorkManager.getInstance(context).cancelUniqueWork(workName(id)).result.get(10, TimeUnit.SECONDS)
        if (job.backend == SeriesDownloadBackend.TORRENT) TorrentOfflineDownloads.children(context, job.id, owner).filter { it.state !in setOf("complete", "cancelled") }.forEach { child ->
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
                generation = it.generation + 1, error = null, schedulingPending = true,
                episodes = it.episodes.map { ep -> if (ep.state == SeriesDownloadEpisodeState.COMPLETE) ep else ep.copy(state = SeriesDownloadEpisodeState.QUEUED, error = null) })
        } ?: return@withLock
        if (job.runnable) try { ensureScheduled(context, job) }
        catch (failure: Exception) {
            store(context).edit(id, owner, job.generation) { it.copy(state = SeriesDownloadState.FAILED, error = "Could not resume this series. Try again.") }
            throw failure
        }
    } }
    /** Called on entry to Offline downloads. A process may die after saving a queue
     * but before WorkManager records it, or before the acknowledgement is persisted. */
    suspend fun recoverPending(context: Context, owner: UserScope) = withContext(Dispatchers.IO) {
        val store = store(context)
        store.all(owner).filter { it.schedulingPending && it.runnable }.forEach { candidate ->
            SeriesDownloadRuntime.control(candidate.id).withLock {
                val latest = store.get(candidate.id) ?: return@withLock
                if (latest.owner == owner && latest.schedulingPending && latest.runnable) {
                    try { ensureScheduled(context, latest) }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        store.edit(latest.id, owner, latest.generation) { it.copy(state = SeriesDownloadState.FAILED,
                            schedulingPending = false, error = "Could not restore the queued work. Resume to try again.") }
                    }
                }
            }
        }
    }
    private fun ensureScheduled(context: Context, job: SeriesDownloadJob) {
        reconcileSeriesSchedule(store(context), job, hasMatchingWork = {
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(workName(job.id)).get(10, TimeUnit.SECONDS)
                .any { !it.state.isFinished && generationTag(job) in it.tags }
        }, enqueue = { schedule(context, job, ExistingWorkPolicy.REPLACE) })
    }
    suspend fun delete(context: Context, id: String, owner: UserScope) = withContext(Dispatchers.IO) {
        SeriesDownloadRuntime.control(id).withLock {
            val owned = store(context).get(id)?.takeIf { it.owner == owner } ?: return@withLock
            stopLocked(context, id, owner, SeriesDownloadState.CANCELLED, deleting = true)
            SeriesDownloadRuntime.execution(id).withLock {
                val latest = store(context).get(id)?.takeIf { it.owner == owner } ?: return@withLock
                val ownedRequests = mutableSetOf<String>()
                val children = if (latest.backend == SeriesDownloadBackend.TORRENT) TorrentOfflineDownloads.children(context, id, owner) else emptyList()
                children.forEach { child ->
                    TorrentOfflineDownloads.removeSeriesChild(context, child.id, id, owner)
                    ownedRequests += TorrentOfflineDownloads.PREFIX + child.id
                }
                latest.episodes.filter(latest::ownsIptvEpisode).forEach { episode ->
                    episode.outputUri?.let { SeriesDownloadFiles.deleteUri(context, it) }
                    ownedRequests += episode.requestId
                }
                val profiles = ProfileStore(context)
                val library = profiles.scoped(owner).offlineDownloads.first().filter { it.requestId in ownedRequests }
                if (library.isNotEmpty()) profiles.removeOfflineDownloads(library, owner)
                val root = File(context.filesDir, "series_partials").canonicalFile
                val target = File(root, id).canonicalFile
                require(target.parentFile == root && owned.id == id)
                if (target.exists()) check(target.deleteRecursively()) { "Could not remove the partial episodes" }
                store(context).remove(id, owner)
                clearProgress(id)
            }
        }
    }
    private fun workName(id: String) = "series-download-$id"
    private fun generationTag(job: SeriesDownloadJob) = "${workName(job.id)}-${job.generation}"
    private fun schedule(context: Context, job: SeriesDownloadJob, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<SeriesDownloadWorker>()
            .addTag(generationTag(job))
            .setInputData(workDataOf("series_job" to job.id, "generation" to job.generation))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(com.nikhil.niktv.data.DownloadPolicy(context).network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(workName(job.id), policy, request).result.get(10, TimeUnit.SECONDS)
    }
}

internal fun reconcileSeriesSchedule(store: SeriesDownloadJobStore, intended: SeriesDownloadJob,
    hasMatchingWork: () -> Boolean, enqueue: () -> Unit) {
    val current = store.get(intended.id) ?: return
    if (current.owner != intended.owner || current.generation != intended.generation ||
        !current.runnable || !current.schedulingPending) return
    if (!hasMatchingWork()) enqueue()
    store.edit(current.id, current.owner, current.generation) { it.copy(schedulingPending = false) }
}

/** Control operations serialize separately from the worker's full close/publication lifetime. */
internal object SeriesDownloadRuntime {
    private val controls = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val executions = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    fun control(id: String) = controls.getOrPut(id) { Mutex() }
    fun execution(id: String) = executions.getOrPut(id) { Mutex() }
}
