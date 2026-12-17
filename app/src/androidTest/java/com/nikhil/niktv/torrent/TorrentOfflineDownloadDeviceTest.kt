package com.nikhil.niktv.torrent

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TorrentOfflineDownloadDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = ins.runOnMainSync(action)
    private fun playerView(view: View): PlayerView? = when (view) {
        is PlayerView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { playerView(view.getChildAt(it)) }
        else -> null
    }
    private suspend fun await(label: String, timeout: Long = 30_000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) { if (condition()) return; delay(100) }
        fail(label)
    }

    @Test fun genericFileDownloadsWithoutPlayerAndRemainsPrivateToItsOwner() = runBlocking {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("torrent_peer_port")?.toIntOrNull()
        assumeTrue("Controlled legal native peer required", port != null)
        val owner = UserScope("fixture-account", "generic-file-profile")
        val descriptor = File(context.filesDir, "torrent-fixture.torrent")
        val settings = TorrentEngineOptions(discovery = false, peerHost = "127.0.0.1", peerPort = port!!,
            allowLocalDescriptor = true, allowDownloadFiles = true)
        val probe = TorrentStreamEngine(context, settings)
        val file = try {
            val selected = probe.prepare(descriptor.toURI().toString()).first { it.name.endsWith("torrent-proof-long.en.srt") }
            assertFalse(selected.media)
            try { probe.play(selected.index); fail("Nonmedia must never enter the player") }
            catch (_: IllegalArgumentException) { }
            selected
        } finally { probe.closeAndAwait() }
        var requestId: String? = null
        try {
            TorrentDownloadWorker.regressionOptions = settings
            val handle = TorrentOfflineDownloads.enqueue(context, "generic-subtitle", "Legal subtitle file",
                descriptor.toURI().toString(), file.index, file.name, file.sizeBytes, owner, genericFile = true)
            requestId = handle.requestId
            assertEquals("SRT", handle.fileType)
            await("Native worker finishes the generic file", 90_000) {
                val info = TorrentOfflineDownloads.info(context, handle.requestId)
                check(info.status != OfflineDownloadStatus.FAILED) { "Generic file download failed" }
                info.status == OfflineDownloadStatus.COMPLETE
            }
            assertNull("Generic files have no player URI", TorrentOfflineDownloads.playableUri(context, handle.requestId))
            val job = TorrentOfflineDownloads.files(context, owner).single { it.id == handle.requestId.removePrefix(TorrentOfflineDownloads.PREFIX) }
            assertTrue(job.genericFile)
            assertTrue(TorrentOfflineDownloads.files(context, UserScope("fixture-account", "other-profile")).none { it.id == job.id })
            val uri = checkNotNull(TorrentOfflineDownloads.fileUri(context, job))
            assertEquals("content", uri.scheme)
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertEquals(file.sizeBytes, bytes.size.toLong())
            assertEquals(args.getString("torrent_subtitle_srt_sha256"),
                MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        } finally {
            TorrentDownloadWorker.regressionOptions = null
            requestId?.let { TorrentOfflineDownloads.remove(context, it) }
        }
    }

    @Test fun workerCompletesMovesAndReopensSeekableOfflineVideo() = runBlocking {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        (context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager)
            .setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("torrent_peer_port")?.toIntOrNull()
        assumeTrue("Controlled legal native peer required", port != null)
        val descriptor = File(context.filesDir, "torrent-download-fixture.torrent").takeIf(File::isFile)
            ?: File(context.filesDir, "torrent-fixture.torrent")
        val settings = TorrentEngineOptions(discovery = false, peerHost = "127.0.0.1", peerPort = port!!, allowLocalDescriptor = true)
        val probe = TorrentStreamEngine(context, settings)
        val video = try { probe.prepare(descriptor.toURI().toString()).single() } finally { probe.closeAndAwait() }
        var handle: OfflineDownloadHandle? = null
        var host: PlaybackFixtureHostActivity? = null
        val evidence = File(context.getExternalFilesDir(null), "torrent-offline-evidence").apply { mkdirs() }
        try {
            host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            TorrentDownloadWorker.regressionOptions = settings
            val queued = TorrentOfflineDownloads.enqueue(context, "legal-offline-fixture", "Legal offline torrent fixture",
                descriptor.toURI().toString(), Int.MAX_VALUE, video.name, video.sizeBytes, UserScope("fixture-account", "fixture-profile"))
            handle = queued
            val requestId = queued.requestId
            val started = SystemClock.elapsedRealtime()
            await("WorkManager completes the verified native download", 240_000) {
                val info = OfflineMediaDownloads.info(context, requestId)
                check(info.status != OfflineDownloadStatus.FAILED) { "Native background download failed" }
                info.status == OfflineDownloadStatus.COMPLETE
            }
            val finishedMs = SystemClock.elapsedRealtime() - started
            TorrentDownloadWorker.regressionOptions = null
            val uri = checkNotNull(OfflineMediaDownloads.playableUri(context, requestId, ""))
            assertTrue("Offline playback uses a local published URI", android.net.Uri.parse(uri).scheme in setOf("content", "file"))
            if (android.os.Build.VERSION.SDK_INT >= 29) assertTrue("Scoped storage publishes a MediaStore URI", uri.startsWith("content:"))
            assertEquals(video.sizeBytes, context.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(uri), "r")!!.use { it.length })
            assertEquals(uri, TorrentOfflineDownloads.load(context, requestId.removePrefix(TorrentOfflineDownloads.PREFIX))?.outputUri)
            await("Partial cache is removed after successful move", 5_000) {
                !File(context.filesDir, "torrent_partial/${requestId.removePrefix(TorrentOfflineDownloads.PREFIX)}").exists()
            }
            val prefix = ByteArray(32768)
            java.io.DataInputStream(context.contentResolver.openInputStream(android.net.Uri.parse(uri))!!).use { it.readFully(prefix) }
            val digest = MessageDigest.getInstance("SHA-256").digest(prefix).joinToString("") { "%02x".format(it) }
            assertEquals(args.getString("torrent_download_prefix_sha256") ?: args.getString("torrent_prefix_sha256"), digest)
            val activity = checkNotNull(host)
            main { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                PlayerScreen(PlayingMedia(MediaItem("offline-native", "Offline native fixture", null, null), uri,
                    CatalogType.MOVIES, externalPlayback = true), onBack = {}, onRetry = {}, onRetryAlternateDecoder = {},
                    onPlaybackAuthorizationFailure = {}, onPlayPrevious = {}, onPlayNext = {}, onProgress = { _, _, _ -> },
                    playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true)
            } } }
            var player: Player? = null
            await("Persistent offline video actually decodes") {
                var decoded = false
                main {
                    player = playerView(activity.window.decorView)?.player
                    val native = player as? androidx.media3.exoplayer.ExoPlayer
                    native?.videoDecoderCounters?.ensureUpdated()
                    decoded = player?.isPlaying == true && (native?.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 10
                }
                decoded
            }
            var target = 0L
            val seekStart = SystemClock.elapsedRealtime()
            main { target = ((player?.duration ?: 0) * 3 / 4).coerceAtLeast(1000); player?.seekTo(target) }
            await("Offline full-file seek resumes promptly", 10_000) {
                var ready = false
                main { ready = player?.isPlaying == true && (player?.currentPosition ?: 0) >= target - 500 }
                ready
            }
            File(evidence, "result.txt").writeText("PASS actualWorkManager verifiedMove persistentUri mismatchedIndexExactNameFallback offlineDecoded seekMs=${SystemClock.elapsedRealtime() - seekStart} downloadMs=$finishedMs bytes=${video.sizeBytes}\n")
        } catch (failure: Throwable) {
            File(evidence, "failure.txt").writeText(failure.stackTraceToString())
            throw failure
        } finally {
            TorrentDownloadWorker.regressionOptions = null
            host?.let { main { it.finish() } }
            handle?.let { OfflineMediaDownloads.remove(context, it.requestId) }
        }
    }

    @Test fun playingStreamSeedsOfflineFileWithoutClosingStream() = runBlocking {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val port = InstrumentationRegistry.getArguments().getString("torrent_peer_port")?.toIntOrNull()
        assumeTrue("Controlled peer required", port != null)
        val folder = File(context.cacheDir, "stream-copy-${java.util.UUID.randomUUID()}")
        val engine = TorrentStreamEngine(context, TorrentEngineOptions(discovery = false,
            peerHost = "127.0.0.1", peerPort = port!!, allowLocalDescriptor = true))
        try {
            val source = File(context.filesDir, "series-download-1.torrent")
            val video = engine.prepare(source.toURI().toString()).single()
            val url = engine.play(video.index)
            engine.copyStreamPieces(folder, video)
            val copy = File(folder, video.name)
            assertTrue(copy.length() >= 32768)
            val prefix = copy.inputStream().use { it.readBytes().copyOf(32768) }
            val digest = MessageDigest.getInstance("SHA-256").digest(prefix).joinToString("") { "%02x".format(it) }
            assertEquals(InstrumentationRegistry.getArguments().getString("torrent_prefix_sha256"), digest)
            assertTrue(url.isNotBlank())
            assertNull(engine.status.value.error)
        } finally {
            engine.closeAndAwait()
            folder.deleteRecursively()
        }
        Unit
    }

    @Test fun twoEpisodeWorkersPauseResumeAndPublishVerifiedSeekableFiles() = checkEpisodeWorkers(headless = false)

    @Test fun twoNativeEpisodeWorkersPublishAndDecodeWithoutAWindow() = checkEpisodeWorkers(headless = true)

    @Test fun separateReleasesOfOneMovieCanPauseAndResumeIndependently() =
        checkEpisodeWorkers(headless = true, sameTitle = true)

    private fun checkEpisodeWorkers(headless: Boolean, sameTitle: Boolean = false) = runBlocking {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("torrent_peer_port")?.toIntOrNull()
        val expected = args.getString("series_download_sha256")
        assumeTrue("Generated loopback series peer and expected full hash required", port != null && expected != null)
        val descriptors = (1..2).map { File(context.filesDir, "series-download-$it.torrent") }
        descriptors.forEach { assertTrue("Install both generated descriptors before running this test", it.isFile) }
        if (!headless) (context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager)
            .setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
        val owner = UserScope("series-native-fixture", if (sameTitle) "multi-release" else "parallel-owner")
        val movie = com.nikhil.niktv.discovery.DiscoveryCard(47, false, "Fixture movie")
        val entries = mutableListOf<OfflineMediaDownload>()
        if (sameTitle) {
            val store = ProfileStore(context)
            store.removeOfflineDownloads(store.scoped(owner).offlineDownloads.first(), owner)
        }
        val hashes = mutableListOf<String>()
        val trace = java.util.concurrent.CopyOnWriteArrayList<String>()
        val settings = TorrentEngineOptions(discovery = false, peerHost = "127.0.0.1", peerPort = port!!,
            allowLocalDescriptor = true, downloadLimitBytesPerSecond = 256 * 1024, trace = { trace.add(it) })
        val videos = descriptors.map { descriptor ->
            val probe = TorrentStreamEngine(context, settings)
            try {
                probe.prepare(descriptor.toURI().toString()).single().also { hashes += requireNotNull(probe.sourceInfoHash) }
            } finally { probe.closeAndAwait() }
        }
        val handles = mutableListOf<OfflineDownloadHandle>()
        var host: PlaybackFixtureHostActivity? = null
        val evidence = File(context.getExternalFilesDir(null),
            if (headless) "series-torrent-headless-evidence" else "series-torrent-offline-evidence").apply { mkdirs() }
        try {
            if (!headless) host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            TorrentDownloadWorker.regressionOptions = settings
            val directory = "NikTV/Fixture-owner/Torrents/Generated-series/Season 01"
            descriptors.forEachIndexed { index, descriptor ->
                val video = videos[index]
                val identity = if (sameTitle) torrentOfflineMediaId(movie, null) else "series-fixture-${index + 1}"
                val variant = torrentFileVariant(hashes[index], "", video.index)
                if (sameTitle) assertNull(matchingTorrentDownload(entries, identity, variant) {
                    TorrentOfflineLibrary.legacyVariant(context, owner, it)
                })
                if (sameTitle && index == 1) {
                    // Exercise Download for later without opening the torrent on the UI path.
                    val source = TorrentSource(hashes[index], movie.title, descriptor.toURI().toString(),
                        null, 0, 1, "1080p", "Fixture")
                    assertEquals("Added to Downloads.", enqueueTorrentSource(context, owner, movie, null, source))
                    val library = ProfileStore(context).scoped(owner).offlineDownloads
                    val added = library.first().single { it.requestId != handles.first().requestId }
                    handles += OfflineDownloadHandle(added.requestId, fileType = added.fileType)
                    entries += added
                    assertEquals("Already in Downloads.", enqueueTorrentSource(context, owner, movie, null, source))
                    kotlinx.coroutines.withTimeout(30_000) {
                        library.first { rows -> rows.any { it.requestId == added.requestId && it.torrentVariant == variant } }
                    }
                    return@forEachIndexed
                }
                handles += TorrentOfflineDownloads.enqueue(context, identity, "Fixture episode ${index + 1}",
                    descriptor.toURI().toString(), video.index, video.name, video.sizeBytes, owner,
                    destinationPath = directory, publicationName = "S01E0${index + 1} - Generated fixture.mp4")
                // First emulate an older installation, then save a second release on the new version.
                if (sameTitle) entries += TorrentOfflineLibrary.register(context, owner, handles.last(), movie, null,
                    video, hashes[index], torrentVariant = variant.takeIf { index > 0 })
            }
            if (sameTitle) {
                val saved = ProfileStore(context).scoped(owner).offlineDownloads.first()
                assertEquals(2, saved.map { it.key }.distinct().size)
                videos.forEachIndexed { index, video ->
                    val match = matchingTorrentDownload(saved, torrentOfflineMediaId(movie, null),
                        torrentFileVariant(hashes[index], "", video.index)) {
                        TorrentOfflineLibrary.legacyVariant(context, owner, it)
                    }
                    assertEquals(handles[index].requestId, match?.requestId)
                }
            }
            // This condition cannot pass with the old single download permit.
            await("Both episode transfers advance concurrently before either finishes", 60_000) {
                handles.all { handle -> TorrentOfflineDownloads.info(context, handle.requestId).let {
                    check(it.status != OfflineDownloadStatus.FAILED) { "An episode worker failed" }
                    it.status == OfflineDownloadStatus.DOWNLOADING && it.bytesDownloaded >= 64 * 1024 && it.bytesDownloaded < it.totalBytes!!
                } }
            }
            if (headless) await("First transfer reaches the final part before interruption", 60_000) {
                val info = TorrentOfflineDownloads.info(context, handles[0].requestId)
                info.bytesDownloaded * 100 >= requireNotNull(info.totalBytes) * 86
            }
            val firstId = handles[0].requestId.removePrefix(TorrentOfflineDownloads.PREFIX)
            val original = requireNotNull(TorrentOfflineDownloads.load(context, firstId))
            val secondBefore = TorrentOfflineDownloads.info(context, handles[1].requestId).bytesDownloaded
            TorrentOfflineDownloads.pause(context, handles[0].requestId, owner)
            val paused = requireNotNull(TorrentOfflineDownloads.load(context, firstId))
            assertEquals("paused", paused.state)
            assertEquals(OfflineDownloadStatus.PAUSED, TorrentOfflineDownloads.info(context, handles[0].requestId).status)
            assertTrue("Pause preserves downloaded partial pieces", TorrentStreamCache.allocatedBytes(
                File(context.filesDir, "torrent_partial/$firstId")) > 0)
            assertEquals(original.source, paused.source)
            assertTrue(paused.generation > original.generation)
            await("The other episode continues while the first is paused", 30_000) {
                TorrentOfflineDownloads.info(context, handles[1].requestId).let {
                    it.status == OfflineDownloadStatus.COMPLETE || it.bytesDownloaded > secondBefore
                }
            }
            TorrentOfflineDownloads.resume(context, handles[0].requestId, owner)
            val resumed = requireNotNull(TorrentOfflineDownloads.load(context, firstId))
            assertEquals(paused.id, resumed.id)
            assertNotEquals("A resumed generation gets a fresh WorkManager execution", paused.workId, resumed.workId)
            assertTrue(resumed.generation > paused.generation)
            await("Both resumed/parallel episode files finish", 180_000) {
                handles.all { handle -> TorrentOfflineDownloads.info(context, handle.requestId).let {
                    check(it.status != OfflineDownloadStatus.FAILED) { "An episode download failed after resume" }
                    it.status == OfflineDownloadStatus.COMPLETE
                } }
            }
            assertTrue("Resumed native engine rechecks retained pieces instead of discarding the cache",
                trace.any { it.contains("cache-recheck started") })
            if (headless) {
                val verified = trace.firstOrNull { it.contains("offline-reused=") }
                    ?.substringAfter("offline-reused=")?.toLongOrNull() ?: 0L
                ins.sendStatus(2, android.os.Bundle().apply { putString("stream", "Saved ${paused.bytes} bytes, verified $verified bytes on resume") })
                assertTrue("Resume must reuse most of the saved file", verified >= paused.sizeBytes * 3 / 4)
            }
            File(evidence, "native-trace.txt").writeText(trace.joinToString("\n"))
            val publishedUris = mutableSetOf<String>()
            handles.forEachIndexed { index, handle ->
                val uri = android.net.Uri.parse(requireNotNull(TorrentOfflineDownloads.playableUri(context, handle.requestId)))
                assertEquals("content", uri.scheme)
                assertTrue("Each episode has its own published file", publishedUris.add(uri.toString()))
                await("Completed episode releases its private partial", 10_000) {
                    !File(context.filesDir, "torrent_partial/${handle.requestId.removePrefix(TorrentOfflineDownloads.PREFIX)}").exists()
                }
                val digest = MessageDigest.getInstance("SHA-256")
                val count = context.contentResolver.openInputStream(uri)!!.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var bytes = 0L
                    while (true) { val read = input.read(buffer); if (read < 0) break; digest.update(buffer, 0, read); bytes += read }
                    bytes
                }
                assertEquals(videos[index].sizeBytes, count)
                assertEquals("Pause/reopen preserves every payload byte", expected,
                    digest.digest().joinToString("") { "%02x".format(it) })
                context.contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                    android.provider.MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)!!.use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    if (!sameTitle || index == 0) {
                        assertTrue(cursor.getString(0).contains("$directory/"))
                        assertTrue(cursor.getString(1).startsWith("S01E0${index + 1}"))
                    } else assertTrue(cursor.getString(1).endsWith(".mp4"))
                }
                if (headless) {
                    val decoder = android.media.MediaMetadataRetriever()
                    try {
                        decoder.setDataSource(context, uri)
                        val durationMs = requireNotNull(decoder.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                        assertTrue("The published episode has a video timeline", durationMs > 1_000)
                        val timeUs = durationMs * 750L
                        val frame = requireNotNull(decoder.getFrameAtTime(timeUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST))
                        try {
                            assertTrue(frame.width > 0 && frame.height > 0)
                            val result = "Episode ${index + 1} fullHash=$expected bytes=$count frameUs=$timeUs frame=${frame.width}x${frame.height}"
                            File(evidence, "episode-${index + 1}.txt").writeText("PASS $result\n")
                            ins.sendStatus(2, android.os.Bundle().apply { putString("stream", "\n$result\n") })
                        } finally { frame.recycle() }
                    } finally { decoder.release() }
                    return@forEachIndexed
                }
                val activity = requireNotNull(host)
                main { activity.setContent { MaterialTheme(colorScheme = NikColors) { androidx.compose.runtime.key(uri) {
                    PlayerScreen(PlayingMedia(MediaItem("offline-$index", "Verified offline episode", null, null), uri.toString(),
                        CatalogType.SERIES, externalPlayback = true), onBack = {}, onRetry = {}, onRetryAlternateDecoder = {},
                        onPlaybackAuthorizationFailure = {}, onPlayPrevious = {}, onPlayNext = {}, onProgress = { _, _, _ -> },
                        playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true)
                } } } }
                var player: Player? = null
                var entryCounter: androidx.media3.exoplayer.DecoderCounters? = null
                var entryFrames = -1
                var diagnostic = "No matching source yet"
                fun describe(native: androidx.media3.exoplayer.ExoPlayer?, counter: androidx.media3.exoplayer.DecoderCounters?) {
                    diagnostic = "expected=$uri actual=${native?.currentMediaItem?.localConfiguration?.uri} " +
                        "state=${native?.playbackState} playing=${native?.isPlaying} position=${native?.currentPosition} " +
                        "duration=${native?.duration} player=${System.identityHashCode(native)} counter=${System.identityHashCode(counter)} " +
                        "frames=${counter?.renderedOutputBufferCount}"
                }
                try {
                    await("Published episode ${index + 1} acknowledges its source and decodes fresh frames", 30_000) {
                        var decoded = false
                        main {
                            val native = playerView(activity.window.decorView)?.player as? androidx.media3.exoplayer.ExoPlayer
                            val counter = native?.videoDecoderCounters
                            counter?.ensureUpdated()
                            describe(native, counter)
                            if (native?.currentMediaItem?.localConfiguration?.uri == uri && counter != null) {
                                if (player !== native || entryCounter !== counter) {
                                    player = native; entryCounter = counter; entryFrames = counter.renderedOutputBufferCount
                                } else decoded = native.isPlaying && counter.renderedOutputBufferCount > entryFrames + 8
                            }
                        }
                        decoded
                    }
                    var target = 0L
                    var frames = 0
                    var beforeSeekCounter: androidx.media3.exoplayer.DecoderCounters? = null
                    main {
                        val native = player as androidx.media3.exoplayer.ExoPlayer
                        beforeSeekCounter = native.videoDecoderCounters
                        beforeSeekCounter?.ensureUpdated()
                        frames = beforeSeekCounter?.renderedOutputBufferCount ?: 0
                        target = (native.duration * 3 / 4).coerceAtLeast(1_000)
                        native.seekTo(target)
                    }
                    await("Published episode ${index + 1} renders new frames after seek", 10_000) {
                        var decoded = false
                        main {
                            val native = player as? androidx.media3.exoplayer.ExoPlayer
                            val counter = native?.videoDecoderCounters
                            counter?.ensureUpdated()
                            describe(native, counter)
                            val advanced = counter != null && if (counter === beforeSeekCounter)
                                counter.renderedOutputBufferCount > frames + 2 else counter.renderedOutputBufferCount > 2
                            decoded = native?.currentMediaItem?.localConfiguration?.uri == uri && native.isPlaying &&
                                native.currentPosition >= target - 500 && advanced
                        }
                        decoded
                    }
                    File(evidence, "episode-${index + 1}.txt").writeText("PASS fullHash=$expected bytes=$count seekTargetMs=$target\n$diagnostic\n")
                } finally {
                    ins.sendStatus(2, android.os.Bundle().apply { putString("stream", "\nEpisode ${index + 1}: $diagnostic\n") })
                }
            }
            val decodeEvidence = if (headless) "twoTimestampedFrames" else "twoDecoded twoSeeks"
            File(evidence, "result.txt").writeText("PASS twoConcurrentTransfers durablePause retainedPieces newWorkGeneration twoPublicUris twoFullHashes $decodeEvidence\n")
        } catch (failure: Throwable) {
            File(evidence, "failure.txt").writeText(failure.stackTraceToString())
            throw failure
        } finally {
            TorrentDownloadWorker.regressionOptions = null
            host?.let { main { it.finish() } }
            if (sameTitle) {
                // Resolution replaces the temporary key with the confirmed swarm/file index.
                val store = ProfileStore(context)
                store.removeOfflineDownloads(store.scoped(owner).offlineDownloads.first(), owner)
            }
            handles.forEach { TorrentOfflineDownloads.remove(context, it.requestId) }
        }
    }

    @Test fun rapidParallelNativeSessionStartupAndCloseRetainTheirOwners() = runBlocking {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val descriptors = (1..2).map { File(context.filesDir, "series-download-$it.torrent") }
        assumeTrue("Generated local descriptors required", descriptors.all(File::isFile))
        val trace = java.util.concurrent.CopyOnWriteArrayList<String>()
        val settings = TorrentEngineOptions(discovery = false, allowLocalDescriptor = true,
            trace = { trace.add(it) })
        val gc = launch(Dispatchers.Default) {
            while (isActive) { System.gc(); delay(30) }
        }
        try {
            repeat(4) {
                coroutineScope {
                    descriptors.map { descriptor -> async(Dispatchers.IO) {
                        val engine = TorrentStreamEngine(context, settings)
                        try { assertTrue(engine.prepare(descriptor.toURI().toString()).single().sizeBytes > 0) }
                        finally { engine.closeAndAwait() }
                    } }.awaitAll()
                }
            }
            assertEquals(8, trace.count { it.contains("native-start ready") })
            assertEquals(8, trace.count { it.contains("native-stop finished") })
        } finally {
            gc.cancelAndJoin()
            File(context.getExternalFilesDir(null), "series-native-lifecycle-trace.txt").writeText(trace.joinToString("\n"))
        }
    }
}
