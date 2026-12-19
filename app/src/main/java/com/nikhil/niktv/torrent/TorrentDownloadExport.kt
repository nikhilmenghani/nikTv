package com.nikhil.niktv.torrent

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

/** Publishes only a verified, app-owned file. The pending URI is journaled before copying. */
internal object TorrentDownloadExport {
    fun publish(context: Context, job: TorrentDownloadJob, source: File,
        checkActive: () -> Unit, pending: (String) -> Unit): String {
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
            pending(uri.toString())
            resolver.openOutputStream(uri, "wt")?.use { output -> copy(source, output, checkActive) }
                ?: error("Could not write Downloads/NikTV file")
            check(resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null) > 0) { "Could not finish Downloads/NikTV file" }
            check(exists(context, uri.toString(), job.sizeBytes)) { "Incomplete exported file" }
            return uri.toString()
        }
        val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), validatedTorrentDownloadDirectory(job.destinationPath))
        check(directory.isDirectory || directory.mkdirs()) { "Could not access Downloads/NikTV" }
        val target = File(directory, name)
        pending(Uri.fromFile(target).toString())
        target.outputStream().use { copy(source, it, checkActive) }
        check(target.length() == job.sizeBytes)
        android.media.MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime), null)
        return Uri.fromFile(target).toString()
    }

    private fun copy(source: File, output: OutputStream, checkActive: () -> Unit) {
        source.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkActive()
                val read = input.read(buffer)
                if (read < 0) return
                output.write(buffer, 0, read)
            }
        }
    }

    fun exists(context: Context, value: String, size: Long): Boolean = runCatching {
        val uri = Uri.parse(value)
        if (uri.scheme == "file") File(uri.path.orEmpty()).let { it.isFile && it.length() == size }
        else context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length == size } == true
    }.getOrDefault(false)

}
