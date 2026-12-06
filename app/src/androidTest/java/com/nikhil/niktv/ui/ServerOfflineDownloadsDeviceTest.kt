package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

/** Local media and synthetic servers only; no real source/provider lookup is performed. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ServerOfflineDownloadsDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(label: String, timeout: Long = 15_000, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeout
        while (!check() && SystemClock.uptimeMillis() < end) Thread.sleep(40)
        assertTrue(label, check())
    }
    private fun host() = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun focused(label: String): Boolean {
        var value = node(label)
        while (value != null) { if (value.isFocused) return true; value = value.parent }
        return false
    }

    // CompactSourceSheetDeviceTest covers the shared streaming/download chooser.

    @Test fun directFileAndHlsDownloadsCarryServerHeadersAndProduceLocalPlayableFiles() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val activity = host()
        val rejected = AtomicInteger()
        val received = AtomicInteger()
        val assets = mutableMapOf<String, ByteArray>()
        assets["clip.mp4"] = ins.context.assets.open("player-audio-speed.mp4").use { it.readBytes() }
        ZipInputStream(ins.context.assets.open("playback-fixtures.zip")).use { zip ->
            while (true) { val next = zip.nextEntry ?: break
                if (next.name in setOf("seg000.ts", "seg001.ts")) assets[next.name] = zip.readBytes()
            }
        }
        assets["playlist"] = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:2,\nseg000.ts\n#EXTINF:2,\nseg001.ts\n#EXT-X-ENDLIST\n".toByteArray()
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                received.incrementAndGet()
                if (session.headers["x-niktv-fixture"] != "server-download") {
                    rejected.incrementAndGet()
                    return newFixedLengthResponse(Response.Status.UNAUTHORIZED, "text/plain", "Missing fixture header")
                }
                val name = session.uri.removePrefix("/")
                val bytes = assets[name] ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Missing asset")
                val mime = if (name == "playlist") "application/x-mpegURL" else if (name.endsWith(".ts")) "video/mp2t" else "video/mp4"
                val offset = session.headers["range"]?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull()
                return if (offset != null && offset in bytes.indices) newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime,
                    ByteArrayInputStream(bytes, offset, bytes.size - offset), (bytes.size - offset).toLong()).apply {
                    addHeader("Content-Range", "bytes $offset-${bytes.lastIndex}/${bytes.size}")
                } else newFixedLengthResponse(Response.Status.OK, mime, ByteArrayInputStream(bytes), bytes.size.toLong())
            }
        }
        val handles = mutableListOf<OfflineDownloadHandle>()
        try {
            server.start(5000, false)
            for ((path, format) in listOf("clip.mp4" to "mp4", "playlist" to "hls")) {
                val handle = OfflineMediaDownloads.enqueue(context, "fixture-server-${format}-${System.nanoTime()}",
                    "NikTV controlled server $format", "http://127.0.0.1:${server.listeningPort}/$path",
                    mapOf("X-NikTV-Fixture" to "server-download"), format)
                handles += handle
                await("$format finishes downloading", 60_000) {
                    val info = OfflineMediaDownloads.info(context, handle.requestId, handle.downloadId)
                    check(info.status != OfflineDownloadStatus.FAILED) { "$format download failed" }
                    info.status == OfflineDownloadStatus.COMPLETE
                }
                val uri = OfflineMediaDownloads.playableUri(context, handle.requestId, "", handle.downloadId)
                assertNotNull(uri)
                val metadata = MediaMetadataRetriever()
                try {
                    metadata.setDataSource(context, Uri.parse(uri!!))
                    assertTrue(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() > 1000)
                } finally { metadata.release() }
                assertNotNull(OfflineMediaDownloads.shareableUri(context, handle.requestId, handle.downloadId))
            }
            assertTrue(received.get() >= 4)
            assertEquals("Every file, manifest and segment must receive its server headers", 0, rejected.get())
        } finally {
            handles.forEach { OfflineMediaDownloads.remove(context, it.requestId, it.downloadId) }
            server.stop()
            ins.runOnMainSync { activity.finish() }
        }
    }
}
