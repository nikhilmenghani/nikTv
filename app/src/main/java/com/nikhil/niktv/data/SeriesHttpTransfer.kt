package com.nikhil.niktv.data

import android.util.AtomicFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One episode's private partial. Append only when the server validates its exact representation. */
internal class SeriesHttpTransfer(private val http: OkHttpClient = defaultHttp) {
    companion object {
        private val defaultHttp = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
        private val contentRange = Regex("bytes (\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE)
        private fun journal(partial: File) = AtomicFile(File(partial.path + ".resume"))
        fun clearResumeMetadata(partial: File) = journal(partial).delete()
    }

    suspend fun download(url: String, headers: Map<String, String>, partial: File,
        progress: (Long, Long?) -> Unit = { _, _ -> }): File {
        val coroutine = currentCoroutineContext()
        val journal = journal(partial)
        partial.parentFile?.mkdirs()
        var restarted = false
        while (true) {
            coroutine.ensureActive()
            val previous = runCatching { journal.openRead().bufferedReader().use { JSONObject(it.readText()) } }.getOrNull()
            val previousTotal = previous?.optLong("total", -1)?.takeIf { it > 0 }
            if (previous?.optBoolean("ready") == true && partial.isFile && partial.length() == previousTotal) return partial
            val validator = previous?.optString("validator")?.takeIf(String::isNotBlank)
            val offset = partial.takeIf { it.isFile && validator != null }?.length() ?: 0L
            val request = Request.Builder().url(url).apply {
                headers.forEach { (name, value) -> header(name, value) }
                header("Accept-Encoding", "identity")
                if (offset > 0) { header("Range", "bytes=$offset-"); header("If-Range", validator!!) }
            }.build()
            val complete = http.newCall(request).readSeriesResponse { response ->
                coroutine.ensureActive()
                if (response.code == 416 && offset > 0) {
                    journal.delete()
                    if (restarted) throw IOException("The server repeatedly rejected the video range")
                    restarted = true
                    return@readSeriesResponse false
                }
                if (response.code == 429 || response.code == 503)
                    throw PortalHttpException(response.code, providerRetryAfterSeconds(response.header("Retry-After")),
                        "The video server is temporarily unavailable")
                if (response.code != 200 && response.code != 206) throw IOException("Download server returned HTTP " + response.code)
                val body = response.body ?: throw IOException("Download server returned no video")
                val type = body.contentType()?.toString().orEmpty().lowercase()
                if (type.startsWith("text/") || type.contains("json") || type.contains("html"))
                    throw IOException("Download server returned a page instead of a video")
                val nextValidator = response.header("ETag")?.takeUnless { it.startsWith("W/") } ?: response.header("Last-Modified")
                val length = body.contentLength().takeIf { it >= 0 }
                val ranged = response.code == 206
                val append = ranged && offset > 0
                var total = length
                var expectedEnd = length
                if (ranged) {
                    val range = response.header("Content-Range")?.let(contentRange::matchEntire)?.groupValues
                    val start = range?.get(1)?.toLongOrNull()
                    val end = range?.get(2)?.toLongOrNull()
                    total = range?.get(3)?.toLongOrNull()
                    if (start != offset || end == null || total == null || end < offset || end >= total ||
                        length != null && length != end - offset + 1 ||
                        append && ((nextValidator != null && nextValidator != validator) || (previousTotal != null && previousTotal != total))) {
                        journal.delete()
                        if (append && !restarted) {
                            restarted = true
                            return@readSeriesResponse false
                        }
                        throw IOException("The server returned an invalid video range")
                    }
                    expectedEnd = end + 1
                }
                if (total == 0L) throw IOException("The server returned an empty video")
                // A 206 can omit an ETag already supplied with If-Range.
                val effectiveValidator = nextValidator ?: validator.takeIf { append }
                val metadata = JSONObject().put("validator", effectiveValidator.orEmpty()).put("total", total ?: -1L)
                if (!append) {
                    // A crash must never pair an old prefix with a new validator.
                    journal.delete()
                    FileOutputStream(partial, false).use { it.fd.sync() }
                }
                journal.save(metadata)
                var count = if (append) offset else 0L
                FileOutputStream(partial, append).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var reportedAt = 0L
                        while (true) {
                            coroutine.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (expectedEnd != null && read > expectedEnd - count) {
                                journal.delete()
                                throw IOException("The video body exceeds its advertised range")
                            }
                            output.write(buffer, 0, read)
                            count += read
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - reportedAt >= 750) { progress(count, total); reportedAt = now }
                        }
                        output.fd.sync()
                    }
                }
                coroutine.ensureActive()
                if (count <= 0 || expectedEnd != null && count != expectedEnd)
                    throw IOException("The video download ended before the file was complete")
                if (total != null && count < total) {
                    if (effectiveValidator.isNullOrBlank()) throw IOException("The server did not identify the remaining video ranges")
                    return@readSeriesResponse false
                }
                journal.save(metadata.put("ready", true).put("total", count))
                progress(count, count)
                true
            }
            if (complete) return partial
        }
    }

    private fun AtomicFile.save(metadata: JSONObject) {
        val output = startWrite()
        try { output.write(metadata.toString().toByteArray()); finishWrite(output) }
        catch (failure: Throwable) { failWrite(output); throw failure }
    }
}

/** The cancelled caller must not release its partial-file lease before the reader closes it. */
private suspend fun <T> Call.readSeriesResponse(read: (Response) -> T): T {
    val closed = CompletableDeferred<Unit>()
    try {
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            val callback = object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    try { continuation.resumeWithException(e) } finally { closed.complete(Unit) }
                }
                override fun onResponse(call: Call, response: Response) {
                    try { continuation.resume(response.use(read)) }
                    catch (failure: Throwable) { continuation.resumeWithException(failure) }
                    finally { closed.complete(Unit) }
                }
            }
            try { enqueue(callback) }
            catch (failure: Throwable) { closed.complete(Unit); throw failure }
        }
    } finally { withContext(NonCancellable) { closed.await() } }
}
