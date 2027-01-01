package com.nikhil.niktv.data

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/** Explicit functional provider smoke check; never invoked by release/deployment validation. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MovieBoxPlaybackDeviceTest {
    @Test fun movieAndEpisodeRenderAndSeekBeyondPreview() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("movieBoxSmoke") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Join the application's asynchronous credential bootstrap before headless playback.
        awaitSetupRecovery(instrumentation.targetContext)
        check(movieBoxSigningKey().isNotBlank()) { "MovieBox GitHub configuration is not available on this device." }
        val resolver = AlternateSourceResolver()
        val targets = when (InstrumentationRegistry.getArguments().getString("movieBoxTitle")) {
            "avengers" -> listOf(AlternateSourceTarget("The Avengers", false, 24428, 2012, provider = AlternateSourceProvider.MOVIEBOX))
            "ramayana" -> listOf(AlternateSourceTarget("Ramayana: Rise of a Legend", false, year = 2026, provider = AlternateSourceProvider.MOVIEBOX))
            "friends" -> listOf(AlternateSourceTarget("Friends", true, 1668, 1994, 5, 10, AlternateSourceProvider.MOVIEBOX))
            "falcon" -> {
                val episode = InstrumentationRegistry.getArguments().getString("movieBoxEpisode", "1").toInt()
                require(episode in 1..6) { "Choose an episode from season 1 (1–6)." }
                listOf(AlternateSourceTarget("The Falcon and the Winter Soldier", true, 88396, 2021, 1, episode,
                    AlternateSourceProvider.MOVIEBOX))
            }
            else -> listOf(AlternateSourceTarget("Inception", false, 27205, 2010, provider = AlternateSourceProvider.MOVIEBOX),
                AlternateSourceTarget("Breaking Bad", true, 1396, 2008, 1, 1, AlternateSourceProvider.MOVIEBOX))
        }
        val catalogue = InstrumentationRegistry.getArguments().getString("movieBoxPath") == "catalogue"
        for (target in targets) {
            val selected = if (catalogue) {
                // Exercise the same title search and selected-reference path as the tile menu.
                val item = resolver.movieBoxTitles(target.title, target.series)
                    .firstOrNull { it.title.equals(target.title, ignoreCase = true) && it.year == target.year }
                    ?: error("No exact catalogue result for ${target.title} (${target.year})")
                target.copy(movieBoxSelection = item)
            } else target
            val streams = resolver.resolve(selected)
            android.util.Log.i("NikTvMovieBoxSmoke", "MOVIEBOX_OPTIONS title=${target.title} " +
                streams.joinToString { "${it.format} ${it.height ?: 0}p" })
            val stream = streams.maxByOrNull { it.height ?: 0 }
            assertNotNull("No MovieBox stream for ${target.title}", stream)
            val chosen = stream!!
            val error = AtomicReference<String?>(null)
            lateinit var texture: SurfaceTexture
            lateinit var surface: Surface
            lateinit var player: ExoPlayer
            instrumentation.runOnMainSync {
                texture = SurfaceTexture(0).apply { setDefaultBufferSize(1920,1080) }
                surface = Surface(texture)
                val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(chosen.headers)
                player = ExoPlayer.Builder(instrumentation.targetContext)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(http)).build().apply {
                        volume = 0f
                        setVideoSurface(surface)
                        addListener(object : Player.Listener {
                            override fun onPlayerError(failure: PlaybackException) { error.set(failure.errorCodeName) }
                        })
                        setMediaItem(MediaItem.Builder().setUri(chosen.url).setMimeType(
                            if (chosen.format.equals("dash", true)) MimeTypes.APPLICATION_MPD else MimeTypes.VIDEO_MP4).build())
                        prepare(); play()
                    }
            }
            fun await(message: String, condition: () -> Boolean) {
                val deadline = SystemClock.elapsedRealtime() + 30_000
                while (SystemClock.elapsedRealtime() < deadline) {
                    error.get()?.let { fail("${target.title}: $it") }
                    var passed = false
                    instrumentation.runOnMainSync { passed = condition() }
                    if (passed) return
                    SystemClock.sleep(150)
                }
                fail("${target.title}: $message")
            }
            try {
                await("Full media did not render") { player.duration > (if (target.series) 20 * 60_000 else 3_000_000) && player.currentPosition > 1_000 &&
                    (player.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 0 }
                var previousFrames = 0
                instrumentation.runOnMainSync {
                    previousFrames = player.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                    player.seekTo(60_000)
                }
                await("Could not render beyond preview duration") { player.currentPosition >= 60_000 &&
                    (player.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > previousFrames }
                instrumentation.runOnMainSync {
                    val heights = player.currentTracks.groups.flatMap { group ->
                        (0 until group.length).map { group.getTrackFormat(it).height }.filter { it > 0 }
                    }.distinct().sorted()
                    android.util.Log.i("NikTvMovieBoxSmoke", "MOVIEBOX_TRACKS format=${chosen.format} reported=${chosen.height} heights=$heights decoded=${player.videoSize.height}")
                    android.util.Log.i("NikTvMovieBoxSmoke", "MOVIEBOX_SMOKE title=${target.title} season=${target.season ?: 0} episode=${target.episode ?: 0} durationMs=${player.duration} positionMs=${player.currentPosition} height=${player.videoFormat?.height} renderedFrames=${player.videoDecoderCounters?.renderedOutputBufferCount}")
                }
            } finally {
                instrumentation.runOnMainSync { player.release(); surface.release(); texture.release() }
            }
        }
    }
}
