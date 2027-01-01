package com.nikhil.niktv.ui

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Only loopback synthetic media; no credentials, provider calls, profile edits or sync. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MultiPlaybackDeviceTest {
    private var diagnosticController: MultiPlaybackController? = null
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext
    private fun main(block: () -> Unit) = ins.runOnMainSync(block)
    private fun await(label: String, timeout: Long = 20_000, check: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < until) { if (check()) return; SystemClock.sleep(40) }
        main {
            diagnosticController?.let { controller ->
                val memory = android.app.ActivityManager.MemoryInfo().also {
                    (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it)
                }
                ins.sendStatus(2, android.os.Bundle().apply { putString("stream", "\nSplit diagnostics: maximum=${controller.maximum} notice=${controller.notice} memoryLow=${memory.lowMemory} availableMb=${memory.availMem / 1048576} tiles=" + controller.tiles.map {
                    "slot=${it.slot},loading=${it.loading},paused=${it.paused},error=${it.error},decoder=${it.decoder},player=${it.player != null}"
                } + "\n") })
            }
        }
        NavigationAuditEvidence.capture("multi-playback-failure-${label.take(50)}")
        assertTrue(label, check())
    }
    private fun host(): PlaybackFixtureHostActivity {
        check(context.packageName.endsWith(".regression"))
        (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        return ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
    }
    private fun channel(id: Int) = MediaItem("multi-$id", "Fixture channel $id", null, null)
    private fun media(url: String, type: CatalogType = CatalogType.LIVE_TV) = PlayingMedia(channel(0), url, type,
        progressKey = "isolated-multi", profileKey = "isolated-multi")
    private fun display(host: PlaybackFixtureHostActivity, c: MultiPlaybackController) {
        host.setContent {
            androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.fillMaxSize()) {
                c.tiles.forEach { tile -> androidx.compose.runtime.key(tile.slot) {
                    androidx.compose.ui.viewinterop.AndroidView(factory = { ctx ->
                        android.view.LayoutInflater.from(ctx).inflate(com.nikhil.niktv.R.layout.multi_playback_video, null) as androidx.media3.ui.PlayerView
                    }, update = { it.player = tile.player }, onRelease = { it.player = null },
                        modifier = androidx.compose.ui.Modifier.weight(1f).fillMaxHeight())
                } }
            }
        }
    }
    private fun ready(controller: MultiPlaybackController, count: Int): Boolean {
        var result = false
        main { result = controller.tiles.count { it.player?.videoDecoderCounters?.renderedOutputBufferCount?.let { frames -> frames > 0 } == true } >= count }
        return result
    }
    @Test fun splitCountdownDoesNotStealFocusOrChangeActiveWindowAfterSeeking() {
        ins.setInTouchMode(false)
        val host = host()
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val next = channel(2).copy(episodeNumber = 2)
            val primary = media("${server.base}/movie.mp4", CatalogType.SERIES).copy(nextEpisode = next, playWhenReady = false,
                companionMedia = listOf(PlayingMedia(channel(1), "${server.base}/movie.mp4", CatalogType.SERIES,
                    nextEpisode = next, playWhenReady = true, progressKey = "other-episode")))
            val calls = AtomicInteger()
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse expected") },
                { error("Retained links must not be resolved") }, resolveMedia = { _, _ -> calls.incrementAndGet(); error("No advance while paused") })
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                MultiPlaybackScreen(primary, MultiPlaybackMode.SPLIT, env, { _, _, _ -> }, controlsTimeoutSeconds = 0) { _, _, _ -> }
            } } }
            await("Split screen entry owns focus") { focused("Single player") }
            fun countdowns(): List<String> {
                if (Build.VERSION.SDK_INT in 29..32) return activeCompose { nodes -> nodes.flatMap {
                    it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text }
                }.filter { it.startsWith("Up next in ") } }
                if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
                fun walk(n: AccessibilityNodeInfo?): List<String> {
                    if (n == null) return emptyList()
                    return listOfNotNull(n.text?.toString()?.takeIf { it.startsWith("Up next in ") }) +
                        (0 until n.childCount).flatMap { walk(n.getChild(it)) }
                }
                return walk(ins.uiAutomation.rootInActiveWindow)
            }
            await("Both prepared panes display their own shared countdown") { countdowns().size == 2 }
            assertTrue("Countdown appearance leaves entry focus alone", focused("Single player"))
            assertTrue(button("Fixture channel 0")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("First pane focused") { focused("Fixture channel 0") }
            moveBetweenPanes(forward = true)
            await("Second pane reached by D-pad") { focused("Fixture channel 1") }
            activate("Pause")
            val before = countdowns()
            activate("Forward 10 seconds")
            await("Committed seek updates one pane countdown") { countdowns() != before && countdowns().size == 2 }
            assertTrue("Seek control keeps focus", focused("Forward 10 seconds"))
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up returns to the selected second window") { focused("Fixture channel 1") }
            SystemClock.sleep(600)
            assertTrue("Countdown polling cannot change selected window focus", focused("Fixture channel 1"))
            moveBetweenPanes(forward = false)
            await("First window remains reachable") { focused("Fixture channel 0") }
            moveBetweenPanes(forward = true)
            await("Second window remains reachable") { focused("Fixture channel 1") }
            assertEquals("Countdown and seeking add no source requests", 0, calls.get())
            screenshot("split-countdown-focused")
        } } finally { main { host.finish() } }
    }

    @Test fun realHardwareStreamsReuseLinksAndReleaseUnderMemoryPressure() {
        val host = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val calls = AtomicInteger()
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse expected") }, { item ->
                calls.incrementAndGet(); PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV)
            })
            main { controller = MultiPlaybackController(context, scope, MultiPlaybackMode.LIVE_GRID, media("${server.base}/live-dvr"), env); display(host, controller!!); controller!!.resume() }
            val c = requireNotNull(controller).also { diagnosticController = it }
            await("Primary decoder renders") { ready(c, 1) }
            var limit = 1
            main { limit = c.maximum }
            assertTrue("Tablet admits at least two hardware streams", limit >= 2)
            for (i in 1 until limit) {
                main { assertNotNull("Admission: " + c.admission(), c.add(channel(i))) }
                await("Every admitted hardware stream renders: ${i+1}") { ready(c, i+1) }
            }
            assertEquals(limit - 1, calls.get())
            main {
                repeat(12) { c.select(it % limit) }
                c.add(channel(1))
                c.togglePause(1); c.togglePause(1)
            }
            assertEquals("Focus, duplicate add and pause never resolve links", limit - 1, calls.get())
            main { c.suspendPlayers(); assertTrue(c.tiles.all { it.player == null }); c.resume() }
            await("Background/foreground restores retained links") { ready(c, limit) }
            assertEquals("Resume does not reauthenticate or resolve retained links", limit - 1, calls.get())
            main {
                c.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
                assertTrue(c.tiles.drop(1).all { it.player == null })
                assertNotNull(c.tiles.first().player)
                assertEquals(1, c.maximum)
                assertNull(c.add(channel(9)))
                c.togglePause(1)
                assertNull("Play cannot bypass a reduced decoder/memory cap", c.tiles[1].player)
                assertTrue(c.tiles[1].paused)
            }
            assertEquals(limit - 1, calls.get())
            android.util.Log.i("NikTvMultiPlaybackTest", "hardwareStreams=$limit resolutions=${calls.get()} memoryRelease=passed")
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun splitSeekBarPreviewsUntilDpadReleaseAndKeepsOtherPanePlaying() {
        ins.setInTouchMode(false)
        val host = host(); val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { item -> PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV) })
            main { controller = MultiPlaybackController(context, scope, MultiPlaybackMode.SPLIT, media("${server.base}/movie.mp4", CatalogType.MOVIES), env); display(host, controller!!); controller!!.resume() }
            val c = requireNotNull(controller).also { diagnosticController = it }
            await("Primary renders") { ready(c, 1) }; main { c.add(channel(1)) }; await("Both render") { ready(c, 2) }
            val player = requireNotNull(c.tiles[0].player); val other = c.tiles[1].player
            main { player.pause(); player.seekTo(2000)
                host.setContent { MaterialTheme(colorScheme = NikColors) {
                    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                    MultiPlaybackSeekBar(c.tiles[0], androidx.compose.ui.focus.FocusRequester.Default, androidx.compose.ui.focus.FocusRequester.Default, focus)
                } }
            }
            await("Seek bar mounted") { find("Seek selected pane") != null }
            var node = find("Seek selected pane")
            while (node != null && !node.isFocusable) node = node.parent
            assertTrue(node!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Seek bar focused") { focused("Seek selected pane") }
            SystemClock.sleep(250)
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            SystemClock.sleep(150)
            main { assertEquals("Preview does not seek before release", 2000L, player.currentPosition) }
            ins.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
            await("Right release seeks forward") { var at = 0L; main { at = player.currentPosition }; at >= 9000 }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left release seeks backward") { var at = 99999L; main { at = player.currentPosition }; at <= 2000 }
            main { assertSame(other, c.tiles[1].player); assertTrue(other!!.isPlaying); c.restart(0); assertFalse(c.tiles[0].paused); assertTrue(player.playWhenReady); assertTrue(player.currentPosition <= 100) }
            screenshot("seek-focused")
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun tenSplitPaneCaptionFilesSelectRenderSeekAndDisableWithoutChangingOtherPane() {
        ins.setInTouchMode(false)
        val host = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val folder = File(context.filesDir, "split-caption-fixtures").apply { mkdirs() }
        java.util.zip.ZipInputStream(ins.context.assets.open("caption-fixtures.zip")).use { zip ->
            while (true) { val entry = zip.nextEntry ?: break
                require('/' !in entry.name && '\\' !in entry.name)
                File(folder, entry.name).outputStream().use { zip.copyTo(it) }
            }
        }
        val cases = org.json.JSONObject(File(folder, "metadata.json").readText()).getJSONArray("cases")
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            for (index in 0 until cases.length()) {
                val case = cases.getJSONObject(index)
                val name = case.getString("name"); val token = case.getString("expectedToken")
                val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No catalogue") }, { item -> PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV) })
                main { controller?.close(); controller = MultiPlaybackController(context, scope, MultiPlaybackMode.SPLIT,
                    media(File(folder, name).toURI().toString(), CatalogType.MOVIES), env); display(host, controller!!); controller!!.resume() }
                val c = requireNotNull(controller).also { diagnosticController = it }
                await("$name primary frame") { ready(c, 1) }
                main { c.add(channel(1)) }
                await("$name two frames") { ready(c, 2) }
                val player = requireNotNull(c.tiles[0].player); val other = c.tiles[1].player
                main { player.pause(); player.seekTo(3000) }
                var label = ""
                await("$name embedded tracks") { main { label = player.currentTracks.groups.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
                    ?.getTrackFormat(0)?.let { it.label ?: it.language ?: "Captions 1" }.orEmpty() }; label.isNotBlank() }
                main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
                    Row(androidx.compose.ui.Modifier.fillMaxSize()) {
                        c.tiles.forEach { tile -> androidx.compose.ui.viewinterop.AndroidView(factory = { ctx ->
                            android.view.LayoutInflater.from(ctx).inflate(com.nikhil.niktv.R.layout.multi_playback_video, null) as androidx.media3.ui.PlayerView
                        }, update = { it.player = tile.player; it.subtitleView?.applySubtitleAppearance(tile.subtitleAppearance) }, onRelease = { it.player = null },
                            modifier = androidx.compose.ui.Modifier.weight(1f).fillMaxHeight()) }
                    }
                    if (open) MultiPlaybackSettings(c.tiles[0]) { open = false }
                } } }
                activate("Captions"); activate(label); key(KeyEvent.KEYCODE_BACK)
                await("Caption origin focus") { focused("Captions") }
                activate("Close pane settings")
                await("Settings closed before caption rendering check") { button("Close pane settings") == null }
                main { player.seekTo(3000) }
                fun cueContains(): Boolean { var text = ""; main { text = player.currentCues.cues.joinToString { it.text.toString() } }; return text.contains(token) }
                await("$name actual caption cue") { cueContains() }
                screenshot("split-caption-$token")
                main { player.seekTo(7500) }
                await("$name caption clears") { !cueContains() }
                main { player.seekTo(3000) }
                await("$name caption returns after backward seek") { cueContains() }
                main {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true).build()
                    assertSame("Caption/seek leaves other decoder attached: max=${c.maximum} error=${c.tiles[1].error} notice=${c.notice}", other, c.tiles[1].player)
                }
                await("$name Off clears captions") { !cueContains() }
            }
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun paneSettingsChangeOnlySelectedPlayerAndRestorePopupFocus() {
        ins.setInTouchMode(false)
        val host = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { item ->
                PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV) })
            main { controller = MultiPlaybackController(context, scope, MultiPlaybackMode.SPLIT, media("${server.base}/movie.mp4", CatalogType.MOVIES), env)
                display(host, controller!!); controller!!.resume() }
            val c = requireNotNull(controller).also { diagnosticController = it }
            await("Primary renders") { ready(c, 1) }
            main { c.add(channel(1)) }
            await("Both panes render") { ready(c, 2) }
            val first = c.tiles[0].player
            main { c.select(1); host.setContent { MaterialTheme(colorScheme = NikColors) { MultiPlaybackSettings(c.tiles[1], onMute = { c.toggleMute(1) }) {} } } }
            await("Pane settings close receives focus") { focused("Close pane settings") }
            activate("Playback speed")
            await("Current speed receives focus") { focused(playbackSpeedLabel(1f)) }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Remote reaches half speed") { focused(playbackSpeedLabel(.5f)) }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            main { assertEquals(.5f, c.tiles[1].player!!.playbackParameters.speed, .0001f); assertEquals(1f, first!!.playbackParameters.speed, .0001f) }
            key(KeyEvent.KEYCODE_BACK)
            await("Speed dismissal returns to speed trigger") { focused("Playback speed") }
            activate("Video fit: Fit")
            main {
                assertEquals(VideoResizeMode.FILL, c.tiles[1].gridSize)
                assertEquals(VideoResizeMode.FIT, c.tiles[0].gridSize)
                assertSame(first, c.tiles[0].player)
            }
            activate("Mute selected pane")
            main { assertEquals(0f, c.tiles[1].player!!.volume, .0001f); c.select(0); c.select(1); assertEquals(0f, c.tiles[1].player!!.volume, .0001f) }
            activate("Unmute selected pane")
            main { assertEquals(1f, c.tiles[1].player!!.volume, .0001f); assertEquals(0f, first!!.volume, .0001f) }
            activate("Captions")
            await("Subtitle window owns focus before Back") { focused("Off") }
            key(KeyEvent.KEYCODE_BACK)
            await("Captions dismissal returns to captions trigger") { focused("Captions") }
            screenshot("pane-settings-focused")
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun savedCombinationReopensBothPanesAndSavesCurrentLayout() {
        ins.setInTouchMode(false)
        val host = host()
        var captured: SavedPlaybackCombination? = null
        val savedSelections = java.util.concurrent.CopyOnWriteArrayList<Int>()
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            var saved = SavedPlaybackCombination("fixture-saved", listOf(
                SavedPlaybackPane(channel(0), CatalogType.MOVIES, positionMillis = 1200),
                SavedPlaybackPane(channel(1), CatalogType.LIVE_TV)), ratio = .6f, selectedIndex = 1)
            val localStore = com.nikhil.niktv.data.ProfileStore(context)
            runBlocking {
                val before = localStore.favorites.first()
                val favorite = FavoriteItem(FavoriteKind.MOVIE, channel(0).copy(id = "multi:fixture-saved"), combination = saved)
                try {
                    localStore.saveFavorites(before + favorite)
                    saved = requireNotNull(localStore.favorites.first().first { it.key == favorite.key }.combination)
                    val field = com.nikhil.niktv.data.ProfileStore::class.java.getDeclaredField("rawPreferences").apply { isAccessible = true }
                    @Suppress("UNCHECKED_CAST")
                    val preferences = field.get(localStore) as androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>
                    val raw = preferences.data.first()
                    val ordinary = raw[androidx.datastore.preferences.core.stringPreferencesKey("favorites")].orEmpty()
                    val combinations = raw[androidx.datastore.preferences.core.stringPreferencesKey("saved_playback_combinations")].orEmpty()
                    assertFalse("Older clients only receive ordinary favorites", ordinary.contains("fixture-saved"))
                    assertTrue("Combination has its own portable preference", combinations.contains("fixture-saved"))
                } finally { localStore.saveFavorites(before) }
            }
            assertEquals("Portable combination retains the selected pane", 1, saved.selectedIndex)
            val primary = media("${server.base}/movie.mp4", CatalogType.MOVIES).copy(resumePositionMillis = 1200,
                savedCombination = saved, companionMedia = listOf(PlayingMedia(channel(1), "${server.base}/movie.mp4", CatalogType.LIVE_TV)))
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") },
                { error("Restored links must not resolve again") }, saveCombination = { value, _ ->
                    captured = value
                    savedSelections += value.selectedIndex
                    ins.sendStatus(2, android.os.Bundle().apply {
                        putString("stream", "\nSaved-combination snapshot selected=${value.selectedIndex} panes=${value.panes.size} ratio=${value.ratio}\n")
                    })
                })
            val playing = androidx.compose.runtime.mutableStateOf(true)
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalMultiPlaybackEnvironment provides env) {
                    if (playing.value) PlayerScreen(primary, { playing.value = false }, {}, {}, {}, {}, {}, { _, _, _ -> }, playbackEngine = PlaybackEngine.MEDIA3,
                        controlsTimeoutSeconds = 0)
                    else androidx.compose.material3.Text("My List")
                }
            } } }
            await("Saved combination opens automatically") { button("Save combination") != null && button("Fixture channel 1") != null }
            await("Saved combination finishes entry before explicit save") { focused("Back to My List") }
            NavigationAuditEvidence.capture("saved-combination-before-explicit-save")
            assertTrue("Opening a bookmark is read-only", savedSelections.isEmpty())
            activate("Save combination")
            await("Save callback receives pane state") { captured != null }
            val snapshot = requireNotNull(captured)
            assertEquals(saved.id, snapshot.id); assertEquals(2, snapshot.panes.size)
            assertEquals("Saved active pane; snapshot history=$savedSelections", 1, snapshot.selectedIndex)
            assertEquals(.6f, snapshot.ratio, .0001f)
            assertEquals(0L, snapshot.panes[1].positionMillis)
            assertTrue(snapshot.panes[0].positionMillis >= 1200)
            key(KeyEvent.KEYCODE_BACK)
            await("Back exits saved multi playback directly to My List") { find("My List") != null }
        } } finally { main { host.finish() } }
    }
    @Test fun mediaListInitiallyFocusesCurrentEpisodeAndReturnsToTrigger() {
        val host = host()
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val queue = (1..30).map(::channel).toMutableList().apply { add(18, channel(0)) }
            val primary = media("${server.base}/movie.mp4", CatalogType.SERIES).copy(episodeQueue = queue)
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { error("No resolution") })
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                MultiPlaybackScreen(primary, MultiPlaybackMode.SPLIT, env, { _, _, _ -> }, controlsTimeoutSeconds = 0) { _, _, _ -> }
            } } }
            await("Split controls are mounted before remote entry") { button("Single player") != null && button("Choose media") != null }
            ins.waitForIdleSync()
            // This scenario may follow a touch fixture. Enter through a real
            // native key instead of assuming a fresh view is already in remote mode.
            if (!focused("Single player")) key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Split entry mounted") { focused("Single player") }
            activate("Choose media")
            await("Current episode focused in long queue") { focused("Fixture channel 0") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Next episode reachable immediately") { focused("Fixture channel 19") }
            key(KeyEvent.KEYCODE_BACK)
            await("List returns to originating control") { focused("Choose media") }
        } } finally { main { host.finish() } }
    }
    @Test fun replacingAndAdvancingRetainsOtherPaneAndRemovalFreesCapacity() {
        val host = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val queue = listOf(channel(10), channel(11), channel(12))
            val primary = media("${server.base}/movie.mp4", CatalogType.SERIES).copy(media = queue[0], episodeQueue = queue, nextEpisode = queue[1])
            val calls = AtomicInteger()
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") },
                { item -> PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV) },
                { old, item -> calls.incrementAndGet(); old.copy(media = item, url = "${server.base}/movie.mp4", nextEpisode = if (item == queue[1]) queue[2] else null, resumePositionMillis = 0) })
            main { controller = MultiPlaybackController(context, scope, MultiPlaybackMode.SPLIT, primary, env); display(host, controller!!); controller!!.resume() }
            val c = requireNotNull(controller).also { diagnosticController = it }
            await("Primary renders") { ready(c, 1) }
            main { c.add(channel(1)) }
            await("Two panes render") { ready(c, 2) }
            val other = c.tiles[1].player
            main { assertNull(c.add(channel(2))); c.replace(0, queue[1]) }
            await("Episode changed") { c.tiles[0].media.media.id == queue[1].id && ready(c, 2) }
            SystemClock.sleep(2100)
            main { assertSame(other, c.tiles[1].player); c.tiles[0].player!!.seekTo(c.tiles[0].player!!.duration - 100) }
            await("Automatic next episode", 15000) { c.tiles[0].media.media.id == queue[2].id && ready(c, 2) }
            main { c.remove(1); assertNotNull(c.add(channel(2))) }
            await("Replacement secondary renders") { ready(c, 2) }
            main { assertEquals(2, c.tiles.size) }
            assertEquals(2, calls.get())
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun liveStallWithOpenSocketRecoversWithoutProviderRefresh() {
        val host = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer(videoOnly = true).use { server ->
            val slow = AtomicInteger()
            server.trickleBody = { slow.getAndIncrement() == 0 }
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") },
                { error("Must reuse the same URL") })
            main {
                controller = MultiPlaybackController(context, scope, MultiPlaybackMode.LIVE_GRID,
                    media("${server.base}/movie.mp4"), env)
                display(host, controller!!)
                controller!!.resume()
            }
            val c = requireNotNull(controller)
            await("Server is trickling bytes") { slow.get() > 0 }
            val original = requireNotNull(c.tiles.first().player)
            await("Stalled live socket reopens on the existing player", 45_000) {
                slow.get() >= 2 && ready(c, 1)
            }
            assertSame(original, c.tiles.first().player)
            assertEquals(1, c.tiles.first().recovery.attempts)
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun liveReconnectReusesLinkThenRenewsOnlyFailedPaneAndStops() {
        val host = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var controller: MultiPlaybackController? = null
        val calls = AtomicInteger()
        try { PlaybackEngineFixtureTest().FixtureServer(videoOnly = true).use { server ->
            val url = "${server.base}/movie.mp4"
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { item ->
                calls.incrementAndGet()
                PlayingMedia(item, url, CatalogType.LIVE_TV)
            })
            val group = media(url).copy(companionMedia = listOf(PlayingMedia(channel(1), url, CatalogType.LIVE_TV)))
            main { controller = MultiPlaybackController(context, scope, MultiPlaybackMode.LIVE_GRID, group, env)
                display(host, controller!!); controller!!.resume() }
            val c = requireNotNull(controller)
            await("Live group starts") { ready(c, 2) }
            val healthy = c.tiles.first().player
            repeat(3) { attempt ->
                val tile = c.tiles.last()
                val previous = requireNotNull(tile.player)
                main {
                    if (attempt == 0) {
                        // Drop a single request on the same live URL, then allow the rejoin.
                        server.missingOnce = "movie.mp4"
                        previous.setMediaItem(requireNotNull(previous.currentMediaItem))
                        previous.prepare()
                    } else previous.seekTo(previous.duration)
                }
                if (attempt < 2) await("Live pane recovers $attempt") {
                    tile.recovery.attempts == attempt + 1 && tile.hasFrame && ready(c, 2)
                } else await("Repeated disconnects stop with a manual retry") {
                    tile.player == null && tile.error != null && !tile.loading
                }
                assertEquals(if (attempt == 0) 0 else 1, calls.get())
                if (attempt == 0) {
                    assertSame(previous, tile.player)
                    assertTrue(server.missing.get() >= 2)
                }
                if (attempt == 1) assertNotSame(previous, tile.player)
                assertSame(healthy, c.tiles.first().player)
            }
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun removingPendingTileCannotStartALateDecoderOrRepeatResolution() {
        val host = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val result = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { item ->
                calls.incrementAndGet(); result.await(); PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV)
            })
            main { controller = MultiPlaybackController(context, scope, MultiPlaybackMode.LIVE_GRID, media("${server.base}/movie.mp4"), env); display(host, controller!!); controller!!.resume() }
            val c = requireNotNull(controller).also { diagnosticController = it }
            await("Primary renders") { ready(c, 1) }
            var slot: Int? = null
            main { slot = c.add(channel(1)) }
            await("One pending resolution") { calls.get() == 1 }
            main { c.retry(requireNotNull(slot)); c.remove(requireNotNull(slot)) }
            result.complete(Unit); SystemClock.sleep(300)
            main { assertEquals(1, c.tiles.size); assertEquals(0, c.tiles.first().slot) }
            assertEquals(1, calls.get())
        } } finally { main { controller?.close(); host.finish() }; scope.cancel() }
    }
    @Test fun foregroundReturnRestoresRetainedPaneWhileCancelledRefreshIsStillUnwinding() {
        val activity = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val unwind = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { item ->
                if (calls.incrementAndGet() > 1) withContext(NonCancellable) { unwind.await() }
                PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV)
            })
            main {
                controller = MultiPlaybackController(context, scope, MultiPlaybackMode.SPLIT, media("${server.base}/movie.mp4"), env)
                display(activity, controller!!); controller!!.resume()
            }
            val c = requireNotNull(controller).also { diagnosticController = it }
            await("Primary renders before lifecycle race") { ready(c, 1) }
            var slot = -1
            main { slot = requireNotNull(c.add(channel(31))) }
            await("Secondary retained link renders") { ready(c, 2) }
            // Respect the normal user retry throttle; this deliberately overlaps lifecycle,
            // not two user refresh requests.
            SystemClock.sleep(2100)
            main { c.retry(slot) }
            await("Refresh is waiting for its response") { calls.get() == 2 }
            main { c.suspendPlayers(); c.resume() }
            await("Foreground restores both retained links before cancelled lookup returns", 6000) { ready(c, 2) }
            val restored = c.tiles.first { it.slot == slot }.player
            unwind.complete(Unit)
            ins.waitForIdleSync()
            main { assertSame("Late cancelled completion cannot release the restored player", restored, c.tiles.first { it.slot == slot }.player) }
            assertEquals("Foreground must reuse links without a third resolution", 2, calls.get())
        } } finally { unwind.complete(Unit); main { controller?.close(); activity.finish() }; scope.cancel() }
    }

    @Test fun closedControllerRejectsLateAddCallbacks() {
        val activity = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var controller: MultiPlaybackController? = null
        try {
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { error("Closed owner cannot resolve") })
            main {
                controller = MultiPlaybackController(context, scope, MultiPlaybackMode.SPLIT, media("file:///unused.mp4"), env)
                controller!!.close()
                assertNull("Dismissed picker callbacks cannot add zombie panes", controller!!.add(channel(32)))
                assertEquals(1, controller!!.tiles.size)
            }
        } finally { main { controller?.close(); activity.finish() }; scope.cancel() }
    }

    @Test fun temporaryMemoryProtectionRecoversOnHealthyForegroundReturn() {
        val activity = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val calls = AtomicInteger()
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { item ->
                calls.incrementAndGet(); PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV)
            })
            main {
                controller = MultiPlaybackController(context, scope, MultiPlaybackMode.SPLIT, media("${server.base}/movie.mp4", CatalogType.MOVIES), env)
                display(activity, controller!!); controller!!.resume()
            }
            val c = requireNotNull(controller).also { diagnosticController = it }
            await("Memory recovery primary renders") { ready(c, 1) }
            main { c.add(channel(61)) }
            await("Two panes render before memory pressure") { ready(c, 2) }
            main {
                c.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
                assertEquals(1, c.maximum)
                assertNull(c.tiles[1].player)
                c.suspendPlayers(); c.resume()
            }
            await("Healthy foreground restores temporary memory capacity and the retained companion", 7000) { ready(c, 2) }
            main { assertEquals(2, c.maximum); assertFalse(c.tiles[1].paused) }
            assertEquals("Memory recovery must reuse the retained link", 1, calls.get())
        } } finally { main { controller?.close(); activity.finish() }; scope.cancel() }
    }

    @Test fun livePrimarySupportsEveryCompanionMediaType() = retainedMediaCombinations(CatalogType.LIVE_TV)
    @Test fun moviePrimarySupportsEveryCompanionMediaType() = retainedMediaCombinations(CatalogType.MOVIES)
    @Test fun seriesPrimarySupportsEveryCompanionMediaType() = retainedMediaCombinations(CatalogType.SERIES)

    private fun retainedMediaCombinations(primaryType: CatalogType) {
        val activity = host()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var controller: MultiPlaybackController? = null
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            for (mode in MultiPlaybackMode.entries) for (companionType in CatalogType.entries) {
                val companion = media("${server.base}/movie.mp4", companionType).copy(media = channel(41), playWhenReady = false)
                val primary = media("${server.base}/movie.mp4", primaryType).copy(playWhenReady = false, companionMedia = listOf(companion))
                val env = MultiPlaybackEnvironment({ error("Retained panes must not browse") }, { _, _ -> error("No browse") },
                    { error("Retained combinations must not resolve links") })
                main {
                    controller = MultiPlaybackController(context, scope, mode, primary, env)
                    display(activity, controller!!); controller!!.resume()
                }
                val c = requireNotNull(controller).also { diagnosticController = it }
                await("$mode $primaryType/$companionType both frames render") { ready(c, 2) }
                main {
                    assertTrue("Preparing paused frames must not start playback", c.tiles.all { it.player?.playWhenReady == false })
                    c.select(1); assertEquals(1, c.selected)
                    c.toggleMute(1); assertEquals(0f, c.tiles[1].player!!.volume)
                    c.select(0); assertEquals(0f, c.tiles[1].player!!.volume)
                    c.suspendPlayers(); c.resume()
                }
                await("$mode $primaryType/$companionType restores primary") { ready(c, 1) }
                main { c.togglePause(1) }
                await("$mode $primaryType/$companionType paused companion can resume") { ready(c, 2) }
                main { c.close() }
            }
        } } finally { main { controller?.close(); activity.finish() }; scope.cancel() }
    }

    private fun find(label: String): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            node ?: return null
            // Pre-33 UiAutomation cannot clear its cache. Dynamic buttons can
            // otherwise keep the "Show all" label after the grid is restored.
            if (Build.VERSION.SDK_INT < 33 && !node.refresh()) return null
            if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
            for (i in 0 until node.childCount) walk(node.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }

    @Test fun exitingMixedViewReportsProgressForEveryOnDemandPane() {
        val activity = host()
        val reported = mutableSetOf<String>()
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val companion = media("${server.base}/movie.mp4", CatalogType.SERIES)
                .copy(media = channel(51), progressKey = "secondary-progress", playWhenReady = false)
            val primary = media("${server.base}/movie.mp4", CatalogType.MOVIES)
                .copy(progressKey = "primary-progress", companionMedia = listOf(companion), playWhenReady = false)
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { error("Retained links only") },
                reportProgress = { playing, _, duration -> if (duration > 0) reported += playing.progressKey })
            main { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                MultiPlaybackScreen(primary, MultiPlaybackMode.SPLIT, env, { _, _, _ -> }, controlsTimeoutSeconds = 0) { _, _, _ -> }
            } } }
            await("Both paused panes are prepared before exit") {
                var prepared = 0
                main {
                    fun inspect(view: android.view.View) {
                        if (view is androidx.media3.ui.PlayerView && view.player?.duration?.let { it > 0 } == true) prepared++
                        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
                    }
                    inspect(activity.window.decorView)
                }
                prepared == 2
            }
            await("Primary seek control is ready") { find("Seek selected pane") != null }
            activate("Single player")
            main { assertEquals(setOf("primary-progress", "secondary-progress"), reported) }
        } } finally { main { activity.finish() } }
    }
    private fun button(label: String): AccessibilityNodeInfo? {
        var node = find(label)
        repeat(10) { if (node?.isClickable == true) return node; node = node?.parent }
        return null
    }
    private fun <T : Any> activeCompose(read: (List<SemanticsNode>) -> T): T {
        var result: T? = null
        main {
            val nodes = mutableListOf<SemanticsNode>()
            fun inspect(view: android.view.View) {
                if (view is ViewRootForTest) nodes += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                if (view is android.view.ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::inspect)
            result = read(nodes)
        }
        return requireNotNull(result)
    }
    private fun paneBounds(id: Int) = android.graphics.Rect().also {
        button("Fixture channel $id")?.getBoundsInScreen(it)
    }
    private fun tapPane(id: Int) {
        val bounds = paneBounds(id)
        assertFalse(bounds.isEmpty)
        val start = SystemClock.uptimeMillis()
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(ins.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
            SystemClock.sleep(60)
        }
    }
    private fun moveBetweenPanes(forward: Boolean) {
        val first = paneBounds(0)
        val second = paneBounds(1)
        assertFalse(first.isEmpty || second.isEmpty)
        val stacked = second.top >= first.bottom
        key(if (stacked) { if (forward) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP }
            else if (forward) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
    }
    private fun focused(label: String): Boolean {
        if (Build.VERSION.SDK_INT in 29..32) {
            // Fire OS can retain the old virtual-node focus flag after a redraw.
            // Read the actual focused Compose owner in the active native window.
            return activeCompose { nodes -> nodes.any { node ->
                            node.config.getOrNull(SemanticsProperties.Focused) == true &&
                                (node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == label } ||
                                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label })
            } }
        }
        var node = find(label)
        repeat(10) { if (node?.isFocused == true) return true; node = node?.parent }
        return false
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); SystemClock.sleep(100) }
    private fun activate(label: String) {
        if (label in setOf("Remove channel", "Forward 10 seconds", "Back 10 seconds", "Pane settings", "Enlarge", "Show all", "Retry", "Save combination") && button(label) == null) {
            // The phone control row scrolls horizontally; reach its offscreen tail
            // with real keys rather than assuming every action is initially visible.
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            repeat(20) { if (button(label) == null) key(KeyEvent.KEYCODE_DPAD_LEFT) }
            repeat(20) { if (button(label) == null) key(KeyEvent.KEYCODE_DPAD_RIGHT) }
        }
        await("Button $label exists") { button(label) != null }
        assertTrue(button(label)!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("Button $label owns input before OK") { focused(label) }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
    }
    private fun fixtureFrameVisible(): Boolean {
        val image = ins.uiAutomation.takeScreenshot() ?: return false
        try {
            val colors = mutableSetOf<String>()
            for (x in 1..9) for (y in 2..7) {
                val color = image.getPixel(image.width * x / 10, image.height * y / 10)
                val r = android.graphics.Color.red(color); val g = android.graphics.Color.green(color); val b = android.graphics.Color.blue(color)
                if (r > 160 && g < 80 && b < 80) colors += "red"
                if (g > 160 && r < 80 && b < 80) colors += "green"
                if (b > 160 && r < 80 && g < 80) colors += "blue"
            }
            return colors.size == 3
        } finally { image.recycle() }
    }
    private fun screenshot(label: String) {
        val image = requireNotNull(ins.uiAutomation.takeScreenshot())
        try {
            val file = File(context.getExternalFilesDir(null), "multi-$label.png")
            file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            // Older scoped-storage images hide the external directory from adb.
            if (Build.VERSION.SDK_INT < 33) file.copyTo(File(context.cacheDir, file.name), overwrite = true)
        }
        finally { image.recycle() }
    }
    @Test fun productionPlayerEntryPickerAndDpadReturnDoNotResolveOnLayoutChanges() {
        val host = host()
        val resolutions = AtomicInteger(); val categories = AtomicInteger(); val pages = AtomicInteger()
        val frames = AtomicInteger()
        ins.setInTouchMode(false)
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val category = Category("fixture-live", "Fixture live channels", CatalogType.LIVE_TV)
            val env = MultiPlaybackEnvironment({ categories.incrementAndGet(); listOf(category) }, { _, page ->
                pages.incrementAndGet(); PortalCatalogPage((1..5).map(::channel), page, false)
            }, { item -> resolutions.incrementAndGet(); PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV) })
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalMultiPlaybackEnvironment provides env) {
                    PlayerScreen(media("${server.base}/movie.mp4", CatalogType.MOVIES), {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true,
                        onVideoFrameRendered = { frames.incrementAndGet() })
                }
            } } }
            await("Single player renders") { frames.get() > 0 }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            activate("More controls")
            screenshot("ribbon-entry")
            activate("Split Screen")
            await("Split Screen receives focus on its exit control") { focused("Single player") }
            assertEquals(0, resolutions.get())
            activate("Add channel")
            await("Picker opens") { button("Fixture live channels") != null }
            activate("Fixture live channels")
            await("Channel list starts at its first channel") { button("Fixture channel 1") != null }
            key(KeyEvent.KEYCODE_BACK)
            await("Picker returns to categories") { button("Fixture live channels") != null }
            key(KeyEvent.KEYCODE_BACK)
            await("Back retains Add channel focus") { focused("Add channel") }
            activate("Add channel"); activate("Fixture live channels")
            activate("Fixture channel 1")
            await("At capacity focus stays in the selected pane") { focused("Fixture channel 0") }
            await("One link resolution") { resolutions.get() == 1 }
            ins.waitForIdleSync()
            screenshot("split-two-streams")
            activate("Swap sides"); activate("Larger movie"); activate("Equal panes"); activate("Swap sides")
            assertEquals(1, resolutions.get())
            assertEquals("Cached category picker does not fetch twice", 1, categories.get())
            assertEquals("Cached channel page does not fetch twice", 1, pages.get())
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters primary tile") { focused("Fixture channel 0") }
            moveBetweenPanes(forward = true)
            await("Directional navigation enters the second tile") { focused("Fixture channel 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down leaves last tile row for Pause") { focused("Pause") }
            screenshot("split-focused-pause")
            assertEquals(1, resolutions.get())
            val originalBounds = android.graphics.Rect().also { button("Fixture channel 1")!!.getBoundsInScreen(it) }
            activate("Shrink selected pane")
            await("Pane sizing changes geometry") {
                val bounds = android.graphics.Rect().also { button("Fixture channel 1")!!.getBoundsInScreen(it) }
                bounds.width() < originalBounds.width() || bounds.height() < originalBounds.height()
            }
            activate("Grow selected pane")
            activate("Swap sides")
            val swappedBounds = android.graphics.Rect().also { button("Fixture channel 1")!!.getBoundsInScreen(it) }
            activate("Grow selected pane")
            await("Grow follows selected pane after swap") {
                val bounds = android.graphics.Rect().also { button("Fixture channel 1")!!.getBoundsInScreen(it) }
                bounds.width() > swappedBounds.width() || bounds.height() > swappedBounds.height()
            }
            activate("Shrink selected pane"); activate("Swap sides")
            activate("Choose media")
            await("Change channel picker") { button("Fixture live channels") != null }
            key(KeyEvent.KEYCODE_BACK)
            await("Change picker returns to its trigger") { focused("Choose media") }
            activate("Remove channel")
            await("Close frees second pane") { button("Remove channel") == null && focused("Pause") }
            assertEquals("Sizing, cancel and removal do not resolve links", 1, resolutions.get())
            key(KeyEvent.KEYCODE_BACK)
            await("Back returns to the normal player") { find("Single player") == null }
        } } finally { main { host.finish() } }
    }
    @Test fun liveGridDpadCoversFourTilesEnlargeAndRemovalWithoutExtraLookups() {
        val host = host()
        val resolutions = AtomicInteger(); val categories = AtomicInteger(); val pages = AtomicInteger()
        val frames = AtomicInteger()
        ins.setInTouchMode(false)
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val category = Category("fixture-grid", "Fixture grid channels", CatalogType.LIVE_TV)
            val env = MultiPlaybackEnvironment({ categories.incrementAndGet(); listOf(category) }, { _, page ->
                pages.incrementAndGet(); PortalCatalogPage((1..3).map(::channel), page, false)
            }, { item -> resolutions.incrementAndGet(); PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV) })
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalMultiPlaybackEnvironment provides env) {
                    PlayerScreen(media("${server.base}/movie.mp4"), {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true,
                        onVideoFrameRendered = { frames.incrementAndGet() })
                }
            } } }
            await("Live primary renders") { frames.get() > 0 }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            activate("More controls"); activate("Multi-View")
            await("Grid entry focus") { focused("Single player") }
            val admittedCount = minOf(4, multiPlaybackDeviceCapacity(context))
            assertTrue("The fixture requires at least two hardware panes", admittedCount >= 2)
            for (i in 1 until admittedCount) {
                activate("Add channel"); activate("Fixture grid channels"); activate("Fixture channel $i")
                await("Grid add preserves mounted focus") { focused("Add channel") || focused("Fixture channel 0") }
                await("One resolution per added tile") { resolutions.get() == i }
            }
            assertEquals(1, categories.get()); assertEquals(1, pages.get())
            await("Grid starts on primary") { focused("Fixture channel 0") }
            val stacked = paneBounds(1).top >= paneBounds(0).bottom
            if (stacked) {
                for (i in 1 until admittedCount) {
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Down to channel $i") { focused("Fixture channel $i") }
                }
                for (i in admittedCount - 2 downTo 0) {
                    key(KeyEvent.KEYCODE_DPAD_UP)
                    await("Up to channel $i") { focused("Fixture channel $i") }
                }
            } else {
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Grid top right") { focused("Fixture channel 1") }
                if (admittedCount == 4) {
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Grid bottom right") { focused("Fixture channel 3") }
                    key(KeyEvent.KEYCODE_DPAD_LEFT)
                    await("Grid bottom left") { focused("Fixture channel 2") }
                    key(KeyEvent.KEYCODE_DPAD_UP)
                } else key(KeyEvent.KEYCODE_DPAD_LEFT)
                await("Grid back to primary") { focused("Fixture channel 0") }
            }
            val grid = List(admittedCount, ::paneBounds)
            val screen = grid.reduce { a, b -> android.graphics.Rect(a).apply { union(b) } }
            ins.waitForIdleSync(); screenshot("grid-four-streams")
            activate("Hide controls")
            await("Hiding controls preserves all panes") {
                find("Pause") == null && find("Selected: Fixture channel 0") == null && grid == List(admittedCount, ::paneBounds)
            }
            screenshot("grid-clean")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Remote reveals controls without moving the grid") {
                button("Enlarge") != null && focused("Fixture channel 0") && find("Selected: Fixture channel 0") != null
            }
            activate("Enlarge")
            await("Primary fills the grid with controls hidden") { find("Pause") == null && paneBounds(0) == screen }
            screenshot("primary-full")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK reveals Show all") { button("Show all") != null }
            key(KeyEvent.KEYCODE_BACK)
            await("Back restores the grid before exiting playback") { button("Enlarge") != null && focused("Fixture channel 0") }
            moveBetweenPanes(forward = true)
            await("Select removable channel") { focused("Fixture channel 1") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK maximizes the focused companion") { find("Pause") == null && paneBounds(1) == screen }
            key(KeyEvent.KEYCODE_BACK)
            await("Back returns to the same companion") { focused("Fixture channel 1") && paneBounds(1) == grid[1] }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Outward press goes straight to the controls") { focused("Pause") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Full screen is accessible without crossing another channel") { focused("Enlarge") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Toolbar maximizes the selected companion") { paneBounds(1) == screen && find("Pause") == null }
            key(KeyEvent.KEYCODE_BACK)
            await("Companion keeps focus on return") { focused("Fixture channel 1") && paneBounds(1) == grid[1] }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up restores the right channel") { focused("Fixture channel 1") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            for (step in 1..14) {
                if (focused("Remove channel")) break
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            assertTrue("Remove channel is reachable by remote", focused("Remove channel"))
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Removing a selected tile retains the control bar") { focused("Pause") }
            assertNull("Removed the intended channel", find("Fixture channel 1"))
            assertEquals(admittedCount - 1, resolutions.get())
            key(KeyEvent.KEYCODE_BACK)
            await("Grid exit returns to single player") { find("Single player") == null }
        } } finally { main { host.finish() } }
    }

    private fun videoViews(root: android.view.View): List<androidx.media3.ui.PlayerView> {
        val views = mutableListOf<androidx.media3.ui.PlayerView>()
        main {
            fun inspect(view: android.view.View) {
                if (view is androidx.media3.ui.PlayerView) views += view
                else if (view is android.view.ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
            }
            inspect(root)
        }
        return views
    }

    @Test fun savedLiveGroupSizingAndBackPreserveGridAndReturnToMyList() {
        ins.setInTouchMode(false)
        val activity = host()
        val window = activity.window.decorView
        val resize = VideoResizePreferences.preferences(context)
        val original = resize.getString("mode", null)
        val appearance = VideoAppearancePreferences.activeId(context)
        try { PlaybackEngineFixtureTest().FixtureServer(videoOnly = true).use { server ->
            resize.edit().remove("mode").commit()
            VideoAppearancePreferences.setActive(context, "default")
            val count = minOf(4, multiPlaybackDeviceCapacity(context))
            assertTrue(count >= 2)
            val saved = SavedPlaybackCombination("my-list-live", List(count) { SavedPlaybackPane(channel(it), CatalogType.LIVE_TV) })
            val panes = listOf(media("${server.base}/movie.mp4")) +
                (1 until count).map { PlayingMedia(channel(it), "${server.base}/movie.mp4", CatalogType.LIVE_TV) }
            val series = NikTvState(homeOpen = false, selectedType = CatalogType.SERIES)
            assertEquals(series, series.playSavedGroup(saved, panes).withoutPlayer())
            val origin = series.copy(favoritesOpen = true)
            var state by androidx.compose.runtime.mutableStateOf(origin.playSavedGroup(saved, panes))
            val writes = AtomicInteger()
            val category = Category("fixture-live", "Fixture live channels", CatalogType.LIVE_TV)
            val env = MultiPlaybackEnvironment({ listOf(category) },
                { _, page -> PortalCatalogPage(listOf(channel(5)), page, false) },
                { item -> PlayingMedia(item, "${server.base}/movie.mp4", CatalogType.LIVE_TV) },
                saveCombination = { _, _ -> writes.incrementAndGet() })
            val singleFrames = AtomicInteger()
            main { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalMultiPlaybackEnvironment provides env) {
                    val playing = state.nowPlaying
                    if (playing != null) PlayerScreen(playing, { state = state.withoutPlayer() }, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true,
                        onVideoFrameRendered = { singleFrames.incrementAndGet() })
                    else androidx.compose.material3.Text(if (state.favoritesOpen) "My List" else state.selectedType.title)
                }
            } } }
            await("Saved grid opens on Back to My List") { focused("Back to My List") }
            assertNull("No duplicate header during the introduction", find("Selected: Fixture channel 0"))
            screenshot("labels-intro")
            val views = videoViews(window)
            assertEquals(count, views.size)
            await("Every live pane starts filled") {
                var ready = false
                main { ready = views.all { view ->
                    view.resizeMode == 4 && ((view.player as? androidx.media3.exoplayer.ExoPlayer)
                        ?.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 0
                } }
                ready
            }
            val players = views.map { it.player }
            await("Introduction gives way to the active channel header") { find("Selected: Fixture channel 0") != null }
            assertTrue("The transition leaves Back focused", focused("Back to My List"))
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters selected video") { focused("Fixture channel 0") }
            moveBetweenPanes(true)
            await("Header follows the second pane") {
                focused("Fixture channel 1") && find("Selected: Fixture channel 1") != null &&
                    find("Selected: Fixture channel 0") == null
            }
            screenshot("labels-selected")
            moveBetweenPanes(false)
            await("Header follows the original pane") { focused("Fixture channel 0") && find("Selected: Fixture channel 0") != null }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Outward arrow reaches Pause") { focused("Pause") }
            for (name in listOf("Choose media", "Enlarge", "Fit all videos")) {
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("D-pad reaches $name") { focused(name) }
            }
            screenshot("saved-fill")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Fit shows all video frames and keeps toggle focus") {
                focused("Fill all panes") && views.all { it.resizeMode == 0 }
            }
            screenshot("saved-fit")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Fill restores every pane") { focused("Fit all videos") && views.all { it.resizeMode == 4 } }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Enlarge keeps the selected pane") { focused("Enlarge") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Primary maximizes in Fit while the grid retains Fill") {
                paneBounds(0).width() == window.width && paneBounds(0).height() == window.height &&
                    views.first().resizeMode == 0 && views.drop(1).all { it.resizeMode == 4 }
            }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Remote shows the fullscreen controls") { find("Back to grid") != null }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left enters the toolbar") { focused("Pause") }
            for (name in listOf("Choose media", "Show all", "Zoom to fill", "Video fit: Fit")) {
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Fullscreen D-pad reaches $name") { focused(name) }
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Default video size has first focus") { focused("Fit") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Fill is reachable") { focused("Fill") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Maximized pane previews Fill") { views.first().resizeMode == 4 && find("Preview: Fill | Save to keep") != null }
            screenshot("video-size")
            key(KeyEvent.KEYCODE_BACK)
            await("Size cancellation restores Fit") { focused("Video fit: Fit") && views.first().resizeMode == 0 }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Picture mode is reachable") { focused("Choose picture mode: Default") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Picture mode enters on Default") { focused("Default") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Preview Movie is reachable") { focused("Movie") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Movie preview selected") { find("Preview: Movie | Apply to save") != null }
            screenshot("picture-mode")
            key(KeyEvent.KEYCODE_BACK)
            await("Picture mode dismisses to its trigger") { focused("Choose picture mode: Default") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Skipped movie preview did not change settings") { focused("Default") }
            activate("Movie")
            await("Movie chosen before applying") { find("Preview: Movie | Apply to save") != null }
            activate("Apply")
            await("Picture mode updates the player preference and restores focus") {
                focused("Choose picture mode: Movie") && VideoAppearancePreferences.activeId(context) == "movie"
            }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Size trigger survives the mode change") { focused("Video fit: Fit") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Fit remains selected after cancelled preview") { focused("Fit") }
            activate("Fit")
            await("Fit selected before saving") { find("Preview: Fit | Save to keep") != null }
            activate("Save")
            await("Saved size returns to the same button") {
                focused("Video fit: Fit") && VideoResizePreferences.mode(context, VideoResizeMode.FILL) == VideoResizeMode.FIT
            }
            key(KeyEvent.KEYCODE_BACK)
            await("First Back restores all panes with independent grid sizing") {
                focused("Fixture channel 0") && find("Back to My List") != null && views.all { it.resizeMode == 4 }
            }
            main { assertEquals(players, views.map { it.player }) }
            activate("Choose media")
            activate("Fixture live channels")
            activate("Fixture channel 5")
            await("Replacement updates the header and returns to grid") {
                button("Fixture channel 5") != null && focused("Choose media") && find("Selected: Fixture channel 5") != null
            }
            key(KeyEvent.KEYCODE_BACK)
            await("Second Back returns to My List without a player") { find("My List") != null && videoViews(window).isEmpty() }
            assertEquals(origin, state)
            assertEquals(0, singleFrames.get())
            assertEquals("Changing channels and leaving must preserve the bookmark", 0, writes.get())
        } } finally {
            main { activity.finish() }
            resize.edit().putString("mode", original).commit()
            VideoAppearancePreferences.setActive(context, appearance)
        }
    }

    @Test fun landscapeOverlayAndFullscreenRetainTheFocusedPlayer() {
        check(context.packageName.endsWith(".regression"))
        (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        ins.setInTouchMode(false)
        val activity = ins.startActivitySync(Intent(context, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as LandscapeSearchFixtureHostActivity
        val resize = VideoResizePreferences.preferences(context)
        val original = resize.getString("mode", null)
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            resize.edit().remove("mode").commit()
            val count = minOf(3, multiPlaybackDeviceCapacity(context))
            assertTrue(count >= 2)
            val saved = SavedPlaybackCombination("wide-grid", List(count) { SavedPlaybackPane(channel(it), CatalogType.LIVE_TV) })
            val primary = media("${server.base}/movie.mp4").copy(savedCombination = saved,
                companionMedia = (1 until count).map { PlayingMedia(channel(it), "${server.base}/movie.mp4", CatalogType.LIVE_TV) })
            val env = MultiPlaybackEnvironment({ error("No listing") }, { _, _ -> error("No browse") },
                { error("Existing players must keep their streams") }, saveCombination = { _, _ -> })
            main { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalMultiPlaybackEnvironment provides env) {
                    PlayerScreen(primary, {}, {}, {}, {}, {}, {}, { _, _, _ -> }, playbackEngine = PlaybackEngine.MEDIA3,
                        controlsTimeoutSeconds = 2, startFullscreen = true)
                }
            } } }
            val window = activity.window.decorView
            fun players() = videoViews(window)
            await("All streams render frames") {
                val views = players()
                var ready = false
                main { ready = views.size == count && views.all {
                    ((it.player as? androidx.media3.exoplayer.ExoPlayer)?.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 0
                } }
                ready
            }
            val screen = android.graphics.Rect(0, 0, window.width, window.height)
            val grid = List(count, ::paneBounds)
            assertEquals(screen.width() * screen.height(), grid.sumOf { it.width() * it.height() })
            await("Idle overlay hides") { find("Back to My List") == null && find("Pause") == null }
            assertEquals(grid, List(count, ::paneBounds))
            screenshot("wide-clean")
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Wake does not change selection") { focused("Fixture channel 0") && find("Pause") != null }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            if (count == 3) key(KeyEvent.KEYCODE_DPAD_DOWN)
            val target = count - 1
            await("Remote selects last pane") { focused("Fixture channel $target") }
            screenshot("wide-controls")
            val views = players()
            lateinit var active: androidx.media3.ui.PlayerView
            lateinit var player: androidx.media3.common.Player
            main {
                active = views.single { (it.player?.volume ?: 0f) > 0f }
                player = requireNotNull(active.player)
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected native video fits inside the whole window") {
                active.width == window.width && active.height == window.height && paneBounds(target) == screen &&
                    active.resizeMode == 0
            }
            assertNull(find("Pause"))
            screenshot("wide-full")
            tapPane(target)
            await("Touch restores fullscreen controls") { button("Show all") != null }
            activate("Pane settings")
            await("Pane settings opens above fullscreen video") { focused("Close pane settings") }
            SystemClock.sleep(2_200) // The parent timer must not remove the return target.
            key(KeyEvent.KEYCODE_BACK)
            await("Settings return to fullscreen controls") { focused("Pane settings") }
            activate("Zoom to fill")
            await("Zoom applies to the visible player") { active.resizeMode == 4 }
            tapPane(target)
            await("Fill keeps full window with no controls") { find("Pause") == null && paneBounds(target) == screen }
            screenshot("wide-zoom")
            tapPane(target)
            activate("Fit video")
            await("Fit applies to the visible player") { active.resizeMode == 0 }
            screenshot("wide-fit")
            activate("Show all")
            await("Show all restores same channel and exact grid") {
                focused("Fixture channel $target") && grid == List(count, ::paneBounds) && views.all { it.resizeMode == 4 }
            }
            tapPane(0)
            await("Tap selects a different channel without maximizing") { button("Remove channel") == null && grid == List(count, ::paneBounds) }
            tapPane(0)
            await("Second tap maximizes selected channel in Fit") { paneBounds(0) == screen && views.first().resizeMode == 0 }
            key(KeyEvent.KEYCODE_BACK)
            await("Back restores grid with controls") { grid == List(count, ::paneBounds) && button("Enlarge") != null }
            assertEquals(views.toSet(), players().toSet())
            main { assertSame(player, active.player) }
        } } finally {
            main { activity.finish() }
            resize.edit().putString("mode", original).commit()
        }
    }

    @Test fun vlcEntryAndPausedReturnRetainPrimaryPlaybackIntent() {
        val host = host()
        val frames = AtomicInteger()
        val intent = java.util.concurrent.atomic.AtomicBoolean(true)
        ins.setInTouchMode(false)
        try { PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse needed") }, { error("No link request expected") })
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalMultiPlaybackEnvironment provides env) {
                    PlayerScreen(media("${server.base}/movie.mp4", CatalogType.MOVIES), {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = PlaybackEngine.VLC, controlsTimeoutSeconds = 0, startFullscreen = true,
                        onPlaybackIntentChanged = intent::set, onVideoFrameRendered = { frames.incrementAndGet() })
                }
            } } }
            await("VLC renders before entering Split Screen") { frames.get() > 0 }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            activate("More controls"); activate("Split Screen")
            await("VLC entry reaches Split Screen") { focused("Single player") }
            await("Multi-stream primary has rendered a frame") {
                var node = find("Fixture channel 0")
                var ready = false
                repeat(10) { if (node?.stateDescription?.toString() == "Playing") ready = true; node = node?.parent }
                ready
            }
            activate("Pause")
            await("Primary pause intent is reported to the existing owner") { !intent.get() }
            val oldFrames = frames.get()
            key(KeyEvent.KEYCODE_BACK)
            await("Return reopens the VLC player") { find("Single player") == null }
            await("Paused return visibly retains the synthetic video's frame") { fixtureFrameVisible() }
            screenshot("vlc-paused-return")
            assertFalse("Returning from Split Screen does not silently resume", intent.get())
            key(KeyEvent.KEYCODE_DPAD_DOWN); activate("Play")
            await("VLC resumes the retained primary position when explicitly played") { frames.get() > oldFrames }
            assertTrue(intent.get())
        } } catch (failure: AssertionError) {
            screenshot("vlc-paused-return-failure")
            throw failure
        } finally { main { host.finish() } }
    }

}
