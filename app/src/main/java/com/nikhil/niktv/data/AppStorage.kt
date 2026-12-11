package com.nikhil.niktv.data

import android.content.Context
import android.os.StatFs
import coil3.imageLoader
import com.nikhil.niktv.model.OfflineMediaDownload
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.nikhil.niktv.torrent.TorrentStreamCache

data class AppStorageSnapshot(
    val totalBytes: Long,
    val availableBytes: Long,
    val offlineDownloadBytes: Long,
    val artworkCacheBytes: Long,
    val subtitleCacheBytes: Long,
    val hlsWorkingBytes: Long,
    val temporaryCacheBytes: Long,
    val recordingBytes: Long = 0L,
    val mediaCacheBytes: Long = 0L
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
suspend fun appStorageSnapshot(
    context: Context,
    offlineDownloads: List<OfflineMediaDownload>
): AppStorageSnapshot = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val stats = StatFs(appContext.filesDir.absolutePath)

    // OFFLINE_OWNERSHIP_STORAGE_V47
    // Public Downloads/NikTV is shared with update APKs and may contain user files.
    // Count only public files that still have an explicit NikTV offline-download record.
    // Legacy Media3 downloads live in NikTV's private cache and are counted once via
    // cachedMediaBytes(), avoiding both unrelated public files and double-counting.
    val trackedPublicBytes = offlineDownloads
        .asSequence()
        .filter { it.downloadId >= 0L || it.requestId.startsWith("hls-export:") ||
            it.requestId.startsWith(SeriesDownloadFiles.PREFIX) ||
            it.requestId.startsWith(com.nikhil.niktv.torrent.TorrentOfflineDownloads.PREFIX) }
        .distinctBy { "${it.downloadId}|${it.requestId}" }
        .sumOf { entry ->
            val info = OfflineMediaDownloads.info(appContext, entry.requestId, entry.downloadId)
            // Series HTTP partials and torrent pieces are measured physically below;
            // only completed public outputs belong in this bucket.
            if ((entry.requestId.startsWith(SeriesDownloadFiles.PREFIX) ||
                    entry.requestId.startsWith(com.nikhil.niktv.torrent.TorrentOfflineDownloads.PREFIX)) &&
                info.status != OfflineDownloadStatus.COMPLETE) 0L else info.bytesDownloaded.coerceAtLeast(0L)
        }

    val artworkDirectory = File(appContext.cacheDir, "artwork_cache")
    val sharedArtworkDirectory = File(appContext.cacheDir, "image_cache")
    val subtitleDirectory = File(appContext.cacheDir, "subtitles")
    val hlsDirectory = File(appContext.cacheDir, "hls_exports")
    val torrentStreams = File(appContext.cacheDir, "torrent_streams")
    val torrentPartials = File(appContext.filesDir, "torrent_partial")
    val torrentDownloads = File(appContext.filesDir, "torrent_downloads")
    val seriesPartials = File(appContext.filesDir, "series_partials")
    val retainedStreams = File(appContext.filesDir, "torrent_stream_cache")
    val namedCacheBytes = directorySize(artworkDirectory) + directorySize(sharedArtworkDirectory) + directorySize(subtitleDirectory)
    // discovery_preview is deliberately unnamed: its bounded public metadata is
    // reported as temporary cache and removed by clearTemporaryCaches.
    val allCacheBytes = directorySize(appContext.cacheDir) +
        (appContext.externalCacheDir?.let(::directorySize) ?: 0L)
    if (com.nikhil.niktv.BuildConfig.DEBUG) android.util.Log.i("NikTvStorage", "catalogues=${directorySize(File(appContext.cacheDir, "catalogues-v1"))}, artwork=${directorySize(artworkDirectory)}, other=${(allCacheBytes - namedCacheBytes - directorySize(File(appContext.cacheDir, "catalogues-v1"))).coerceAtLeast(0L)} bytes")

    AppStorageSnapshot(
        totalBytes = stats.totalBytes,
        availableBytes = stats.availableBytes,
        offlineDownloadBytes = trackedPublicBytes + directorySize(torrentDownloads),
        mediaCacheBytes = OfflineMediaDownloads.cachedMediaBytes(appContext) + directorySize(hlsDirectory) +
            TorrentStreamCache.allocatedBytes(torrentStreams) + TorrentStreamCache.allocatedBytes(torrentPartials) + TorrentStreamCache.allocatedBytes(retainedStreams) +
            TorrentStreamCache.allocatedBytes(seriesPartials),
        artworkCacheBytes = directorySize(artworkDirectory) + directorySize(sharedArtworkDirectory),
        subtitleCacheBytes = directorySize(subtitleDirectory),
        hlsWorkingBytes = 0L,
        temporaryCacheBytes = (allCacheBytes - namedCacheBytes - directorySize(hlsDirectory) - directorySize(torrentStreams)).coerceAtLeast(0L),
        recordingBytes = LiveTvRecorder.recordings(appContext, includeDuration = false)
            .distinctBy { it.uri }.sumOf { it.sizeBytes.coerceAtLeast(0L) }
    )
}

