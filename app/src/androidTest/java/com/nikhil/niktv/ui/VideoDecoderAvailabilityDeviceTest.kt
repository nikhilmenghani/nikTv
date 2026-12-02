package com.nikhil.niktv.ui

import android.net.Uri
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoDecoderAvailabilityDeviceTest {
    @Test fun exhaustedVideoDecodersStopAudioOnlyPlaybackAndReportOnce() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val file = File(context.cacheDir, "no-video-decoder.mp4")
        java.util.zip.ZipInputStream(ins.context.assets.open("caption-fixtures.zip")).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: error("Missing local movie fixture")
                if (entry.name.endsWith(".mp4")) {
                    file.outputStream().use { zip.copyTo(it) }; break
                }
            }
        }
        val reported = java.util.concurrent.atomic.AtomicInteger()
        var player: ExoPlayer? = null
        try {
            ins.runOnMainSync {
                val renderers = DefaultRenderersFactory(context).setMediaCodecSelector { mime, secure, tunneling ->
                    if (mime.startsWith("video/")) emptyList()
                    else MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                }
                player = ExoPlayer.Builder(context, renderers).build().apply {
                    volume = 0f
                    addListener(VideoDecoderAvailabilityGuard { reported.incrementAndGet() })
                    setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(file)))
                    prepare(); play()
                }
            }
            val until = android.os.SystemClock.uptimeMillis() + 10_000
            while (reported.get() == 0 && android.os.SystemClock.uptimeMillis() < until) Thread.sleep(50)
            assertEquals("No silent audio-only success after decoder exhaustion", 1, reported.get())
            ins.runOnMainSync { assertEquals(Player.STATE_IDLE, player!!.playbackState) }
            Thread.sleep(200)
            assertEquals("No recovery loop", 1, reported.get())
        } finally { ins.runOnMainSync { player?.release() }; file.delete() }
    }
}
