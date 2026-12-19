package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import java.util.concurrent.atomic.AtomicBoolean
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import com.nikhil.niktv.sports.*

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
    private fun nodes(): List<SemanticsNode> {
        val result = mutableListOf<SemanticsNode>()
        ins.runOnMainSync {
            fun visit(view: View) {
                if (view is ViewRootForTest) result += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() && it.hasFocus() && it.isShown }.forEach(::visit)
        }
        return result
    }
    private fun labelled(node: SemanticsNode, label: String) =
        label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().firstOrNull()?.text == label
    private fun focused(label: String, role: Role? = null) = nodes().any {
        it.config.getOrNull(SemanticsProperties.Focused) == true && labelled(it, label) &&
            (role == null || it.config.getOrNull(SemanticsProperties.Role) == role)
    }

    @Test fun downloadSettingsSelectSecondConnectionOnlyForChosenPortal() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val activity = host()
        val portal = com.nikhil.niktv.model.PortalProfile("Fixture Stalker", "https://fixture.invalid", "test")
        val policy = DownloadPolicy(context)
        val prefs = context.getSharedPreferences("download_policy", 0)
        val key = DownloadPolicy.portalSetting(portal.cacheKey())
        val previous = prefs.all[key] as? Int
        prefs.edit().remove(key).apply()
        try {
            ins.runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        CompositionLocalProvider(LocalSettingsPage provides SettingsPage.DOWNLOADS) {
                            Column(Modifier.verticalScroll(rememberScrollState())) { DownloadSettings(listOf(portal), true) }
                        }
                    }
                }
            }
            await("Stalker connection setting") { node(portal.name) != null }
            // Enter through a real key event. Touch-only sheets intentionally
            // have no focused choice until the device switches to D-pad mode.
            repeat(6) {
                if (!focused(portal.name)) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    ins.waitForIdleSync()
                }
            }
            assertTrue("D-pad reaches the portal row", focused(portal.name))
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Picker window has focused the saved single connection") {
                focused("1 · Acceleration off", Role.RadioButton)
            }
            ins.waitForIdleSync()
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Second connection receives D-pad focus") { focused("2 · Allow parallel downloads", Role.RadioButton) }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Connection preference saved") { policy.lanes(portal.cacheKey()) == 2 }
            assertEquals(1, policy.lanes("unrelated"))
        } finally {
            if (previous == null) prefs.edit().remove(key).apply() else policy.set(key, previous)
            ins.runOnMainSync { activity.finish() }
        }
    }

    @Test fun pauseManagedDownloadAndResumeWithAValidatedPrefix() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val activity = host()
        val owner = UserScope("fixture", "pause")
        val video = ins.context.assets.open("player-audio-speed.mp4").use { it.readBytes() }.copyOf(6 * 1024 * 1024)
        val resumed = AtomicBoolean()
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                val offset = session.headers["range"]?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
                if (offset > 0 && session.headers["if-range"] == "\"fixture\"") resumed.set(true)
                val body = object : ByteArrayInputStream(video, offset, video.size - offset) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (offset == 0) Thread.sleep(7)
                        return super.read(b, off, minOf(len, 8192))
                    }
                }
                return newFixedLengthResponse(if (offset == 0) Response.Status.OK else Response.Status.PARTIAL_CONTENT,
                    "video/mp4", body, (video.size - offset).toLong()).apply {
                    addHeader("ETag", "\"fixture\"")
                    if (offset > 0) addHeader("Content-Range", "bytes $offset-${video.lastIndex}/${video.size}")
                }
            }
        }
        server.start()
        var saved: OfflineDownloadHandle? = null
        try {
            val job = OfflineMediaDownloads.enqueue(context, owner, "Pause test", "http://127.0.0.1:${server.listeningPort}/fixture.mp4",
                portal = "test-serial")
            saved = job
            fun info() = ManagedDownloads.info(context, job.requestId)
            await("Prefix received") { info().bytesDownloaded > 65536 }
            runBlocking { ManagedDownloads.control(context, job.requestId, owner, false) }
            assertEquals(OfflineDownloadStatus.PAUSED, info().status)
            assertTrue(info().bytesDownloaded > 0)
            runBlocking { ManagedDownloads.control(context, job.requestId, owner, true) }
            await("Resumed file published") { info().status == OfflineDownloadStatus.COMPLETE }
            assertTrue(resumed.get())
            val uri = Uri.parse(requireNotNull(ManagedDownloads.uri(context, job.requestId)))
            context.contentResolver.openInputStream(uri)!!.use { assertArrayEquals(video, it.readBytes()) }
        } finally {
            saved?.let { ManagedDownloads.remove(context, it.requestId) }
            server.stop()
            ins.runOnMainSync { activity.finish() }
        }
    }

    // CompactSourceSheetDeviceTest covers the shared streaming/download chooser.

    @Test fun directFileAndHlsDownloadsCarryServerHeadersAndProduceLocalPlayableFiles() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val activity = host()
        val rejected = AtomicInteger()
        val received = AtomicInteger()
        val firstSegment = AtomicInteger()
        val failSecond = AtomicBoolean()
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
                if (name == "seg000.ts") firstSegment.incrementAndGet()
                if (name == "seg001.ts" && failSecond.compareAndSet(true, false))
                    return newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "unavailable")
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
        val viewer = UserScope("cricket-fixture", java.util.UUID.randomUUID().toString())
        val store = ProfileStore(context).scoped(viewer)
        try {
            server.start(5000, false)
            for ((path, format) in listOf("clip.mp4" to "mp4", "playlist" to "hls")) {
                val handle = OfflineMediaDownloads.enqueue(context, com.nikhil.niktv.data.UserScope("fixture", "server"),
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
            // Interrupt a segment, release the cache, then reopen it and finish
            // without retrieving the completed segment a second time.
            val scratch = java.io.File(context.cacheDir, "offline-check-" + java.util.UUID.randomUUID()).apply { mkdirs() }
            val preexisting = java.util.UUID.randomUUID().toString()
            val prefs = context.getSharedPreferences(HlsExportWorker.OUTPUT_PREFERENCES, 0)
            try {
                val output = java.io.File(scratch, "vod.mp4")
                suspend fun export() = SegmentTransfer.export(context, "http://127.0.0.1:${server.listeningPort}/playlist",
                    mapOf("X-NikTV-Fixture" to "server-download"), "application/x-mpegURL", output, { 1 }) { _, _ -> }
                val before = firstSegment.get()
                failSecond.set(true)
                runBlocking {
                    val failure = runCatching { export() }.exceptionOrNull()
                    assertEquals(60L, downloadDelay(requireNotNull(failure)))
                    export()
                }
                assertEquals("Existing HLS segments reused", before + 1, firstSegment.get())
                val legacy = "hls-export:$preexisting"
                prefs.edit().putString(preexisting, Uri.fromFile(output).toString()).apply()
                assertEquals(OfflineDownloadStatus.COMPLETE, OfflineMediaDownloads.status(context, legacy))
                assertEquals(Uri.fromFile(output).toString(), OfflineMediaDownloads.playableUri(context, legacy, ""))
                check(output.delete())
                assertEquals(OfflineDownloadStatus.MISSING, OfflineMediaDownloads.status(context, legacy))
            } finally {
                prefs.edit().remove(preexisting).apply()
                scratch.deleteRecursively()
            }
            val video = CricketHighlight("local-clip", "Local match")
            ManagedDownloadWorker.regressionHighlight = { id ->
                check(id == video.id)
                SportsStream("http://127.0.0.1:${server.listeningPort}/playlist", video.title,
                    headers = mapOf("X-NikTV-Fixture" to "server-download"), isLive = false) to "0:04"
            }
            val entry = runBlocking {
                CricketDownloads.enqueue(context, viewer, video, "IN", "fixture")
                store.offlineDownloads.first().single()
            }
            assertEquals(CRICKET_OFFLINE, entry.profileKey)
            await("Highlight export", 60_000) {
                val info = ManagedDownloads.info(context, entry.requestId)
                check(info.status != OfflineDownloadStatus.FAILED) { "Failed to export highlight" }
                info.status == OfflineDownloadStatus.COMPLETE
            }
            server.stop()
            runBlocking {
                assertEquals("Already available offline", CricketDownloads.enqueue(context, viewer, video, "IN", "fixture"))
            }
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(context, Uri.parse(requireNotNull(ManagedDownloads.uri(context, entry.requestId))))
                assertNotNull("Exported highlight decodes without network", reader.getFrameAtTime(2_000_000, MediaMetadataRetriever.OPTION_CLOSEST))
            } finally { reader.release() }
            assertTrue(received.get() >= 4)
            assertEquals("Every file, manifest and segment must receive its server headers", 0, rejected.get())
        } finally {
            ManagedDownloadWorker.regressionHighlight = null
            runBlocking { store.removeOfflineDownloads(store.offlineDownloads.first(), viewer) }
            handles.forEach { OfflineMediaDownloads.remove(context, it.requestId, it.downloadId) }
            server.stop()
            ins.runOnMainSync { activity.finish() }
        }
    }
}
