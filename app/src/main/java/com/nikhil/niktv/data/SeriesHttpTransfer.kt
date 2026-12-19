package com.nikhil.niktv.data

import android.util.AtomicFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.io.RandomAccessFile
import org.json.JSONArray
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
internal class SeriesHttpTransfer(private val http: OkHttpClient = defaultHttp,
    private val parallelism: () -> Int = { 1 }) {
    companion object {
        private val defaultHttp = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
        private val contentRange = Regex("bytes (\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE)
        // Publishing to MediaStore needs a second copy. Account for the prefix
        // already on disk without trusting the length of a sparse range file.
        private fun requireSpace(file: File, total: Long, saved: Long) {
            val available = file.parentFile!!.usableSpace - 16L * 1024 * 1024
            if (total > available || available - total < total - saved) throw InsufficientDownloadSpace()
        }
        private fun journal(partial: File) = AtomicFile(File(partial.path + ".resume"))
        fun clearResumeMetadata(partial: File) = journal(partial).delete()
    }

    suspend fun download(url: String, headers: Map<String, String>, partial: File,
        progress: (Long, Long?) -> Unit = { _, _ -> }): File {
        val coroutine = currentCoroutineContext()
        val journal = journal(partial)
        partial.parentFile?.mkdirs()
        var restarted = false
        var accelerate = parallelism() > 1 && headers.keys.none { it.equals("Range", true) || it.equals("If-Range", true) }
        while (true) {
            coroutine.ensureActive()
            val previous = runCatching { journal.openRead().bufferedReader().use { JSONObject(it.readText()) } }.getOrNull()
            val previousTotal = previous?.optLong("total", -1)?.takeIf { it > 0 }
            if (previous?.optBoolean("ready") == true && partial.isFile && partial.length() == previousTotal) return partial
            val validator = previous?.optString("validator")?.takeIf(String::isNotBlank)
            if (previous?.has("ranges") == true) {
                try {
                    if (partial.isFile && previousTotal != null && validator != null && partial.length() <= previousTotal) {
                        ranges(url, headers, partial, previous, previousTotal, validator, progress)
                        if (partial.length() != previousTotal) throw IOException("Incomplete parallel file")
                        journal.save(JSONObject().put("ready", true).put("total", previousTotal))
                        progress(previousTotal, previousTotal)
                        return partial
                    }
                } catch (_: UnsupportedRange) {
                    // coroutineScope and readSeriesResponse have drained every writer.
                }
                journal.delete()
                accelerate = false
                restarted = true
                continue
            }
            val offset = partial.takeIf { it.isFile && validator != null }?.length() ?: 0L
            val request = Request.Builder().url(url).apply {
                headers.forEach { (name, value) -> header(name, value) }
                header("Accept-Encoding", "identity")
                if (accelerate && offset == 0L) header("Range", "bytes=0-1048575")
                if (offset > 0) { header("Range", "bytes=$offset-"); header("If-Range", validator!!) }
            }.build()
            val complete = http.newCall(request).readSeriesResponse { response ->
                coroutine.ensureActive()
                if (response.code == 416 && (offset > 0 || accelerate)) {
                    journal.delete()
                    accelerate = false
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
                        if ((append || accelerate) && !restarted) {
                            accelerate = false
                            restarted = true
                            return@readSeriesResponse false
                        }
                        throw IOException("The server returned an invalid video range")
                    }
                    expectedEnd = end + 1
                }
                if (accelerate && ranged && nextValidator.isNullOrBlank() && total != expectedEnd && !append) {
                    accelerate = false
                    journal.delete()
                    return@readSeriesResponse false
                }
                if (total == 0L) throw IOException("The server returned an empty video")
                if (total != null) requireSpace(partial, total, if (append) offset else 0L)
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
                    val lanes = parallelism().coerceIn(1, 4)
                    if (accelerate && lanes > 1 && total - count >= 2 * 1024 * 1024 &&
                        effectiveValidator.startsWith('"') && effectiveValidator.endsWith('"')) {
                        val ranges = JSONArray()
                        for (i in 0 until lanes) ranges.put(count + (total - count) / lanes * i)
                        journal.save(metadata.put("prefix", count).put("ranges", ranges))
                    }
                    return@readSeriesResponse false
                }
                journal.save(metadata.put("ready", true).put("total", count))
                progress(count, count)
                true
            }
            if (complete) return partial
        }
    }

    private class UnsupportedRange : IOException()

    // Sparse files have no meaningful length until all lanes finish. Commit offsets
    // only after syncing their writes, using the same atomic journal as serial jobs.
    private suspend fun ranges(url: String, headers: Map<String, String>, file: File,
        record: JSONObject, total: Long, tag: String, progress: (Long, Long) -> Unit) = coroutineScope {
        val prefix = record.getLong("prefix")
        val offsets = record.getJSONArray("ranges")
        val n = offsets.length()
        if (n !in 2..4 || prefix !in 1..file.length() || prefix >= total) throw UnsupportedRange()
        val starts = LongArray(n) { prefix + (total - prefix) / n * it }
        val ends = LongArray(n) { if (it + 1 == n) total else starts[it + 1] }
        val positions = LongArray(n) { offsets.getLong(it) }
        if (positions.indices.any { positions[it] !in starts[it]..ends[it] ||
                positions[it] > starts[it] && positions[it] > file.length() }) throw UnsupportedRange()
        val lock = Any()
        var last = 0L
        requireSpace(file, total, prefix + positions.indices.sumOf { positions[it] - starts[it] })
        val queue = positions.indices.iterator()
        repeat(minOf(n, parallelism().coerceAtLeast(1))) { lane ->
            launch(Dispatchers.IO) {
                val job = currentCoroutineContext()
                while (true) {
                    job.ensureActive()
                    if (lane >= parallelism().coerceAtLeast(1)) break
                    val i = synchronized(lock) { if (queue.hasNext()) queue.nextInt() else null } ?: break
                    RandomAccessFile(file, "rw").use { out ->
                        var pos = positions[i]
                        out.seek(pos)
                        fun checkpoint() {
                            out.fd.sync()
                            synchronized(lock) {
                                offsets.put(i, pos)
                                journal(file).save(record)
                            }
                        }
                        while (pos < ends[i]) {
                            job.ensureActive()
                            val request = Request.Builder().url(url).apply {
                                headers.forEach { (name, value) -> header(name, value) }
                                header("Accept-Encoding", "identity")
                                header("Range", "bytes=$pos-${ends[i]-1}")
                                header("If-Range", tag)
                            }.build()
                            http.newCall(request).readSeriesResponse { response ->
                                if (response.code == 429 || response.code == 503)
                                    throw PortalHttpException(response.code, providerRetryAfterSeconds(response.header("Retry-After")),
                                        "The video server is temporarily unavailable")
                                if (response.code in listOf(200, 416)) throw UnsupportedRange()
                                if (response.code != 206) throw IOException("Download server returned HTTP " + response.code)
                                val range = response.header("Content-Range")?.let(contentRange::matchEntire)?.groupValues
                                val end = range?.get(2)?.toLongOrNull()
                                val body = response.body ?: throw IOException("Missing range body")
                                if (response.header("ETag") != tag || range?.get(1)?.toLongOrNull() != pos ||
                                    end == null || end !in pos until ends[i] || range[3].toLongOrNull() != total ||
                                    body.contentLength().let { it >= 0 && it != end + 1 - pos } ||
                                    response.header("Content-Encoding")?.equals("identity", true) == false) throw UnsupportedRange()
                                val buffer = ByteArray(64 * 1024)
                                var saved = pos
                                try {
                                    val input = body.byteStream()
                                    while (true) {
                                        job.ensureActive()
                                        val size = input.read(buffer)
                                        if (size < 0) break
                                        if (size > end + 1 - pos) throw UnsupportedRange()
                                        out.write(buffer, 0, size)
                                        pos += size
                                        if (pos - saved >= 8 * 1024 * 1024) { checkpoint(); saved = pos }
                                        synchronized(lock) {
                                            positions[i] = pos
                                            val now = android.os.SystemClock.elapsedRealtime()
                                            if (now - last >= 750) {
                                                progress(prefix + starts.indices.sumOf { positions[it] - starts[it] }, total)
                                                last = now
                                            }
                                        }
                                    }
                                    if (pos != end + 1) throw IOException("Incomplete video range")
                                } finally { if (pos > saved) checkpoint() }
                            }
                        }
                    }
                }
            }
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
