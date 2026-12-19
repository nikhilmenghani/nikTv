package com.nikhil.niktv.ui

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.concurrent.atomic.AtomicInteger

/** Use an isolated, silent loopback stream with a deliberately starved first engine. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AutoStartupTimeoutDeviceTest {
    @Test fun media3ToVlc() = exercise(false)
    @Test fun vlcToMedia3() = exercise(true)

    @Test fun twoTimeoutsStopAfterOneHandoff() = exercise(false, failBoth = true)

    private fun exercise(vlcFirst: Boolean, failBoth: Boolean = false) {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val key = "timeout-$vlcFirst"
        val prefs = context.getSharedPreferences("player_engine_fallbacks", Context.MODE_PRIVATE)
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        fun mounted(vlc: Boolean): Boolean {
            fun visit(view: View): Boolean {
                if (if (vlc) view is VLCVideoLayout else view is PlayerView) return true
                return view is ViewGroup && (0 until view.childCount).any { visit(view.getChildAt(it)) }
            }
            var found = false
            ins.runOnMainSync { found = visit(host.window.decorView) }
            return found
        }
        fun await(label: String, millis: Long, check: () -> Boolean) {
            val until = SystemClock.elapsedRealtime() + millis
            while (SystemClock.elapsedRealtime() < until) {
                if (check()) return
                SystemClock.sleep(75)
            }
            fail(label)
        }
        try {
            prefs.edit().putInt("mtk:$key", if (vlcFirst) 2 else 0).apply()
            PlaybackEngineFixtureTest().FixtureServer(videoOnly = true).use { server ->
                val media = PlayingMedia(MediaItem(key, "Timeout fixture", null, null),
                    server.base + "/movie.mp4", CatalogType.MOVIES, progressKey = key)
                val frames = AtomicInteger()
                val unexpected = AtomicInteger()
                val failures = AtomicInteger()
                server.trickleBody = { true }
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    PlayerScreen(media, {}, { unexpected.incrementAndGet() }, { unexpected.incrementAndGet() },
                        { unexpected.incrementAndGet() }, {}, {}, { _, _, _ -> }, playbackEngine = PlaybackEngine.AUTO,
                        onPlaybackEngineChanged = { unexpected.incrementAndGet() },
                        onTerminalPlaybackFailure = { failures.incrementAndGet() },
                        onVideoFrameRendered = { frames.incrementAndGet() }, startFullscreen = true)
                } } }
                await("First engine mounted", 8000) { mounted(vlcFirst) && server.paths.isNotEmpty() }
                SystemClock.sleep(15000)
                assertEquals(0, frames.get())
                assertTrue(mounted(vlcFirst))
                server.trickleBody = { failBoth }
                await("Switched engines on timeout", 18000) { mounted(!vlcFirst) }
                if (failBoth) {
                    await("Second timeout surfaced", 26000) { failures.get() > 0 }
                    assertEquals(1, failures.get())
                    assertTrue("No switch back", mounted(!vlcFirst))
                } else {
                    await("Replacement rendered video", 12000) { frames.get() > 0 }
                    assertEquals(0, failures.get())
                }
                assertEquals("No retry, new authorization or preference changes", 0, unexpected.get())
            }
        } finally {
            prefs.edit().remove("mtk:$key").apply()
            ins.runOnMainSync { host.finish() }
        }
    }
}
