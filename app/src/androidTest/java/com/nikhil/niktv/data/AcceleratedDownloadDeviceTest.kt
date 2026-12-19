package com.nikhil.niktv.data

import androidx.test.platform.app.InstrumentationRegistry
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class AcceleratedDownloadDeviceTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.also {
        check(it.packageName.endsWith(".regression"))
    }

    @Test fun conservativePortalBudgetReservesPlaybackSlots() {
        val policy = DownloadPolicy(app)
        val portal = "test-stalker"
        val prefs = app.getSharedPreferences("download_policy", 0)
        val key = DownloadPolicy.portalSetting(portal)
        val old = prefs.all[key] as? Int
        prefs.edit().remove(key).apply()
        try {
            assertEquals(1, policy.lanes(portal))
            policy.set(key, 2)
            assertEquals(2, policy.lanes(portal))
            assertEquals(1, policy.lanes("test-xtream"))
            DownloadPolicy.playback(portal, 1)
            try {
                assertEquals(1, policy.lanes(portal))
                DownloadPolicy.playback(portal, 1)
                try { assertEquals(0, policy.lanes(portal)) }
                finally { DownloadPolicy.playback(portal, -1) }
            } finally { DownloadPolicy.playback(portal, -1) }
        } finally {
            if (old == null) prefs.edit().remove(key).apply() else policy.set(key, old)
        }
    }

    @Test fun validatedRangesResumeSeriallyAndRespectRateLimits() = runBlocking {
        val dir = File(app.cacheDir, "range-" + java.util.UUID.randomUUID()).apply { mkdirs() }
        val bytes = ByteArray(5 * 1024 * 1024 + 17) { (it * 57 + it / 127).toByte() }
        val running = AtomicInteger()
        val peak = AtomicInteger()
        val calls = CopyOnWriteArrayList<String>()
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                val range = session.headers["range"]
                calls.add(range ?: "full")
                if (session.uri == "/limit") return newFixedLengthResponse(Response.Status.TOO_MANY_REQUESTS,
                    "text/plain", "wait").apply { addHeader("Retry-After", "125") }
                if (range == null || session.uri == "/ignore")
                    return newFixedLengthResponse(Response.Status.OK, "video/mp4", ByteArrayInputStream(bytes), bytes.size.toLong())
                val start = range.substringAfter("=").substringBefore("-").toInt()
                val end = range.substringAfter("-").toIntOrNull() ?: bytes.lastIndex
                if (start > 0) {
                    check(session.headers["if-range"] == "\"v1\"")
                    val count = running.incrementAndGet()
                    try {
                        peak.updateAndGet { maxOf(count, it) }
                        Thread.sleep(170)
                    } finally { running.decrementAndGet() }
                }
                val size = end - start + 1
                return newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, "video/mp4",
                    ByteArrayInputStream(bytes, start, size), size.toLong()).apply {
                    addHeader("Content-Range", "bytes $start-$end/${bytes.size}")
                    addHeader("ETag", if (start > 0 && session.uri == "/change") "\"v2\"" else "\"v1\"")
                }
            }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.listeningPort}"
            val transfer = SeriesHttpTransfer(parallelism = { 2 })
            val target = File(dir, "interrupted")
            val task = launch(Dispatchers.IO) {
                val self = currentCoroutineContext()
                transfer.download("$base/video", emptyMap(), target) { done, _ ->
                    if (done > 1048576) self.cancel()
                }
            }
            task.join()
            assertTrue(task.isCancelled)
            assertEquals(2, peak.get())
            calls.clear()
            SeriesHttpTransfer().download("$base/video", emptyMap(), target)
            assertFalse(calls.any { it == "full" || it.startsWith("bytes=0-") })
            assertArrayEquals(bytes, target.readBytes())
            for (path in listOf("ignore", "change", "video")) {
                calls.clear()
                val output = transfer.download("$base/$path", emptyMap(), File(dir, path))
                assertArrayEquals(bytes, output.readBytes())
                if (path == "ignore") assertEquals(1, calls.size)
                if (path == "change") assertEquals(1, calls.count { it == "full" })
            }
            calls.clear()
            val failure = runCatching { transfer.download("$base/limit", emptyMap(), File(dir, "limited")) }.exceptionOrNull()
            assertEquals(125L, downloadDelay(requireNotNull(failure)))
            assertEquals(1, calls.size)
        } finally { server.stop(); dir.deleteRecursively() }
        Unit
    }
}
