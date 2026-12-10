package com.nikhil.niktv.ui

import android.graphics.Color
import android.graphics.Rect
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.videolan.libvlc.util.VLCVideoLayout

/** Read-only evidence for a paused VLC still; playing-frame counters alone are insufficient. */
internal object PausedVlcFrameTestProbe {
    data class Snapshot(val session: Boolean, val playing: Boolean?, val position: Long?, val duration: Long?,
        val viewsAttached: Boolean?, val displayedPictures: Int?, val video: Rect?, val coloredSamples: Int,
        val failure: String? = null) {
        val ready: Boolean get() = session && playing == false && viewsAttached == true &&
            duration != null && duration > 0 && video != null && coloredSamples > 30
    }

    fun read(host: ComponentActivity, sports: Boolean): Snapshot {
        val ins = InstrumentationRegistry.getInstrumentation()
        var video: Rect? = null
        ins.runOnMainSync {
            fun visit(view: View) {
                if (view is VLCVideoLayout) {
                    val surface = view.findViewById<SurfaceView>(org.videolan.R.id.surface_video)
                    if (surface != null && surface.width > 0 && surface.height > 0 && surface.holder.surface.isValid)
                        Rect().takeIf { surface.getGlobalVisibleRect(it) && it.width() > 0 && it.height() > 0 }?.let { video = it }
                }
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            visit(host.window.decorView)
        }
        val native = runCatching {
            // This is NikTV's existing session owner, not an Android private API.
            // Never replace listeners, alter playback, or expose a media URI.
            val domain = if (sports) com.nikhil.niktv.sports.player.VlcPlaybackSession::class.java else VlcPlaybackSession::class.java
            val owner = domain.getDeclaredField("owner").apply { isAccessible = true }
                .get(null) as AtomicReference<*>
            owner.get()
        }.getOrElse { return Snapshot(false, null, null, null, null, null, video, 0, it.javaClass.simpleName) }
            ?: return Snapshot(false, null, null, null, null, null, video, 0)
        val dispatcher = if (sports) com.nikhil.niktv.sports.player.NativePlaybackWorker.dispatcher else NativePlaybackWorker.dispatcher
        return runCatching { runBlocking { withContext(dispatcher) {
            val player = if (sports) (native as com.nikhil.niktv.sports.player.VlcPlaybackSession).player
                else (native as VlcPlaybackSession).player
            val pictures = player.media?.let { media ->
                try { media.stats?.displayedPictures } finally { media.release() }
            }
            Snapshot(true, player.isPlaying, player.time, player.length,
                player.vlcVout.areViewsAttached(), pictures, video, 0)
        } } }.getOrElse { Snapshot(true, null, null, null, null, null, video, 0, it.javaClass.simpleName) }
            .let { it.copy(coloredSamples = video?.let(::coloredSamples) ?: 0) }
    }

    private fun coloredSamples(video: Rect): Int {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return 0
        return try {
            var colored = 0
            // The same silent testsrc colour proof used by AlternatePlayerSwitch,
            // scoped to VLC's actual video surface and away from UI controls.
            for (y in 0 until 8) for (x in 0 until 12) {
                val px = (video.left + video.width() * (.20f + x * .05f)).toInt().coerceIn(0, bitmap.width - 1)
                val py = (video.top + video.height() * (.24f + y * .045f)).toInt().coerceIn(0, bitmap.height - 1)
                val pixel = bitmap.getPixel(px, py)
                val components = intArrayOf(Color.red(pixel), Color.green(pixel), Color.blue(pixel))
                if (components.max() > 120 && components.max() - components.min() > 80) colored++
            }
            colored
        } finally { bitmap.recycle() }
    }
}
