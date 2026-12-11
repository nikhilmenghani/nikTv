package com.nikhil.niktv.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One episode's private partial. Append only when the server validates its exact representation. */
internal class SeriesHttpTransfer(
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(false).build(),
) {
    suspend fun download(url: String, headers: Map<String, String>, partial: File,
        progress: (Long, Long?) -> Unit = { _, _ -> }): File {
        partial.parentFile?.mkdirs()
        val journal = android.util.AtomicFile(File(partial.path + ".resume"))
        val previous = runCatching { journal.openRead().use { JSONObject(it.bufferedReader().readText()) } }.getOrNull()
        if (previous?.optBoolean("ready") == true && partial.isFile && partial.length() > 0 &&
            partial.length() == previous.optLong("total", -1)) return partial
        val validator = previous?.optString("validator")?.takeIf(String::isNotBlank)
        val offset = partial.takeIf { it.isFile && validator != null }?.length() ?: 0L
        val coroutine = currentCoroutineContext()
        coroutine.ensureActive()
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").apply {
            headers.forEach { (name, value) -> header(name, value) }
            if (offset > 0) { header("Range", "bytes=$offset-"); header("If-Range", validator!!) }
        }.build()
        return http.newCall(request).readSeriesResponse { response ->
            coroutine.ensureActive()
            if (response.code == 416) {
                journal.delete()
                throw IOException("The partial needs to restart; resume this episode again")
            }
            if (!response.isSuccessful) throw IOException("Download server returned HTTP ${response.code}")
            val body = response.body ?: throw IOException("Download server returned no video")
            val type = body.contentType()?.toString().orEmpty().lowercase()
            if (type.startsWith("text/") || type.contains("json") || type.contains("html"))
                throw IOException("Download server returned a page instead of a video")
            val nextValidator = response.header("ETag")?.takeUnless { it.startsWith("W/") }
                ?: response.header("Last-Modified")
            val range = response.header("Content-Range")?.let { Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(it) }
            val append = response.code == 206 && offset > 0
            if (response.code == 206 && (range == null || range.groupValues[1].toLongOrNull() != offset ||
                    append && nextValidator != null && nextValidator != validator)) {
                journal.delete()
                throw IOException("The server changed the video; resume will restart this episode")
            }
            val responseLength = body.contentLength().takeIf { it >= 0 }
            val total = if (response.code == 206) range!!.groupValues[3].toLong() else responseLength
            if (append && range!!.groupValues[2].toLong() < offset || total != null && total <= 0)
                throw IOException("The server returned an invalid video length")
            val metadata = JSONObject().put("validator", nextValidator.orEmpty()).put("total", total ?: -1L)
            // Invalidate the old representation BEFORE truncating. A process
            // death must never pair an old prefix with a new ETag.
            if (!append) {
                journal.delete()
                java.io.FileOutputStream(partial, false).use { it.fd.sync() }
            }
            val out = journal.startWrite()
            try { out.write(metadata.toString().toByteArray()); journal.finishWrite(out) }
            catch (failure: Throwable) { journal.failWrite(out); throw failure }
            var count = if (append) offset else 0L
            java.io.FileOutputStream(partial, append).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var reportedAt = 0L
                    while (true) {
                        coroutine.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        count += read
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - reportedAt >= 750) { progress(count, total); reportedAt = now }
                    }
                    output.fd.sync()
                }
            }
            coroutine.ensureActive()
            if (count <= 0 || total != null && count != total) throw IOException("The video download ended before the file was complete")
            val finished = journal.startWrite()
            try {
                finished.write(metadata.put("ready", true).put("total", count).toString().toByteArray())
                journal.finishWrite(finished)
            } catch (failure: Throwable) { journal.failWrite(finished); throw failure }
            progress(count, count)
            partial
        }
    }
}

/** The cancelled caller must not release its partial-file lease before the reader closes it. */
private suspend fun <T> Call.readSeriesResponse(read: (Response) -> T): T {
    val closed = CompletableDeferred<Unit>()
    try {
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    try { continuation.resumeWithException(e) } finally { closed.complete(Unit) }
                }
                override fun onResponse(call: Call, response: Response) {
                    try { continuation.resume(response.use(read)) }
                    catch (failure: Exception) { continuation.resumeWithException(failure) }
                    finally { closed.complete(Unit) }
                }
            })
        }
    } finally { withContext(NonCancellable) { closed.await() } }
}
