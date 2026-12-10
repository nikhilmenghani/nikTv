package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceView
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.*
import com.nikhil.niktv.model.MediaItem as NikItem
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import org.videolan.libvlc.util.VLCVideoLayout

/** Inject the observed parser classification over a silent loopback movie; no provider lookup. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AutoContainerPlayerFallbackDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = ins.runOnMainSync(block)
    private fun await(label: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 20000
        while (SystemClock.uptimeMillis() < until) { if (check()) return; SystemClock.sleep(50) }
        NavigationAuditEvidence.capture("auto-container-failure")
        assertTrue(label, check())
    }
    @Test fun autoContainerFallbackRetainsPlayingClockAcrossIptvAndSports() = exercise(true)
    @Test fun autoContainerFallbackRetainsPausedClockAcrossIptvAndSports() = exercise(false)
    private fun exercise(requested: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        (ins.targetContext.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager)
            .setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
        ins.setInTouchMode(false)
        for (sports in listOf(false, true)) PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            val retried = AtomicInteger(); val reauthenticated = AtomicInteger(); val preferences = AtomicInteger()
            val observedIntent = AtomicInteger(-1)
            val rendered = AtomicInteger()
            var native: ExoPlayer? = null
            fun player(): ExoPlayer? {
                var found: ExoPlayer? = null
                main {
                    fun visit(v: View) {
                        if (v is PlayerView) found = v.player as? ExoPlayer
                        if (v is ViewGroup) repeat(v.childCount) { visit(v.getChildAt(it)) }
                    }
                    visit(host.window.decorView)
                }
                return found
            }
            // Read the current Compose owner directly. Accessibility can still report
            // only the outgoing fullscreen root while the engine surface is replaced.
            fun labels(focusedOnly: Boolean = false): List<String> {
                val result = mutableListOf<String>()
                main {
                    fun visit(v: View) {
                        if (v is ViewRootForTest) v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).forEach { n ->
                            if (!focusedOnly || n.config.getOrNull(SemanticsProperties.Focused) == true)
                                result += n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        }
                        if (v is ViewGroup) repeat(v.childCount) { visit(v.getChildAt(it)) }
                    }
                    visit(host.window.decorView)
                }
                return result
            }
            fun showControls() {
                await("Replacement host owns its resumed window") {
                    var ready = false
                    main { ready = host.hasWindowFocus() && host.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
                    ready
                }
                val deadline = SystemClock.uptimeMillis() + 3000L
                while (SystemClock.uptimeMillis() < deadline && labels().none { it == "Pause" || it == "Play" }) {
                    val point = FloatArray(2)
                    main {
                        val view = host.window.decorView
                        val location = IntArray(2).also(view::getLocationOnScreen)
                        point[0] = location[0] + view.width * .5f
                        point[1] = location[1] + view.height * .4f
                    }
                    val now = SystemClock.uptimeMillis()
                    for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(now, now, action, point[0], point[1], 0)
                        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        try { assertTrue(ins.uiAutomation.injectInputEvent(event, true)) }
                        finally { event.recycle() }
                    }
                    SystemClock.sleep(350L)
                }
                await("VLC controls are mounted before remote navigation") { labels().any { it == "Pause" || it == "Play" } }
            }
            fun vlcMounted(): Boolean {
                var found = false
                main {
                    fun visit(v: View) {
                        if (v is VLCVideoLayout) found = true
                        if (v is ViewGroup) repeat(v.childCount) { visit(v.getChildAt(it)) }
                    }
                    visit(host.window.decorView)
                }
                return found
            }
            fun vlcSurfaceReady(): Boolean {
                var ready = false
                main {
                    fun visit(v: View) {
                        if (v is VLCVideoLayout) {
                            val surface = v.findViewById<SurfaceView>(org.videolan.R.id.surface_video)
                            ready = surface != null && surface.width > 0 && surface.height > 0 && surface.holder.surface.isValid
                        }
                        if (v is ViewGroup) repeat(v.childCount) { visit(v.getChildAt(it)) }
                    }
                    visit(host.window.decorView)
                }
                return ready
            }
            try {
                val media = PlayingMedia(NikItem("container-$sports-$requested", "Container compatibility fixture", null, null),
                    server.base + "/movie.mp4", CatalogType.MOVIES, progressKey = "container-$sports-$requested",
                    resumePositionMillis = 7000, playWhenReady = !requested,
                    streamRequestHeaders = mapOf("Referer" to (server.base + "/same-source")))
                server.requiredHeaders = media.streamRequestHeaders
                main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    if (sports) com.nikhil.niktv.sports.player.PlayerScreen(media, {}, { retried.incrementAndGet() },
                        { retried.incrementAndGet() }, { reauthenticated.incrementAndGet() }, {}, {}, { _, _, _ -> },
                        playbackEngine = PlaybackEngine.AUTO, onPlaybackEngineChanged = { preferences.incrementAndGet() },
                        onPlaybackIntentChanged = { observedIntent.set(if (it) 1 else 0) },
                        onVideoFrameRendered = { rendered.incrementAndGet() },
                        controlsTimeoutSeconds = 0, startFullscreen = true)
                    else PlayerScreen(media, {}, { retried.incrementAndGet() }, { retried.incrementAndGet() },
                        { reauthenticated.incrementAndGet() }, {}, {}, { _, _, _ -> }, playbackEngine = PlaybackEngine.AUTO,
                        onPlaybackEngineChanged = { preferences.incrementAndGet() },
                        onPlaybackIntentChanged = { observedIntent.set(if (it) 1 else 0) },
                        onVideoFrameRendered = { rendered.incrementAndGet() },
                        controlsTimeoutSeconds = 0, startFullscreen = true)
                } } }
                await("Auto initially prepares Media3") {
                    native = player(); var ready = false
                    main { ready = native?.let { it.playbackState == androidx.media3.common.Player.STATE_READY && it.currentPosition >= 6500 } == true }
                    ready
                }
                // Change the user's intent after preparation: the original media still has
                // the opposite value, so rebuilding an engine from it would regress this.
                main { native!!.playWhenReady = requested }
                await("Media3 observes the updated play/pause intent before its error") {
                    observedIntent.get() == if (requested) 1 else 0
                }
                var position = 0L
                val previousFrames = rendered.get()
                main {
                    position = native!!.currentPosition
                    native!!.createMessage { _, _ -> throw ExoPlaybackException.createForSource(
                        IOException("Synthetic unsupported container: NoDeclaredBrand"),
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) }.send()
                }
                await("Auto hands the same movie to VLC") { vlcMounted() && player() == null }
                await("VLC owns a ready native video surface") { vlcSurfaceReady() }
                // A paused decoded still can be visible while LibVLC reports zero
                // displayedPictures. Requiring its playing-frame callback would
                // incorrectly require resuming the paused source to finish setup.
                if (requested) await("VLC has rendered the retained source") { rendered.get() > previousFrames }
                showControls()
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("VLC exposes its retained playback clock") {
                    labels().firstOrNull { it.startsWith("Current playback time ") }?.substringAfter("Current playback time ")
                        ?.let(::parseIntroTime)?.let { it >= position - 1500 && it <= position + 5000 } == true
                }
                await("VLC preserves play/pause intent and remote transport focus") {
                    (if (requested) "Pause" else "Play") in labels(focusedOnly = true)
                }
                assertEquals("Engine compatibility does not refresh a link", 0, retried.get())
                assertEquals("Engine compatibility does not authenticate", 0, reauthenticated.get())
                assertEquals("Auto preference is unchanged", 0, preferences.get())
                assertEquals("Both engines retain request headers", 0, server.rejected.get())
                assertTrue("Only the same media URL is requested", server.paths.all { it == "movie.mp4" })
                NavigationAuditEvidence.capture("auto-container-vlc-$sports-$requested")
            } finally { main { host.finish() } }
        }
    }
}
