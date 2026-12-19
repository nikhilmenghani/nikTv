package com.nikhil.niktv.torrent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.text.format.Formatter
import com.nikhil.niktv.BuildConfig
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import java.io.IOException
import java.text.NumberFormat
import kotlin.math.roundToInt

/** Foreground, process-independent native download. No loopback URL is persisted. */
class TorrentDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val key = requireNotNull(inputData.getString(KEY_JOB))
        val job = withContext(Dispatchers.IO) { requireNotNull(TorrentOfflineDownloads.load(applicationContext, key)) }
        return notification(job, waiting = true)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val jobId = inputData.getString(KEY_JOB) ?: return@withContext Result.failure()
        var job = TorrentOfflineDownloads.claim(applicationContext, jobId, inputData.getLong(KEY_GENERATION, 0)) ?: return@withContext Result.failure()
        var engine: TorrentStreamEngine? = null
        var discardPartial = false
        val policy = com.nikhil.niktv.data.DownloadPolicy(applicationContext)
        var counted = false
        var permitAcquired = false
        try {
            if (job.parentJobId != null && job.state != "complete") {
                com.nikhil.niktv.data.awaitSetupRecovery(applicationContext)
                TorrentOfflineDownloads.ensureParentActive(applicationContext, job)
            }
            val workContext = currentCoroutineContext()
            TorrentOfflineDownloads.recoverCompleted(applicationContext, job) { workContext.ensureActive() }?.let { uri ->
                discardPartial = true
                return@withContext Result.success(workDataOf("output_uri" to uri))
            }
            // WorkManager may run many independent jobs. Waiting in foreground
            // is cancellable and creates no session or competing network stream.
            setForeground(notification(job, waiting = true))
            policy.awaitNetwork()
            while (!counted) {
                val count = runningJobs.get()
                if (count < policy.torrentJobs && runningJobs.compareAndSet(count, count + 1)) counted = true
                else delay(750)
            }
            TorrentDownloadSlots.slots.acquire()
            permitAcquired = true
            currentCoroutineContext().ensureActive()
            TorrentOfflineDownloads.ensureParentActive(applicationContext, job)
            TorrentOfflineDownloads.update(applicationContext, jobId, "downloading", generation = job.generation)
            // Queued jobs may outlive a signed download URL. Resolve their stable
            // detail page only when the worker actually starts/retries.
            MyTorrentClubPreferences.load(applicationContext)
            setForeground(notification(job))
            val source = TorrentSearchRepository().resolveInput(job.source)
            val testOptions = regressionOptions.takeIf { BuildConfig.DEBUG && applicationContext.packageName.endsWith(".regression") }
            val initialRate = policy.torrentRate
            val running = TorrentStreamEngine(applicationContext, (testOptions ?: TorrentEngineOptions(downloadLimitBytesPerSecond = initialRate)).copy(
                cacheLimitBytes = if (job.setup != null) Long.MAX_VALUE else job.sizeBytes, persistentCacheId = jobId, preserveCacheOnClose = true,
                allowDownloadFiles = job.genericFile)).also { engine = it }
            val files = running.prepare(source)
            if (job.setup != null) {
                currentCoroutineContext().ensureActive()
                job = finishTorrentSetup(applicationContext, job, files, running.sourceInfoHash)
                    ?: return@withContext Result.success()
            }
            val video = files.firstOrNull { it.index == job.fileIndex && it.name == job.fileName && it.sizeBytes == job.sizeBytes }
                ?: files.singleOrNull { it.name == job.fileName && it.sizeBytes == job.sizeBytes }
                ?: error("The chosen video is no longer present in this torrent")
            coroutineScope {
                val transferScope = this
                val bandwidth = launch {
                    var previous = initialRate
                    while (testOptions == null) {
                        delay(2000)
                        val rate = policy.torrentRate
                        if (rate != previous) { running.setDownloadLimit(rate); previous = rate }
                    }
                }
                val progress = launch {
                    var last = 0L
                    var wasDownloading = false
                    running.status.collect { status ->
                        val downloading = status.stage == "Downloading"
                        // Do not throttle the handoff from preparation to the real progress bar.
                        if (downloading != wasDownloading || SystemClock.elapsedRealtime() - last >= 1_000) {
                            wasDownloading = downloading
                            try { TorrentOfflineDownloads.ensureParentActive(applicationContext, job) }
                            catch (cancelled: CancellationException) { transferScope.cancel(cancelled); throw cancelled }
                            last = SystemClock.elapsedRealtime()
                            // Metadata lookup and disk verification report zero until the native
                            // session has rebuilt its piece map after a restart.
                            val bytes = (if (downloading) status.downloadedBytes
                                else maxOf(job.bytes, status.downloadedBytes)).coerceIn(0, job.sizeBytes)
                            val percent = (bytes.toDouble() * 100 / job.sizeBytes).toInt().coerceIn(0, 99)
                            val seeds = status.seeds.coerceAtLeast(0)
                            val leeches = (status.peers - seeds).coerceAtLeast(0)
                            TorrentOfflineDownloads.update(applicationContext, jobId, "downloading", bytes,
                                seeders = seeds, leechers = leeches, bytesPerSecond = status.downloadBytesPerSecond, generation = job.generation)
                            setProgress(workDataOf("progress" to percent, "bytes" to bytes, "total_bytes" to job.sizeBytes,
                                "seeders" to seeds, "leechers" to leeches, "bytes_per_second" to status.downloadBytesPerSecond))
                            if (downloading) setForeground(notification(job, downloaded = bytes, seeders = seeds,
                                leechers = leeches, speed = status.downloadBytesPerSecond))
                        }
                    }
                }
                try {
                    running.selectDownload(video.index)
                    val completed = running.completedFile()
                    // Rename only after native disk/alert workers have stopped.
                    bandwidth.cancelAndJoin()
                    running.closeAndAwait()
                    progress.cancelAndJoin()
                    currentCoroutineContext().ensureActive()
                    TorrentOfflineDownloads.ensureParentActive(applicationContext, job)
                    val uri = TorrentOfflineDownloads.publish(applicationContext, job, completed) { workContext.ensureActive() }
                    discardPartial = true
                    Result.success(workDataOf("output_uri" to uri, "bytes" to job.sizeBytes, "total_bytes" to job.sizeBytes))
                } finally { bandwidth.cancelAndJoin(); progress.cancelAndJoin() }
            }
        } catch (cancelled: CancellationException) {
            // Explicit pause/cancel advances the generation, so this only reaches interrupted work.
            TorrentOfflineDownloads.update(applicationContext, jobId, "queued",
                error = "Transfer interrupted · Waiting to resume", generation = job.generation)
            throw cancelled
        } catch (failure: Exception) {
            // Android can defer foreground promotion when the user leaves immediately after enqueue.
            val restricted = generateSequence<Throwable>(failure) { it.cause }.take(6)
                .any { it.javaClass.simpleName == "ForegroundServiceStartNotAllowedException" }
            val retry = policy.enabled("retry") && (failure is IOException || restricted) && runAttemptCount < 5
            discardPartial = false // Preserve hash-verified pieces for explicit resume after failures.
            val reason = when {
                !retry -> "Download interrupted. Resume or choose another source."
                failure is TorrentDownloadStalled -> "No progress for 5 min · Retrying"
                restricted -> "Waiting for Android to allow the download"
                else -> "Transfer interrupted · Retrying"
            }
            TorrentOfflineDownloads.update(applicationContext, jobId, if (retry) "queued" else "failed",
                engine?.status?.value?.downloadedBytes?.takeIf { it > 0 } ?: -1, reason, generation = job.generation)
            if (retry) Result.retry() else Result.failure()
        } finally {
            withContext(NonCancellable) {
                try {
                    engine?.closeAndAwait()
                    TorrentOfflineDownloads.release(applicationContext, jobId, discardPartial)
                } finally {
                    if (counted) runningJobs.decrementAndGet()
                    if (permitAcquired) TorrentDownloadSlots.slots.release()
                }
            }
        }
    }

    private fun notification(job: TorrentDownloadJob, downloaded: Long? = null, waiting: Boolean = false,
        seeders: Int = 0, leechers: Int = 0, speed: Long = 0): ForegroundInfo {
        if (Build.VERSION.SDK_INT >= 26) applicationContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Torrent downloads", NotificationManager.IMPORTANCE_LOW))
        val cancelIntent = Intent(applicationContext, TorrentDownloadCancelReceiver::class.java).putExtra(KEY_JOB, job.id)
        val cancel = PendingIntent.getBroadcast(applicationContext, id.hashCode(), cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(if (waiting) "Queued · ${job.title}" else "Downloading ${job.title}")
            .torrentDownloadProgress(applicationContext, job, downloaded, waiting, seeders, leechers, speed)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, "Cancel", cancel).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(22_000 + (id.hashCode() and 0xFFFF), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else ForegroundInfo(22_000 + (id.hashCode() and 0xFFFF), notification)
    }

    companion object {
        private val runningJobs = java.util.concurrent.atomic.AtomicInteger()
        const val KEY_JOB = "torrent_job_id"
        const val KEY_GENERATION = "torrent_job_generation"
        /** Only read by the isolated debuggable regression package. */
        @Volatile internal var regressionOptions: TorrentEngineOptions? = null
        private const val CHANNEL = "niktv-torrent-downloads"
    }
}

