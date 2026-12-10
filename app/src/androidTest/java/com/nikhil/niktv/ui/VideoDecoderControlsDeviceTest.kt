package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.ViewerLayout
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Production controls and real local decoding; no subscription, history or production data. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoDecoderControlsDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext
    private val headlessVideoOnly get() = InstrumentationRegistry.getArguments().getString("headlessVideoOnly")
        .equals("true", ignoreCase = true) && context.isTvLikeDevice(context.resources.configuration)
    private fun main(block: () -> Unit) = ins.runOnMainSync(block)
    private fun await(message: String, timeoutMillis: Long = 10_000, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMillis
        while (!test() && SystemClock.uptimeMillis() < end) SystemClock.sleep(30)
        assertTrue(message, test())
    }
    private fun root(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        return ins.uiAutomation.rootInActiveWindow
    }
    private fun find(label: String, prefix: Boolean = false): AccessibilityNodeInfo? {
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            node ?: return null
            if (listOf(node.text?.toString(), node.contentDescription?.toString()).any {
                if (prefix) it?.startsWith(label) == true else it == label }) return node
            for (i in 0 until node.childCount) walk(node.getChild(i))?.let { return it }
            return null
        }
        return walk(root())
    }
    private fun button(label: String): AccessibilityNodeInfo? {
        var node = find(label)
        repeat(8) { if (node?.isClickable == true) return node; node = node?.parent }
        return null
    }
    private fun <T> activeCompose(read: (List<SemanticsNode>) -> T): T {
        var result: Any? = null
        main {
            val nodes = mutableListOf<SemanticsNode>()
            fun visit(view: View) {
                if (view is ViewRootForTest) nodes += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
            result = read(nodes)
        }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
    private fun labels(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun present(label: String, prefix: Boolean = false): Boolean =
        if (Build.VERSION.SDK_INT in 29..32) activeCompose { nodes -> nodes.any { node ->
            labels(node).any { if (prefix) it.startsWith(label) else it == label }
        } } else find(label, prefix) != null
    private fun focused(label: String): Boolean {
        if (Build.VERSION.SDK_INT in 29..32) return activeCompose { nodes -> nodes.any {
            it.config.getOrNull(SemanticsProperties.Focused) == true && label in labels(it)
        } }
        var node = find(label)
        repeat(8) { if (node?.isFocused == true) return true; node = node?.parent }
        return false
    }
    private fun focusedLabel(): String? {
        if (Build.VERSION.SDK_INT in 29..32) return activeCompose { nodes ->
            nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let { labels(it).firstOrNull() }
        }
        fun label(node: AccessibilityNodeInfo?): String? {
            node ?: return null
            node.contentDescription?.toString()?.let { return it }
            node.text?.toString()?.let { return it }
            for (i in 0 until node.childCount) label(node.getChild(i))?.let { return it }
            return null
        }
        fun focusedNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            node ?: return null
            if (node.isFocused) return node
            for (i in 0 until node.childCount) focusedNode(node.getChild(i))?.let { return it }
            return null
        }
        // Android's cached findFocus result can lag behind Compose virtual-node focus.
        return label(focusedNode(root()))
    }
    private fun key(code: Int) = ins.sendKeyDownUpSync(code)
    private fun activate(label: String, onFocused: () -> Unit = {}) {
        await("Reachable $label") { present(label) }
        ins.setInTouchMode(false)
        if (Build.VERSION.SDK_INT in 29..32) assertTrue(activeCompose { nodes ->
            nodes.firstOrNull { label in labels(it) && it.config.getOrNull(SemanticsActions.RequestFocus) != null }
                ?.config?.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() == true
        }) else assertTrue(requireNotNull(button(label)).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("Focused $label") { focused(label) }
        onFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
    }
    private fun screenshot(name: String) {
        ins.waitForIdleSync()
        ins.uiAutomation.takeScreenshot()?.let { bitmap ->
            File(context.cacheDir, name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    private fun assertFocusedAcrossRenderedFrames(host: ComponentActivity, label: String) {
        repeat(8) {
            val rendered = CountDownLatch(1)
            var observer: ViewTreeObserver? = null
            val listener = ViewTreeObserver.OnPreDrawListener { rendered.countDown(); true }
            main {
                val decor = host.window.decorView
                observer = decor.viewTreeObserver
                observer!!.addOnPreDrawListener(listener)
                decor.postInvalidateOnAnimation()
            }
            val drew = try { rendered.await(1, TimeUnit.SECONDS) } finally {
                main { observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener) }
            }
            assertTrue("The real player renders the next frame", drew)
            assertTrue("Opening work never reclaims focus from $label", focused(label))
        }
    }
    private fun awaitPausedVideo(host: ComponentActivity, engine: PlaybackEngine, frames: AtomicInteger,
        message: String, sports: Boolean = false, focusReady: () -> Boolean = { true }) {
        if (engine != PlaybackEngine.VLC) {
            await(message, 25_000) { host.hasWindowFocus() && frames.get() > 0 && focusReady() }
            return
        }
        var native: PausedVlcFrameTestProbe.Snapshot? = null
        var sampledAt = 0L
        try {
            await(message, 25_000) {
                if (host.hasWindowFocus() && SystemClock.uptimeMillis() - sampledAt >= 250L) {
                    sampledAt = SystemClock.uptimeMillis()
                    native = PausedVlcFrameTestProbe.read(host, sports)
                }
                host.hasWindowFocus() && native?.ready == true && focusReady()
            }
        } finally {
            println("Paused VLC readiness: $native; callbackFrames=${frames.get()}")
        }
    }
    private fun recordNativeFocus(host: ComponentActivity) = main {
        fun identity(view: View?) = view?.let { "${it.javaClass.simpleName}@${System.identityHashCode(it)}" } ?: "none"
        println("Player native focus: window=${host.hasWindowFocus()} owner=${identity(host.window.decorView.findFocus())}")
        fun visit(view: View) {
            if (view is PlayerView || view is org.videolan.libvlc.util.VLCVideoLayout) {
                println("Player native surface: view=${identity(view)} hasFocus=${view.hasFocus()} focused=${view.isFocused} " +
                    "focusable=${view.isFocusable} touch=${view.isInTouchMode}")
            }
            if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
        }
        visit(host.window.decorView)
    }

    @Test fun pausedOpeningRetainsSettingsAndItsFirstLeftAcrossPortalsAndPlayers() {
        check(context.packageName.endsWith(".regression"))
        val audio = requireNotNull(context.getSystemService(android.media.AudioManager::class.java))
        val previousVolume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
        try {
            for (sports in listOf(false, true)) for (engine in listOf(PlaybackEngine.MEDIA3, PlaybackEngine.VLC))
                PlaybackEngineFixtureTest().FixtureServer(videoOnly = headlessVideoOnly).use { server ->
                    val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
                    val frames = AtomicInteger()
                    val unwantedPlay = AtomicInteger()
                    val focusEvents = CopyOnWriteArrayList<String>()
                    ins.uiAutomation.setOnAccessibilityEventListener { event ->
                        if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                            val node = event.source
                            focusEvents += (node?.contentDescription ?: node?.text ?: event.text.joinToString()).toString()
                        }
                    }
                    try {
                        val media = PlayingMedia(MediaItem("opening-$sports-$engine", "Paused opening fixture", null, null),
                            "${server.base}/movie.mp4", CatalogType.MOVIES,
                            progressKey = "opening-$sports-$engine", resumePositionMillis = 12_000, playWhenReady = false)
                        main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                            if (sports) com.nikhil.niktv.sports.player.PlayerScreen(media, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                                playbackEngine = engine, controlsTimeoutSeconds = 0, startFullscreen = true,
                                onPlaybackIntentChanged = { if (it) unwantedPlay.incrementAndGet() },
                                onVideoFrameRendered = { frames.incrementAndGet() })
                            else PlayerScreen(media, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                                playbackEngine = engine, controlsTimeoutSeconds = 0, startFullscreen = true,
                                onPlaybackIntentChanged = { if (it) unwantedPlay.incrementAndGet() },
                                onVideoFrameRendered = { frames.incrementAndGet() })
                        } } }
                        awaitPausedVideo(host, engine, frames, "$sports/$engine renders its genuinely paused local video", sports = sports)
                        ins.setInTouchMode(true)
                        val point = FloatArray(2)
                        main {
                            val view = host.window.decorView
                            val origin = IntArray(2).also(view::getLocationOnScreen)
                            point[0] = origin[0] + view.width * .5f
                            point[1] = origin[1] + view.height * .4f
                        }
                        val down = SystemClock.uptimeMillis()
                        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point[0], point[1], 0)
                            try { ins.sendPointerSync(event) } finally { event.recycle() }
                        }
                        // No settling delay: accessibility/remote activation of a
                        // real control must beat an unfinished opening handoff.
                        activate("More controls") { focusEvents.clear() }
                        await("$sports/$engine opens Settings on its actual trigger") { focused("Hide extra controls") }
                        key(KeyEvent.KEYCODE_DPAD_LEFT)
                        await("The first Left enters the adjacent setting") {
                            focusedLabel()?.let { it !in listOf("Hide extra controls", "Play", "Pause", "Back") } == true
                        }
                        val adjacent = requireNotNull(focusedLabel())
                        assertFocusedAcrossRenderedFrames(host, adjacent)
                        assertFalse("No Play/Pause focus callback occurs after Settings is claimed",
                            focusEvents.any { it == "Play" || it == "Pause" })
                        assertEquals("Opening Settings never starts paused playback", 0, unwantedPlay.get())
                        NavigationAuditEvidence.capture("paused-opening-settings-$sports-${engine.name.lowercase()}")
                        key(KeyEvent.KEYCODE_BACK)
                        await("Back collapses Settings onto its trigger") { focused("More controls") && !present("Hide extra controls") }
                        key(KeyEvent.KEYCODE_BACK)
                        await("The next Back hides controls") { !present("More controls") }
                    } catch (failure: Throwable) {
                        recordNativeFocus(host)
                        NavigationAuditEvidence.capture("paused-opening-failure-$sports-${engine.name.lowercase()}")
                        throw failure
                    } finally {
                        ins.uiAutomation.setOnAccessibilityEventListener(null)
                        main { host.finish() }
                    }
                }
        } finally { audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, previousVolume, 0) }
    }

    @Test fun embeddedStartupRetainsChannelFocusAndDpadExplicitlyEntersTransport() {
        check(context.packageName.endsWith(".regression"))
        val audio = requireNotNull(context.getSystemService(android.media.AudioManager::class.java))
        val previousVolume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
        try {
        for (engine in listOf(PlaybackEngine.MEDIA3, PlaybackEngine.VLC))
            PlaybackEngineFixtureTest().FixtureServer(videoOnly = headlessVideoOnly).use { server ->
                val host = ins.startActivitySync(Intent(context, LandscapeSearchFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
                val frames = AtomicInteger()
                val dismissRequest = mutableIntStateOf(0)
                val appliedDismissRequest = AtomicInteger(-1)
                try {
                    ins.setInTouchMode(false)
                    val media = PlayingMedia(MediaItem("embedded-$engine", "Embedded opening fixture", null, null),
                        "${server.base}/movie.mp4", CatalogType.MOVIES,
                        progressKey = "embedded-$engine", resumePositionMillis = 12_000, playWhenReady = false)
                    main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                        val channel = remember { FocusRequester() }
                        Column(Modifier.fillMaxSize().initialFocusEntry(channel)) {
                            Button(onClick = {}, modifier = Modifier.focusRequester(channel)) { Text("Fixture channel") }
                            val requestedDismiss = dismissRequest.intValue
                            PlayerScreen(media, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                                modifier = Modifier.weight(1f).fillMaxSize(), embeddedMode = true,
                                embeddedControlsDismissRequest = requestedDismiss,
                                playbackEngine = engine, controlsTimeoutSeconds = 0,
                                onVideoFrameRendered = { frames.incrementAndGet() })
                            SideEffect { appliedDismissRequest.set(requestedDismiss) }
                        }
                    } } }
                    awaitPausedVideo(host, engine, frames,
                        "$engine leaves the actual channel row focused through its first video frame") { focused("Fixture channel") }
                    assertFocusedAcrossRenderedFrames(host, "Fixture channel")
                    // Browsing dismisses the embedded controls before a later
                    // genuine Down enters the native video focus bridge.
                    main { dismissRequest.intValue = 1 }
                    await("Browsing retains the channel and hides embedded controls") {
                        appliedDismissRequest.get() == 1 && focused("Fixture channel") && !present("More controls")
                    }
                    assertFocusedAcrossRenderedFrames(host, "Fixture channel")
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("One real Down from the channel reaches the paused transport") {
                        focused("Play") && present("More controls")
                    }
                    assertFocusedAcrossRenderedFrames(host, "Play")
                    NavigationAuditEvidence.capture("embedded-opening-handoff-${engine.name.lowercase()}")
                    key(KeyEvent.KEYCODE_BACK)
                    await("Embedded Back hides controls without scheduling another handoff") { !present("More controls") }
                } catch (failure: Throwable) {
                    recordNativeFocus(host)
                    NavigationAuditEvidence.capture("embedded-opening-failure-${engine.name.lowercase()}")
                    throw failure
                } finally { main { host.finish() } }
            }
        } finally { audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, previousVolume, 0) }
    }

    @Test fun easyPlayerShowsSimpleChannelListFromButton() {
        check(context.packageName.endsWith(".regression"))
        val audio = requireNotNull(context.getSystemService(android.media.AudioManager::class.java))
        val originalVolume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
        try {
            for (engine in listOf(PlaybackEngine.MEDIA3, PlaybackEngine.VLC)) PlaybackEngineFixtureTest()
                .FixtureServer(videoOnly = headlessVideoOnly).use { server ->
                val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackFixtureHostActivity
                try {
                    val one = MediaItem("one", "First fixture channel", null, null)
                    val two = MediaItem("two", "Second fixture channel", null, null)
                    val selected = java.util.concurrent.atomic.AtomicReference<String?>(null)
                    val frames = AtomicInteger()
                    // No HDMI audio sink exists during an explicitly headless
                    // TV UI run. Keep the real AV/HLS fixture as the default.
                    val media = PlayingMedia(one, "${server.base}/${if (headlessVideoOnly) "movie.mp4" else "live-dvr"}", CatalogType.LIVE_TV,
                        episodeQueue = listOf(one, two), progressKey = "easy-player-${engine.name}",
                        playbackFormat = if (headlessVideoOnly) "MP4" else "HLS")
                    main {
                        host.setContent {
                            MaterialTheme(colorScheme = NikColors) {
                                CompositionLocalProvider(LocalViewerLayout provides ViewerLayout.EASY) {
                                    PlayerScreen(media, {}, {}, {}, {}, {}, {}, { _, _, _ -> },
                                        onPlayQueueItem = { item, _ -> selected.set(item.id) },
                                        playbackEngine = engine, controlsTimeoutSeconds = 0, startFullscreen = true,
                                        onVideoFrameRendered = { frames.incrementAndGet() })
                                }
                            }
                        }
                    }
                    await("Easy $engine player renders the local stream", 25_000) { host.hasWindowFocus() && frames.get() > 0 }
                    ins.setInTouchMode(true)
                    val point = FloatArray(2)
                    main {
                        val view = host.window.decorView
                        val origin = IntArray(2).also(view::getLocationOnScreen)
                        point[0] = origin[0] + view.width * .5f
                        point[1] = origin[1] + view.height * .4f
                    }
                    val down = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point[0], point[1], 0)
                        try { ins.sendPointerSync(event) } finally { event.recycle() }
                    }
                    await("Easy $engine player has a Channels button") { button("Channels") != null }
                    assertFalse(present("Programme guide"))
                    assertFalse(present("Record live TV"))
                    activate("More controls")
                    await("The Easy settings ribbon retains its trigger on opening") { focused("Hide extra controls") }
                    assertFalse(present("Playback information"))
                    activate("Hide extra controls")
                    await("The Easy settings ribbon closes") { focused("More controls") }
                    activate("Channels")
                    await("The button opens a list with the playing channel focused") {
                        present("Playing") && focused("First fixture channel") && present("Close")
                    }
                    assertFalse(present("Tiles"))
                    NavigationAuditEvidence.capture("easy-player-channels-${engine.name.lowercase()}")
                    key(KeyEvent.KEYCODE_BACK)
                    await("Back returns to the Channels button") { !present("Close") && focused("Channels") }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("The list reopens on the playing channel") { focused("First fixture channel") }
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("D-pad moves to the next channel") { focused("Second fixture channel") }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Selecting another channel plays the selected item") { selected.get() == two.id }
                } catch (failure: AssertionError) {
                    NavigationAuditEvidence.capture("easy-player-failure-${engine.name.lowercase()}")
                    throw failure
                } finally {
                    main { host.finish() }
                }
            }
        } finally {
            audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, originalVolume, 0)
        }
    }
    private fun verify(sports: Boolean, requested: Boolean = false) {
        check(context.packageName.endsWith(".regression"))
        val previous = VideoDecoderPreferences.read(context)
        VideoDecoderPreferences.save(context, VideoDecoderMode.AUTO)
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackFixtureHostActivity
        val refreshes = AtomicInteger()
        val frames = AtomicInteger()
        val focusEvents = CopyOnWriteArrayList<String>()
        ins.uiAutomation.setOnAccessibilityEventListener { event ->
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                val node = event.source
                focusEvents += (node?.contentDescription ?: node?.text ?: event.text.joinToString()).toString()
            }
        }
        fun player(): Player? {
            var result: Player? = null
            main {
                fun walk(view: View) {
                    if (view is PlayerView) result = view.player
                    if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
                }
                walk(host.window.decorView)
            }
            return result
        }
        fun position(): Long { val current = player(); var at = 0L; main { at = current?.currentPosition ?: 0L }; return at }
        fun assertIntent() { val current = requireNotNull(player()); main { assertEquals("A decoder change preserves play/pause intent", requested, current.playWhenReady) } }
        try { PlaybackEngineFixtureTest().FixtureServer(videoOnly = headlessVideoOnly).use { server ->
            val media = PlayingMedia(MediaItem("decoder-controls", "Decoder controls fixture", null, null),
                "${server.base}/movie.mp4", CatalogType.MOVIES, progressKey = "decoder-controls-$sports",
                resumePositionMillis = 12_000, playWhenReady = requested)
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                if (sports) com.nikhil.niktv.sports.player.PlayerScreen(media, {}, { refreshes.incrementAndGet() }, {}, {}, {}, {}, { _, _, _ -> },
                    playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true,
                    onVideoFrameRendered = { frames.incrementAndGet() })
                else PlayerScreen(media, {}, { refreshes.incrementAndGet() }, {}, {}, {}, {}, { _, _, _ -> },
                    playbackEngine = PlaybackEngine.MEDIA3, controlsTimeoutSeconds = 0, startFullscreen = true,
                    onVideoFrameRendered = { frames.incrementAndGet() })
            } } }
            await("Local paused video renders") { host.hasWindowFocus() && frames.get() > 0 && position() >= 12_000 }
            assertIntent()
            // Fullscreen starts with its controls hidden. A central tap reveals them.
            val point = FloatArray(2)
            main { point[0] = host.window.decorView.width * .5f; point[1] = host.window.decorView.height * .4f }
            ins.setInTouchMode(true)
            val down = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point[0], point[1], 0)
                try { ins.sendPointerSync(event) } finally { event.recycle() }
            }
            activate("More controls")
            await("Settings retains focus when its row opens") { focused("Hide extra controls") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left enters the adjacent settings action") { focusedLabel() != null && !focused("Hide extra controls") }
            // Settings is at the row's right edge. Traverse Left through the
            // adjacent actions, including the phone's horizontally scrolled row.
            for (step in 0 until 20) {
                if (focused("Video decoder")) break
                // Accessibility node instances can be refreshed in place; capture an immutable label.
                val prior = focusedLabel()
                assertFalse("Decoder must appear before the end of the settings row", focused("Hide extra controls"))
                key(KeyEvent.KEYCODE_DPAD_LEFT)
                await("Left advances the focused settings action from $prior") {
                    focusedLabel()?.let { it != prior } == true
                }
            }
            await("Decoder is reachable through the scrolling settings row") { focused("Video decoder") }
            activate("Video decoder")
            await("Auto is initially focused and actual decoder is shown") { focused("Auto") && present("Current: Hardware", true) }
            screenshot("decoder-$sports-auto.png")
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Hardware without applying it") { focused("Hardware") }
            assertEquals(VideoDecoderMode.AUTO, VideoDecoderPreferences.read(context))
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Software") { focused("Software") }
            val original = player()
            val beforeChange = position()
            focusEvents.clear()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Software mode replaces the decoder and restores its trigger") {
                VideoDecoderPreferences.read(context) == VideoDecoderMode.SOFTWARE && player() !== original && focused("Video decoder") && frames.get() >= 2
            }
            assertIntent()
            assertTrue("Resume position is preserved", kotlin.math.abs(position() - beforeChange) < 1_500)
            assertFalse("No Back/Home/Play focus flash", focusEvents.any { it in listOf("Back", "Home", "Play", "Pause") })
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Software is selected and actual software codec is displayed") { focused("Software") && present("Current: Software", true) }
            screenshot("decoder-$sports-software.png")
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Hardware is reachable") { focused("Hardware") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Hardware selection returns focus and renders") { focused("Video decoder") && VideoDecoderPreferences.read(context) == VideoDecoderMode.HARDWARE && frames.get() >= 3 }
            assertIntent()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Actual hardware decoder is restored") { focused("Hardware") && present("Current: Hardware", true) }
            screenshot("decoder-$sports-hardware.png")
            key(KeyEvent.KEYCODE_BACK)
            await("Dismiss returns directly to Decoder") { focused("Video decoder") }
            assertEquals("Decoder changes never refresh/re-authenticate the stream", 0, refreshes.get())
        } } catch (error: Throwable) {
            screenshot("decoder-$sports-failure.png")
            val native = player()
            var playback = "no native player"
            main { native?.let { playback = "state=${it.playbackState} playing=${it.isPlaying} requested=${it.playWhenReady} " +
                "position=${it.currentPosition} duration=${it.duration} error=${it.playerError?.errorCodeName} frames=${frames.get()}" } }
            throw AssertionError("${error.message}; actual focus=${focusedLabel()}; playback=$playback; events=${focusEvents.takeLast(12)}", error)
        }
        finally {
            ins.uiAutomation.setOnAccessibilityEventListener(null)
            main { host.finish() }
            VideoDecoderPreferences.save(context, previous)
        }
    }
    @Test fun iptvDecoderSwitchPreservesPositionPauseAndFocus() = verify(false)
    @Test fun iptvDecoderSwitchPreservesPlayingIntent() = verify(false, requested = true)
    @Test fun sportsDecoderSwitchPreservesPositionPauseAndFocus() = verify(true)
}
