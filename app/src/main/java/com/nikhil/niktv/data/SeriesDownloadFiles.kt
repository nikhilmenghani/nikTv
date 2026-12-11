package com.nikhil.niktv.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nikhil.niktv.model.MediaItem
import java.io.File

/** Publication and lookup for physical IPTV files owned by a series queue. */
internal object SeriesDownloadFiles {
    const val PREFIX = "series-file:"
    fun requestId(job: String, mediaId: String): String {
        val identity = java.security.MessageDigest.getInstance("SHA-256").digest(mediaId.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "$PREFIX$job:$identity"
    }
    fun partialFile(context: Context, job: String, mediaId: String): File {
        require(java.util.UUID.fromString(job).toString() == job)
        return File(context.filesDir, "series_partials/$job/${requestId(job, mediaId).substringAfterLast(':')}.part")
    }
    private fun entry(context: Context, request: String): SeriesDownloadEpisode? {
        val parts = request.removePrefix(PREFIX).split(':')
        if (!request.startsWith(PREFIX) || parts.size != 2) return null
        return SeriesDownloadJobs.store(context).get(parts[0])?.episodes?.firstOrNull { it.requestId == request }
    }
    fun info(context: Context, request: String): OfflineDownloadInfo {
        val episode = entry(context, request) ?: return OfflineDownloadInfo(OfflineDownloadStatus.MISSING)
        val parent = request.removePrefix(PREFIX).substringBefore(':').let { SeriesDownloadJobs.store(context).get(it) }
        val status = when {
            episode.state != SeriesDownloadEpisodeState.COMPLETE && parent?.state == SeriesDownloadState.PAUSED -> OfflineDownloadStatus.PAUSED
            episode.state != SeriesDownloadEpisodeState.COMPLETE && parent?.state == SeriesDownloadState.CANCELLED -> OfflineDownloadStatus.FAILED
            episode.state != SeriesDownloadEpisodeState.COMPLETE && parent?.state == SeriesDownloadState.FAILED -> OfflineDownloadStatus.FAILED
            else -> when (episode.state) {
            SeriesDownloadEpisodeState.COMPLETE -> if (playableUri(context, request) != null) OfflineDownloadStatus.COMPLETE else OfflineDownloadStatus.MISSING
            SeriesDownloadEpisodeState.FAILED -> OfflineDownloadStatus.FAILED
            SeriesDownloadEpisodeState.DOWNLOADING -> OfflineDownloadStatus.DOWNLOADING
            else -> OfflineDownloadStatus.QUEUED
            }
        }
        return OfflineDownloadInfo(status, if (status == OfflineDownloadStatus.COMPLETE) 100f else
            episode.totalBytes?.takeIf { it > 0 }?.let { (episode.bytes * 100.0 / it).toFloat().coerceIn(0f, 99f) }, episode.bytes, episode.totalBytes)
    }
    fun playableUri(context: Context, request: String): String? {
        val episode = entry(context, request)?.takeIf { it.state == SeriesDownloadEpisodeState.COMPLETE } ?: return null
        return episode.outputUri?.takeIf { exists(context, it, episode.totalBytes) }
    }
    fun exists(context: Context, value: String, expected: Long?): Boolean = runCatching {
        val uri = Uri.parse(value)
        val size = if (uri.scheme == "file") File(uri.path.orEmpty()).takeIf(File::isFile)?.length() ?: -1L
        else context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        size > 0 && (expected == null || size == expected)
    }.getOrDefault(false)
    fun remove(context: Context, request: String) {
        val episode = entry(context, request) ?: return
        val parts = request.removePrefix(PREFIX).split(':')
        SeriesDownloadJobs.store(context).edit(parts[0]) { job -> job.copy(
            state = SeriesDownloadState.FAILED, generation = job.generation + 1,
            error = "An episode was removed. Resume the series to download it again.",
            episodes = job.episodes.map { old -> if (old.requestId != request) old else old.copy(
                state = SeriesDownloadEpisodeState.FAILED, outputUri = null, bytes = 0, error = "Downloaded file was removed") }) }
        episode.outputUri?.let { deleteUri(context, it) }
    }
    fun deleteUri(context: Context, value: String) {
        val uri = Uri.parse(value)
        if (uri.scheme == "file") {
            val file = File(uri.path.orEmpty())
            check(!file.exists() || file.delete()) { "Could not delete the offline episode" }
        } else {
            context.contentResolver.delete(uri, null, null)
            check(!containsUri(context, value)) { "Could not delete the offline episode" }
        }
    }
    fun containsUri(context: Context, value: String): Boolean = runCatching {
        val uri = Uri.parse(value)
        if (uri.scheme == "file") File(uri.path.orEmpty()).exists()
        else context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)
    fun verifyVideo(file: File) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            check((0 until extractor.trackCount).any { extractor.getTrackFormat(it).getString("mime")?.startsWith("video/") == true }) {
                "The completed file contains no readable video track"
            }
        } finally { extractor.release() }
    }
    fun publish(context: Context, file: File, directory: String, name: String,
        checkActive: () -> Unit = {}, pending: (String) -> Unit): String {
        val relative = SeriesDownloadPaths.validateDirectory(directory)
        require(name == File(name).name && !name.contains('\\'))
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.')) ?: "video/mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$relative")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }) ?: error("Could not create the offline episode")
            try {
                pending(uri.toString())
                resolver.openOutputStream(uri, "wt")?.use { output -> file.inputStream().use { copy ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) { checkActive(); val read = copy.read(buffer); if (read < 0) break; output.write(buffer, 0, read) }
                } }
                    ?: error("Could not save the offline episode")
                checkActive()
                check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0)
                check(exists(context, uri.toString(), file.length())) { "The saved episode is incomplete" }
                return uri.toString()
            } catch (failure: Throwable) { runCatching { resolver.delete(uri, null, null) }; throw failure }
        }
        val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).canonicalFile
        val folder = File(root, relative).canonicalFile
        require(folder.path.startsWith(root.path + File.separator))
        check(folder.isDirectory || folder.mkdirs()) { "Allow storage access to save offline episodes" }
        val target = File(folder, name)
        val uri = Uri.fromFile(target).toString()
        try {
            pending(uri)
            file.inputStream().use { input -> target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) { checkActive(); val read = input.read(buffer); if (read < 0) break; output.write(buffer, 0, read) }
            } }
            checkActive()
            check(exists(context, uri, file.length()))
            android.media.MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime), null)
            return uri
        } catch (failure: Throwable) { target.delete(); throw failure }
    }
}