// Android progress levels use 10,000 steps. Null means preparation, whereas
// zero is a valid byte count for a transfer that has just started.
private const val PROGRESS_STEPS = 10_000

internal fun NotificationCompat.Builder.torrentDownloadProgress(context: Context, job: TorrentDownloadJob, downloaded: Long?,
    waiting: Boolean = false, seeders: Int = 0, leechers: Int = 0, speed: Long = 0): NotificationCompat.Builder {
    // Builders default to "now", which reorders simultaneous transfers on every progress tick.
    // Android sorts keys lexically ascending, so invert time to match newest-first timestamps.
    setWhen(job.createdAtMillis)
    setSortKey((Long.MAX_VALUE - job.createdAtMillis).toString().padStart(19, '0') + ":" + job.id)
    val total = job.sizeBytes
    if (waiting || downloaded == null || total <= 0) {
        val status = if (waiting) "Waiting for a download slot" else "Preparing download…"
        return setContentText(status).setProgress(PROGRESS_STEPS, 0, true)
    }
    val bytes = downloaded.coerceIn(0L, total)
    val scaled = bytes.toDouble() / total * PROGRESS_STEPS
    val level = when (bytes) {
        0L -> 0
        total -> PROGRESS_STEPS
        else -> scaled.roundToInt().coerceIn(1, PROGRESS_STEPS - 1)
    }
    val format = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 2 }
    val percent = (if (bytes > 0 && scaled < 1) "<" else "") + format.format(level.toDouble() / PROGRESS_STEPS)
    val status = "${Formatter.formatFileSize(context, bytes)} / ${Formatter.formatFileSize(context, total)} · $percent"
    val stats = "${Formatter.formatFileSize(context, speed)}/s · $seeders seeders · $leechers leechers (connected)"
    return setContentText(status).setStyle(NotificationCompat.BigTextStyle().bigText("$status\n$stats"))
        .setProgress(PROGRESS_STEPS, level, false)
}

class TorrentDownloadCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val jobId = intent.getStringExtra(TorrentDownloadWorker.KEY_JOB) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val job = TorrentOfflineDownloads.load(context, jobId)
            if (job?.parentJobId != null) {
                try { com.nikhil.niktv.data.SeriesDownloadJobs.cancel(context, job.parentJobId, job.owner) }
                catch (_: Exception) { /* Keep notification failures out of the app's uncaught handler. */ }
                finally { pending.finish() }
            } else try {
                if (job != null) TorrentOfflineDownloads.cancel(context, TorrentOfflineDownloads.PREFIX + jobId, job.owner)
            } catch (_: Exception) {
                // The task may have been removed from Downloads while the notification was visible.
            } finally { pending.finish() }
        }
    }
}
