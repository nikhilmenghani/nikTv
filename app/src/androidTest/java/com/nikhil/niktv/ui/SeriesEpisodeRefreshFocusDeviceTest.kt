package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Real shared grid. No accounts, provider calls, decoders or playback.
 * Quiet mode uses app-dispatched keys and no wake flags. A sleeping Android
 * window cannot grant focus, so that capability is explicitly skipped. */
class SeriesEpisodeRefreshFocusDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val quiet get() = InstrumentationRegistry.getArguments().getString("quiet") == "true"
    private fun await(message: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (test()) return; Thread.sleep(30) }
        fail(message)
    }
    private fun key(host: ComponentActivity, key: Int) {
        if (quiet) ins.runOnMainSync {
            host.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)); host.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        } else ins.sendKeyDownUpSync(key)
        ins.waitForIdleSync()
    }
    @Test fun prependingEpisodesAndRefreshingMetadataKeepsTheSameFocusedNode() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        if (quiet) org.junit.Assume.assumeTrue(
            "Quiet D-pad validation requires an active Android window; never wake a sleeping display.",
            (ins.targetContext.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive)
        else ins.setInTouchMode(false)
        val hostName = if (quiet) "com.nikhil.niktv.ui.QuietFixtureHostActivity" else PlaybackFixtureHostActivity::class.java.name
        val host = ins.startActivitySync(Intent().setClassName(ins.targetContext.packageName, hostName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        val episodes = mutableStateOf((12 downTo 1).toList())
        val revision = mutableIntStateOf(0)
        val trace = CopyOnWriteArrayList<String>()
        val requesters = java.util.concurrent.ConcurrentHashMap<Int, FocusRequester>()
        var current = -1
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val back = remember { FocusRequester() }
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).initialFocusEntry(back)) {
                    NikTvSecondaryActionButton({}, Modifier.focusRequester(back).onFocusChanged {
                        if (it.isFocused) { current = 0; trace.add("focus:back") }
                    }) { Text("Back") }
                    val viewport = rememberSeriesEpisodeViewport("refresh-focus", 2)
                    SeriesEpisodeGrid(episodes.value, 2, viewport, key = { "episode:$it" },
                        modifier = Modifier.fillMaxWidth().height(270.dp), visibleRows = 3) { _, episode, cell ->
                        val entry = remember(episode) { requesters.getOrPut(episode) { FocusRequester() } }
                        NikTvSecondaryActionButton({}, cell.focusRequester(entry).onFocusChanged {
                            if (it.isFocused) { current = episode; trace.add("focus:$episode") }
                            else if (current == episode) trace.add("lost:$episode")
                        }) { Text("Episode $episode / metadata ${revision.intValue}") }
                    }
                }
            } } }
            await("Episode at the end of the first three rows is attached") { requesters[7] != null }
            ins.runOnMainSync { assertTrue(requesters[7]!!.requestFocus()) }
            await("Episode 7 has focus") { current == 7 }
            trace.clear()
            ins.runOnMainSync { episodes.value = listOf(13) + episodes.value; revision.intValue++ }
            ins.waitForIdleSync(); Thread.sleep(300)
            assertEquals("Refresh must preserve the actual focus owner", 7, current)
            assertFalse("Refresh must not detach the focused cell: $trace", trace.any { it == "lost:7" || it == "focus:back" })
            key(host, KeyEvent.KEYCODE_DPAD_UP)
            await("Up moves from the preserved item to episode 9") { current == 9 }
            key(host, KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down returns to episode 7") { current == 7 }
            trace.clear()
            ins.runOnMainSync { episodes.value = listOf(15, 14) + episodes.value; revision.intValue++ }
            ins.waitForIdleSync(); Thread.sleep(300)
            assertEquals(7, current)
            assertFalse("Metadata and multiple inserts cannot detach focus: $trace", trace.any { it == "lost:7" || it == "focus:back" })
            if (!quiet) NavigationAuditEvidence.capture("series-refresh-preserved-grid-focus")
        } finally { ins.runOnMainSync {
            host.finish()
        } }
    }
}