suspend fun clearArtworkCache(context: Context): Long = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val directory = File(appContext.cacheDir, "artwork_cache")
    val sharedDirectory = File(appContext.cacheDir, "image_cache")
    val before = directorySize(directory) + directorySize(sharedDirectory)
    runCatching { appContext.imageLoader.memoryCache?.clear() }
    runCatching { appContext.imageLoader.diskCache?.clear() }
    deleteDirectoryContents(directory)
    val after = directorySize(directory) + directorySize(sharedDirectory)
    (before - after).coerceAtLeast(0L)
}

suspend fun clearSubtitleCache(context: Context): Long =
    clearDirectory(context, File(context.cacheDir, "subtitles"))

suspend fun clearHlsWorkingFiles(context: Context): Long =
    clearDirectory(context, File(context.cacheDir, "hls_exports"))

suspend fun clearTemporaryCaches(context: Context): Long = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    // Flow owns live SimpleCache/OkHttp instances. Deleting their files here would
    // invalidate open indexes; its own storage screen clears them through their owners.
    val excluded = setOf("artwork_cache", "image_cache", "subtitles", "hls_exports", "data",
        "exoplayer", "exoplayer_music", "http_cache", "torrent_streams")
    val before = unnamedCacheSize(appContext, excluded)
    deleteDirectoryContents(appContext.cacheDir, excluded, setOf("workdb.sqlite"))
    appContext.externalCacheDir?.let(::deleteDirectoryContents)
    (before - unnamedCacheSize(appContext, excluded)).coerceAtLeast(0L)
}

private suspend fun clearDirectory(context: Context, directory: File): Long =
    withContext(Dispatchers.IO) {
        val before = directorySize(directory)
        deleteDirectoryContents(directory)
        (before - directorySize(directory)).coerceAtLeast(0L)
    }

private fun unnamedCacheSize(context: Context, excludedNames: Set<String>): Long =
    (context.cacheDir.listFiles()
        ?.filterNot { it.name in excludedNames || it.name.startsWith("workdb.sqlite") }
        ?.sumOf(::directorySize) ?: 0L) +
        (context.externalCacheDir?.let(::directorySize) ?: 0L)

internal fun directorySize(directory: File): Long {
    if (!directory.exists()) return 0L
    if (directory.isFile) return directory.length().coerceAtLeast(0L)
    return directory.listFiles()?.sumOf(::directorySize) ?: 0L
}

private fun deleteDirectoryContents(
    directory: File,
    excludedNames: Set<String> = emptySet(),
    excludedPrefixes: Set<String> = emptySet()
) {
    directory.listFiles()?.filterNot { child ->
        child.name in excludedNames || excludedPrefixes.any(child.name::startsWith)
    }?.forEach { child ->
        if (child.isDirectory) child.deleteRecursively() else child.delete()
    }
}
