package com.nikhil.niktv.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.nikhil.niktv.sports.CricketHighlightsRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun downloadDelay(error: Throwable): Long? {
    for (cause in generateSequence(error) { it.cause }) {
        if (cause is Exception) portalSearchRetryAfterSeconds(cause)?.let { return it }
        if (cause is PortalHttpException && cause.statusCode == 503) return 60
        if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException &&
            cause.responseCode in listOf(429, 503)) return providerRetryAfterSeconds(
                cause.headerFields.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull()) ?: 60
    }
    return null
}

internal suspend fun <T> DownloadPolicy.transfer(portal: String?, waiting: (String) -> Unit,
    action: suspend (Int) -> T): T = coroutineScope {
    // Reconfigure the transfer if playback needs a connection. Cancel, drain, then
    // resume from durable offsets. Never open a replacement on top of an old writer.
    while (true) {
        currentCoroutineContext().ensureActive()
        val streams = lanes(portal)
        if (!wifiAllowed() || streams == 0) {
            waiting(if (streams == 0) "Waiting for playback to finish" else "Waiting for Wi-Fi")
            delay(1500)
            continue
        }
        if (portal != null) checkPortal(portal)
        val task = async { action(streams) }
        var restart = false
        while (!task.isCompleted) {
            if (withTimeoutOrNull(1000) { task.join(); true } == true) break
            if (!wifiAllowed() || lanes(portal) < streams) {
                task.cancelAndJoin()
                restart = task.isCancelled
                break
            }
        }
        if (!restart) return@coroutineScope task.await()
    }
    @Suppress("UNREACHABLE_CODE") error("unreachable")
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ManagedDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    internal companion object {
        @Volatile var regressionHighlight: ((String) -> Pair<com.nikhil.niktv.sports.SportsStream, String>)? = null
    }

    private val app get() = applicationContext
    private val policy by lazy { DownloadPolicy(app) }
    private val jobs = ManagedDownloads

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("id") ?: return@withContext Result.failure()
        SeriesDownloadRuntime.execution(id).withLock {
            val job = jobs.read(app, id)?.takeIf { it.generation == inputData.getLong("generation", -1) &&
                it.status in setOf("QUEUED", "DOWNLOADING") } ?: return@withLock Result.success()
            try {
                setForeground(notification(job, null, "Preparing download"))
                if (job.portal != null) policy.withPortal(job.portal) { runJob(job) } else runJob(job)
                Result.success()
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { runCatching { state(job, "QUEUED", "Waiting to resume") } }
                throw cancelled
            } catch (failure: Exception) {
                val wait = downloadDelay(failure)
                val retry = wait == null && policy.enabled("retry") && runAttemptCount < 4 &&
                    failure !is InsufficientDownloadSpace &&
                    generateSequence<Throwable>(failure) { it.cause }.any { it is IOException }
                val reason = when {
                    wait != null -> "Provider limit · Try again after $wait seconds"
                    retry -> "Connection interrupted · Retrying"
                    failure is SecurityException -> "Check access for this profile"
                    failure is InsufficientDownloadSpace -> "Free up storage and resume"
                    else -> "Could not save video · Resume or choose another source"
                }
                state(job, if (retry) "QUEUED" else "FAILED", reason)
                if (retry) Result.retry() else Result.failure()
            } finally { jobs.clear(id) }
        }
    }

    private fun state(job: ManagedTransfer, status: String, message: String?) {
        val snapshot = jobs.clear(job.id)
        jobs.update(app, job) { it.copy(status = status, message = message,
            bytes = snapshot?.bytesDownloaded ?: it.bytes, total = snapshot?.totalBytes ?: it.total) }
    }

    private suspend fun runJob(job: ManagedTransfer) {
        val output = File(jobs.folder(app, job.id), if (job.mime == null) "video.part" else "video.mp4")
        job.output?.let { SeriesDownloadFiles.deleteUri(app, it) }
        jobs.update(app, job) { it.copy(status = "DOWNLOADING", message = null, output = null) }
        var last = 0L
        var start = android.os.SystemClock.elapsedRealtime()
        var baseline = -1L
        fun report(bytes: Long, total: Long?, pct: Int?, step: String? = null) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (baseline < 0 || bytes < baseline) { baseline = bytes; start = now }
            if (now - last < 750 && step == null) return
            last = now
            val speed = (bytes - baseline) * 1000 / (now - start).coerceAtLeast(1)
            jobs.report(job.id, OfflineDownloadInfo(OfflineDownloadStatus.DOWNLOADING, pct?.toFloat(),
                bytes, total, bytesPerSecond = speed, preparation = step))
            setForegroundAsync(notification(job, pct, step ?: "Downloading"))
        }
        policy.transfer(job.portal, { reason ->
            val previous = jobs.info(app, job.request)
            report(previous.bytesDownloaded, previous.totalBytes, null, reason)
        }) { lanes ->
            val resolved = job.cricketId?.let {
                if (!canSaveCricket(app, job.owner)) throw SecurityException()
                if (com.nikhil.niktv.BuildConfig.DEBUG && app.packageName.endsWith(".regression"))
                    return@let requireNotNull(regressionHighlight).invoke(it)
                CricketHighlightsRepository().apply {
                    job.region?.let { region = it }
                    job.version?.let { appVersion = it }
                }.downloadSource(it, job.listing)
            }
            val stream = resolved?.first
            val lease = job.videoId?.let { AbibliPlaybackLease.open(AbibliPlaybackSpec(it)) }
            try {
                val url = lease?.url ?: stream?.link ?: job.url
                val headers = if (lease != null) emptyMap() else stream?.headers ?: job.headers
                if (job.mime != null) {
                    SegmentTransfer.export(app, url, headers, job.mime, output,
                        { if (stream == null) lanes else minOf(2, lanes) }, transcode = lease != null,
                        highlightDuration = resolved?.second) { pct, bytes ->
                        report(bytes, null, pct, if (pct >= 90) "Finalizing video" else null)
                    }
                } else SeriesHttpTransfer(parallelism = { lanes }).download(url, headers, output) { bytes, total ->
                    report(bytes, total, total?.let { (100.0 * bytes / it).toInt().coerceIn(0, 99) })
                }
            } finally { lease?.close() }
        }
        if (job.mime == null && policy.enabled("verify")) {
            try { SeriesDownloadFiles.verifyVideo(output) }
            catch (failure: Exception) { SeriesHttpTransfer.clearResumeMetadata(output); throw failure }
        }
        if (output.usableSpace < output.length() + 16L * 1024 * 1024) throw InsufficientDownloadSpace()
        val active = currentCoroutineContext()
        active.ensureActive()
        report(output.length(), output.length(), 99, "Saving offline")
        val published = SeriesDownloadFiles.publish(app, output,
            if (job.cricketId != null) "NikTV/Sports/Cricbuzz" else "NikTV/Offline",
            SeriesDownloadPaths.safeName(job.title) + "-${job.id}.${job.extension}", { active.ensureActive() }) { uri ->
            jobs.update(app, job) { it.copy(output = uri) }
        }
        try {
            jobs.update(app, job) { it.copy(status = "COMPLETE", output = published, bytes = output.length(),
                total = output.length(), url = "", headers = emptyMap(), message = null) }
        } catch (failure: Throwable) {
            SeriesDownloadFiles.deleteUri(app, published)
            throw failure
        }
        output.delete()
        SeriesHttpTransfer.clearResumeMetadata(output)
        SegmentTransfer.directory(output).deleteRecursively()
    }

    private fun notification(job: ManagedTransfer, percent: Int?, message: String): ForegroundInfo {
        val channel = OfflineMediaDownloads.CHANNEL_ID
        if (Build.VERSION.SDK_INT >= 26) app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, "Offline downloads", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(app, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(job.title)
            .setContentText(message + (percent?.let { " · $it%" } ?: ""))
            .setProgress(100, percent ?: 0, percent == null).setWhen(inputData.getLong("created", 0))
            .setSortKey(job.id).setOnlyAlertOnce(true).setOngoing(true).build()
        return ForegroundInfo(90000 + (id.hashCode() and 0xffff), notification,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
    }
}

internal class InsufficientDownloadSpace : IllegalStateException()

internal fun canSaveCricket(context: Context, owner: UserScope): Boolean {
    val hidden = ProfilePortalAccess.hidden(context, owner)
    return ProfilePortalAccess.CRICBUZZ !in hidden && "Highlights" !in ProfilePortalAccess.blocked(hidden, ProfilePortalAccess.HUB)
}
