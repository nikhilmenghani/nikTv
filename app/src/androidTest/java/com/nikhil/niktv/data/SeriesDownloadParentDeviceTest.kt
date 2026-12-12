package com.nikhil.niktv.data

import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.net.Uri
import android.os.SystemClock
import android.util.AtomicFile
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.AuditAutomationListener
import com.nikhil.niktv.ui.PlaybackFixtureHostActivity
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Real WorkManager parent orchestration; every provider/media response comes from this loopback fixture. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SeriesDownloadParentDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext
    private val audit = AuditAutomationListener()
    @get:Rule val automation = object : TestWatcher() {
        override fun starting(description: Description) { audit.testStarted(description) }
        override fun finished(description: Description) { audit.testFinished(description) }
    }

    private data class FileStart(val id: String, val range: String?, val ifRange: String?)

    private class LocalXtream(private val clip: ByteArray) : AutoCloseable {
        private val listener = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val sockets = ConcurrentHashMap.newKeySet<Socket>()
        private val threads = CopyOnWriteArrayList<Thread>()
        val root = "http://127.0.0.1:${listener.localPort}"
        val fileStarts = CopyOnWriteArrayList<FileStart>()
        val activeFiles = AtomicInteger()
        val maximumActiveFiles = AtomicInteger()
        val seriesInfoRequests = AtomicInteger()
        val authenticationRequests = AtomicInteger()
        val rejected = AtomicInteger()
        val failures = CopyOnWriteArrayList<String>()
        private val etag = "\"parent-${sha256(clip).take(24)}\""
        @Volatile private var closed = false
        private val acceptor = thread(name = "series-parent-loopback", isDaemon = true) {
            while (!closed) {
                val socket = try { listener.accept() } catch (failure: IOException) {
                    if (!closed) failures += failure.toString()
                    break
                }
                sockets += socket
                threads += thread(name = "series-parent-response", isDaemon = true) {
                    try { socket.use(::serve) }
                    catch (_: IOException) { /* Pausing/cancelling closes an unfinished response. */ }
                    catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                    catch (failure: Exception) { failures += failure.stackTraceToString() }
                    finally { sockets -= socket }
                }
            }
        }

        private fun serve(socket: Socket) {
            socket.soTimeout = 10_000
            val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
            val request = input.readLine().orEmpty().split(' ').getOrNull(1) ?: error("Missing HTTP request")
            val path = request.substringBefore('?')
            val parameters = request.substringAfter('?', "").split('&').filter(String::isNotBlank).associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
                check(headers.size <= 100)
            }
            val output = socket.getOutputStream()
            fun json(body: String) {
                val bytes = body.toByteArray()
                output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n" +
                    "Connection: close\r\n\r\n").toByteArray())
                output.write(bytes)
                output.flush()
            }
            if (path == "/player_api.php" && parameters["username"] == "fixture" && parameters["password"] == "fixture") {
                when (parameters["action"]) {
                    "get_series_info" -> {
                        check(parameters["series_id"] == "fixture-show")
                        seriesInfoRequests.incrementAndGet()
                        // Intentionally reversed seasons and episodes: the parent must order its complete manifest.
                        json("""{"episodes":{"2":[{"id":"201","season":2,"episode_num":1,"title":"Season two first","container_extension":"mp4"}],"1":[{"id":"102","season":1,"episode_num":2,"title":"Season one second","container_extension":"mp4"},{"id":"101","season":1,"episode_num":1,"title":"Season one first","container_extension":"mp4"}]}}""")
                    }
                    null -> { authenticationRequests.incrementAndGet(); json("""{"user_info":{"auth":1,"status":"Active"}}""") }
                    else -> error("Unexpected Xtream request ${parameters["action"]}")
                }
                return
            }
            val id = Regex("/series/fixture/fixture/(101|102|201)\\.mp4").matchEntire(path)?.groupValues?.get(1)
            if (id == null) {
                rejected.incrementAndGet()
                output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                return
            }
            fileStarts += FileStart(id, headers["range"], headers["if-range"])
            val active = activeFiles.incrementAndGet()
            maximumActiveFiles.updateAndGet { maxOf(it, active) }
            try {
                val offset = headers["range"]?.let { Regex("bytes=(\\d+)-").matchEntire(it)?.groupValues?.get(1)?.toInt() } ?: 0
                check(offset in 0 until clip.size)
                if (offset > 0) check(headers["if-range"] == etag) { "Resume must validate the saved representation" }
                val head = buildString {
                    append("HTTP/1.1 ${if (offset > 0) "206 Partial Content" else "200 OK"}\r\n")
                    append("Content-Type: video/mp4\r\nContent-Length: ${clip.size - offset}\r\nETag: $etag\r\n")
                    append("Accept-Ranges: bytes\r\nConnection: close\r\n")
                    if (offset > 0) append("Content-Range: bytes $offset-${clip.lastIndex}/${clip.size}\r\n")
                    append("\r\n")
                }
                output.write(head.toByteArray())
                var cursor = offset
                while (cursor < clip.size && !closed) {
                    val count = minOf(4 * 1024, clip.size - cursor)
                    output.write(clip, cursor, count)
                    output.flush()
                    cursor += count
                    if (cursor < clip.size) Thread.sleep(20)
                }
            } finally { activeFiles.decrementAndGet() }
        }

        override fun close() {
            closed = true
            runCatching { listener.close() }
            sockets.toList().forEach { runCatching { it.close() } }
            threads.forEach { it.interrupt() }
            acceptor.join(2_000)
            threads.forEach { it.join(1_000) }
        }
    }

    private suspend fun await(label: String, timeout: Long = 30_000, condition: suspend () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return
            delay(25)
        }
        fail(label)
    }

    private fun persisted(id: String): SeriesDownloadJob = AtomicFile(File(context.filesDir, "series_download_jobs/$id.json"))
        .openRead().use { Json { ignoreUnknownKeys = true }.decodeFromString<SeriesDownloadJob>(it.bufferedReader().readText()) }

    private fun current(id: String): SeriesDownloadJob = requireNotNull(SeriesDownloadJobs.store(context).get(id))

    private suspend fun assertStopped(id: String, state: SeriesDownloadState, generation: Long,
        server: LocalXtream, expectedIds: Set<String>) {
        withTimeout(20_000) { SeriesDownloadRuntime.execution(id).withLock { } }
        await("Cancelled socket readers close before the queue can resume") { server.activeFiles.get() == 0 }
        val disk = persisted(id)
        assertEquals(state, disk.state)
        assertEquals(generation, disk.generation)
        val requestCount = server.fileStarts.size
        val end = SystemClock.elapsedRealtime() + 1_200
        while (SystemClock.elapsedRealtime() < end) {
            assertEquals("A stopped generation must not start another episode", requestCount, server.fileStarts.size)
            assertEquals(state, persisted(id).state)
            assertEquals(generation, persisted(id).generation)
            assertEquals(expectedIds, server.fileStarts.map { it.id }.toSet())
            delay(25)
        }
    }

    @Test fun actualParentPausesCancelsResumesAndPublishesAllSeasonsSequentially() = exerciseParent(showActivity = true)

    @Test fun scheduledParentCompletesTheQueueWithoutAnOpenActivity() = exerciseParent(showActivity = false)

    private fun exerciseParent(showActivity: Boolean) = runBlocking {
        check(context.packageName.endsWith(".regression"))
        awaitSetupRecovery(context)
        val clip = ins.context.assets.open("playback-video-only.mp4").use { it.readBytes() }
        check(clip.isNotEmpty()) { "The real bundled video fixture is required" }
        val users = UserSyncStore.get(context)
        val previousAccount = users.selectedAccount.value
        val previousScope = users.selectedScope.value
        val marker = context.getSharedPreferences("github_configuration_accounts", Context.MODE_PRIVATE)
        val previousMarker = marker.getString("active", null)
        val account = (System.currentTimeMillis() + 8_000_000_000_000L).toString()
        check(account != previousAccount && users.dao.records(account).isEmpty())
        val server = LocalXtream(clip)
        val owner = UserScope(account, UserSyncStore.defaultProfileId(account, UserProfileType.GENERAL))
        val profile = PortalProfile("Local parent fixture", server.root, "", portalType = PortalType.XTREAM,
            username = "fixture", password = "fixture")
        val series = MediaItem("fixture-show", "Local parent fixture ${UUID.randomUUID()}", null, null)
        val store = ProfileStore(context)
        var jobId: String? = null
        var host: PlaybackFixtureHostActivity? = null
        val report = File(context.getExternalFilesDir(null), "series-parent-$account.txt")
        val evidence = StringBuilder()
        try {
            users.selectAccount(account)
            users.initializeDefaults(account)
            users.selectProfile(owner.profileId)
            marker.edit().putString("active", account).commit()
            store.scoped(owner).save(PortalSession(profile, "xtream", "${server.root}/player_api.php", "", "", ""))
            if (showActivity) {
                host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
                await("The isolated fixture is resumed before starting foreground work") {
                    var resumed = false
                    ins.runOnMainSync { resumed = host?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true &&
                        host?.window?.decorView?.hasWindowFocus() == true }
                    resumed
                }
            }
            val id = SeriesDownloadJobs.enqueueIptv(context, owner, profile.cacheKey(), series)
            jobId = id
            val partial = SeriesDownloadFiles.partialFile(context, id, "101")
            await("The actual parent starts the first episode and writes partial bytes") {
                val job = SeriesDownloadJobs.store(context).get(id)
                check(job?.state !in setOf(SeriesDownloadState.FAILED, SeriesDownloadState.PAUSED)) { "Parent failed before pause: ${job?.error}" }
                job?.manifestComplete == true && server.fileStarts.isNotEmpty() && partial.length() in 24 * 1024L until clip.size.toLong()
            }
            assertEquals("101", server.fileStarts.first().id)
            assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), current(id).episodes.map { it.media.seasonNumber to it.media.episodeNumber })
            val initialGeneration = current(id).generation
            SeriesDownloadJobs.pause(context, id, owner)
            assertStopped(id, SeriesDownloadState.PAUSED, initialGeneration + 1, server, setOf("101"))
            val pausedBytes = partial.length()
            assertTrue(pausedBytes in 1 until clip.size.toLong())
            assertEquals(OfflineDownloadStatus.PAUSED, OfflineMediaDownloads.info(context, SeriesDownloadFiles.requestId(id, current(id).episodes[0].media.id)).status)
            evidence.append("PASS pause generation=${initialGeneration + 1} partialBytes=$pausedBytes\n")

            SeriesDownloadJobs.resume(context, id, owner)
            val secondPartial = SeriesDownloadFiles.partialFile(context, id, "102")
            await("Resume finishes episode one before writing episode two") {
                val job = current(id)
                check(job.state !in setOf(SeriesDownloadState.FAILED, SeriesDownloadState.PAUSED)) { "Parent failed after resume: ${job.error}" }
                job.completedCount == 1 && secondPartial.length() in 24 * 1024L until clip.size.toLong()
            }
            val firstResume = server.fileStarts.filter { it.id == "101" }.last()
            assertEquals("bytes=$pausedBytes-", firstResume.range)
            assertNotNull(firstResume.ifRange)
            val beforeCancel = current(id)
            val firstUri = requireNotNull(beforeCancel.episodes.first().outputUri)
            SeriesDownloadJobs.cancel(context, id, owner)
            assertStopped(id, SeriesDownloadState.CANCELLED, beforeCancel.generation + 1, server, setOf("101", "102"))
            val cancelledBytes = secondPartial.length()
            assertTrue(cancelledBytes in 1 until clip.size.toLong())
            assertEquals(1, persisted(id).completedCount)
            assertTrue("Cancel preserves the completed first episode", SeriesDownloadFiles.exists(context, firstUri, clip.size.toLong()))
            evidence.append("PASS cancel generation=${beforeCancel.generation + 1} completed=1 partialBytes=$cancelledBytes\n")

            SeriesDownloadJobs.resume(context, id, owner)
            await("The real parent publishes all three episodes", 90_000) {
                val job = current(id)
                check(job.state !in setOf(SeriesDownloadState.FAILED, SeriesDownloadState.PAUSED)) { "Parent failed completing series: ${job.error}" }
                job.state == SeriesDownloadState.COMPLETE
            }
            withTimeout(20_000) { SeriesDownloadRuntime.execution(id).withLock { } }
            await("The completed parent closes all source sockets") { server.activeFiles.get() == 0 }
            val completed = persisted(id)
            assertEquals(3, completed.totalCount)
            assertEquals(3, completed.completedCount)
            assertEquals(initialGeneration + 4, completed.generation)
            assertEquals(listOf("101", "102", "201"), server.fileStarts.map { it.id }.distinct())
            assertEquals("One Range retry for each interrupted episode", 5, server.fileStarts.size)
            assertEquals("bytes=$cancelledBytes-", server.fileStarts.filter { it.id == "102" }.last().range)
            assertEquals("IPTV downloads remain strictly sequential", 1, server.maximumActiveFiles.get())
            assertEquals("The complete episode manifest is fetched once across pause/cancel/resume", 1, server.seriesInfoRequests.get())
            assertEquals("A matching saved session needs no extra authentication", 0, server.authenticationRequests.get())
            assertEquals(0, server.rejected.get())
            assertTrue(server.failures.joinToString("\n"), server.failures.isEmpty())
            await("The actual WorkManager run completes") {
                withContext(Dispatchers.IO) {
                    WorkManager.getInstance(context).getWorkInfosForUniqueWork("series-download-$id").get(10, TimeUnit.SECONDS)
                        .any { it.state == androidx.work.WorkInfo.State.SUCCEEDED }
                }
            }
            server.close()

            val library = store.scoped(owner).offlineDownloads.first().filter { it.series?.id == series.id && it.profileKey == profile.cacheKey() }
            assertEquals(3, library.size)
            assertEquals(completed.episodes.map { it.requestId }.toSet(), library.map { it.requestId }.toSet())
            val expectedHash = sha256(clip)
            completed.episodes.forEachIndexed { index, episode ->
                assertNotNull(episode.handle)
                assertEquals(SeriesDownloadFiles.requestId(id, episode.media.id), episode.requestId)
                val uri = requireNotNull(OfflineMediaDownloads.playableUri(context, episode.requestId, "", episode.downloadId))
                assertEquals(episode.outputUri, uri)
                assertEquals(OfflineDownloadStatus.COMPLETE, OfflineMediaDownloads.info(context, episode.requestId).status)
                assertEquals(expectedHash, context.contentResolver.openInputStream(Uri.parse(uri))!!.use { sha256(it.readBytes()) })
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, Uri.parse(uri), null)
                    assertTrue((0 until extractor.trackCount).any { extractor.getTrackFormat(it).getString("mime")?.startsWith("video/") == true })
                } finally { extractor.release() }
                evidence.append("PASS episode=${episode.media.id} request=${episode.requestId} bytes=${episode.bytes} sha256=$expectedHash uri=${Uri.parse(uri).scheme}\n")
            }
            evidence.append("PASS parent complete=3 ordered=101,102,201 maximumActiveFiles=1 infoRequests=1 authRequests=0\n")
            report.writeText(evidence.toString())
            ins.sendStatus(0, android.os.Bundle().apply { putString("stream", evidence.toString()) })
        } catch (failure: Throwable) {
            report.writeText(evidence.toString() + "FAIL\n" + failure.stackTraceToString())
            throw failure
        } finally {
            withContext(NonCancellable) {
                try {
                    jobId?.let { id ->
                        SeriesDownloadJobs.delete(context, id, owner)
                        check(SeriesDownloadJobs.store(context).get(id) == null) { "Generated parent queue cleanup failed" }
                    }
                    store.scoped(owner).removeProfile(profile)
                    listOf(UserProfileType.GENERAL, UserProfileType.KIDS).forEach { type ->
                        users.deleteProfile(UserSyncStore.defaultProfileId(account, type))
                    }
                    // This account was created solely by this test; remove only its exact generated rows.
                    users.db.withTransaction {
                        listOf("sync_records", "sync_outbox", "user_local_preferences", "portal_mappings").forEach { table ->
                            users.db.openHelper.writableDatabase.execSQL("DELETE FROM $table WHERE accountId = ?", arrayOf<Any>(account))
                        }
                    }
                } finally {
                    marker.edit().apply { if (previousMarker == null) remove("active") else putString("active", previousMarker) }.commit()
                    if (previousAccount == null) users.disconnect() else {
                        users.selectAccount(previousAccount)
                        previousScope?.takeIf { it.accountId == previousAccount }?.let { users.selectProfile(it.profileId) }
                    }
                    host?.let { active -> ins.runOnMainSync { active.finish() } }
                    server.close()
                }
            }
        }
    }

    companion object {
        private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
