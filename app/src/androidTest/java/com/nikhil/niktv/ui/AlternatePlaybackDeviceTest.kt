package com.nikhil.niktv.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.AlternateSourceTarget
import com.nikhil.niktv.data.AlternateStream
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlaybackEngine
import com.nikhil.niktv.model.PortalProfile
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipInputStream

/**
 * Actual PlayerScreen + NikTvViewModel alternate sessions, isolated from installed profiles.
 * The two selectable URLs intentionally serve the same silent HLS fixture: this checks
 * source/quality replacement state, headers and pause intent, not visual quality differences.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AlternatePlaybackDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun silently(block: () -> Unit) {
        check(context.packageName.endsWith(".regression")) { "Use -PregressionBuild=true; never run against personal app data" }
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val volume = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        try { block() } finally { manager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0) }
    }
    private fun await(message: String, timeout: Long = 25_000L, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < until) {
            if (condition()) return
            Thread.sleep(75L)
        }
        NavigationAuditEvidence.capture("alternate-player-failure-${message.take(32)}")
        fail(message)
    }

    private fun find(node: AccessibilityNodeInfo?, value: String): AccessibilityNodeInfo? {
        if (node == null || !node.refresh()) return null
        if (node.text?.toString() == value || node.contentDescription?.toString() == value) return node
        for (index in 0 until node.childCount) find(node.getChild(index), value)?.let { return it }
        return null
    }
    private fun label(value: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        return find(instrumentation.uiAutomation.rootInActiveWindow, value)
    }
    private fun click(value: String) {
        if (label(value) == null && label("Playback sources") != null) {
            repeat(10) {
                if (label(value) == null) instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                Thread.sleep(100)
            }
        } else if (label(value) == null && label("Hide extra controls") != null) {
            var toggle = label("Hide extra controls")
            while (toggle != null && !toggle.isFocusable) toggle = toggle.parent
            toggle?.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            repeat(16) {
                if (label(value) == null) instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                Thread.sleep(80)
            }
        }
        await("Missing control: $value") { label(value) != null }
        var node = label(value)
        while (node != null) {
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        fail("Control could not be activated: $value")
    }

    private fun awaitPausedFixturePicture() {
        // Inspect the colored silent testsrc video, away from toolbar/transport
        // controls. A retained still or a native paused frame must remain visible.
        repeat(10) {
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            val visible = if (bitmap == null) false else try {
                var colored = 0
                for (y in bitmap.height / 3 until bitmap.height / 2 step 16)
                    for (x in bitmap.width / 4 until bitmap.width / 2 step 16) {
                        val pixel = bitmap.getPixel(x, y)
                        val channels = listOf(android.graphics.Color.red(pixel), android.graphics.Color.green(pixel), android.graphics.Color.blue(pixel))
                        if (channels.max() > 72 && channels.max() - channels.min() > 48) colored++
                    }
                colored > 20
            } finally { bitmap.recycle() }
            if (visible) return
            Thread.sleep(500L)
        }
        fail("Paused VLC replacement must show its retained or decoded fixture picture instead of a black screen")
    }

    private inner class LocalHls : AutoCloseable {
        private val listener = ServerSocket(0)
        private val workers = Executors.newFixedThreadPool(6)
        private val clients = Collections.synchronizedList(mutableListOf<Socket>())
        private val files = mutableMapOf<String, ByteArray>()
        val paths = Collections.synchronizedList(mutableListOf<String>())
        val rejected = AtomicInteger()
        val headers = mapOf("User-Agent" to "NikTV-Alternate-Device-Fixture", "Referer" to "https://fixture.invalid/")
        val base = "http://127.0.0.1:${listener.localPort}"
        init {
            ZipInputStream(instrumentation.context.assets.open("playback-fixtures.zip")).use { zip ->
                while (true) { val item = zip.nextEntry ?: break; files[item.name] = zip.readBytes() }
            }
            Thread({
                while (!listener.isClosed) try {
                    val client = listener.accept()
                    clients.add(client)
                    workers.submit { serve(client) }
                } catch (_: Exception) { }
            }, "alternate-fixture-http").apply { isDaemon = true; start() }
        }
        private fun serve(client: Socket) {
            try {
                client.soTimeout = 5_000
                val input = client.getInputStream().bufferedReader()
                val first = input.readLine() ?: return
                val path = first.split(' ').getOrNull(1)?.substringBefore('?')?.removePrefix("/") ?: return
                paths.add(path)
                val received = mutableMapOf<String, String>()
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isBlank()) break
                    received[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
                }
                fun reply(status: String, body: ByteArray, mime: String = "application/octet-stream", extra: String = "") {
                    val output = client.getOutputStream()
                    output.write("HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\nContent-Type: $mime\r\nConnection: close\r\n$extra\r\n".toByteArray())
                    if (!first.startsWith("HEAD")) output.write(body)
                    output.flush()
                }
                if (headers.any { (name, value) -> received[name.lowercase()] != value }) {
                    rejected.incrementAndGet(); reply("403 Forbidden", byteArrayOf()); return
                }
                val name = path.substringAfterLast('/')
                val asset = if (name == "a.m3u8" || name == "b.m3u8") "full.m3u8" else name
                val body = files[asset] ?: run {
                    rejected.incrementAndGet(); reply("404 Not Found", byteArrayOf()); return
                }
                val mime = if (asset.endsWith("m3u8")) "application/vnd.apple.mpegurl" else "video/mp2t"
                val offset = received["range"]?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull()
                if (offset != null && offset in body.indices)
                    reply("206 Partial Content", body.copyOfRange(offset, body.size), mime,
                        "Content-Range: bytes $offset-${body.lastIndex}/${body.size}\r\n")
                else reply("200 OK", body, mime)
            } catch (_: Exception) { }
            finally { clients.remove(client); runCatching { client.close() } }
        }
        fun sources(target: AlternateSourceTarget) = listOf("a", "b").map { id ->
            AlternateStream(id, "Fixture ${id.uppercase()}", "$base/${target.season ?: 0}-${target.episode ?: 0}/$id.m3u8",
                headers, "HLS", if (id == "a") 720 else 360)
        }
        override fun close() {
            listener.close()
            synchronized(clients) { clients.toList().forEach { runCatching { it.close() } } }
            workers.shutdownNow()
        }
    }

    private inner class Harness(val engine: PlaybackEngine, val server: LocalHls,
        private val fixtureItem: MediaItem = MediaItem("alternate-device-movie", "Generated alternate fixture", null, "not-a-provider-url"),
        private val sourceLookup: (suspend (AlternateSourceTarget) -> List<AlternateStream>)? = null) : AutoCloseable {
        val firstFrames = AtomicInteger()
        val progress = AtomicLong(-1L)
        val errors = AtomicInteger()
        val lookups = Collections.synchronizedList(mutableListOf<AlternateSourceTarget>())
        val engineSelections = Collections.synchronizedList(mutableListOf<PlaybackEngine>())
        private val livePosition = AtomicReference<(() -> Long)?>(null)
        val activity: PlaybackFixtureHostActivity
        val vm: NikTvViewModel
        init {
            check(context.packageName.endsWith(".regression")) { "Use -PregressionBuild=true; never run against personal app data" }
            instrumentation.setInTouchMode(false)
            activity = instrumentation.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackFixtureHostActivity
            var created: NikTvViewModel? = null
            main {
                created = ViewModelProvider(activity, object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = NikTvViewModel(context.applicationContext as Application) as T
                })[NikTvViewModel::class.java]
                val model = requireNotNull(created)
                // The isolated host deliberately has no profile startup, notifications,
                // recommendations or persistence collectors participating in this test.
                model.viewModelScope.coroutineContext.cancelChildren()
                @Suppress("UNCHECKED_CAST")
                val state = NikTvViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }
                    .get(model) as MutableStateFlow<NikTvState>
                state.value = NikTvState(savedProfile = PortalProfile("Local fixture", "https://provider.invalid", "00:00:00:00:00:00"),
                    session = null, restoring = false)
                model.alternateSourceLookup = { target -> lookups.add(target); sourceLookup?.invoke(target) ?: server.sources(target) }
                activity.setContent {
                    val current by model.state.collectAsState()
                    MaterialTheme {
                        val media = current.nowPlaying
                        if (media == null) Text("Isolated alternate playback fixture")
                        else PlayerScreen(media = media, onBack = model::closePlayer,
                            onRetry = { model.retryPlayback(it, media) },
                            onRetryAlternateDecoder = { errors.incrementAndGet() },
                            onPlaybackAuthorizationFailure = { errors.incrementAndGet() },
                            onPlayPrevious = model::playPreviousEpisode, onPlayNext = model::playNextEpisode,
                            // Observe in memory. Do not write even synthetic history to storage.
                            onProgress = { _, position, _ -> progress.set(position) },
                            onPlaybackIntentChanged = { model.setPlaybackIntent(media.playbackAttemptId, it) },
                            onPlaybackEngineChanged = { engineSelections.add(it) },
                            onVideoFrameRendered = { firstFrames.incrementAndGet() },
                            onChooseAlternateSource = { position, reader ->
                                livePosition.set(reader); model.openPlayingAlternateSources(position, media, reader)
                            }, alternateSourceChooserOpen = current.alternateSources != null,
                            playbackEngine = engine, controlsTimeoutSeconds = PLAYER_CONTROLS_TIMEOUT_INFINITE)
                        current.alternateSources?.let { picker ->
                            AlternateSourceDialog(picker, model::closeAlternateSources, model::findAlternateSources, model::chooseAlternateStream, model::preferAlternateSeriesServer)
                        }
                    }
                }
            }
            vm = requireNotNull(created)
        }
        fun start(series: Boolean = false, season: Int = 1, episode: Int = 2,
            provider: com.nikhil.niktv.data.AlternateSourceProvider? = null) {
            main {
                val show = if (sourceLookup == null) fixtureItem.copy(id = "alternate-device-series", title = "Generated alternate series") else fixtureItem
                val item = if (series) show.copy(id = "alternate-device-episode-$episode", title = "Episode $episode", seasonNumber = season, episodeNumber = episode) else fixtureItem
                val request = AlternateSourceRequest(item, if (series) CatalogType.SERIES else CatalogType.MOVIES,
                    show.takeIf { series }, season.takeIf { series }, episode.takeIf { series })
                if (provider == null) vm.openAlternateSources(request) else vm.openAlternateSources(request, provider)
            }
            await("Alternate lookup must return without a portal session", if (provider == com.nikhil.niktv.data.AlternateSourceProvider.FLIXQUEST) 90_000L else 25_000L) {
                vm.state.value.alternateSources?.streams?.isNotEmpty() == true || vm.state.value.alternateSources?.error != null
            }
            val choices = requireNotNull(vm.state.value.alternateSources)
            assertTrue("Lookup failed: ${choices.error}", choices.streams.isNotEmpty())
            main { vm.chooseAlternateStream(choices.streams.first().id) }
            await("$engine alternate HLS must render") { firstFrames.get() > 0 }
            await("$engine alternate HLS must advance") { progress.get() > 1_000L }
            assertNull(vm.state.value.session)
            assertNotNull(vm.state.value.nowPlaying?.alternateSource)
        }
        fun position(): Long {
            var value = -1L
            main { value = requireNotNull(livePosition.get()) { "Open source chooser before reading position" }.invoke() }
            return value
        }
        fun sources() {
            await("Player controls must settle before opening source choices") {
                label("Source and quality") != null || label("More controls") != null || label("Hide extra controls") != null
            }
            if (label("Source and quality") == null) {
                if (label("More controls") != null) click("More controls")
                await("Expanded controls are ready") { label("Hide extra controls") != null }
                var toggle = label("Hide extra controls")
                while (toggle != null && !toggle.isFocusable) toggle = toggle.parent
                assertTrue("Expanded controls accept D-pad focus", toggle?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
                repeat(12) {
                    if (label("Source and quality") == null) instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                    Thread.sleep(100)
                }
            }
            click("Source and quality")
            await("Source and quality chooser must open") { vm.state.value.alternateSources != null && label("Playback sources") != null }
        }
        fun verifyIsolation() {
            assertNull("Alternate playback must not require a provider session", vm.state.value.session)
            assertTrue("Original catalog remains untouched", vm.state.value.items.isEmpty())
            assertTrue("No IPTV URL mappings are written", vm.state.value.playbackUrls.isEmpty())
            assertEquals("Required headers must reach playlists and segments", 0, server.rejected.get())
            assertEquals("No decoder/auth recovery was needed", 0, errors.get())
        }
        override fun close() {
            main { vm.closeAlternateSources(); vm.closePlayer(); activity.finish() }
            livePosition.set(null)
            instrumentation.waitForIdleSync()
            Thread.sleep(350L)
        }
    }

    @Test fun media3AlternatePlaybackAndQualityReplacement() = qualityReplacement(PlaybackEngine.MEDIA3)
    @Test fun flowAlternatePlaybackAndQualityReplacement() = qualityReplacement(PlaybackEngine.FLOW)
    @Test fun vlcAlternatePlaybackAndQualityReplacement() = qualityReplacement(PlaybackEngine.VLC)
    @Test fun mpvAlternatePlaybackAndQualityReplacement() {
        org.junit.Assume.assumeTrue(mpvSupportedSdk(android.os.Build.VERSION.SDK_INT))
        qualityReplacement(PlaybackEngine.MPV)
    }

    /** Explicitly opt in: these checks make public media requests, never private IPTV requests. */
    @Test fun movyMoviePlaysInExo() = movyPlayback(PlaybackEngine.MEDIA3)
    @Test fun flixQuestMoviePlaysInExo() = flixQuestPlayback(false)
    @Test fun flixQuestEpisodePlaysInExo() = flixQuestPlayback(true)

    private fun flixQuestPlayback(episode: Boolean) = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        LocalHls().use { server ->
            val item = if (episode) MediaItem("tmdb-series:1396", "Breaking Bad", null, null, externalTmdbId = 1396)
                else MediaItem("tmdb-movie:603", "The Matrix", null, null, externalTmdbId = 603)
            Harness(PlaybackEngine.MEDIA3, server, item, resolver::resolve).use { harness ->
                harness.vm.alternateFlixQuestProvidersLookup = resolver::flixQuestProviders
                harness.start(series = episode, season = 1, episode = 1,
                    provider = com.nikhil.niktv.data.AlternateSourceProvider.FLIXQUEST)
                assertTrue(harness.lookups.all { it.provider == com.nikhil.niktv.data.AlternateSourceProvider.FLIXQUEST })
                assertEquals(if (episode) 1396 else 603, harness.lookups.first().tmdbId)
                if (episode) { assertEquals(1, harness.lookups.first().season); assertEquals(1, harness.lookups.first().episode) }
                assertTrue(harness.vm.state.value.nowPlaying!!.alternateSource!!.streams.all { it.id.startsWith("flixquest:") })
                harness.sources()
                val before = harness.position()
                Thread.sleep(3_000L)
                assertTrue("FlixQuest playback must keep advancing", harness.position() > before + 1_000L)
                NavigationAuditEvidence.capture(if (episode) "flixquest-episode-playing" else "flixquest-movie-playing")
                val picker = requireNotNull(harness.vm.state.value.alternateSources)
                assertEquals(com.nikhil.niktv.data.AlternateSourceProvider.FLIXQUEST, picker.target.provider)
                assertTrue("Enabled servers remain available in the source picker", picker.flixQuestProviders.any { it.id == "movy" })
                harness.verifyIsolation()
            }
        }
    }
    @Test fun bladeRunnerServerCoverageAndPlayback() = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        // Public TMDB identity is fixed so this isolated fixture needs no account credentials.
        val identity = 171802
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        LocalHls().use { server ->
            val item = MediaItem("tmdb-series:$identity", "Blade Runner 2099", null, null, externalTmdbId = identity)
            Harness(PlaybackEngine.MEDIA3, server, item, resolver::resolve).use { harness ->
                harness.vm.alternateFlixQuestProvidersLookup = resolver::flixQuestProviders
                main { harness.vm.openAlternateSources(AlternateSourceRequest(item, CatalogType.SERIES, item))
                    harness.vm.findAlternateSources(AlternateSourceTarget(item.title, true, identity, season = 1, episode = 1,
                        provider = com.nikhil.niktv.data.AlternateSourceProvider.FLIXQUEST)) }
                await("Blade Runner all-server scan", 500_000L) { harness.vm.state.value.alternateSources?.loading == false }
                val picker = requireNotNull(harness.vm.state.value.alternateSources)
                val report = "Blade Runner 2099 TMDB $identity S1E1\n" + picker.serverChecks.joinToString("\n") { "${it.id} (${it.name}): ${it.state}" }
                java.io.File(context.getExternalFilesDir(null), "blade-runner-servers.txt").writeText(report)
                instrumentation.sendStatus(0, android.os.Bundle().apply { putString("server_coverage", report) })
                assertEquals(picker.flixQuestProviders.size, picker.serverChecks.size)
                assertTrue(picker.serverChecks.none { it.state == ServerCheck.CHECKING || it.state == ServerCheck.WAITING })
                NavigationAuditEvidence.capture("blade-runner-server-results")
                assertTrue("No Blade Runner episode links returned: ${picker.error}", picker.streams.isNotEmpty())
                main { harness.vm.chooseAlternateStream(picker.streams.first().id) }
                await("Blade Runner first video frame", 60_000L) { harness.firstFrames.get() > 0 }
                await("Blade Runner video advances", 30_000L) { harness.progress.get() > 1_000 }
                NavigationAuditEvidence.capture("blade-runner-playing")
            }
        }
    }
    @Test fun allNativeSourcesPlayInVlc() = verifyNativeSources(PlaybackEngine.VLC)
    @Test fun allNativeSourcesPlayInMpv() {
        org.junit.Assume.assumeTrue(mpvSupportedSdk(android.os.Build.VERSION.SDK_INT))
        verifyNativeSources(PlaybackEngine.MPV)
    }
    @Test fun allNativeSourcesPlayInFlow() = verifyNativeSources(PlaybackEngine.FLOW)
    private fun verifyNativeSources(engine: PlaybackEngine) {
        val failures = mutableListOf<String>()
        for (provider in listOf(com.nikhil.niktv.data.AlternateSourceProvider.MOVY,
            com.nikhil.niktv.data.AlternateSourceProvider.STREAMING_UNITY,
            com.nikhil.niktv.data.AlternateSourceProvider.ATLANTIC_ATHENA,
            com.nikhil.niktv.data.AlternateSourceProvider.RIVE_PRIMEVIDS,
            com.nikhil.niktv.data.AlternateSourceProvider.RIVE_CITADEL)) {
            instrumentation.sendStatus(0, android.os.Bundle().apply { putString("native_source_check", "$provider on $engine") })
            try { movyPlayback(engine, provider) }
            catch (failure: AssertionError) { failures += "$provider: ${failure.message}" }
        }
        assertTrue("$engine failures: ${failures.joinToString()}", failures.isEmpty())
    }
    @Test fun onlyflixMoviePlaysInExo() = movyPlayback(PlaybackEngine.MEDIA3, com.nikhil.niktv.data.AlternateSourceProvider.ONLYFLIX)
    @Test fun sevenMoviesMoviePlaysInExo() = movyPlayback(PlaybackEngine.MEDIA3, com.nikhil.niktv.data.AlternateSourceProvider.SEVEN_MOVIES)
    @Test fun sevenMoviesMoviePlaysInVlc() = movyPlayback(PlaybackEngine.VLC, com.nikhil.niktv.data.AlternateSourceProvider.SEVEN_MOVIES)
    @Test fun sevenMoviesMoviePlaysInFlow() = movyPlayback(PlaybackEngine.FLOW, com.nikhil.niktv.data.AlternateSourceProvider.SEVEN_MOVIES)
    @Test fun sevenMoviesMoviePlaysInMpv() = movyPlayback(PlaybackEngine.MPV, com.nikhil.niktv.data.AlternateSourceProvider.SEVEN_MOVIES)
    @Test fun sevenMoviesEpisodePlaysInExo() = sevenMoviesEpisode(PlaybackEngine.MEDIA3)
    @Test fun sevenMoviesEpisodePlaysInVlc() = sevenMoviesEpisode(PlaybackEngine.VLC)
    @Test fun sevenMoviesEpisodePlaysInFlow() = sevenMoviesEpisode(PlaybackEngine.FLOW)
    @Test fun sevenMoviesEpisodePlaysInMpv() = sevenMoviesEpisode(PlaybackEngine.MPV)

    @Test fun abibliMoviePlaysInExo() = abibliPlayback(PlaybackEngine.MEDIA3)
    @Test fun abibliMoviePlaysInVlc() = abibliPlayback(PlaybackEngine.VLC)
    @Test fun abibliMoviePlaysInFlow() = abibliPlayback(PlaybackEngine.FLOW)
    @Test fun abibliMoviePlaysInMpv() = abibliPlayback(PlaybackEngine.MPV)
    @Test fun abibliEpisodePlaysInExo() = abibliPlayback(PlaybackEngine.MEDIA3, true)
    @Test fun abibliEpisodePlaysInVlc() = abibliPlayback(PlaybackEngine.VLC, true)
    @Test fun abibliEpisodePlaysInFlow() = abibliPlayback(PlaybackEngine.FLOW, true)
    @Test fun abibliEpisodePlaysInMpv() = abibliPlayback(PlaybackEngine.MPV, true)

    private fun abibliPlayback(engine: PlaybackEngine, episode: Boolean = false) = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        if (engine == PlaybackEngine.MPV) org.junit.Assume.assumeTrue(mpvSupportedSdk(android.os.Build.VERSION.SDK_INT))
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        LocalHls().use { server ->
            val item = if (episode) MediaItem("tmdb-series:1396", "Breaking Bad", null, null, externalTmdbId = 1396)
                else MediaItem("tmdb-movie:1726", "Iron Man", null, null, externalTmdbId = 1726)
            Harness(engine, server, item, { target ->
                resolver.resolve(target.copy(provider = com.nikhil.niktv.data.AlternateSourceProvider.ABIBLI))
            }).use { harness ->
                harness.start(series = episode, season = 1, episode = 1)
                harness.sources()
                val before = harness.position()
                Thread.sleep(3_000L)
                assertTrue("$engine Abibli must continue advancing", harness.position() > before + 1_000L)
                assertTrue("Abibli plays through its session-owned native route", harness.vm.state.value.nowPlaying!!.url.startsWith("http://127.0.0.1:"))
                assertEquals(if (episode) 1396 else 1726, harness.lookups.first().tmdbId)
                if (episode) { assertEquals(1, harness.lookups.first().season); assertEquals(1, harness.lookups.first().episode) }
                click("Close")
                click("Forward 10 seconds")
                await("$engine Abibli must seek and resume advancing") { harness.position() > before + 7_000L }
                harness.verifyIsolation()
            }
        }
    }

    private fun sevenMoviesEpisode(engine: PlaybackEngine) = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        LocalHls().use { server ->
            val series = MediaItem("tmdb-series:1668", "Friends", null, null, externalTmdbId = 1668)
            Harness(engine, server, series, { target ->
                resolver.resolve(target.copy(provider = com.nikhil.niktv.data.AlternateSourceProvider.SEVEN_MOVIES))
            }).use { harness ->
                harness.start(series = true, season = 1, episode = 1)
                harness.sources()
                val before = harness.position()
                Thread.sleep(3_000L)
                assertTrue("$engine 7Movies episode must advance", harness.position() > before + 1_000L)
                assertEquals(1668, harness.lookups.first().tmdbId)
                assertEquals(1, harness.lookups.first().season)
                assertEquals(1, harness.lookups.first().episode)
                harness.verifyIsolation()
            }
        }
    }
    @Test fun onlyflixMoviePlaysInVlc() = movyPlayback(PlaybackEngine.VLC, com.nikhil.niktv.data.AlternateSourceProvider.ONLYFLIX)
    @Test fun onlyflixMoviePlaysInFlow() = movyPlayback(PlaybackEngine.FLOW, com.nikhil.niktv.data.AlternateSourceProvider.ONLYFLIX)
    @Test fun onlyflixMoviePlaysInMpv() {
        org.junit.Assume.assumeTrue(mpvSupportedSdk(android.os.Build.VERSION.SDK_INT))
        movyPlayback(PlaybackEngine.MPV, com.nikhil.niktv.data.AlternateSourceProvider.ONLYFLIX)
    }
    @Test fun unityMoviePlaysInExo() = movyPlayback(PlaybackEngine.MEDIA3, com.nikhil.niktv.data.AlternateSourceProvider.STREAMING_UNITY)
    @Test fun athenaMoviePlaysInExo() = movyPlayback(PlaybackEngine.MEDIA3, com.nikhil.niktv.data.AlternateSourceProvider.ATLANTIC_ATHENA)
    @Test fun rivePrimevidsMoviePlaysInExo() = movyPlayback(PlaybackEngine.MEDIA3, com.nikhil.niktv.data.AlternateSourceProvider.RIVE_PRIMEVIDS)
    @Test fun riveCitadelMoviePlaysInExo() = movyPlayback(PlaybackEngine.MEDIA3, com.nikhil.niktv.data.AlternateSourceProvider.RIVE_CITADEL)
    @Test fun movyMoviePlaysInVlc() = movyPlayback(PlaybackEngine.VLC)
    @Test fun movyMoviePlaysInFlow() = movyPlayback(PlaybackEngine.FLOW)
    @Test fun movyMoviePlaysInMpv() {
        org.junit.Assume.assumeTrue(mpvSupportedSdk(android.os.Build.VERSION.SDK_INT))
        movyPlayback(PlaybackEngine.MPV)
    }

    private fun movyPlayback(engine: PlaybackEngine, provider: com.nikhil.niktv.data.AlternateSourceProvider = com.nikhil.niktv.data.AlternateSourceProvider.MOVY) = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        LocalHls().use { server ->
            val item = MediaItem("tmdb-movie:603", "The Matrix", null, null, externalTmdbId = 603)
            Harness(engine, server, item, { target ->
                resolver.resolve(target.copy(provider = provider))
                    .filter { it.route == com.nikhil.niktv.data.AlternatePlaybackRoute.NATIVE }
            }).use { harness ->
                harness.start()
                harness.sources()
                val before = harness.position()
                Thread.sleep(3_000L)
                assertTrue("$engine Movy playback must continue advancing", harness.position() > before + 1_000L)
                assertTrue(harness.vm.state.value.nowPlaying!!.alternateSource!!.streams.all {
                    it.route == com.nikhil.niktv.data.AlternatePlaybackRoute.NATIVE
                })
                harness.verifyIsolation()
            }
        }
    }

    @Test fun publicMoviePlaysInAllAvailableNikTvEngines() = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        val engines = listOf(PlaybackEngine.MEDIA3, PlaybackEngine.VLC, PlaybackEngine.FLOW) +
            if (mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) listOf(PlaybackEngine.MPV) else emptyList()
        for (engine in engines) LocalHls().use { server ->
            val item = MediaItem("tmdb-movie:603", "The Matrix", null, null)
            Harness(engine, server, item, resolver::resolve).use { harness ->
                harness.start()
                val before = harness.progress.get()
                Thread.sleep(2_000L)
                harness.sources()
                val position = harness.position()
                assertTrue("$engine public movie must continue playing", position > before)
                click("Close")
                assertEquals(603, harness.lookups.first().tmdbId)
                harness.verifyIsolation()
                android.util.Log.i("NikTvAlternateFixture", "publicMovie=603 engine=$engine firstFrames=${harness.firstFrames.get()} positionMs=$position")
            }
        }
    }

    @Test fun onlyflixSeriesEpisodePlaysInNikTv() = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        LocalHls().use { server ->
            val series = MediaItem("tmdb-series:1396", "Breaking Bad", null, null, externalTmdbId = 1396)
            Harness(PlaybackEngine.MEDIA3, server, series, { target ->
                resolver.resolve(target.copy(provider = com.nikhil.niktv.data.AlternateSourceProvider.ONLYFLIX))
            }).use { harness ->
                harness.start(series = true, season = 5, episode = 16)
                harness.sources()
                val before = harness.position()
                Thread.sleep(3_000L)
                assertTrue("OnlyFlix episode must keep advancing", harness.position() > before + 1_000L)
                assertEquals(1396, harness.lookups.first().tmdbId)
                assertEquals(5, harness.lookups.first().season)
                assertEquals(16, harness.lookups.first().episode)
                harness.verifyIsolation()
            }
        }
    }

    @Test fun publicSeriesEpisodePlaysInNikTv() = silently {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("publicAlternateNetwork") == "true")
        val resolver = com.nikhil.niktv.data.AlternateSourceResolver()
        LocalHls().use { server ->
            val series = MediaItem("tmdb-series:1668", "Friends", null, null)
            Harness(PlaybackEngine.MEDIA3, server, series, resolver::resolve).use { harness ->
                harness.start(series = true, season = 3, episode = 25)
                assertEquals(1668, harness.lookups.first().tmdbId)
                assertEquals(3, harness.lookups.first().season)
                assertEquals(25, harness.lookups.first().episode)
                harness.verifyIsolation()
                android.util.Log.i("NikTvAlternateFixture", "publicSeries=1668 season=3 episode=25 firstFrames=${harness.firstFrames.get()} positionMs=${harness.progress.get()}")
            }
        }
    }

    private fun qualityReplacement(engine: PlaybackEngine) = silently {
        LocalHls().use { server -> Harness(engine, server).use { harness ->
            harness.start()
            val initial = requireNotNull(harness.vm.state.value.nowPlaying)
            harness.sources()
            val openedAt = harness.position()
            Thread.sleep(1_400L)
            val selectedAt = harness.position()
            assertTrue("$engine current stream must keep playing while chooser is open", selectedAt > openedAt + 500L)
            val framesBeforeSwitch = harness.firstFrames.get()
            harness.progress.set(-1L)
            click("360p")
            await("$engine alternate quality selection must commit") {
                harness.vm.state.value.nowPlaying?.alternateSource?.selectedId == "b" && harness.vm.state.value.alternateSources == null
            }
            val replacement = requireNotNull(harness.vm.state.value.nowPlaying)
            assertEquals(initial.progressKey, replacement.progressKey)
            assertNotEquals(initial.playbackAttemptId, replacement.playbackAttemptId)
            assertTrue("Quality change must sample the live position, rather than rewind to dialog open",
                replacement.resumePositionMillis >= selectedAt - 250L && replacement.resumePositionMillis <= selectedAt + 3_000L)
            assertTrue(replacement.playWhenReady)
            await("$engine replaced source must render and keep progressing") {
                harness.firstFrames.get() > framesBeforeSwitch && harness.progress.get() > replacement.resumePositionMillis + 500L
            }

            click("Pause")
            await("Pause intent must reach the committed alternate session") { harness.vm.state.value.nowPlaying?.playWhenReady == false }
            harness.sources()
            val pausedAt = harness.position()
            Thread.sleep(700L)
            assertTrue("$engine must remain paused while choosing another quality", kotlin.math.abs(harness.position() - pausedAt) < 300L)
            val pausedFrames = harness.firstFrames.get()
            click("720p")
            await("Paused quality selection must commit") { harness.vm.state.value.nowPlaying?.alternateSource?.selectedId == "a" }
            val pausedReplacement = requireNotNull(harness.vm.state.value.nowPlaying)
            assertFalse("Quality change must preserve pause intent", pausedReplacement.playWhenReady)
            assertTrue(kotlin.math.abs(pausedReplacement.resumePositionMillis - pausedAt) < 750L)
            Thread.sleep(750L)
            assertFalse(harness.vm.state.value.nowPlaying!!.playWhenReady)
            var expectedResume = pausedAt
            if (engine == PlaybackEngine.VLC) {
                awaitPausedFixturePicture()
                assertFalse("Showing the paused picture must not resume playback", harness.vm.state.value.nowPlaying!!.playWhenReady)
            }
            click("Play")
            if (engine == PlaybackEngine.VLC) {
                // VLC learns the replacement's duration only once its paused
                // demuxer starts. Seek during restoration, once the control is
                // available, rather than asking for an unavailable paused action.
                await("VLC seek control must appear during restoration") { label("Forward 10 seconds") != null }
                assertNotNull("Exercise manual seek while startup positioning is pending", label("Restoring playback position…"))
                click("Forward 10 seconds")
                expectedResume = pausedAt + 9_000L
            }
            await("$engine explicit play must resume the replacement") {
                harness.firstFrames.get() > pausedFrames && harness.progress.get() > expectedResume + 500L
            }

            harness.sources()
            val attempt = harness.vm.state.value.nowPlaying!!.playbackAttemptId
            val beforeCancel = harness.position()
            click("Close")
            await("Cancel must close source chooser") { harness.vm.state.value.alternateSources == null }
            Thread.sleep(850L)
            assertEquals("Cancel must not recreate playback", attempt, harness.vm.state.value.nowPlaying!!.playbackAttemptId)
            assertTrue("Cancel must leave playback progressing", harness.position() > beforeCancel + 300L)
            // D-pad OK should reopen the originating source control after dismissal.
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Source chooser must restore its D-pad origin") { harness.vm.state.value.alternateSources != null }
            click("Close")
            assertEquals("Cached source choices do not repeat lookup", 1, harness.lookups.size)
            harness.verifyIsolation()
            android.util.Log.i("NikTvAlternateFixture", "engine=$engine frames=${harness.firstFrames.get()} latestPositionMs=${harness.progress.get()} requests=${server.paths.size} lookups=${harness.lookups.size}")
        } }
    }

    @Test fun alternateSeriesNavigationResolvesOnlyTheRequestedEpisode() = silently {
        LocalHls().use { server -> Harness(PlaybackEngine.MEDIA3, server).use { harness ->
            harness.start(series = true)
            val original = requireNotNull(harness.vm.state.value.nowPlaying)
            click("Next")
            await("Alternate Next must resolve episode 3") { harness.vm.state.value.nowPlaying?.media?.episodeNumber == 3 }
            assertEquals(0L, harness.vm.state.value.nowPlaying!!.resumePositionMillis)
            click("Previous")
            await("Alternate Previous must resolve episode 2") { harness.vm.state.value.nowPlaying?.media?.episodeNumber == 2 }
            assertEquals(original.progressKey, harness.vm.state.value.nowPlaying!!.progressKey)
            assertEquals(listOf(2, 3, 2), harness.lookups.map { it.episode })
            assertTrue(harness.lookups.all { it.season == 1 && it.series })
            harness.verifyIsolation()
        } }
    }

    @Test fun alternateSessionSwitchesEnginesThroughTheRealPlayerOverlayWithoutRepeatingLookup() = silently {
        LocalHls().use { server -> Harness(PlaybackEngine.MEDIA3, server).use { harness ->
            harness.start()
            val original = requireNotNull(harness.vm.state.value.nowPlaying)
            val targets = buildList {
                add(PlaybackEngine.VLC)
                if (mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) add(PlaybackEngine.MPV)
                add(PlaybackEngine.FLOW)
                add(PlaybackEngine.MEDIA3)
            }
            var current = PlaybackEngine.MEDIA3
            for (target in targets) {
                // Obtain the live supplier from the current decoder through its
                // actual Source control, then close before opening the engine picker.
                harness.sources()
                val before = harness.position()
                click("Close")
                await("Source picker must close before choosing an engine") { harness.vm.state.value.alternateSources == null }
                val origin = "Player: ${current.playerChoiceLabel()}"
                // State dismissal precedes removal of the separate dialog window.
                // Wait for player semantics before deciding whether its toolbar is collapsed.
                await("Player controls must settle before opening the engine picker") {
                    label(origin) != null || label("More controls") != null || label("Hide extra controls") != null
                }
                if (label(origin) == null && label("More controls") != null) click("More controls")
                click(origin)
                await("In-player engine overlay must open") { label("Choose player") != null }
                NavigationAuditEvidence.capture("player-engine-picker-${current.name.lowercase()}")
                val frames = harness.firstFrames.get()
                click(target.playerChoiceLabel())
                await("Engine selection must reach the existing player callback") { harness.engineSelections.lastOrNull() == target }
                await("$target must render the existing alternate source") { harness.firstFrames.get() > frames }

                harness.sources()
                NavigationAuditEvidence.capture("player-source-picker-${target.name.lowercase()}")
                val after = harness.position()
                // A rendered opening frame can precede asynchronous native resume.
                // Record the trajectory without waiting until a wrong clock catches up.
                val resumeSamples = mutableListOf(after)
                repeat(4) { Thread.sleep(250L); resumeSamples += harness.position() }
                android.util.Log.i("NikTvAlternateFixture", "seekTrace=$current->$target beforeMs=$before positions=$resumeSamples")
                // Allow a small native timestamp rounding tolerance; switching
                // must never restart the VOD at zero or its original resume point.
                assertTrue("$current -> $target rewound from $before to $after", after >= before - 1_000L)
                Thread.sleep(1_000L)
                assertTrue("$target replacement must keep playing", harness.position() > after + 400L)
                click("Close")
                await("Source inspection must close") { harness.vm.state.value.alternateSources == null }

                val active = requireNotNull(harness.vm.state.value.nowPlaying)
                assertEquals("Engine changes retain the committed session", original.playbackAttemptId, active.playbackAttemptId)
                assertEquals(original.progressKey, active.progressKey)
                assertEquals(original.url, active.url)
                assertEquals(original.streamRequestHeaders, active.streamRequestHeaders)
                assertEquals(original.alternateSource, active.alternateSource)
                assertTrue(active.playWhenReady)
                assertEquals("Engine changes reuse the resolved source list", 1, harness.lookups.size)
                harness.verifyIsolation()
                android.util.Log.i("NikTvAlternateFixture", "engineSwitch=$current->$target beforeMs=$before afterMs=$after frames=${harness.firstFrames.get()} lookups=${harness.lookups.size}")
                current = target
            }
            assertEquals(targets, harness.engineSelections.toList())
        } }
    }
}
