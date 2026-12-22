package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.AlternateStream
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Test

/** Synthetic source results; neither a provider nor a media URL is contacted. */
class CompactSourceSheetDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(label: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 12_000
        while (!condition() && SystemClock.uptimeMillis() < until) Thread.sleep(40)
        if (!condition()) { NavigationAuditEvidence.capture("source-nav-failure"); fail(label) }
    }
    private fun nodes(): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null || (android.os.Build.VERSION.SDK_INT < 33 && !node.refresh())) return
            result += node
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(ins.uiAutomation.rootInActiveWindow)
        return result
    }
    private fun matches(n: AccessibilityNodeInfo, label: String) = n.text?.toString() == label || n.contentDescription?.toString() == label
    private fun focused(label: String) = nodes().filter { matches(it, label) }.any { n ->
        var p: AccessibilityNodeInfo? = n
        var focus = false
        while (p != null) { if (p.isFocused) focus = true; p = p.parent }
        focus
    }
    private fun visible(label: String) = nodes().any { matches(it, label) && it.isVisibleToUser }
    private fun key(key: Int) = ins.sendKeyDownUpSync(key)

    private fun click(label: String) {
        var n: AccessibilityNodeInfo? = nodes().first { matches(it, label) }
        while (n != null && !n.isClickable) n = n.parent
        assertTrue(n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }

    private fun swipe(x: Float, startY: Float, endY: Float) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = android.view.MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            ins.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        send(android.view.MotionEvent.ACTION_DOWN, startY)
        for (step in 1..16) { Thread.sleep(12); send(android.view.MotionEvent.ACTION_MOVE, startY + (endY - startY) * step / 16) }
        send(android.view.MotionEvent.ACTION_UP, endY)
        ins.waitForIdleSync()
    }

    @Test fun longEpisodeTitlesWrapAndTouchScrollCannotDismissTheSheetWithPauseCancelControls() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        val activity = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            val title = "Taarak Mehta Ka Ooltah Chashmah — a long series title that must remain fully readable"
            val episodeTitle = "Jethalal and the missing delivery — every part of this episode title should wrap"
            val series = MediaItem("tmdb-series:8630", title, null, null)
            val request = AlternateSourceRequest(series.copy(id = "episode:4885", title = episodeTitle), CatalogType.SERIES, series, 1, 4885)
            var state by mutableStateOf(AlternateSourcePickerState(request, alternateTargetFor(request), "fixture", loading = true,
                streams = (1..30).map { AlternateStream("s$it", "1080p · Server $it", "http://127.0.0.1/$it.mp4", height = 1080) }))
            val phone = InstrumentationRegistry.getArguments().getString("phoneOnly") == "true"
            ins.setInTouchMode(true)
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                AlternateSourceDialog(state, { state = state.copy(minimized = true) }, {}, {},
                    pauseSearch = { state = state.copy(searchPaused = !state.searchPaused) },
                    cancelSearch = { state = state.copy(loading = false, searchPaused = false, searchCancelled = true) })
            } } }
            await("Long title and episode reference are visible") { visible(title) && visible("S1:E4885 · $episodeTitle") && visible("Play") }
            var scroll: AccessibilityNodeInfo? = nodes().first { matches(it, "Server 1: 1 links, 1080p") }
            while (scroll != null && !scroll.isScrollable) scroll = scroll.parent
            val bounds = android.graphics.Rect().also { checkNotNull(scroll).getBoundsInScreen(it) }
            val x = bounds.centerX().toFloat()
            // Pull down at the top boundary: this must never hide or translate the sheet.
            swipe(x, bounds.top + 25f, bounds.bottom - 25f)
            assertFalse(state.minimized)
            assertTrue(visible(title)); assertTrue(visible("Play"))
            repeat(10) {
                if (!visible("Server 30: 1 links, 1080p")) swipe(x, bounds.bottom - 25f, bounds.top + 25f)
            }
            await("All overflow cards are reachable by touch") { visible("Server 30: 1 links, 1080p") }
            assertFalse(state.minimized); assertTrue(visible("Play")); assertTrue(visible(title))
            click("Pause search"); await("Pause is reflected in the sheet") { state.searchPaused && visible("Resume search") }
            click("Resume search"); await("Resume keeps the same results") { !state.searchPaused && state.streams.size == 30 }
            click("Cancel search"); await("Cancel stops search and keeps the chooser") { !state.loading && state.searchCancelled && !state.minimized && visible("Search cancelled · 30 servers ready") }
            assertEquals(30, state.streams.size)
            NavigationAuditEvidence.capture("source-scroll-wrap-${if (phone) "phone" else "tablet"}")
        } finally { ins.runOnMainSync { activity.finish() }; ins.setInTouchMode(true) }
    }

    @Test fun compactSourcesSupportDpadSelectionQualityAndRetainedReopeningOnPhoneTabletAndTv() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val activity = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            val phoneOnly = InstrumentationRegistry.getArguments().getString("phoneOnly") == "true"
            if (phoneOnly) {
                ins.runOnMainSync { activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                await("Phone fixture settles in portrait") { activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            }
            for (layout in if (phoneOnly) listOf("phone") else listOf("phone", "tablet", "tv")) for (download in listOf(false, true)) {
                val streams = (1..9).flatMap { server -> listOf(
                    AlternateStream("s$server-high", "1080p · Server $server", "http://127.0.0.1/$server-high.mp4", format = "mp4", height = 1080),
                    AlternateStream("s$server-low", "720p · Server $server", "http://127.0.0.1/$server-low.mp4", format = "mp4", height = 720)) }
                val request = AlternateSourceRequest(MediaItem("tmdb-movie:12", "The Avengers", null, null), CatalogType.MOVIES)
                var state by mutableStateOf(AlternateSourcePickerState(request, alternateTargetFor(request), "fixture",
                    streams = streams, selectedId = "s5-low", downloadMode = download))
                val selected = mutableListOf<String>()
                val config = Configuration(activity.resources.configuration).apply {
                    screenWidthDp = if (layout == "phone") 360 else 1100
                    screenHeightDp = if (layout == "phone") 780 else 720
                    smallestScreenWidthDp = if (layout == "phone") 360 else 720
                    orientation = if (layout == "phone") Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
                    uiMode = if (layout == "tv") Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                }
                ins.runOnMainSync { activity.setContent {
                    CompositionLocalProvider(LocalConfiguration provides config) { MaterialTheme(colorScheme = NikColors) {
                        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                        if (state.minimized) SourcePickerButton("Open source choices", { state = state.copy(minimized = false) })
                        AlternateSourceDialog(state, { state = state.copy(minimized = true) }, {}, selected::add,
                            select = { state = state.copy(selectedId = it) }, reopen = { state = state.copy(minimized = false) })
                        }
                    } }
                } }
                val actionLabel = if (download) "Download" else "Play"
                await("$layout ready media action gets entry") { focused(actionLabel) }
                UiGeometrySettler.stableBounds(ins, activity, {
                    nodes().firstOrNull { matches(it, actionLabel) }
                        ?.let { action -> android.graphics.Rect().also(action::getBoundsInScreen) }
                })
                NavigationAuditEvidence.capture("source-entry-$layout-$download")
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("$layout Up from the footer reveals and focuses the selected server") {
                    visible("Server 5: 2 links, 1080p") && focused("Server 5: 2 links, 1080p")
                }
                NavigationAuditEvidence.capture("source-selected-$layout-$download")
                await("$layout $actionLabel stays visible with a server focused") { visible(actionLabel) }
                fun serverBounds(server: Int): android.graphics.Rect? = nodes()
                    .firstOrNull { matches(it, "Server $server: 2 links, 1080p") && it.isVisibleToUser }
                    ?.let { node -> android.graphics.Rect().also(node::getBoundsInScreen) }
                val selectedBounds = checkNotNull(serverBounds(5))
                val nextBounds = serverBounds(6)
                val horizontal = nextBounds != null && nextBounds.top == selectedBounds.top
                key(if (horizontal) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN)
                await("$layout next server is reachable") { focused("Server 6: 2 links, 1080p") }
                assertEquals("Source cards keep equal width", selectedBounds.width(), checkNotNull(serverBounds(6)).width())
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Selection changes without starting media") { state.selectedId == "s6-high" }
                assertTrue(selected.isEmpty())
                // Reach the fixed footer without leaving the chooser.
                repeat(4) { if (!focused("Quality")) key(KeyEvent.KEYCODE_DPAD_DOWN) }
                if (!focused("Quality")) key(KeyEvent.KEYCODE_DPAD_LEFT)
                await("$layout quality action reachable") { focused("Quality") }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Selected quality gets entry") { focused("1080p") }
                key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Lower quality selected") { state.selectedId == "s6-low" && !visible("Server 6 · Quality") }
                await("Nested sheet returns directly to Quality") { focused("Quality") }
                NavigationAuditEvidence.capture("compact-sources-$layout-${if (download) "download" else "stream"}")
                key(KeyEvent.KEYCODE_BACK)
                await("Dismiss hides the sheet and exposes its owner action") {
                    state.minimized && !visible("Playback sources") && !visible("Download for later") && visible("Open source choices")
                }
                assertEquals(18, state.streams.size)
                assertFalse(visible("9 saved servers · View sources"))
                // Touch reopen followed by remote entry uses the same selected card.
                val dock = nodes().first { matches(it, "Open source choices") }
                var target: AccessibilityNodeInfo? = dock
                while (target != null && !target.isClickable) target = target.parent
                assertTrue(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
                await("Reopening retains the source and focuses its ready action") { !state.minimized && focused(actionLabel) }
                assertEquals("s6-low", state.selectedId)
                assertTrue(selected.isEmpty())
                ins.runOnMainSync { activity.setContent {} }
                await("Previous chooser removed") { !visible("Playback sources") && !visible("Download for later") }
            }
        } finally { ins.runOnMainSync { activity.finish() }; ins.setInTouchMode(true) }
    }
}
