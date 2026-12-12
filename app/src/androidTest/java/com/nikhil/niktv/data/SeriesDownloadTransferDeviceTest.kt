package com.nikhil.niktv.data

import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlaybackEngine
import com.nikhil.niktv.model.PlayingMedia
import com.nikhil.niktv.ui.AuditAutomationListener
import com.nikhil.niktv.ui.NavigationAuditEvidence
import com.nikhil.niktv.ui.NikColors
import com.nikhil.niktv.ui.PlaybackFixtureHostActivity
import com.nikhil.niktv.ui.PlayerScreen
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Native transfer/export/publication/playback checks using bundled legal media and loopback only. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SeriesDownloadTransferDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext
    private val audit = AuditAutomationListener()

    // Own the listener lifecycle so direct class runs also mute before opening a player window.
    @get:Rule val automation = object : TestWatcher() {
        override fun starting(description: Description) { audit.testStarted(description) }
        override fun finished(description: Description) { audit.testFinished(description) }
    }

    private data class Resource(val bytes: ByteArray, val mime: String = "video/mp4",
        val ignoreRange: Boolean = false, val chunkDelayMillis: Long = 0) {
        val etag = "\"${sha256(bytes).take(24)}\""
    }
    private data class RequestRecord(val path: String, val range: String?, val ifRange: String?)

    /** Closing a cancelled reader never prevents a second connection from serving its resume. */
    private class SlowRangeServer(private val resources: Map<String, Resource>) : AutoCloseable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val sockets = ConcurrentHashMap.newKeySet<Socket>()
        private val workers = CopyOnWriteArrayList<Thread>()
        val requests = CopyOnWriteArrayList<RequestRecord>()
        val rejected = AtomicInteger()
        val failures = CopyOnWriteArrayList<String>()
        val baseUrl = "http://127.0.0.1:${server.localPort}"
        @Volatile private var closed = false
        private val acceptor = thread(name = "series-range-fixture", isDaemon = true) {
            while (!closed) {
                val socket = try { server.accept() } catch (failure: IOException) {
                    if (!closed) failures += failure.toString()
                    break
                }
                sockets += socket
                workers += thread(name = "series-range-response", isDaemon = true) {
                    try { socket.use(::serve) }
                    catch (_: IOException) { /* Pausing deliberately closes an unfinished response. */ }
                    catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                    catch (failure: Exception) { failures += failure.stackTraceToString() }
                    finally { sockets -= socket }
                }
            }
        }

        private fun serve(socket: Socket) {
            socket.soTimeout = 10_000
            val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
            val first = input.readLine().orEmpty()
            val path = first.split(' ').getOrNull(1)?.substringBefore('?') ?: error("Missing fixture request")
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
                check(headers.size <= 100) { "Unexpected fixture request headers" }
            }
            val output = socket.getOutputStream()
            if (headers["x-niktv-series-fixture"] != "local-only") {
                rejected.incrementAndGet()
                output.write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                return
            }
            val resource = requireNotNull(resources[path]) { "Missing fixture resource $path" }
            requests += RequestRecord(path, headers["range"], headers["if-range"])
            val requestedOffset = headers["range"]?.let { Regex("bytes=(\\d+)-").matchEntire(it)?.groupValues?.get(1)?.toInt() }
            val offset = requestedOffset?.takeIf { !resource.ignoreRange && headers["if-range"] == resource.etag } ?: 0
            if (offset >= resource.bytes.size) {
                output.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */${resource.bytes.size}\r\n" +
                    "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                return
            }
            val partial = offset > 0
            val head = buildString {
                append("HTTP/1.1 ${if (partial) "206 Partial Content" else "200 OK"}\r\n")
                append("Content-Type: ${resource.mime}\r\nContent-Length: ${resource.bytes.size - offset}\r\n")
                append("ETag: ${resource.etag}\r\nAccept-Ranges: bytes\r\nConnection: close\r\n")
                if (partial) append("Content-Range: bytes $offset-${resource.bytes.lastIndex}/${resource.bytes.size}\r\n")
                append("\r\n")
            }
            output.write(head.toByteArray(Charsets.US_ASCII))
            var cursor = offset
            while (cursor < resource.bytes.size && !closed) {
                val count = minOf(4 * 1024, resource.bytes.size - cursor)
                output.write(resource.bytes, cursor, count)
                output.flush()
                cursor += count
                if (resource.chunkDelayMillis > 0) Thread.sleep(resource.chunkDelayMillis)
            }
        }

        override fun close() {
            closed = true
            runCatching { server.close() }
            sockets.toList().forEach { runCatching { it.close() } }
            workers.forEach { it.interrupt() }
            acceptor.join(2_000)
            workers.forEach { it.join(1_000) }
        }
    }

    private data class Published(val media: MediaItem, val uri: String, val directory: String,
        val name: String, val digest: String, val bytes: Long, val expectAudio: Boolean = false)

    @Test fun staleRangeRestartsOnceAndPublishedEpisodeDecodesOfflineWithoutAWindow() = runBlocking {
        check(context.packageName.endsWith(".regression"))
        val run = UUID.randomUUID().toString()
        val partial = File(context.cacheDir, "stale-range-$run.part")
        val owned = mutableListOf<String>()
        val video = ins.context.assets.open("playback-video-only.mp4").use { it.readBytes() }
        val resource = Resource(video)
        try {
            partial.writeBytes(video + byteArrayOf(0))
            File(partial.path + ".resume").writeText(org.json.JSONObject()
                .put("validator", resource.etag).put("total", video.size + 1).toString())
            val episode = SlowRangeServer(mapOf("/episode" to resource)).use { server ->
                withTimeout(20_000) { SeriesHttpTransfer().download(server.baseUrl + "/episode", fixtureHeaders, partial) }
                assertEquals(listOf("bytes=${video.size + 1}-", null), server.requests.map { it.range })
                assertEquals(sha256(video), partial.inputStream().use(::sha256))
                publish(partial, MediaItem("recovered", "Recovered episode", null, null, seasonNumber = 1, episodeNumber = 1), run, owned)
            }
            val decoder = android.media.MediaMetadataRetriever()
            try {
                decoder.setDataSource(context, Uri.parse(episode.uri))
                val duration = requireNotNull(decoder.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                assertTrue(duration > 1_000)
                for (timestampUs in listOf(0L, duration * 750L)) {
                    val frame = requireNotNull(decoder.getFrameAtTime(timestampUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST))
                    try { assertTrue(frame.width > 0 && frame.height > 0) } finally { frame.recycle() }
                }
            } finally { decoder.release() }
        } finally {
            owned.forEach { SeriesDownloadFiles.deleteUri(context, it) }
            partial.delete()
            SeriesHttpTransfer.clearResumeMetadata(partial)
        }
    }

    private suspend fun await(label: String, timeout: Long = 20_000, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) {
            if (check()) return
            delay(25)
        }
        fail(label)
    }

    private suspend fun pausedDownload(server: SlowRangeServer, path: String, partial: File,
        bytes: ByteArray, expectRestart: Boolean): File = coroutineScope {
        val download = async(Dispatchers.IO) {
            SeriesHttpTransfer().download(server.baseUrl + path, fixtureHeaders, partial)
        }
        try {
            await("The native HTTP reader persists part of $path before pausing") { partial.length() >= 24 * 1024 && !download.isCompleted }
            download.cancelAndJoin()
        } finally { if (download.isActive) download.cancelAndJoin() }
        val offset = partial.length()
        assertTrue("Pause must retain a real incomplete file", offset in 1 until bytes.size.toLong())
        assertTrue("Resume metadata must survive the transfer instance", File(partial.path + ".resume").isFile)
        val resumedFile = File(partial.absolutePath)
        val completed = withTimeout(30_000) {
            SeriesHttpTransfer().download(server.baseUrl + path, fixtureHeaders, resumedFile)
        }
        val resumed = server.requests.last { it.path == path }
        assertEquals("bytes=$offset-", resumed.range)
        assertEquals("\"${sha256(bytes).take(24)}\"", resumed.ifRange)
        assertEquals(bytes.size.toLong(), completed.length())
        assertEquals("${if (expectRestart) "HTTP 200 replacement" else "HTTP 206 append"} must reproduce exact media bytes",
            sha256(bytes), completed.inputStream().use(::sha256))
        completed
    }

    private suspend fun publish(file: File, media: MediaItem, run: String, ownedUris: MutableList<String>,
        expectAudio: Boolean = false): Published = withContext(Dispatchers.IO) {
        SeriesDownloadFiles.verifyVideo(file)
        val owner = UserScope("local-transfer-fixture", run)
        val directory = SeriesDownloadPaths.relativeDirectory(owner, SeriesDownloadBackend.IPTV,
            "Series transfer fixture", run, media.seasonNumber)
        val name = SeriesDownloadPaths.episodeName(media, "mp4")
        val digest = file.inputStream().use(::sha256)
        val uri = SeriesDownloadFiles.publish(context, file, directory, name) { ownedUris += it }
        assertTrue(SeriesDownloadFiles.exists(context, uri, file.length()))
        assertEquals(digest, context.contentResolver.openInputStream(Uri.parse(uri))!!.use(::sha256))
        if (Build.VERSION.SDK_INT >= 29) {
            assertEquals("content", Uri.parse(uri).scheme)
            context.contentResolver.query(Uri.parse(uri), arrayOf(MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.IS_PENDING), null, null, null)!!.use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("${Environment.DIRECTORY_DOWNLOADS}/$directory", cursor.getString(0).trimEnd('/'))
                assertEquals(name, cursor.getString(1))
                assertEquals("Publication must clear MediaStore pending state", 0, cursor.getInt(2))
            }
        } else {
            assertEquals("file", Uri.parse(uri).scheme)
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), directory).canonicalFile
            assertEquals(folder, File(Uri.parse(uri).path!!).canonicalFile.parentFile)
        }
        Published(media, uri, directory, name, digest, file.length(), expectAudio)
    }

    private fun verifyExtractor(episode: Published): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, Uri.parse(episode.uri), null)
            val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
            val video = formats.indexOfFirst { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            assertTrue("Published episode exposes a native video track", video >= 0)
            if (episode.expectAudio) assertTrue("Audio survives direct export", formats.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true })
            val duration = formats[video].getLong(MediaFormat.KEY_DURATION)
            assertTrue("Native track duration must be nonempty", duration > 1_000_000)
            extractor.selectTrack(video)
            val sample = ByteBuffer.allocate(2 * 1024 * 1024)
            assertTrue("The first encoded sample is readable", extractor.readSampleData(sample, 0) > 0)
            extractor.seekTo(duration * 2 / 3, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            sample.clear()
            assertTrue("A late encoded sample is readable after a native seek", extractor.readSampleData(sample, 0) > 0)
            assertTrue(extractor.sampleTime in 0 until duration)
            return duration / 1_000
        } finally { extractor.release() }
    }

    private fun playerView(view: View): PlayerView? = when (view) {
        is PlayerView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { playerView(view.getChildAt(it)) }
        else -> null
    }

    private suspend fun decodeAndSeek(episode: Published, evidence: StringBuilder) {
        val nativeDuration = verifyExtractor(episode)
        val failures = AtomicInteger()
        val frames = AtomicInteger()
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        var player: ExoPlayer? = null
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                PlayerScreen(PlayingMedia(episode.media, episode.uri, CatalogType.SERIES,
                    offlinePlayback = true, externalPlayback = true, directFullscreen = true, playbackFormat = "mp4"),
                    onBack = {}, onRetry = { failures.incrementAndGet() },
                    onRetryAlternateDecoder = { failures.incrementAndGet() },
                    onPlaybackAuthorizationFailure = { failures.incrementAndGet() }, onPlayPrevious = {}, onPlayNext = {},
                    onProgress = { _, _, _ -> }, playbackEngine = PlaybackEngine.MEDIA3,
                    controlsTimeoutSeconds = 0, startFullscreen = true, onVideoFrameRendered = { frames.incrementAndGet() })
            } } }
            await("Published ${episode.media.id} actually decodes through PlayerScreen") {
                var ready = false
                ins.runOnMainSync {
                    player = playerView(host.window.decorView)?.player as? ExoPlayer
                    player?.volume = 0f
                    player?.playerError?.let { fail("Offline player failed: ${it.errorCodeName}") }
                    player?.videoDecoderCounters?.ensureUpdated()
                    ready = player?.isPlaying == true && (player?.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 10
                }
                ready
            }
            assertTrue("Production first-frame callback fired", frames.get() > 0)
            var target = 0L
            var beforeFrames = 0
            ins.runOnMainSync {
                val current = requireNotNull(player)
                assertTrue(current.duration > 1_000)
                assertTrue("Player and extractor agree about the local file duration", kotlin.math.abs(current.duration - nativeDuration) < 1_000)
                target = (current.duration * 2 / 3).coerceAtLeast(500)
                beforeFrames = current.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                current.seekTo(target)
                current.play()
            }
            await("The published local episode renders new frames after a late seek", 15_000) {
                var sought = false
                ins.runOnMainSync {
                    val current = requireNotNull(player)
                    current.playerError?.let { fail("Offline seek failed: ${it.errorCodeName}") }
                    current.videoDecoderCounters?.ensureUpdated()
                    sought = current.isPlaying && current.playbackState == Player.STATE_READY && current.currentPosition >= target - 300 &&
                        (current.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > beforeFrames + 5
                }
                sought
            }
            assertEquals("A complete offline file must never invoke recovery", 0, failures.get())
            NavigationAuditEvidence.capture("series-transfer-${episode.media.id}")
            evidence.append("PASS id=${episode.media.id} bytes=${episode.bytes} sha256=${episode.digest} uri=${Uri.parse(episode.uri).scheme} ")
                .append("durationMs=$nativeDuration seekMs=$target folder=${episode.directory}\n")
        } finally {
            ins.runOnMainSync { player?.stop(); host.finish() }
            ins.waitForIdleSync()
        }
    }

    @Test fun pausedRangeAndIgnoredRangeEpisodesPublishInOrderAndDecodeOffline() = runBlocking {
        check(context.packageName.endsWith(".regression"))
        val run = UUID.randomUUID().toString()
        val ownedUris = mutableListOf<String>()
        val video = ins.context.assets.open("playback-video-only.mp4").use { it.readBytes() }
        val audioVideo = ins.context.assets.open("player-audio-speed.mp4").use { it.readBytes() }
        check(video.isNotEmpty() && audioVideo.isNotEmpty()) { "Bundled playback assets are required" }
        val directory = File(context.filesDir, "series-transfer-fixtures/$run").apply { check(mkdirs()) }
        val resources = linkedMapOf(
            "/S01E01.mp4" to Resource(video, chunkDelayMillis = 15),
            "/S01E02.mp4" to Resource(video, ignoreRange = true, chunkDelayMillis = 15),
            "/S02E01.mp4" to Resource(audioVideo))
        val evidence = StringBuilder()
        val report = File(context.getExternalFilesDir(null), "series-transfer-$run.txt")
        val server = SlowRangeServer(resources)
        try {
            val published = resources.entries.mapIndexed { index, (path, resource) ->
                val partial = File(directory, "episode-$index.partial")
                val completed = if (index < 2) pausedDownload(server, path, partial, resource.bytes, index == 1)
                    else withTimeout(30_000) { SeriesHttpTransfer().download(server.baseUrl + path, fixtureHeaders, partial) }
                assertEquals(sha256(resource.bytes), completed.inputStream().use(::sha256))
                val media = MediaItem("episode-$index-$run", "Legal fixture episode ${index + 1}", null, null,
                    seasonNumber = if (index < 2) 1 else 2, episodeNumber = if (index < 2) index + 1 else 1)
                publish(completed, media, run, ownedUris, expectAudio = index == 2)
            }
            assertEquals(resources.keys.toList(), server.requests.map { it.path }.distinct())
            assertEquals("Pause plus resume uses exactly two requests per interrupted episode", 5, server.requests.size)
            assertEquals(0, server.rejected.get())
            assertTrue(server.failures.joinToString("\n"), server.failures.isEmpty())
            // Remove even the loopback source before inspecting/decoding the public offline files.
            server.close()
            published.forEach { decodeAndSeek(it, evidence) }
            report.writeText(evidence.toString())
            ins.sendStatus(0, android.os.Bundle().apply { putString("stream", evidence.toString()) })
        } catch (failure: Throwable) {
            report.writeText(evidence.toString() + "FAIL\n" + failure.stackTraceToString())
            throw failure
        } finally {
            server.close()
            ownedUris.distinct().forEach { runCatching { SeriesDownloadFiles.deleteUri(context, it) } }
            check(directory.canonicalFile.parentFile == File(context.filesDir, "series-transfer-fixtures").canonicalFile)
            directory.deleteRecursively()
        }
    }

    @Test fun hlsExportPublishesARealMp4ThatDecodesAndSeeksAfterItsServerCloses() = runBlocking {
        check(context.packageName.endsWith(".regression"))
        val run = UUID.randomUUID().toString()
        val segments = linkedMapOf<String, Resource>()
        ZipInputStream(ins.context.assets.open("playback-fixtures.zip")).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name in setOf("seg000.ts", "seg001.ts")) segments["/hls/${entry.name}"] = Resource(zip.readBytes(), "video/mp2t")
            }
        }
        check(segments.size == 2 && segments.values.all { it.bytes.isNotEmpty() }) { "Both bundled HLS segment fixtures are required" }
        segments["/hls/list.m3u8"] = Resource(("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXTINF:2,\nseg000.ts\n#EXTINF:2,\nseg001.ts\n#EXT-X-ENDLIST\n").toByteArray(), "application/x-mpegURL")
        val directory = File(context.filesDir, "series-transfer-fixtures/$run").apply { check(mkdirs()) }
        val ownedUris = mutableListOf<String>()
        val server = SlowRangeServer(segments)
        val evidence = StringBuilder()
        val report = File(context.getExternalFilesDir(null), "series-hls-transfer-$run.txt")
        try {
            val file = File(directory, "episode.mp4")
            val progress = CopyOnWriteArrayList<Int>()
            withTimeout(60_000) {
                OfflineHlsExporter.export(context, server.baseUrl + "/hls/list.m3u8", file, fixtureHeaders,
                    "application/x-mpegURL") { percent, _ -> progress += percent }
            }
            assertTrue(file.isFile && file.length() > 0)
            assertTrue("Export progress reserves completion for publication", progress.all { it in 0..99 })
            val media = MediaItem("hls-$run", "Legal HLS fixture", null, null, seasonNumber = 1, episodeNumber = 1)
            val published = publish(file, media, run, ownedUris)
            assertEquals(0, server.rejected.get())
            assertTrue("Manifest and both segments receive the fixture header", server.requests.map { it.path }.toSet().containsAll(segments.keys))
            assertTrue(server.failures.joinToString("\n"), server.failures.isEmpty())
            server.close()
            decodeAndSeek(published, evidence)
            report.writeText(evidence.toString())
            ins.sendStatus(0, android.os.Bundle().apply { putString("stream", evidence.toString()) })
        } catch (failure: Throwable) {
            report.writeText(evidence.toString() + "FAIL\n" + failure.stackTraceToString())
            throw failure
        } finally {
            server.close()
            ownedUris.distinct().forEach { runCatching { SeriesDownloadFiles.deleteUri(context, it) } }
            check(directory.canonicalFile.parentFile == File(context.filesDir, "series-transfer-fixtures").canonicalFile)
            directory.deleteRecursively()
        }
    }

    companion object {
        private val fixtureHeaders = mapOf("X-NikTV-Series-Fixture" to "local-only")
        private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        private fun sha256(input: java.io.InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
