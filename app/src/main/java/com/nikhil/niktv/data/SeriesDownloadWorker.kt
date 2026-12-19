package com.nikhil.niktv.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

/** A parent owns its manifest and advances only after a child is durably playable. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SeriesDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val policy by lazy { DownloadPolicy(applicationContext) }
    private val app get() = applicationContext
    private val store by lazy { SeriesDownloadJobs.store(app) }
    private lateinit var jobId: String
    private var generation = -1L
    private fun current(): SeriesDownloadJob = store.get(jobId)?.takeIf { it.generation == generation && it.runnable }
        ?: throw CancellationException("Series queue stopped")
    private fun update(change: (SeriesDownloadJob) -> SeriesDownloadJob): SeriesDownloadJob =
        store.edit(jobId, generation = generation, change = change) ?: throw CancellationException("Series queue stopped")
    private fun episode(index: Int, change: (SeriesDownloadEpisode) -> SeriesDownloadEpisode): SeriesDownloadJob =
        store.editEpisode(jobId, generation, index, change) ?: throw CancellationException("Series queue stopped")
    private suspend fun assertOwner(job: SeriesDownloadJob) {
        val users = UserSyncStore.get(app)
        if (users.selectedAccount.value != job.owner.accountId)
            throw IptvSeriesDownloadAccessException("Select this download's account, then resume the series")
        if (!users.dao.hasLiveRecord(job.owner.accountId, job.owner.profileId, "profile", job.owner.profileId))
            throw IptvSeriesDownloadAccessException("The download profile is no longer available")
    }
    override suspend fun doWork(): Result {
        val id = inputData.getString("series_job") ?: return Result.failure()
        return SeriesDownloadRuntime.execution(id).withLock { runDownload() }
    }
    private suspend fun runDownload(): Result = withContext(Dispatchers.IO) {
        jobId = inputData.getString("series_job") ?: return@withContext Result.failure()
        generation = inputData.getLong("generation", -1)
        val original = store.get(jobId)?.takeIf { it.generation == generation && it.runnable } ?: return@withContext Result.success()
        var iptv: IptvSeriesDownloadResolver? = null
        try {
            awaitSetupRecovery(app)
            assertOwner(original)
            setForeground(notification(original))
            policy.awaitNetwork()
            if (original.backend == SeriesDownloadBackend.IPTV) policy.checkPortal(original.portalKey)
            val torrent = if (original.backend == SeriesDownloadBackend.TORRENT) TorrentSeriesDownloadResolver(app) else null
            if (original.backend == SeriesDownloadBackend.IPTV) iptv = IptvSeriesDownloadResolver(app, original.owner, original.portalKey)
            val previous = ProfileStore(app).scoped(original.owner).offlineDownloads.first().asSequence().filter {
                it.profileKey == original.portalKey && it.catalogType == CatalogType.SERIES &&
                    (it.series == null || it.series.id == original.series.id)
            }.associateBy { it.media.id }
            val preparing = currentCoroutineContext()
            fun reusable(row: MediaItem): SeriesDownloadEpisode? {
                preparing.ensureActive()
                val existing = previous[row.id] ?: return null
                val info = OfflineMediaDownloads.info(app, existing.requestId, existing.downloadId)
                if (info.status != OfflineDownloadStatus.COMPLETE) return null
                val uri = OfflineMediaDownloads.playableUri(app, existing.requestId, existing.sourceUrl, existing.downloadId) ?: return null
                // Legacy Media3 downloads play their URL through the offline cache.
                // Keep their library handle without copying the provider URL into the manifest.
                val physical = uri.takeIf { it.startsWith("content:") || it.startsWith("file:") }
                if (physical != null && !SeriesDownloadFiles.exists(app, physical, info.totalBytes)) return null
                return SeriesDownloadEpisode(seriesDownloadMediaSnapshot(row), SeriesDownloadEpisodeState.COMPLETE, existing.requestId,
                    existing.downloadId, existing.fileType, info.bytesDownloaded, info.totalBytes, physical)
            }
            if (!original.manifestComplete) {
                update { it.copy(state = SeriesDownloadState.ENUMERATING, error = null) }
                val rows = if (torrent != null) {
                    val card = requireNotNull(original.torrentCard)
                    torrent.enumerate(card, original.owner).map { metadata ->
                        card.media.copy(id = torrentOfflineMediaId(card, metadata),
                            title = metadata.name ?: "Episode ${metadata.episodeNumber}", logo = metadata.stillUrl ?: card.poster,
                            seasonNumber = metadata.seasonNumber, episodeNumber = metadata.episodeNumber,
                            episodeAirDate = metadata.airDate, description = metadata.overview)
                    }
                } else policy.withPortal(original.portalKey) { iptv!!.enumerate(original.series) }
                check(rows.isNotEmpty()) { "No episodes are available to download" }
                assertOwner(current())
                val selectedRows = original.selection?.select(rows) ?: rows
                val manifest = refreshSeriesManifest(selectedRows, original.episodes, { ep ->
                    preparing.ensureActive()
                    playable(ep)
                }, ::reusable)
                update { it.copy(episodes = manifest, manifestComplete = true, state = SeriesDownloadState.DOWNLOADING) }
            } else {
                // MediaStore may block. Keep the store available for a concurrent Pause or Cancel.
                val reconciled = original.episodes.map { ep ->
                    currentCoroutineContext().ensureActive()
                    if (ep.state == SeriesDownloadEpisodeState.COMPLETE && playable(ep)) ep
                    else {
                        val pendingOutput = original.ownsIptvEpisode(ep) && ep.outputUri != null
                        val borrowed = if (pendingOutput) null else reusable(ep.media)
                        borrowed ?: ep.copy(state = SeriesDownloadEpisodeState.QUEUED, error = null)
                    }
                }
                update { it.copy(state = SeriesDownloadState.DOWNLOADING, episodes = reconciled) }
            }
            val manifest = current()
            val pending = manifest.episodes.indices.filter { manifest.episodes[it].state == SeriesDownloadEpisodeState.QUEUED }.iterator()
            fun nextIndex(): Int? = synchronized(pending) { if (pending.hasNext()) pending.next() else null }
            val children = if (torrent == null) emptyMap() else TorrentOfflineDownloads.children(app, jobId, original.owner)
                .filter { it.state != "cancelled" && it.source.isNotBlank() }.groupBy { it.identity }
                .mapValues { (_, records) -> records.maxBy { if (it.state == "complete") Long.MAX_VALUE else it.bytes } }
            coroutineScope {
                val notifier = launch {
                    while (isActive) { delay(1_500); setForeground(notification(SeriesDownloadJobs.live(current()))) }
                }
                try {
                    if (torrent == null) runLane(::nextIndex) { job, position ->
                        policy.withPortal(job.portalKey) {
                            while (policy.lanes(job.portalKey) == 0) delay(1000)
                            iptvEpisode(job, position, iptv!!)
                        }
                    }
                    else List(policy.torrentJobs) { launch { runLane(::nextIndex) { job, position ->
                        torrentEpisode(job, position, torrent, children[job.episodes[position].key])
                    } } }.joinAll()
                } finally { notifier.cancelAndJoin() }
            }
            update { old ->
                val failed = old.episodes.count { it.state != SeriesDownloadEpisodeState.COMPLETE }
                old.copy(state = if (failed == 0) SeriesDownloadState.COMPLETE else SeriesDownloadState.FAILED,
                    error = if (failed == 0) null else "$failed episodes need attention. Resume to retry; completed episodes are saved.")
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val wait = downloadDelay(failure)
            store.edit(jobId, generation = generation) { SeriesDownloadJobs.live(it).copy(
                state = if (failure is IptvSeriesDownloadAccessException) SeriesDownloadState.PAUSED else SeriesDownloadState.FAILED,
                error = if (wait != null) "Provider limit · Resume after $wait seconds."
                else if (failure is InsufficientDownloadSpace) "Free up storage and resume. Completed episodes are saved."
                else if (failure is IptvSeriesDownloadAccessException) failure.message else
                    "Could not finish this series. Check the connection and available storage, then resume. Completed episodes are saved.") }
            Result.failure()
        } finally {
            withContext(NonCancellable) {
                iptv?.close()
                SeriesDownloadJobs.clearProgress(jobId)
                // WorkManager may stop this generation while the app is not open.
                // Preserve children and partial pieces; a resumed parent reconciles them.
                if (original.backend == SeriesDownloadBackend.TORRENT) {
                    val stopped = store.get(jobId)?.state == SeriesDownloadState.CANCELLED
                    TorrentOfflineDownloads.children(app, jobId, original.owner)
                        .filter { it.state !in setOf("complete", "cancelled", "stopped") && (stopped || it.state != "paused") }
                        .forEach { child -> runCatching {
                            val request = TorrentOfflineDownloads.PREFIX + child.id
                            if (stopped) TorrentOfflineDownloads.cancel(app, request, original.owner)
                            else TorrentOfflineDownloads.pause(app, request, original.owner)
                        } }
                }
            }
        }
    }
    private fun playable(episode: SeriesDownloadEpisode): Boolean =
        episode.outputUri?.let { SeriesDownloadFiles.exists(app, it, episode.totalBytes) } == true
    private suspend fun runLane(nextIndex: () -> Int?, transfer: suspend (SeriesDownloadJob, Int) -> Unit) {
        var consecutiveFailures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val position = nextIndex() ?: return
            val job = episode(position) { it.copy(state = SeriesDownloadEpisodeState.DOWNLOADING) }
            assertOwner(job)
            try {
                transfer(job, position)
                consecutiveFailures = 0
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                val progress = SeriesDownloadJobs.liveEpisode(current(), position)
                episode(position) { captured -> if (captured.state == SeriesDownloadEpisodeState.COMPLETE) captured else
                    captured.copy(state = SeriesDownloadEpisodeState.FAILED, bytes = progress.bytes, totalBytes = progress.totalBytes,
                        error = "This episode could not be saved. Resume to retry.") }
                consecutiveFailures++
                // Stop a broken provider/source loop instead of probing an entire
                // long series while it is unavailable or explicitly rate-limited.
                if (downloadDelay(failure) != null || (portalSearchRetryAfterSeconds(failure) ?: 0) > 0 || failure is InsufficientDownloadSpace || failure is IptvSeriesDownloadAccessException || consecutiveFailures >= 3) throw failure
            } finally { SeriesDownloadJobs.clearProgress(job.id, position) }
        }
    }
    private fun metadata(media: MediaItem) = TmdbEpisode(media.seasonNumber ?: 1, media.episodeNumber ?: 1,
        media.title, media.description, media.episodeAirDate, media.logo)
    private suspend fun torrentEpisode(job: SeriesDownloadJob, index: Int, resolver: TorrentSeriesDownloadResolver, orphan: TorrentDownloadJob?) {
        val entry = current().episodes[index]
        val card = requireNotNull(job.torrentCard)
        var handle = entry.handle
        if (handle == null && orphan != null) {
            val recovered = OfflineDownloadHandle(TorrentOfflineDownloads.PREFIX + orphan.id, fileType = orphan.extension.uppercase())
            episode(index) { it.copy(requestId = recovered.requestId, fileType = recovered.fileType) }
            handle = recovered
        }
        if (handle != null) {
            val child = TorrentOfflineDownloads.load(app, handle.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))
            if (child == null || child.parentJobId != job.id || child.owner != job.owner || child.identity != entry.key ||
                child.state == "cancelled" || child.source.isBlank() ||
                OfflineMediaDownloads.info(app, handle.requestId).status == OfflineDownloadStatus.MISSING) {
                episode(index) { it.copy(requestId = "", downloadId = -1, outputUri = null, bytes = 0, totalBytes = null) }
                handle = null
            } else {
                TorrentOfflineLibrary.register(app, job.owner, handle, card, metadata(entry.media),
                    TorrentVideoFile(child.fileIndex, child.fileName, child.sizeBytes), null, seriesChild = true)
                TorrentOfflineDownloads.resume(app, handle.requestId, job.owner)
            }
        }
        if (handle == null) {
            handle = resolver.start(card, metadata(entry.media), job.owner,
                SeriesDownloadPaths.relativeDirectory(job.owner, job.backend, job.title, "${job.portalKey}|${job.series.id}", entry.media.seasonNumber),
                parentJobId = job.id, onQueued = { queued ->
                    try { episode(index) { it.copy(requestId = queued.requestId, downloadId = queued.downloadId, fileType = queued.fileType) } }
                    catch (cancelled: CancellationException) { TorrentOfflineDownloads.pause(app, queued.requestId, job.owner); throw cancelled }
                })
        }
        val chosen = requireNotNull(handle)
        while (true) {
            assertOwner(current())
            val info = OfflineMediaDownloads.info(app, chosen.requestId)
            SeriesDownloadJobs.reportProgress(job.id, generation, index, info.bytesDownloaded, info.totalBytes)
            when (info.status) {
                OfflineDownloadStatus.COMPLETE -> {
                    val uri = requireNotNull(OfflineMediaDownloads.playableUri(app, chosen.requestId, ""))
                    episode(index) { it.copy(state = SeriesDownloadEpisodeState.COMPLETE, outputUri = uri,
                        bytes = info.bytesDownloaded, totalBytes = info.totalBytes, error = null) }
                    return
                }
                OfflineDownloadStatus.FAILED, OfflineDownloadStatus.MISSING, OfflineDownloadStatus.PAUSED ->
                    throw IllegalStateException("The episode download stopped")
                else -> delay(1_000)
            }
        }
    }
    private suspend fun iptvEpisode(job: SeriesDownloadJob, index: Int, resolver: IptvSeriesDownloadResolver) {
        val entry = current().episodes[index]
        val media = entry.media
        if (job.ownsIptvEpisode(entry)) entry.outputUri?.let { SeriesDownloadFiles.deleteUri(app, it) }
        val request = SeriesDownloadFiles.requestId(job.id, media.id)
        val partial = SeriesDownloadFiles.partialFile(app, job.id, media.id)
        partial.parentFile?.mkdirs()
        val resolved = resolver.resolve(media, job.series)
        currentCoroutineContext().ensureActive()
        current()
        val manifest = offlineManifestMimeType(resolved.url, media.streamType)
        val extension = if (manifest != null) "mp4" else resolved.url.substringBefore('?').substringAfterLast('.', "mp4")
            .lowercase().takeIf { it in setOf("mp4", "mkv", "ts", "avi", "mov", "webm", "m4v") }
            ?: media.streamType?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "mp4"
        episode(index) { it.copy(requestId = request, downloadId = -1, outputUri = null, fileType = extension.uppercase()) }
        val offline = OfflineMediaDownload(requestId = request, profileKey = job.portalKey, catalogType = CatalogType.SERIES,
            media = media, series = job.series, fileType = extension.uppercase())
        check(ProfileStore(app).registerSeriesEpisode(offline, job.owner)) { "Another download already owns this episode." }
        val users = UserSyncStore.get(app)
        fun reportBytes(bytes: Long, total: Long?) {
            if (users.selectedAccount.value != job.owner.accountId)
                throw IptvSeriesDownloadAccessException("Select this download's account, then resume the series")
            current()
            SeriesDownloadJobs.reportProgress(job.id, generation, index, bytes, total)
        }
        var retries = 0
        while (true) {
            try {
                policy.transfer(job.portalKey, {}) { lanes ->
                    if (manifest != null) {
                        SeriesHttpTransfer.clearResumeMetadata(partial)
                        SegmentTransfer.export(app, resolved.url, resolver.playbackHeaders(), manifest, partial, { lanes },
                            transcode = true) { _, bytes -> reportBytes(bytes, null) }
                    } else SeriesHttpTransfer(parallelism = { lanes })
                        .download(resolved.url, resolver.playbackHeaders(), partial, ::reportBytes)
                }
                break
            } catch (failure: java.io.IOException) {
                if (!policy.enabled("retry") || retries >= 2 || downloadDelay(failure) != null) throw failure
                delay(5000L shl retries++)
            }
        }
        try { if (policy.enabled("verify")) SeriesDownloadFiles.verifyVideo(partial) }
        catch (failure: Exception) {
            SeriesHttpTransfer.clearResumeMetadata(partial)
            check(!partial.exists() || partial.delete()) { "Could not clear the unreadable episode" }
            throw failure
        }
        assertOwner(current())
        var published: String? = null
        var durablyComplete = false
        val publicationContext = currentCoroutineContext()
        try {
            published = SeriesDownloadFiles.publish(app, partial,
                SeriesDownloadPaths.relativeDirectory(job.owner, job.backend, job.title, "${job.portalKey}|${job.series.id}", media.seasonNumber),
                SeriesDownloadPaths.episodeName(media, extension),
                checkActive = { publicationContext.ensureActive() }) { pending -> episode(index) { it.copy(outputUri = pending) } }
            currentCoroutineContext().ensureActive()
            assertOwner(current())
            episode(index) { it.copy(state = SeriesDownloadEpisodeState.COMPLETE, bytes = partial.length(), totalBytes = partial.length(),
                outputUri = published, fileType = extension.uppercase(), error = null) }
            durablyComplete = true
            SegmentTransfer.directory(partial).deleteRecursively()
            partial.delete()
            SeriesHttpTransfer.clearResumeMetadata(partial)
        } catch (failure: Throwable) {
            if (!durablyComplete) published?.let { runCatching { SeriesDownloadFiles.deleteUri(app, it) } }
            throw failure
        }
    }
    private fun notification(job: SeriesDownloadJob): ForegroundInfo {
        val channel = "niktv-series-downloads"
        val manager = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            manager.createNotificationChannel(NotificationChannel(channel, "Series downloads", NotificationManager.IMPORTANCE_LOW))
        val percent = job.progress
        val notification = NotificationCompat.Builder(app, channel).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(job.title).setContentText(if (!job.manifestComplete) "Finding all episodes…"
                else "${job.completedCount} of ${job.totalCount} episodes saved · Manage in Offline downloads")
            .setOnlyAlertOnce(true).setOngoing(true).setSilent(true)
            .setProgress(100, percent?.toInt() ?: 0, percent == null).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(46_000 + (job.id.hashCode() and 0xFFF), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(46_000 + (job.id.hashCode() and 0xFFF), notification)
    }
}
