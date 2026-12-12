package com.nikhil.niktv.data

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class SeriesHttpTransferTest {
    @get:Rule val temporary = TemporaryFolder()
    private val payload = ByteArray(1024) { (it % 251).toByte() }
    private fun transfer() = SeriesHttpTransfer(OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS).retryOnConnectionFailure(false).build())
    private fun partial(bytes: ByteArray, validator: String = "\"v1\"", total: Int = payload.size): File =
        File(temporary.newFolder(), "episode.partial").apply {
            writeBytes(bytes)
            File(path + ".resume").writeText(JSONObject().put("validator", validator).put("total", total).toString())
        }
    private data class Request(val line: String, val headers: Map<String, String>)

    /** Raw loopback fixture, without an external dependency or a real provider. */
    private fun server(respond: (Request, Socket) -> Unit,
        test: suspend (String, List<Request>) -> Unit) {
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val active = Collections.synchronizedSet(mutableSetOf<Socket>())
        val failure = AtomicReference<Throwable?>(null)
        val listener = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true, name = "series-http-loopback") {
            while (!listener.isClosed) {
                val connection = try { listener.accept() } catch (_: SocketException) { break }
                active += connection
                try {
                    connection.soTimeout = 5_000
                    connection.use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val first = reader.readLine().orEmpty()
                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
                        }
                        val request = Request(first, headers)
                        requests += request
                        respond(request, socket)
                    }
                } catch (_: IOException) {
                    // Closing/cancelling the client is an expected test path.
                } catch (error: Throwable) { failure.compareAndSet(null, error) }
                finally { active -= connection }
            }
        }
        try { runBlocking { withTimeout(10_000) { test("http://127.0.0.1:${listener.localPort}/video", requests) } } }
        finally {
            listener.close()
            synchronized(active) { active.toList() }.forEach { runCatching { it.close() } }
            worker.join(1_000)
        }
        failure.get()?.let { throw AssertionError("Loopback fixture failed", it) }
    }
    private fun response(socket: Socket, body: ByteArray, code: Int = 200,
        headers: Map<String, String> = emptyMap(), declaredLength: Int = body.size) {
        socket.getOutputStream().apply {
            write(("HTTP/1.1 $code ${if (code == 206) "Partial Content" else "OK"}\r\n" +
                "Content-Type: video/mp4\r\nContent-Length: $declaredLength\r\nConnection: close\r\n" +
                headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n").toByteArray())
            write(body); flush()
        }
    }

    @Test fun matchingRangeAndIfRangeAppendExactBytesAndCompletionIsReusable() {
        val offset = 317
        val file = partial(payload.copyOfRange(0, offset))
        server({ _, socket -> response(socket, payload.copyOfRange(offset, payload.size), 206,
            mapOf("Content-Range" to "bytes $offset-${payload.lastIndex}/${payload.size}", "ETag" to "\"v1\"")) }) { url, requests ->
            val downloader = transfer()
            assertEquals(file, downloader.download(url, emptyMap(), file))
            assertArrayEquals(payload, file.readBytes())
            assertEquals("bytes=$offset-", requests.single().headers["range"])
            assertEquals("\"v1\"", requests.single().headers["if-range"])
            assertEquals("identity", requests.single().headers["accept-encoding"])
            assertEquals(file, downloader.download(url, emptyMap(), file))
            assertEquals("A verified completed partial avoids another HTTP request", 1, requests.size)
            val journal = JSONObject(File(file.path + ".resume").readText())
            assertTrue(journal.getBoolean("ready"))
            assertEquals(payload.size.toLong(), journal.getLong("total"))
        }
    }

    @Test fun serverIgnoringRangeReplacesThePartialInsteadOfAppendingASecondVideo() {
        val file = partial(payload.copyOfRange(0, 100))
        val replacement = ByteArray(500) { (255 - it % 255).toByte() }
        server({ _, socket -> response(socket, replacement, headers = mapOf("ETag" to "\"v2\"")) }) { url, requests ->
            transfer().download(url, mapOf("User-Agent" to "NikTV local test"), file)
            assertArrayEquals(replacement, file.readBytes())
            assertEquals("bytes=100-", requests.single().headers["range"])
            assertEquals("\"v2\"", JSONObject(File(file.path + ".resume").readText()).getString("validator"))
        }
    }

    @Test fun changedValidatorAutomaticallyRestartsWithoutAppendingTheOldRepresentation() {
        val prefix = payload.copyOfRange(0, 100)
        val file = partial(prefix)
        val replacement = ByteArray(700) { (it % 127).toByte() }
        server({ request, socket ->
            if (request.headers["range"] != null) response(socket, replacement.copyOfRange(100, replacement.size), 206,
                mapOf("Content-Range" to "bytes 100-${replacement.lastIndex}/${replacement.size}", "ETag" to "\"v2\""))
            else response(socket, replacement, headers = mapOf("ETag" to "\"v2\""))
        }) { url, requests ->
            val downloader = transfer()
            downloader.download(url, emptyMap(), file)
            assertEquals(2, requests.size)
            assertNull(requests[1].headers["range"])
            assertNull(requests[1].headers["if-range"])
            assertArrayEquals(replacement, file.readBytes())
        }
    }

    @Test fun rejectedRangesAndMalformedRangeLengthsRecoverWithOneFullRequest() {
        for (status in listOf(416, 206)) {
            val file = partial(payload.copyOfRange(0, 100))
            server({ request, socket ->
                if (request.headers["range"] == null) response(socket, payload)
                else response(socket, ByteArray(payload.size - 100) { 7 }, status,
                    mapOf("Content-Range" to "bytes 100-200/1024", "ETag" to "\"v1\""))
            }) { url, requests ->
                transfer().download(url, emptyMap(), file)
                assertEquals(listOf("bytes=100-", null), requests.map { it.headers["range"] })
                assertArrayEquals(payload, file.readBytes())
            }
        }
    }

    @Test fun boundedRangeResponsesRetainIfRangeAndJoinToExactFile() {
        val file = partial(payload.copyOfRange(0, 100))
        server({ request, socket ->
            val start = request.headers.getValue("range").removePrefix("bytes=").removeSuffix("-").toInt()
            val end = minOf(start + 400, payload.size)
            response(socket, payload.copyOfRange(start, end), 206,
                mapOf("Content-Range" to "bytes $start-" + (end - 1) + "/" + payload.size))
        }) { url, requests ->
            transfer().download(url, emptyMap(), file)
            assertEquals(listOf("bytes=100-", "bytes=500-", "bytes=900-"), requests.map { it.headers["range"] })
            assertTrue(requests.all { it.headers["if-range"] == "\"v1\"" })
            assertArrayEquals(payload, file.readBytes())
        }
    }

    @Test fun inconsistentServerCanRestartOnlyOnceAndCannotPublishItsPartial() {
        val file = partial(payload.copyOfRange(0, 100))
        server({ request, socket ->
            if (request.headers["range"] == null)
                response(socket, payload.copyOfRange(0, 100), 206,
                    mapOf("Content-Range" to "bytes 0-99/1024", "ETag" to "\"v1\""))
            else response(socket, byteArrayOf(), 416)
        }) { url, requests ->
            assertTrue(runCatching { transfer().download(url, emptyMap(), file) }.exceptionOrNull() is IOException)
            assertEquals(listOf("bytes=100-", null, "bytes=100-"), requests.map { it.headers["range"] })
            assertFalse(File(file.path + ".resume").exists())
        }
    }

    @Test fun serverRateLimitReachesTheQueueWithItsRetryTime() {
        val file = partial(payload.copyOfRange(0, 100))
        server({ _, socket -> response(socket, byteArrayOf(), 429, mapOf("Retry-After" to "73")) }) { url, requests ->
            val failure = runCatching { transfer().download(url, emptyMap(), file) }.exceptionOrNull()
            assertTrue(failure is PortalHttpException)
            assertEquals(73L, portalSearchRetryAfterSeconds(failure as PortalHttpException))
            assertEquals(1, requests.size)
        }
    }

    @Test fun truncatedBodyFailsWithoutAdvertisingThePartialAsReady() {
        val file = File(temporary.newFolder(), "episode.partial")
        val prefix = payload.copyOfRange(0, 100)
        server({ _, socket -> response(socket, prefix, headers = mapOf("ETag" to "\"v1\""), declaredLength = payload.size) }) { url, _ ->
            try { transfer().download(url, emptyMap(), file); fail("A truncated body cannot complete a video") }
            catch (_: IOException) { }
            assertArrayEquals(prefix, file.readBytes())
            val journal = JSONObject(File(file.path + ".resume").readText())
            assertFalse(journal.optBoolean("ready"))
            assertEquals("\"v1\"", journal.getString("validator"))
        }
    }

    @Test fun cancellationPreservesPartialAndNextAttemptResumesItsExactBytes() {
        val whole = ByteArray(256 * 1024) { (it % 253).toByte() }
        val file = File(temporary.newFolder(), "episode.partial")
        val releaseFirst = CountDownLatch(1)
        server({ request, socket ->
            val offset = request.headers["range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull()
            if (offset != null) response(socket, whole.copyOfRange(offset, whole.size), 206,
                mapOf("Content-Range" to "bytes $offset-${whole.lastIndex}/${whole.size}", "ETag" to "\"v1\""))
            else {
                val output = socket.getOutputStream()
                output.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: ${whole.size}\r\n" +
                    "ETag: \"v1\"\r\nConnection: close\r\n\r\n").toByteArray())
                output.write(whole, 0, 64 * 1024); output.flush()
                releaseFirst.await(5, TimeUnit.SECONDS)
            }
        }) { url, requests -> coroutineScope {
            val downloader = transfer()
            val download = launch(Dispatchers.IO) { downloader.download(url, emptyMap(), file) }
            try {
                withTimeout(4_000) { while (!file.isFile || file.length() == 0L) delay(10) }
                withTimeout(3_000) { download.cancelAndJoin() }
                assertTrue(file.length() in 1L until whole.size.toLong())
                val retained = file.readBytes()
                assertArrayEquals(whole.copyOfRange(0, retained.size), retained)
                assertFalse(JSONObject(File(file.path + ".resume").readText()).optBoolean("ready"))
                releaseFirst.countDown()
                downloader.download(url, emptyMap(), file)
                assertEquals("bytes=${retained.size}-", requests.last().headers["range"])
                assertArrayEquals(whole, file.readBytes())
            } finally { releaseFirst.countDown(); download.cancelAndJoin() }
        } }
    }
}
