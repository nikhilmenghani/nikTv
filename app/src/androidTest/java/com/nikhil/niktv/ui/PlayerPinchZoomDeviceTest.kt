package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlaybackEngine
import com.nikhil.niktv.model.PlayingMedia
import com.nikhil.niktv.model.SavedPlaybackCombination
import com.nikhil.niktv.model.SavedPlaybackPane
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Local silent video and synthetic viewers in the separate regression app only. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerPinchZoomDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext
    private fun main(block: () -> Unit) = ins.runOnMainSync(block)
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8_000
        while (!condition() && SystemClock.uptimeMillis() < end) SystemClock.sleep(30)
        assertTrue(message, condition())
    }
    private fun fixture(test: (PlaybackFixtureHostActivity, UserScope, UserScope) -> Unit) {
        check(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val previousAccount = users.selectedAccount.value
        val previousOwner = users.selectedScope.value
        val account = "991119"
        val first = UserScope(account, UserSyncStore.defaultProfileId(account, UserProfileType.GENERAL))
        val second = UserScope(account, UserSyncStore.defaultProfileId(account, UserProfileType.KIDS))
        runBlocking {
            users.selectAccount(account); users.initializeDefaults(account)
            users.selectProfile(first.profileId)
            // The interval cycle can be interrupted in the middle by a previous run.
            repeat(PlayerGesturePreferences.seekChoices.size) {
                if (PlayerGesturePreferences.swipes(context, first).seekSeconds != 10)
                    PlayerGesturePreferences.cycleSeek(context, first)
            }
            PlayerGesturePreferences.setPinchToZoom(context, first, false)
            PlayerGesturePreferences.setPinchToZoom(context, second, false)
            for (gesture in PlayerSwipeGesture.entries) {
                PlayerGesturePreferences.setSwipe(context, first, gesture, false)
                PlayerGesturePreferences.setSwipe(context, second, gesture, false)
            }
        }
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackFixtureHostActivity
        try { test(host, first, second) } catch (error: Throwable) {
            ins.uiAutomation.takeScreenshot()?.let { bitmap ->
                File(context.cacheDir, "profile-pinch-failure.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
            throw error
        } finally {
            main { host.finish() }
            runBlocking {
                PlayerGesturePreferences.setPinchToZoom(context, first, false)
                if (previousAccount != null) {
                    users.selectAccount(previousAccount)
                    previousOwner?.let { users.selectProfile(it.profileId) }
                } else users.disconnect()
            }
        }
    }
    private fun playerView(root: View): PlayerView? {
        if (root is PlayerView) return root
        if (root is ViewGroup) for (i in 0 until root.childCount)
            playerView(root.getChildAt(i))?.let { return it }
        return null
    }
    private fun scale(host: PlaybackFixtureHostActivity): Float {
        var result = 0f
        main { result = playerView(host.window.decorView)?.videoSurfaceView?.scaleX ?: 0f }
        return result
    }
    private fun pinch(host: PlaybackFixtureHostActivity, firstUp: Int = 1) {
        ins.setInTouchMode(true)
        val bounds = Rect()
        main { requireNotNull(playerView(host.window.decorView)).getGlobalVisibleRect(bounds) }
        val centerX = bounds.exactCenterX()
        val centerY = bounds.exactCenterY()
        val startSpan = bounds.width() * .18f
        val endSpan = bounds.width() * .8f
        val down = SystemClock.uptimeMillis()
        fun event(action: Int, span: Float, count: Int = 2, startId: Int = 0, drift: Float = 0f) {
            val properties = Array(count) { MotionEvent.PointerProperties().apply { id = startId + it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(count) { MotionEvent.PointerCoords().apply {
                x = centerX + drift + (if (properties[it].id == 0) -span / 2 else span / 2)
                y = centerY + (span - startSpan) * .06f; pressure = 1f; size = 1f
            } }
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, count, properties, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { assertTrue(ins.uiAutomation.injectInputEvent(e, true)) } finally { e.recycle() }
        }
        event(MotionEvent.ACTION_DOWN, startSpan, 1)
        event(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), startSpan)
        for (i in 1..10) { SystemClock.sleep(20); event(MotionEvent.ACTION_MOVE, startSpan + i * (endSpan - startSpan) / 10f) }
        fun transform(): List<Float> {
            var values = emptyList<Float>()
            main {
                val surface = requireNotNull(playerView(host.window.decorView)?.videoSurfaceView)
                values = listOf(surface.scaleX, surface.scaleY, surface.translationX, surface.translationY)
            }
            return values
        }
        ins.waitForIdleSync()
        val held = transform()
        event(MotionEvent.ACTION_POINTER_UP or (firstUp shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), endSpan)
        // Real fingers lift a few frames apart. The survivor can move slightly before UP.
        SystemClock.sleep(32)
        event(MotionEvent.ACTION_MOVE, endSpan, 1, 1 - firstUp, 3f)
        SystemClock.sleep(32)
        event(MotionEvent.ACTION_UP, endSpan, 1, 1 - firstUp, 3f)
        ins.waitForIdleSync()
        assertEquals("Scale and position must stay fixed after finger $firstUp lifts", held, transform())
    }
    private fun checkPlayer(sports: Boolean) = fixture { host, first, second ->
        PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val media = mutableStateOf(PlayingMedia(MediaItem("pinch", "Pinch fixture", null, null),
                "${server.base}/movie.mp4", CatalogType.MOVIES, progressKey = "pinch", userScope = first))
            val frames = AtomicInteger()
            val observed = AtomicBoolean(false)
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val enabled = rememberPinchToZoomEnabled(media.value.userScope).value
                SideEffect { observed.set(enabled) }
                if (sports) com.nikhil.niktv.sports.player.PlayerScreen(media.value, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                    playbackEngine = PlaybackEngine.MEDIA3, startFullscreen = true, onVideoFrameRendered = { frames.incrementAndGet() })
                else PlayerScreen(media.value, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                    playbackEngine = PlaybackEngine.MEDIA3, startFullscreen = true, onVideoFrameRendered = { frames.incrementAndGet() })
            } } }
            await("Silent fixture renders") { frames.get() > 0 && host.hasWindowFocus() && scale(host) > 0f }
            val baseline = scale(host)
            pinch(host)
            assertEquals("Pinch is disabled by default", baseline, scale(host), .01f)
            var player: androidx.media3.common.Player? = null
            main { player = playerView(host.window.decorView)?.player }
            runBlocking { PlayerGesturePreferences.setPinchToZoom(context, first, true) }
            await("Enabled viewer preference reaches Compose") { observed.get() }
            ins.waitForIdleSync()
            pinch(host)
            await("Opted-in viewer can zoom without reopening player") { scale(host) > baseline * 1.2f }
            fun panX(): Float {
                var value = 0f
                main { value = requireNotNull(playerView(host.window.decorView)?.videoSurfaceView).translationX }
                return value
            }
            val beforeDrag = panX()
            host.videoTouch(.5f, .6f)
            await("A fresh drag still positions the zoomed picture") { panX() > beforeDrag + 10f }
            main { media.value = media.value.copy(userScope = second) }
            await("Switching viewer removes pinch zoom") { !observed.get() && kotlin.math.abs(scale(host) - baseline) < .01f }
            pinch(host)
            assertEquals("Second viewer cannot inherit opt-in", baseline, scale(host), .01f)
            main { media.value = media.value.copy(userScope = first) }
            await("First viewer retains opt-in") { observed.get() }
            ins.waitForIdleSync(); pinch(host, firstUp = 0)
            await("First viewer can zoom again") { scale(host) > baseline * 1.2f }
            runBlocking { PlayerGesturePreferences.setPinchToZoom(context, first, false) }
            await("Disabling resets the current gesture transform") { !observed.get() && kotlin.math.abs(scale(host) - baseline) < .01f }
            pinch(host)
            assertEquals("Disabled again immediately", baseline, scale(host), .01f)
            main { assertSame("Preference changes do not restart playback", player, playerView(host.window.decorView)?.player) }
        }
    }
    @Test fun switchPlayerDockDuringPlayback() = checkOfflineDock(PlaybackEngine.MEDIA3)
    @Test fun switchFlowDockDuringPlayback() = checkOfflineDock(PlaybackEngine.FLOW)

    private fun checkOfflineDock(engine: PlaybackEngine) = fixture { host, first, _ ->
        val file = File(context.cacheDir, "dock-test.mp4")
        ins.context.assets.open("playback-video-only.mp4").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val media = PlayingMedia(MediaItem("dock-test", "Silent fixture", null, null),
            android.net.Uri.fromFile(file).toString(), CatalogType.MOVIES, progressKey = "dock-test",
            userScope = first, offlinePlayback = true)
        val prefs = context.getSharedPreferences("player_controls", android.content.Context.MODE_PRIVATE)
        val saved = prefs.getString("layout", null)
        val frames = AtomicInteger()
        fun focused(name: String): Boolean {
            var node = label(name)
            while (node != null && !node.isFocusable) node = node.parent
            return node?.isFocused == true
        }
        fun key(code: Int) = ins.sendKeyDownUpSync(code)
        fun capture(name: String) {
            ins.waitForIdleSync()
            ins.uiAutomation.takeScreenshot()?.let { bitmap ->
                File(context.getExternalFilesDir(null), "dock-$engine-$name.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
            }
        }
        try {
            prefs.edit().remove("layout").apply()
            main {
                host.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                host.setContent { MaterialTheme(colorScheme = NikColors) {
                    PlayerScreen(media, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = engine, startFullscreen = true,
                        onVideoFrameRendered = { frames.incrementAndGet() })
                } }
            }
            await("Fullscreen video playing") { frames.get() > 0 && host.hasWindowFocus() }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK shows controls") { label("More controls") != null }
            lateinit var initial: androidx.media3.common.Player
            main { initial = requireNotNull(playerView(host.window.decorView)?.player) }
            for (style in listOf(PlayerDockStyle.UNIFIED, PlayerDockStyle.MINIMAL, PlayerDockStyle.FLOATING)) {
                val before = longArrayOf(0)
                main { before[0] = initial.currentPosition }
                press("More controls")
                await("Layout action visible") { label("Control layout")?.isVisibleToUser == true }
                press("Control layout")
                await("Layout list opens") { label(style.label) != null }
                press(style.label)
                await("Choice applied") { prefs.getString("layout", null) == style.name && label("More controls") != null }
                SystemClock.sleep(300)
                main {
                    assertSame(initial, playerView(host.window.decorView)?.player)
                    assertTrue("Playback advanced", initial.isPlaying && initial.currentPosition > before[0])
                }
                capture(style.name)
            }
            ins.setInTouchMode(false)
            ins.waitForIdleSync()
            press("More controls")
            await("Opening keeps settings focused") { focused("Hide extra controls") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Focus on layout action") { focused("Control layout") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected design focused") { focused("Floating icons") }
            key(KeyEvent.KEYCODE_BACK)
            await("Back returns to picker trigger") { focused("Control layout") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Layout sheet reopens") { focused("Floating icons") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Second option focused") { focused("Unified dock") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("D-pad selection keeps focus") { focused("More controls") && prefs.getString("layout", null) == "UNIFIED" }
            key(KeyEvent.KEYCODE_DPAD_UP)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Seek returns to pause") { focused("Pause") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches seek forward") { focused("Forward 10 seconds") }
        } finally {
            prefs.edit().putString("layout", saved).apply()
        }
    }

    @Test fun offlineTorrentVlcFiveSecondButtons() = checkOfflineButtons(PlaybackEngine.VLC)
    @Test fun offlineTorrentAutoFiveSecondButtons() = checkOfflineButtons(PlaybackEngine.AUTO)

    private fun checkOfflineButtons(engine: PlaybackEngine) = fixture { host, first, _ ->
        runBlocking {
            repeat(PlayerGesturePreferences.seekChoices.size) {
                if (PlayerGesturePreferences.swipes(context, first).seekSeconds != 5)
                    PlayerGesturePreferences.cycleSeek(context, first)
            }
        }
        val asset = InstrumentationRegistry.getArguments().getString("silentSeekAsset") ?: "playback-video-only.mp4"
        val file = File(context.cacheDir, "offline-torrent." + asset.substringAfterLast('.'))
        ins.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
        val media = PlayingMedia(MediaItem("offline-torrent", "Silent fixture", null, null),
            android.net.Uri.fromFile(file).toString(), CatalogType.MOVIES, progressKey = "torrent:offline-fixture",
            userScope = first, offlinePlayback = true, externalPlayback = true, directFullscreen = true,
            playbackFormat = file.extension)
        openFile(host, media, engine)
        fun clock(): Long {
            var time = -1L
            main { time = playerView(host.window.decorView)?.player?.currentPosition ?: vlcPlayer()?.time ?: -1L }
            return time
        }
        fun tap(description: String) {
            await(description) { label(description) != null }
            val bounds = Rect().also { requireNotNull(label(description)).getBoundsInScreen(it) }
            val now = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                    bounds.exactCenterX(), bounds.exactCenterY(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { ins.sendPointerSync(event) } finally { event.recycle() }
            }
        }
        await("Clock beyond first interval") { clock() >= 7_000 }
        fun verify(description: String, delta: Long) {
            if (label("More controls") == null) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Revealed controls") { label("More controls") != null }
            val start = clock()
            val before = SystemClock.elapsedRealtime()
            tap(description)
            // libVLC can echo the requested time immediately. Check again after decoding resumes.
            SystemClock.sleep(1_400)
            val actual = clock()
            val expected = start + delta
            val elapsed = SystemClock.elapsedRealtime() - before
            val evidence = "$description start=$start target=$expected settled=$actual elapsed=$elapsed"
            android.util.Log.i("NikTvOfflineSeek", evidence)
            assertTrue(evidence, actual in (expected - 500)..(expected + elapsed + 500))
            await("Video continues after $description") { clock() > actual + 250 }
        }
        verify("Forward 5 seconds", 5_000)
        verify("Back 5 seconds", -5_000)
    }

    @Test fun offlineTorrentVlcSeekbar() = checkOfflineSeekbar(PlaybackEngine.VLC)
    @Test fun offlineTorrentAutoSeekbar() = checkOfflineSeekbar(PlaybackEngine.AUTO)

    private fun checkOfflineSeekbar(engine: PlaybackEngine) = checkAudioChoice(engine, seekbar = true)

    private fun scrub(host: PlaybackFixtureHostActivity, engine: PlaybackEngine, reopened: Boolean) {
        fun clock(): Pair<Long, Long> {
            lateinit var reading: Pair<Long, Long>
            main {
                val player = playerView(host.window.decorView)?.player
                reading = if (player != null) player.currentPosition to player.duration
                    else requireNotNull(vlcPlayer()).let { it.time to it.length }
            }
            return reading
        }
        fun slider(): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                node ?: return null
                if (node.packageName == context.packageName && node.rangeInfo?.let { it.max > it.min } == true) return node
                for (index in 0 until node.childCount) find(node.getChild(index))?.let { return it }
                return null
            }
            return find(ins.uiAutomation.rootInActiveWindow)
        }
        if (reopened) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Seekbar visible") { slider() != null }
        fun verify(from: Float, to: Float) {
            val bounds = Rect().also { requireNotNull(slider()).getBoundsInScreen(it) }
            val (start, duration) = clock()
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, fraction: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    bounds.left + bounds.width() * fraction, bounds.exactCenterY(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { ins.sendPointerSync(event) } finally { event.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, from)
            if (from != to) for (step in 1..10) {
                SystemClock.sleep(25)
                send(MotionEvent.ACTION_MOVE, from + (to - from) * step / 10)
            }
            send(MotionEvent.ACTION_UP, to)
            // Sample the player beyond the optimistic preview, then require the clock to advance.
            SystemClock.sleep(1_500)
            val actual = clock().first
            val target = (duration * to).toLong()
            val evidence = "$engine reopened=$reopened seekbar $from to $to start=$start target=$target settled=$actual duration=$duration"
            android.util.Log.i("NikTvOfflineSeek", evidence)
            assertTrue(evidence, kotlin.math.abs(actual - target) <= duration / 20 + 2_000L)
            await("Playback continues after seeking") { clock().first > actual + 250L }
        }
        verify(.40f, .40f)
        verify(.45f, .75f)
    }

    private fun vlcPlayer(): org.videolan.libvlc.MediaPlayer? {
        val owner = VlcPlaybackSession::class.java.getDeclaredField("owner").apply { isAccessible = true }
            .get(null) as java.util.concurrent.atomic.AtomicReference<*>
        return (owner.get() as? VlcPlaybackSession)?.player
    }

    private fun openFile(host: PlaybackFixtureHostActivity, media: PlayingMedia, engine: PlaybackEngine) {
        val old = vlcPlayer()
        var previousPlayer: androidx.media3.common.Player? = null
        main {
            previousPlayer = playerView(host.window.decorView)?.player
            host.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            host.setContent { MaterialTheme(colorScheme = NikColors) {
                key(media.playbackAttemptId) {
                    PlayerScreen(media, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = engine, controlsTimeoutSeconds = 30, startFullscreen = true)
                }
            } }
        }
        if (engine == PlaybackEngine.VLC) await("VLC playing local file") {
            val active = vlcPlayer()
            active != null && active !== old && active.time > 1_000 && host.hasWindowFocus()
        } else await("Offline player ready") {
            var ready = false
            main {
                val player = playerView(host.window.decorView)?.player?.takeUnless { it === previousPlayer }
                val currentVlc = vlcPlayer()?.takeUnless { it === old }
                ready = (player?.currentPosition ?: currentVlc?.time ?: 0L) > 1_000 && host.hasWindowFocus()
                if (ready) android.util.Log.i("NikTvOfflineSeek", "Media3 seekable=${player?.isCurrentMediaItemSeekable}, VLC=${vlcPlayer() != null}")
            }
            ready
        }
    }

    @Test fun offlineVlcAudioChoiceSurvivesReopen() = checkAudioChoice(PlaybackEngine.VLC)
    @Test fun offlineMedia3AudioChoiceSurvivesReopen() = checkAudioChoice(PlaybackEngine.MEDIA3)

    private fun checkAudioChoice(engine: PlaybackEngine, seekbar: Boolean = false) = fixture { host, first, _ ->
        val asset = if (seekbar) InstrumentationRegistry.getArguments().getString("silentSeekAsset") else null
        val name = asset ?: "player-audio-speed.mp4"
        val file = File(context.cacheDir, "offline-audio." + name.substringAfterLast('.'))
        ins.context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        val prefs = context.getSharedPreferences("offline_audio", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val media = PlayingMedia(MediaItem("multi-audio", "Silent audio tracks", null, null),
            android.net.Uri.fromFile(file).toString(), CatalogType.MOVIES, progressKey = "torrent:audio",
            userScope = first, offlinePlayback = true, externalPlayback = true, directFullscreen = true,
            playbackFormat = file.extension)
        fun tracks(): List<Pair<String, Boolean>> {
            vlcPlayer()?.let { player ->
                return player.audioTracks.filter { it.id >= 0 }.map { it.name to (it.id == player.audioTrack) }
            }
            var result = emptyList<Pair<String, Boolean>>()
            main {
                val player = requireNotNull(playerView(host.window.decorView)?.player)
                result = player.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
                    .flatMap { group -> (0 until group.length).map { index ->
                        val format = group.getTrackFormat(index)
                        (format.label ?: java.util.Locale.forLanguageTag(format.language).displayName) to group.isTrackSelected(index)
                    } }
            }
            return result
        }
        openFile(host, media, engine)
        val other = tracks().first { !it.second }.first
        fun press(name: String) {
            await(name) { label(name) != null }
            var node = label(name)
            while (node != null && !node.isClickable) node = node.parent
            assertTrue(name, node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        press("More controls")
        press("Audio language")
        press(other)
        await("Second audio track selected") { tracks().contains(other to true) }
        if (seekbar) {
            scrub(host, engine, reopened = false)
            assertTrue("Selected track survives seek", tracks().contains(other to true))
        }
        openFile(host, media.copy(playbackAttemptId = "reopened"), engine)
        await("Second audio track restored") { tracks().contains(other to true) }
        if (seekbar) {
            scrub(host, engine, reopened = true)
            assertTrue("Restored track survives seek", tracks().contains(other to true))
        }
        prefs.edit().clear().commit()
    }

    @Test fun offlineTapAndSeek() = fixture { host, first, _ ->
        val file = java.io.File(context.cacheDir, "silent-gesture.mp4")
        val intervalAction = java.util.concurrent.atomic.AtomicReference<PlayerSettingAction>()
        ins.context.assets.open("playback-video-only.mp4").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val media = PlayingMedia(MediaItem("offline-test", "Silent fixture", null, null),
            android.net.Uri.fromFile(file).toString(), CatalogType.MOVIES, progressKey = "offline-test",
            userScope = first, offlinePlayback = true)
        val frames = AtomicInteger()
        main { host.setContent { MaterialTheme(colorScheme = NikColors) {
            val seconds = rememberPlayerSwipeControls(first).value.seekSeconds
            val action = rememberSeekIntervalAction(first, seconds)
            SideEffect { intervalAction.set(action) }
            PlayerScreen(media, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                playbackEngine = PlaybackEngine.MEDIA3, startFullscreen = true,
                onVideoFrameRendered = { frames.incrementAndGet() })
        } } }
        await("Offline video renders") { frames.get() > 0 && host.hasWindowFocus() }
        fun touch(start: Float, end: Float = start) = main {
            val view = requireNotNull(playerView(host.window.decorView))
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x * view.width, view.height * .5f, 0)
                try { view.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, start)
            if (end != start) send(MotionEvent.ACTION_MOVE, end)
            send(MotionEvent.ACTION_UP, end)
        }
        fun position(paused: Boolean): Long {
            var result = -1L
            main {
                val player = requireNotNull(playerView(host.window.decorView)?.player)
                if (player.playWhenReady != paused) result = player.currentPosition
            }
            return result
        }
        touch(.5f)
        await("Center pauses") { position(true) >= 0 }
        val start = position(true)
        val seconds = PlayerGesturePreferences.swipes(context, first).seekSeconds
        touch(.85f); SystemClock.sleep(85); touch(.85f)
        await("Right double tap seeks") { position(true) in (start + seconds * 1000L - 100)..(start + seconds * 1000L + 100) }
        // A long drag projects farther than one interval. Use the fine-adjustment
        // distance on every device when asserting an exact one-step seek.
        val oneStep = 49f * host.resources.displayMetrics.density / host.window.decorView.width
        touch(.75f, .75f - oneStep)
        await("Left swipe rewinds") { position(true) in (start - 100)..(start + 100) }
        for (next in listOf(15, 20, 30, 3, 5, 10)) {
            main { intervalAction.get().onClick() }
            await("Seek interval badge updates to $next") { intervalAction.get().badgeText == "${next}s" }
            if (next == 3) {
                touch(.25f, .25f + oneStep)
                await("Right swipe uses new interval") { position(true) in (start + 2900)..(start + 3100) }
                touch(.15f); SystemClock.sleep(85); touch(.15f)
                await("Left double tap uses new interval") { position(true) in (start - 100)..(start + 100) }
            }
        }
        touch(.5f)
        await("Center resumes") { position(false) >= 0 }
    }

    @Test fun iptvPinchIsOptInAndDoesNotLeakAcrossViewers() = checkPlayer(false)
    @Test fun sportsPinchIsOptInAndDoesNotLeakAcrossViewers() = checkPlayer(true)

    private fun label(text: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (android.os.Build.VERSION.SDK_INT < 33 && !n.refresh()) return null
            if (n.text?.toString() == text || n.contentDescription?.toString() == text) return n
            for (i in 0 until n.childCount) visit(n.getChild(i))?.let { return it }
            return null
        }
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun PlaybackFixtureHostActivity.swipe(x: Float, downward: Boolean = false, cancel: Boolean = false, start: Float = .70f) {
        ins.setInTouchMode(true)
        val metrics = resources.displayMetrics
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, metrics.widthPixels * x, metrics.heightPixels * y, 0)
            try { ins.sendPointerSync(e) } finally { e.recycle() }
        }
        fun y(i: Int) = if (downward) .30f + i * .04f else start - i * .04f
        send(MotionEvent.ACTION_DOWN, y(0))
        for (i in 1..10) { SystemClock.sleep(20); send(MotionEvent.ACTION_MOVE, y(i)) }
        send(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, y(10))
        ins.waitForIdleSync()
    }

    private fun press(label: String) {
        fun button(): AccessibilityNodeInfo? {
            var node = label(label)
            while (node != null && !node.isClickable) node = node.parent
            return node
        }
        await("Available: $label") { button() != null }
        assertTrue(button()!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun PlaybackFixtureHostActivity.videoTouch(from: Float, to: Float = from, cancel: Boolean = false,
        beforeRelease: () -> Unit = {}) {
        ins.setInTouchMode(true)
        val bounds = Rect()
        main { requireNotNull(playerView(window.decorView)).getGlobalVisibleRect(bounds) }
        val down = SystemClock.uptimeMillis()
        fun event(action: Int, x: Float) {
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                bounds.left + bounds.width() * x, bounds.exactCenterY(), 0)
            try { ins.sendPointerSync(e) } finally { e.recycle() }
        }
        event(MotionEvent.ACTION_DOWN, from)
        if (from != to) for (i in 1..5) {
            SystemClock.sleep(18)
            event(MotionEvent.ACTION_MOVE, from + (to - from) * i / 5)
        }
        try { beforeRelease() } finally {
            event(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, to)
        }
    }

    private fun PlaybackFixtureHostActivity.openGroup(first: PlayingMedia, companion: PlayingMedia,
        env: MultiPlaybackEnvironment) {
        val saved = SavedPlaybackCombination("gesture-fixture",
            listOf(first, companion).map { SavedPlaybackPane(it.media, it.catalogType) })
        val primary = first.copy(companionMedia = listOf(companion), savedCombination = saved)
        main { setContent { MaterialTheme(colorScheme = NikColors) {
            CompositionLocalProvider(LocalMultiPlaybackEnvironment provides env) {
                PlayerScreen(primary, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                    playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true)
            }
        } } }
        await("Both videos mounted") { label(companion.media.title) != null && label("Enlarge") != null }
        press("Enlarge")
        await("First pane maximized") {
            var ready = false
            main { ready = playerView(window.decorView)?.let {
                it.width == window.decorView.width && it.height == window.decorView.height &&
                    ((it.player as? androidx.media3.exoplayer.ExoPlayer)?.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 0
            } == true }
            ready && label("Pause") == null
        }
    }

    @Test fun maximizedChannelRespectsThePlaybackViewerAndResetsOnGridReturn() = fixture { host, first, second ->
        PlaybackEngineFixtureTest().FixtureServer(videoOnly = true).use { server ->
            val url = "${server.base}/movie.mp4"
            val channels = List(4) { MediaItem("live-$it", "Live $it", null, null) }
            val live = PlayingMedia(channels[0], url, CatalogType.LIVE_TV, episodeQueue = channels, userScope = second)
            val companion = PlayingMedia(channels[1], url, CatalogType.LIVE_TV, userScope = first)
            val requested = java.util.concurrent.CopyOnWriteArrayList<String>()
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") }, { item ->
                requested += item.id
                PlayingMedia(item, url, CatalogType.LIVE_TV, userScope = second)
            }, saveCombination = { _, _ -> })
            val brightness = host.window.attributes.screenBrightness
            try {
                runBlocking {
                    for (gesture in PlayerSwipeGesture.entries) PlayerGesturePreferences.setSwipe(context, first, gesture, true)
                    PlayerGesturePreferences.setPinchToZoom(context, first, true)
                }
                // The app has first selected, but this playback lease belongs to second.
                host.openGroup(live, companion, env)
                val originalScale = scale(host)
                host.swipe(.1f)
                host.swipe(.9f, downward = true)
                assertNull(label("Volume"))
                host.swipe(.5f, start = .6f)
                assertNull(label("Close channel picker"))
                assertEquals(brightness, host.window.attributes.screenBrightness, .001f)
                pinch(host)
                assertEquals(originalScale, scale(host), .01f)
                assertNull(label("Show all"))
                host.videoTouch(.5f)
                press("Gestures")
                press("Brightness")
                await("Brightness saved to the playing viewer") { PlayerGesturePreferences.swipes(context, second).brightness }
                assertFalse(PlayerGesturePreferences.swipes(context, second).volume)
                press("Channels and episodes")
                await("Channels enabled") { PlayerGesturePreferences.swipes(context, second).channels }
                press("Close gestures")
                await("Gesture dialog dismissed") { label("Show all") != null }
                press("Hide controls")
                await("Video visible without toolbar") { label("Show all") == null }
                host.swipe(.1f, downward = true)
                await("Left side adjusts brightness") { label("Brightness") != null }
                assertNotEquals(brightness, host.window.attributes.screenBrightness)
                await("Brightness feedback clears") { label("Brightness") == null }
                host.swipe(.9f, downward = true)
                assertNull(label("Volume"))
                host.swipe(.5f, start = .78f)
                assertNull(label("Close channel picker"))
                host.swipe(.5f, start = .60f)
                await("Swipe up opens live picker") { label("Close channel picker") != null }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Picker gives back the toolbar") { label("Show all") != null }
                press("Hide controls")
                await("Hidden controls stay out of the way") { label("Show all") == null }
                host.videoTouch(.86f)
                SystemClock.sleep(65)
                host.videoTouch(.86f)
                await("Double tap skips channel already playing in other pane") {
                    requested == listOf("live-2") && label("Live 2") != null
                }
                runBlocking {
                    PlayerGesturePreferences.setSwipe(context, second, PlayerSwipeGesture.VOLUME, true)
                    PlayerGesturePreferences.setPinchToZoom(context, second, true)
                }
                host.swipe(.9f, downward = true)
                await("Volume feedback shown") { label("Volume") != null }
                await("Volume feedback clears") { label("Volume") == null }
                pinch(host)
                await("Opted-in pinch scales the selected video") { scale(host) > originalScale + .1f }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Returning to grid resets pinch") { scale(host) == 1f && label("Enlarge") != null }
                host.swipe(.5f, start = .60f)
                assertNull(label("Close channel picker"))
                assertEquals(listOf("live-2"), requested)
            } finally {
                main { host.window.attributes = host.window.attributes.apply { screenBrightness = brightness } }
                runBlocking {
                    for (viewer in listOf(first, second)) {
                        PlayerGesturePreferences.setPinchToZoom(context, viewer, false)
                        for (gesture in PlayerSwipeGesture.entries) PlayerGesturePreferences.setSwipe(context, viewer, gesture, false)
                    }
                }
            }
        }
    }

    @Test fun maximizedOfflinePanePausesPreviewsAndSeeksOnlyOnRelease() = fixture { host, first, _ ->
        PlaybackEngineFixtureTest().FixtureServer(videoOnly = true).use { server ->
            val url = "${server.base}/movie.mp4"
            val movie = PlayingMedia(MediaItem("movie", "Offline", null, null), url, CatalogType.MOVIES,
                userScope = first, offlinePlayback = true, progressKey = "test-offline")
            val companion = PlayingMedia(MediaItem("live", "Live channel", null, null), url, CatalogType.LIVE_TV)
            val env = MultiPlaybackEnvironment({ emptyList() }, { _, _ -> error("No browse") },
                { error("Retain live stream") }, saveCombination = { _, _ -> })
            host.openGroup(movie, companion, env)
            fun position(): Long {
                var paused = -1L
                main { playerView(host.window.decorView)?.player?.let { if (!it.playWhenReady) paused = it.currentPosition } }
                return paused
            }
            host.videoTouch(.5f)
            await("Center pauses only the maximized movie") { position() >= 0L }
            val start = position()
            val step = PlayerGesturePreferences.swipes(context, first).seekSeconds * 1000L
            host.videoTouch(.85f)
            SystemClock.sleep(65)
            host.videoTouch(.85f)
            await("Double tap uses the viewer interval") { kotlin.math.abs(position() - start - step) < 100 }
            val before = position()
            fun projectedPosition(): Float? {
                var value: Float? = null
                fun inspect(view: View) {
                    if (view is ViewRootForTest) {
                        view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).forEach { node ->
                            if ("Seek selected pane" in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()) {
                                value = node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current
                            }
                        }
                    }
                    if (view is ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
                }
                main { inspect(host.window.decorView) }
                return value
            }
            await("Slider reflects double tap") { projectedPosition()?.let { kotlin.math.abs(it - before) < 100 } == true }
            host.videoTouch(.85f, .15f, cancel = true) {
                NavigationAuditEvidence.capture("multiview-offline-seek-preview")
                await("Slider projects before release at ${projectedPosition()}") { projectedPosition() == 0f }
                assertEquals(before, position())
            }
            ins.waitForIdleSync()
            assertEquals("Cancelled drag keeps the original frame", before, position())
            await("Cancelled drag clears the projection") { projectedPosition()?.let { kotlin.math.abs(it - before) < 100 } == true }
            host.videoTouch(.85f, .15f)
            await("Left swipe commits on lift") { position() in 0..100 }
            host.videoTouch(.5f)
            await("Center resumes playback and decoded position advances") {
                var resumed = false
                main { playerView(host.window.decorView)?.player?.let { resumed = it.isPlaying && it.currentPosition > 100 } }
                resumed
            }
        }
    }

    private fun checkSwipes(sports: Boolean, engine: PlaybackEngine, easy: Boolean = false, levelsOnly: Boolean = false) = fixture { host, first, second ->
        PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val queue = (1..3).map { MediaItem("swipe-$it", "Swipe item $it", null, null) }
            val media = mutableStateOf(PlayingMedia(queue.first(), "${server.base}/movie.mp4", CatalogType.MOVIES,
                episodeQueue = queue, progressKey = "swipe", userScope = first))
            val observed = java.util.concurrent.atomic.AtomicReference(PlayerSwipeControls())
            val frames = AtomicInteger()
            val audio = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val oldVolume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val oldBrightness = host.window.attributes.screenBrightness
            fun queueOpen() = if (easy) label("Close") != null && label("Swipe item 3") != null else label("Choose what to play") != null
            try {
                main { host.setContent { CompositionLocalProvider(LocalViewerLayout provides if (easy) ViewerLayout.EASY else ViewerLayout.STANDARD) { MaterialTheme(colorScheme = NikColors) {
                    val controls = rememberPlayerSwipeControls(media.value.userScope).value
                    SideEffect { observed.set(controls) }
                    if (sports) com.nikhil.niktv.sports.player.PlayerScreen(media.value, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = engine, startFullscreen = true, onVideoFrameRendered = { frames.incrementAndGet() })
                    else PlayerScreen(media.value, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                        playbackEngine = engine, startFullscreen = true, onVideoFrameRendered = { frames.incrementAndGet() })
                } } } }
                await("$engine silent player renders") { frames.get() > 0 && host.hasWindowFocus() }
                if (levelsOnly) {
                    runBlocking {
                        PlayerGesturePreferences.setSwipe(context, first, PlayerSwipeGesture.BRIGHTNESS, true)
                        PlayerGesturePreferences.setSwipe(context, first, PlayerSwipeGesture.VOLUME, true)
                    }
                    await("Both gestures enabled") { observed.get().brightness && observed.get().volume }
                    for ((x, name) in listOf(.9f to "Volume", .1f to "Brightness")) {
                        // Move down twice so repeated events clamp to the same minimum.
                        repeat(2) {
                            host.swipe(x, downward = true)
                            await("$name appeared") { label(name) != null }
                            SystemClock.sleep(520)
                        }
                        SystemClock.sleep(650)
                        assertNull("$name disappeared after the last event", label(name))
                        host.swipe(x, downward = true, cancel = true)
                        SystemClock.sleep(150)
                        assertNull("$name cleared on cancellation", label(name))
                    }
                    return@use
                }
                val brightness = host.window.attributes.screenBrightness
                val volume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                host.swipe(.1f); host.swipe(.9f); host.swipe(.5f)
                assertEquals("Disabled brightness swipe has no effect", brightness, host.window.attributes.screenBrightness, .001f)
                assertEquals("Disabled volume swipe has no effect", volume, audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC))
                assertFalse("Disabled swipe does not open the queue", queueOpen())
                runBlocking { PlayerGesturePreferences.setSwipe(context, first, PlayerSwipeGesture.BRIGHTNESS, true) }
                await("Only brightness is enabled") { observed.get() == PlayerSwipeControls(brightness = true) }
                host.swipe(.1f)
                assertTrue("Enabled brightness adjusts the level", kotlin.math.abs(brightness - host.window.attributes.screenBrightness) > .01f)
                // Keep tablet volume at zero throughout. Exercise enabled volume only on Poco.
                if (android.os.Build.MODEL == "M2102J20SI") {
                    audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
                    runBlocking { PlayerGesturePreferences.setSwipe(context, first, PlayerSwipeGesture.VOLUME, true) }
                    await("Volume is enabled") { observed.get().volume }
                    host.swipe(.9f)
                    assertTrue("Enabled volume adjusts the level", audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) > 0)
                    audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, oldVolume, 0)
                }
                runBlocking { PlayerGesturePreferences.setSwipe(context, first, PlayerSwipeGesture.CHANNELS, true) }
                await("Queue gesture is enabled") { observed.get().channels }
                host.swipe(.5f, start = .78f)
                assertFalse("Home gesture region stays clear", queueOpen())
                host.swipe(.5f, start = .60f)
                await("Enabled swipe opens the media list") { queueOpen() }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Back closes the list") { !queueOpen() }
                main { media.value = media.value.copy(userScope = second) }
                await("A different viewer starts with every swipe disabled") { observed.get() == PlayerSwipeControls() }
                host.swipe(.5f, start = .60f)
                assertFalse(queueOpen())
            } finally {
                audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, oldVolume, 0)
                main { host.window.attributes = host.window.attributes.apply { screenBrightness = oldBrightness } }
            }
        }
    }
    @Test fun repeatedAndCancelledLevelSwipesDismiss() {
        for (sports in listOf(false, true)) for (engine in listOf(PlaybackEngine.MEDIA3, PlaybackEngine.VLC))
            checkSwipes(sports, engine, easy = !sports, levelsOnly = true)
    }

    @Test fun iptvSwipesAreIndependentAndProfileScoped() = checkSwipes(false, PlaybackEngine.MEDIA3)
    @Test fun sportsSwipesAreIndependentAndProfileScoped() = checkSwipes(true, PlaybackEngine.MEDIA3)
    @Test fun vlcIptvSwipesUseTheSameProfilePolicy() = checkSwipes(false, PlaybackEngine.VLC)
    @Test fun vlcSportsSwipesUseTheSameProfilePolicy() = checkSwipes(true, PlaybackEngine.VLC)
    @Test fun easyPlayerSwipesCanBeExplicitlyEnabled() = checkSwipes(false, PlaybackEngine.MEDIA3, easy = true)

    @Test fun swipeSettingRowsKeepFocusAndChangeOnlyTheEditedViewer() = fixture { host, first, second ->
        main { host.setContent { MaterialTheme(colorScheme = NikColors) {
            val controls by rememberPlayerSwipeControls(first)
            val scope = rememberCoroutineScope()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                PlayerSwipeSettings(controls) { gesture, enabled -> scope.launch {
                    PlayerGesturePreferences.setSwipe(context, first, gesture, enabled)
                } }
            }
        } } }
        fun row(title: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
                if (n.text?.toString() == title) return n
                for (i in 0 until n.childCount) visit(n.getChild(i))?.let { return it }
                return null
            }
            var node = visit(ins.uiAutomation.rootInActiveWindow)
            while (node != null && !node.isCheckable) node = node.parent
            return node
        }
        for ((gesture, title) in listOf(PlayerSwipeGesture.CHANNELS to "Swipe up for channels or episodes",
            PlayerSwipeGesture.BRIGHTNESS to "Swipe to change brightness", PlayerSwipeGesture.VOLUME to "Swipe to change volume")) {
            await("$title appears") { row(title) != null }
            assertTrue(requireNotNull(row(title)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("Touch enables $title") { row(title)?.isChecked == true }
            assertFalse(PlayerGesturePreferences.swipes(context, second).enabled(gesture))
            ins.setInTouchMode(false)
            assertTrue(requireNotNull(row(title)).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("$title owns focus") { row(title)?.isFocused == true }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK disables $title without moving focus") { row(title)?.isChecked == false && row(title)?.isFocused == true }
        }
        NavigationAuditEvidence.capture("profile-swipe-gesture-settings")
    }

    @Test fun profileSettingSupportsTouchAndDpadWithoutLosingFocus() = fixture { host, first, second ->
        main { host.setContent { MaterialTheme(colorScheme = NikColors) {
            CompositionLocalProvider(LocalSettingsPage provides SettingsPage.VIEWER_PORTALS) {
                Surface(Modifier.fillMaxSize()) { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    ViewerProfileSettings(first.profileId, emptyList())
                } }
            }
        } } }
        fun row(): AccessibilityNodeInfo? {
            fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.text?.toString() == "Pinch to zoom") return node
                for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
                return null
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            var node = find(ins.uiAutomation.rootInActiveWindow)
            repeat(8) { if (node?.isCheckable == true) return node; node = node?.parent }
            return null
        }
        await("Actual profile setting is rendered") { row() != null && host.hasWindowFocus() }
        assertFalse(requireNotNull(row()).isChecked)
        fun screenshot(name: String) {
            ins.waitForIdleSync()
            ins.uiAutomation.takeScreenshot()?.let { bitmap ->
                File(context.cacheDir, name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
        }
        screenshot("profile-pinch-unfocused.png")
        val bounds = Rect().also { requireNotNull(row()).getBoundsInScreen(it) }
        ins.setInTouchMode(true)
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            try { ins.sendPointerSync(event) } finally { event.recycle() }
        }
        await("Touch enables only this viewer") { PlayerGesturePreferences.pinchToZoom(context, first) && row()?.isChecked == true }
        assertFalse(PlayerGesturePreferences.pinchToZoom(context, second))
        ins.setInTouchMode(false)
        assertTrue(requireNotNull(row()).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("Row has D-pad focus") { row()?.isFocused == true }
        screenshot("profile-pinch-focused.png")
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        await("D-pad OK disables the same viewer") { !PlayerGesturePreferences.pinchToZoom(context, first) && row()?.isChecked == false }
        assertTrue("Toggling retains focus", row()?.isFocused == true)
        screenshot("profile-pinch-focused-off.png")
    }
}
