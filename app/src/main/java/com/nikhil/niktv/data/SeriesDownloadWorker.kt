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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import java.io.File

/** A parent owns its manifest and advances only after a child is durably playable. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SeriesDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    companion object { private val iptvSlot = Semaphore(1) }
    private val app get() = applicationContext
    private val store get() = SeriesDownloadJobs.store(app)
    private lateinit var jobId: String
    private var generation = -1L
    private fun current(): SeriesDownloadJob = store.get(jobId)?.takeIf { it.generation == generation && it.runnable }
        ?: throw CancellationException("Series queue stopped")
    private fun update(change: (SeriesDownloadJob) -> SeriesDownloadJob): SeriesDownloadJob =
        store.edit(jobId, generation = generation, change = change) ?: throw CancellationException("Series queue stopped")
    private fun episode(index: Int, change: (SeriesDownloadEpisode) -> SeriesDownloadEpisode) = update { old ->
        old.copy(episodes = old.episodes.mapIndexed { position, value -> if (position == index) change(value) else value })
    }
    private suspend fun assertOwner(job: SeriesDownloadJob) {
        val users = UserSyncStore.get(app)
        check(users.selectedAccount.value == job.owner.accountId) { "Select this download's account, then resume the series" }
        check(users.dao.records(job.owner.accountId).any {
            it.collection == "profile" && it.recordId == job.owner.profileId && !it.deleted
        }) { "The download profile is no longer available" }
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
            val torrent = if (original.backend == SeriesDownloadBackend.TORRENT) TorrentSeriesDownloadResolver(app) else null
            if (original.backend == SeriesDownloadBackend.IPTV) iptv = IptvSeriesDownloadResolver(app, original.owner, original.portalKey)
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
                } else iptv!!.enumerate(original.series)
                check(rows.isNotEmpty()) { "No episodes are available to download" }
                assertOwner(current())
                val previous = ProfileStore(app).scoped(original.owner).offlineDownloads.first()
                val manifest = orderedSeriesEpisodes(rows).map { row ->
                    val existing = previous.firstOrNull { it.profileKey == original.portalKey && it.catalogType == CatalogType.SERIES && it.media.id == row.id }
                    val uri = existing?.let { OfflineMediaDownloads.playableUri(app, it.requestId, it.sourceUrl, it.downloadId) }
                    if (existing != null && uri != null) {
                        val info = OfflineMediaDownloads.info(app, existing.requestId, existing.downloadId)
                        SeriesDownloadEpisode(seriesDownloadMediaSnapshot(row), SeriesDownloadEpisodeState.COMPLETE, existing.requestId,
                            existing.downloadId, existing.fileType, info.bytesDownloaded, info.totalBytes, uri)
                    } else SeriesDownloadEpisode(seriesDownloadMediaSnapshot(row))
                }
                update { it.copy(episodes = manifest, manifestComplete = true, state = SeriesDownloadState.DOWNLOADING) }
            } else update { it.copy(state = SeriesDownloadState.DOWNLOADING, episodes = it.episodes.map { ep ->
                if (ep.state == SeriesDownloadEpisodeState.COMPLETE && ep.outputUri?.let { uri -> SeriesDownloadFiles.exists(app, uri, ep.totalBytes) } == true) ep
                else ep.copy(state = SeriesDownloadEpisodeState.QUEUED, error = null)
            }) }
            coroutineScope {
                val notifier = launch {
                    while (isActive) { delay(1_500); setForeground(notification(current())) }
                }
                try {
                    if (torrent == null) iptvSlot.withPermit { runLane(iptv!!, null) }
                    else listOf(launch { runLane(null, torrent) }, launch { runLane(null, torrent) }).joinAll()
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
            store.edit(jobId, generation = generation) { it.copy(
                state = if (failure is IptvSeriesDownloadAccessException) SeriesDownloadState.PAUSED else SeriesDownloadState.FAILED,
                error = if (failure is IptvSeriesDownloadAccessException) failure.message else
                    "Could not finish this series. Check the connection and available storage, then resume. Completed episodes are saved.") }
            Result.failure()
        } finally {
            withContext(NonCancellable) {
                iptv?.close()
                // WorkManager may stop this generation while the app is not open.
                // Preserve children and partial pieces; a resumed parent reconciles them.
                TorrentOfflineDownloads.children(app, jobId, original.owner).filter { it.state !in setOf("complete", "cancelled") }
                    .forEach { child -> runCatching { TorrentOfflineDownloads.pause(app, TorrentOfflineDownloads.PREFIX + child.id, original.owner) } }
            }
        }
    }
    private suspend fun runLane(iptv: IptvSeriesDownloadResolver?, torrent: TorrentSeriesDownloadResolver?) {
        var consecutiveFailures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            var index: Int? = null
            val job = update { old ->
                index = old.episodes.indexOfFirst { it.state == SeriesDownloadEpisodeState.QUEUED }.takeIf { it >= 0 }
                old.copy(episodes = old.episodes.mapIndexed { position, value ->
                    if (position == index) value.copy(state = SeriesDownloadEpisodeState.DOWNLOADING) else value })
            }
            val position = index ?: return
            assertOwner(job)
            try {
                if (torrent != null) torrentEpisode(job, position, torrent) else iptvEpisode(job, position, iptv!!)
                consecutiveFailures = 0
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                episode(position) { it.copy(state = SeriesDownloadEpisodeState.FAILED,
                    error = "This episode could not be saved. Resume to retry.") }
                consecutiveFailures++
                // Stop a broken provider/source loop instead of probing an entire
                // long series while it is unavailable or explicitly rate-limited.
                if ((portalSearchRetryAfterSeconds(failure) ?: 0) > 0 || failure is IptvSeriesDownloadAccessException || consecutiveFailures >= 3) throw failure
            }
        }
    }
    private fun metadata(media: MediaItem) = TmdbEpisode(media.seasonNumber ?: 1, media.episodeNumber ?: 1,
        media.title, media.description, media.episodeAirDate, media.logo)
    private suspend fun torrentEpisode(job: SeriesDownloadJob, index: Int, resolver: TorrentSeriesDownloadResolver) {
        val entry = current().episodes[index]
        val card = requireNotNull(job.torrentCard)
        var handle = entry.handle
        if (handle == null) {
            val orphan = TorrentOfflineDownloads.children(app, job.id, job.owner)
                .filter { it.identity == entry.media.id && it.state != "cancelled" && it.source.isNotBlank() }
                .maxByOrNull { if (it.state == "complete") Long.MAX_VALUE else it.bytes }
            if (orphan != null) {
                handle = OfflineDownloadHandle(TorrentOfflineDownloads.PREFIX + orphan.id, fileType = orphan.extension.uppercase())
                episode(index) { it.copy(requestId = handle!!.requestId, fileType = handle!!.fileType) }
            }
        }
        if (handle != null) {
            val child = TorrentOfflineDownloads.load(app, handle.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))
            if (child == null || child.state == "cancelled" || child.source.isBlank() ||
                OfflineMediaDownloads.info(app, handle.requestId).status == OfflineDownloadStatus.MISSING) {
                episode(index) { it.copy(requestId = "", downloadId = -1, outputUri = null, bytes = 0, totalBytes = null) }
                handle = null
            } else {
                TorrentOfflineLibrary.register(app, job.owner, handle, card, metadata(entry.media),
                    TorrentVideoFile(child.fileIndex, child.fileName, child.sizeBytes), null)
                if (child.state in setOf("paused", "stopped", "failed")) TorrentOfflineDownloads.resume(app, handle.requestId, job.owner)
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
            SeriesDownloadJobs.reportProgress(job.id, index, info.bytesDownloaded, info.totalBytes)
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
        val media = current().episodes[index].media
        current().episodes[index].outputUri?.let { abandoned ->
            runCatching { SeriesDownloadFiles.deleteUri(app, abandoned) }
            episode(index) { it.copy(outputUri = null) }
        }
        val request = SeriesDownloadFiles.requestId(job.id, media.id)
        episode(index) { it.copy(requestId = request, fileType = media.streamType.orEmpty()) }
        val offline = OfflineMediaDownload(requestId = request, profileKey = job.portalKey, catalogType = CatalogType.SERIES,
            media = media, series = job.series, fileType = media.streamType.orEmpty())
        check(ProfileStore(app).upsertOfflineDownload(offline, job.owner))
        val partial = SeriesDownloadFiles.partialFile(app, job.id, media.id)
        partial.parentFile?.mkdirs()
        val resolved = resolver.resolve(media, job.series)
        currentCoroutineContext().ensureActive()
        current()
        val manifest = offlineManifestMimeType(resolved.url, media.streamType)
        val extension = if (manifest != null) "mp4" else resolved.url.substringBefore('?').substringAfterLast('.', "mp4")
            .lowercase().takeIf { it in setOf("mp4", "mkv", "ts", "avi", "mov", "webm", "m4v") }
            ?: media.streamType?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "mp4"
        if (manifest != null) {
            partial.delete() // An interrupted transcode restarts this episode, preserving the queue.
            OfflineHlsExporter.export(app, resolved.url, partial, resolver.playbackHeaders(), manifest) { _, bytes ->
                current(); SeriesDownloadJobs.reportProgress(job.id, index, bytes, null)
            }
        } else SeriesHttpTransfer().download(resolved.url, resolver.playbackHeaders(), partial) { bytes, total ->
            current(); SeriesDownloadJobs.reportProgress(job.id, index, bytes, total)
        }
        SeriesDownloadFiles.verifyVideo(partial)
        assertOwner(current())
        var published: String? = null
        var durablyComplete = false
        val publicationContext = currentCoroutineContext()
        try {
            published = SeriesDownloadFiles.publish(app, partial,
                SeriesDownloadPaths.relativeDirectory(job.owner, job.backend, job.title, "${job.portalKey}|${job.series.id}", media.seasonNumber),
                SeriesDownloadPaths.episodeName(media, extension),
                checkActive = { publicationContext.ensureActive(); current() }) { pending -> episode(index) { it.copy(outputUri = pending) } }
            currentCoroutineContext().ensureActive()
            assertOwner(current())
            episode(index) { it.copy(state = SeriesDownloadEpisodeState.COMPLETE, bytes = partial.length(), totalBytes = partial.length(),
                outputUri = published, fileType = extension.uppercase(), error = null) }
            durablyComplete = true
            withContext(NonCancellable) {
                ProfileStore(app).upsertOfflineDownload(offline.copy(fileType = extension.uppercase()), job.owner, expectedRequestId = request)
            }
            partial.delete()
            File(partial.path + ".resume").delete()
        } catch (failure: Throwable) {
            if (!durablyComplete) published?.let { runCatching { SeriesDownloadFiles.deleteUri(app, it) } }
            throw failure
        }
    }
    private fun notification(job: SeriesDownloadJob): ForegroundInfo {
        val channel = "niktv-series-downloads"
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel, "Series downloads", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(app, channel).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(job.title).setContentText(if (!job.manifestComplete) "Finding all episodes…"
                else "${job.completedCount} of ${job.totalCount} episodes saved · Manage in Offline downloads")
            .setOnlyAlertOnce(true).setOngoing(true).setSilent(true)
            .setProgress(100, job.progress?.toInt() ?: 0, job.progress == null).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(46_000 + (job.id.hashCode() and 0xFFF), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(46_000 + (job.id.hashCode() and 0xFFF), notification)
    }
}
