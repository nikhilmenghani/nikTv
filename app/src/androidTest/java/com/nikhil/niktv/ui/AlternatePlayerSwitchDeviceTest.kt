package com.nikhil.niktv.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AlternatePlayerSwitchDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        ins.uiAutomation.clearCache()
        val out = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { n ?: return; out += n; repeat(n.childCount) { visit(n.getChild(it)) } }
        visit(ins.uiAutomation.rootInActiveWindow); return out
    }
    private fun control(label: String, prefix: Boolean = false): AccessibilityNodeInfo? = nodes().firstOrNull {
        val text = it.text?.toString().orEmpty(); val description = it.contentDescription?.toString().orEmpty()
        if(prefix) text.startsWith(label) || description.startsWith(label) else text == label || description == label
    }
    private fun focused(node: AccessibilityNodeInfo?): Boolean = generateSequence(node) { it.parent }.any { it.isFocused }
    private fun await(label: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 20_000
        while(SystemClock.uptimeMillis() < until) { ins.waitForIdleSync(); if(condition()) return; SystemClock.sleep(70) }
        NavigationAuditEvidence.capture("alternate-switch-failure")
        assertTrue(label, condition())
    }
    private fun activate(requestedLabel: String, prefix: Boolean = false) {
        val label = if(requestedLabel == "More controls" && control("Hide extra controls") != null) "Hide extra controls" else requestedLabel
        await("$label is visible") { control(label, prefix) != null }
        var node = requireNotNull(control(label, prefix))
        while(!node.isFocusable && node.parent != null) node = node.parent
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("$label owns focus") { focused(control(label,prefix)) }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
    }
    private fun fixtureVideoVisible(): Boolean {
        val bitmap = ins.uiAutomation.takeScreenshot() ?: return false
        return try {
            var colored = 0
            for(y in 0 until 8) for(x in 0 until 12) {
                val color = bitmap.getPixel((bitmap.width * (.20f + x * .05f)).toInt(), (bitmap.height * (.24f + y * .045f)).toInt())
                val components = listOf(android.graphics.Color.red(color), android.graphics.Color.green(color), android.graphics.Color.blue(color))
                if(components.max() - components.min() > 80 && components.max() > 120) colored++
            }
            colored > 30
        } finally { bitmap.recycle() }
    }
    @Test fun authenticatedAlternateStreamsSwitchExoVlcMpvAndBackWithoutReselection() = runBlocking {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        (context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager)
            .setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
        ins.setInTouchMode(false)
        try { for ((path, format) in listOf("movie.mp4" to "mp4", "vod-hls" to "hls")) {
            PlaybackEngineFixtureTest().FixtureServer().use { server ->
                val headers = mapOf("Cookie" to "fixture=value", "Origin" to "https://fixture.invalid")
                server.requiredHeaders = headers
                val stream = AlternateStream("moviebox:fixture", "1080p - MovieBox", "${server.base}/$path", headers, format, 1080)
                val lease = AlternateHeaderPlaybackLease.open(stream)
                val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
                val frames = AtomicInteger(); val position = AtomicLong(); val retries = AtomicInteger()
                fun playbackPosition(): Long {
                    val elapsed = control("Current playback time ", true)?.contentDescription?.toString()?.substringAfter("Current playback time ")
                    return elapsed?.split(":")?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size in 2..3 }
                        ?.fold(0L) { total, part -> total * 60 + part }?.times(1000) ?: position.get()
                }
                var engine by mutableStateOf(PlaybackEngine.MEDIA3)
                val item = MediaItem("switch-$format", "Alternate switch fixture", null, null)
                val playing = PlayingMedia(item, lease.url, CatalogType.MOVIES, resumePositionMillis = 3_000, playWhenReady = false,
                    playbackFormat = format, progressKey = "switch-$format", profileKey = "alternate:torrents", alternateSource = AlternatePlaybackSource(
                        AlternateSourceTarget(item.title, false, provider = AlternateSourceProvider.MOVIEBOX), listOf(stream), stream.id, "alternate:torrents"))
                try {
                    ins.runOnMainSync { host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        host.setContent { MaterialTheme(colorScheme = NikColors) {
                            PlayerScreen(playing, {}, { retries.incrementAndGet() }, { retries.incrementAndGet() },
                                { retries.incrementAndGet() }, {}, {}, { _, at, _ -> position.set(at) },
                                playbackEngine = engine, onPlaybackEngineChanged = { engine = it },
                                onVideoFrameRendered = { frames.incrementAndGet() }, controlsTimeoutSeconds = 0, startFullscreen = true)
                        } }
                    }
                    await("Exo renders authenticated source") { frames.get() > 0 && playbackPosition() >= 2_500 }
                    fun choose(target: PlaybackEngine) {
                        if(control("Player: ", true) == null) {
                            if(control("More controls") == null) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                            activate("More controls")
                        }
                        val current = control("Player: ", true)
                        if(current == null) {
                            repeat(18) { if(control("Player: ", true) == null) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT) }
                        }
                        activate("Player: ", true)
                        await("Player selector opens") { control("Choose player") != null }
                        val at = playbackPosition(); val previousFrames = frames.get()
                        navigateSheetDpadTo(target.playerChoiceLabel())
                        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                        await("$target is selected and renders a new video frame") { engine == target && (if(target == PlaybackEngine.VLC) fixtureVideoVisible() else frames.get() > previousFrames) }
                        await("$target preserves the playback position") { playbackPosition() >= at - 2000 }
                        await("Engine switch returns focus to Player") { focused(control("Player: ", true)) }
                        assertEquals("Switching engine never refreshes the source", 0, retries.get())
                        NavigationAuditEvidence.capture("alternate-switch-$format-$target")
                    }
                    fun playBrieflyThenPause() {
                        if(control("Play") == null) activate("More controls")
                        val at = playbackPosition()
                        activate("Play")
                        await("The selected engine plays decoded video") { playbackPosition() > at + 800 }
                        activate("Pause")
                        await("Pause takes effect before engine switching") { control("Play") != null }
                    }
                    choose(PlaybackEngine.VLC); playBrieflyThenPause()
                    activate("Play")
                    choose(PlaybackEngine.MPV)
                    if(control("Pause") == null) activate("More controls")
                    await("A running stream stays running after switching") { control("Pause") != null }
                    activate("Pause")
                    choose(PlaybackEngine.MEDIA3); playBrieflyThenPause()
                    choose(PlaybackEngine.VLC)
                    if(control("Play") == null) activate("More controls")
                    await("Paused playback remains paused in VLC") { control("Play") != null }
                    val pausedAt = playbackPosition()
                    SystemClock.sleep(1500)
                    assertTrue("Engine switch must not autoplay paused media", playbackPosition() <= pausedAt + 1000)
                    assertEquals("All media and segment requests retain the source headers", 0, server.rejected.get())
                    assertTrue("The existing selected URL is reused", server.paths.none { it == "catalog" })
                } finally { ins.runOnMainSync { host.finish() }; lease.close() }
            }
        } } finally { ins.setInTouchMode(true) }
    }
}
