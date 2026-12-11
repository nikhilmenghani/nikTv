package com.nikhil.niktv.torrent

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Publishes only a verified, app-owned file. The pending URI is journaled before copying. */
internal object TorrentDownloadExport {
    fun publish(context: Context, job: TorrentDownloadJob, source: File,
        pending: (String) -> Unit): String {
        val name = (job.publicationName ?: job.fileName).substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.', job.fileName).replace(Regex("[^\\p{L}\\p{N} ._-]"), "_")
            .trim().take(100).ifBlank { "NikTV download" } + "-${job.id}.${job.extension}"
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(job.extension)
            ?: "application/octet-stream"
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val uri = job.outputUri?.let(Uri::parse) ?: resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/${validatedTorrentDownloadDirectory(job.destinationPath)}")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }) ?: error("Could not create Downloads/NikTV file")
            try {
                pending(uri.toString())
                resolver.openOutputStream(uri, "wt")?.use { output -> source.inputStream().use { it.copyTo(output) } }
                    ?: error("Could not write Downloads/NikTV file")
                check(resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null) > 0) { "Could not finish Downloads/NikTV file" }
                return uri.toString()
            } catch (error: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw error
            }
        }
        val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), validatedTorrentDownloadDirectory(job.destinationPath))
        check(directory.isDirectory || directory.mkdirs()) { "Could not access Downloads/NikTV" }
        val target = File(directory, name)
        pending(Uri.fromFile(target).toString())
        try {
            source.copyTo(target, overwrite = true)
            android.media.MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime), null)
            return Uri.fromFile(target).toString()
        } catch (error: Throwable) { target.delete(); throw error }
    }

    fun exists(context: Context, value: String, size: Long): Boolean = runCatching {
        val uri = Uri.parse(value)
        if (uri.scheme == "file") File(uri.path.orEmpty()).let { it.isFile && it.length() == size }
        else context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length == size } == true
    }.getOrDefault(false)

    fun delete(context: Context, value: String) {
        val uri = Uri.parse(value)
        if (uri.scheme == "file") File(uri.path.orEmpty()).delete()
        else context.contentResolver.delete(uri, null, null)
    }
}
