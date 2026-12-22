package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.SubtitleSearchRequest
import com.nikhil.niktv.model.PlaybackEngine
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Production choice sheets only; subtitle search is never submitted and no media is loaded. */
class CompactPlayerChoiceSheetsDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            repeat(n.childCount) { find(n.getChild(it))?.let { return it } }
            return null
        }
        return find(ins.uiAutomation.rootInActiveWindow)
    }
    private fun owner(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }
        .firstOrNull { n -> n.isFocusable || n.isClickable } }
    private fun focused(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }.any { n -> n.isFocused } } == true
    private fun bounds(label: String) = Rect().also { requireNotNull(owner(label)).getBoundsInScreen(it) }
    private fun await(label: String, ready: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < until) { if (ready()) return; SystemClock.sleep(40) }
        NavigationAuditEvidence.capture("compact-choice-failure")
        assertTrue(label, ready())
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
    private fun assertHeaderLabelFits(label: String) {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val layouts = mutableListOf<TextLayoutResult>()
        ins.runOnMainSync {
            fun visit(view: android.view.View) {
                if (view is ViewRootForTest && view.hasWindowFocus()) {
                    view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).forEach { node ->
                        if (node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label })
                            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                    }
                }
                if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().forEach(::visit)
        }
        if (layouts.isNotEmpty()) assertTrue("$label stays on one unclipped line: ${layouts.map { "lines=${it.lineCount} size=${it.size} width=${it.multiParagraph.width} height=${it.multiParagraph.height}" }}",
            layouts.all { it.lineCount == 1 && it.getLineLeft(0) >= 0f &&
                it.getLineRight(0) <= it.size.width + 1f && it.multiParagraph.height <= it.size.height + 1f })
    }
    private fun fixture(wide: Boolean, body: (ComponentActivity) -> Unit) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        try {
            org.junit.Assume.assumeTrue("Portrait-only controls use the phone's physical viewport",
                wide || host.resources.configuration.smallestScreenWidthDp < 600)
            ins.runOnMainSync { host.requestedOrientation = if (wide) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            await("Choice fixture orientation committed") {
                val config = host.resources.configuration
                val window = if (android.os.Build.VERSION.SDK_INT >= 30) host.windowManager.currentWindowMetrics.bounds
                    else Rect(0, 0, host.resources.displayMetrics.widthPixels, host.resources.displayMetrics.heightPixels)
                host.hasWindowFocus() && (config.screenWidthDp > config.screenHeightDp) == wide &&
                    (window.width() > window.height()) == wide
            }
            body(host)
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
    @Test fun speedDismissAndGeometryPortrait() = speed(false)
    @Test fun speedDismissAndGeometryWide() = speed(true)
    private fun speed(wide: Boolean) = fixture(wide) { host ->
        val closed = AtomicInteger()
        var speed by mutableFloatStateOf(1f)
        ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
            PlaybackSpeedOverlay(speed, { speed = it }, { closed.incrementAndGet() })
        } } }
        await("Speed enters selected preset") { focused("1×") }
        val density = host.resources.displayMetrics.density
        val initial = UiGeometrySettler.stableBounds(ins, host, { bounds("1×") })
        val adjacent = bounds("0.75×")
        assertTrue("Speed presets are compact", initial.height() <= 48 * density + 1)
        assertNull(node("1.25×"))
        assertNull(node("4×"))
        NavigationAuditEvidence.capture("amoled-speed-$wide")
        if (wide && host.resources.configuration.screenWidthDp > 464) {
            val panel = Rect().also { requireNotNull(node("Playback speed controls")).getBoundsInScreen(it) }
            val window = Rect().also { checkNotNull(ins.uiAutomation.rootInActiveWindow?.window).getBoundsInScreen(it) }
            assertTrue("Speed panel sits at bottom right: $panel in $window",
                kotlin.math.abs(window.right - panel.right - 12 * density) <= 2 &&
                    panel.bottom >= window.bottom - 2)
            assertTrue("Speed controls fit inside the panel", panel.contains(initial) && panel.contains(bounds("Close")))
        }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Down reaches plus") { focused("Increase speed") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Plus still enables fast playback") { speed == 1.1f }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        await("Left reaches custom speed") { focused("Playback speed adjustment") }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        await("Slider supports hundredths") { speed == 1.09f }
        key(KeyEvent.KEYCODE_DPAD_UP)
        await("Custom rate can return to normal") { focused("1×") }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        await("Adjacent speed remains reachable") { focused("0.75×") }
        assertEquals("Leaving a preset preserves its bounds", initial, bounds("1×"))
        assertEquals("Entering a preset preserves its bounds", adjacent, bounds("0.75×"))
        assertEquals("Preset tops align", initial.top, adjacent.top)
        assertEquals("Preset bottoms align", initial.bottom, adjacent.bottom)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Explicit OK updates speed") { speed == .75f }
        repeat(3) { if (!focused("Close")) key(KeyEvent.KEYCODE_DPAD_UP) }
        await("Up reaches the formerly inaccessible dismiss control") { focused("Close") }
        val close = bounds("Close")
        // Accessibility bounds are in screen coordinates. A portrait activity
        // may be letterboxed on TV, so its local width is not a screen edge.
        val nativeWindow = Rect().also { checkNotNull(ins.uiAutomation.rootInActiveWindow?.window).getBoundsInScreen(it) }
        if (!nativeWindow.contains(close)) NavigationAuditEvidence.capture("compact-speed-dismiss-outside-$wide")
        assertTrue("Entire dismiss frame stays in the native window: Close=$close, window=$nativeWindow", nativeWindow.contains(close))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Close Down returns to current preset") { focused("0.75×") }
        repeat(3) { if (!focused("Close")) key(KeyEvent.KEYCODE_DPAD_UP) }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("Dismiss is a separate reachable action", 1, closed.get())
        NavigationAuditEvidence.capture("compact-speed-$wide")
    }
    @Test fun subtitleHeadersAndOffAreCompactPortrait() = subtitles(false)
    @Test fun subtitleHeadersAndOffAreCompactWide() = subtitles(true)
    private fun subtitles(wide: Boolean) = fixture(wide) { host ->
        ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
            SubtitleSelectionDialog(emptyList(), 0, {}, {}, {}, internetSearch = SubtitleSearchRequest("Local fixture"),
                onExternalSubtitle = { fail("No subtitle download") })
        } } }
        await("Off is initially focused") { focused("Off") }
        val density = host.resources.displayMetrics.density
        val off = UiGeometrySettler.stableBounds(ins, host, { bounds("Off") })
        assertTrue("Off is content sized", off.width() <= 132 * density)
        key(KeyEvent.KEYCODE_DPAD_UP)
        await("Up reaches Online") { focused("Find subtitles online") }
        val online = bounds("Find subtitles online")
        val close = bounds("Close")
        NavigationAuditEvidence.capture("compact-subtitles-online-$wide")
        assertHeaderLabelFits("Online")
        assertEquals("Header actions share a height", close.height(), online.height())
        NavigationAuditEvidence.capture("compact-subtitles-online-$wide")
        assertTrue("Online and Close have a visible gap", close.left - online.right >= 6 * density)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("Close remains horizontally reachable") { focused("Close") }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Online exposes its alternate header action") { node("Show subtitle tracks") != null }
        // The surviving header retains focus; Down and Up exercise the query return path.
        await("Online mode retains its toolbar origin") { focused("Show subtitle tracks") }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_UP)
        await("Online header Tracks is reachable") { focused("Show subtitle tracks") }
        assertHeaderLabelFits("Tracks")
        assertTrue("Tracks and Close use the same gap", bounds("Close").left - bounds("Show subtitle tracks").right >= 6 * density)
        NavigationAuditEvidence.capture("compact-subtitles-$wide")
        key(KeyEvent.KEYCODE_BACK)
        await("Back returns to tracks without searching") { node("Find subtitles online") != null }
    }
    @Test fun engineChoicesAreCompactPortrait() = engine(false)
    @Test fun engineChoicesAreCompactWide() = engine(true)
    private fun engine(wide: Boolean) = fixture(wide) { host ->
        val selections = AtomicInteger(); val closes = AtomicInteger()
        ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
            PlayerEngineQuickOverlay(PlaybackEngine.AUTO, { selections.incrementAndGet() }, { closes.incrementAndGet() })
        } } }
        await("Engine picker enters Auto") { focused("Auto") }
        UiGeometrySettler.stableBounds(ins, host, readBounds = { owner("Auto")?.let { bounds("Auto") } },
            ready = { focused("Auto") })
        assertNotNull(node("Current: Auto"))
        val density = host.resources.displayMetrics.density
        val fontScale = host.resources.configuration.fontScale.coerceAtLeast(1f)
        NavigationAuditEvidence.capture("engine-measured-$wide")
        assertTrue("Engine choices are compact: ${bounds("Auto")} at density $density and font scale $fontScale",
            bounds("Auto").height() <= 56 * density * fontScale + 1)
        val horizontal = bounds("Auto").top == bounds("ExoPlayer").top
        key(if (horizontal) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN)
        await("Adjacent engine is reachable") { focused("ExoPlayer") }
        assertEquals("Directional focus never selects an engine", 0, selections.get())
        key(if (horizontal) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_UP)
        await("Return reaches Auto") { focused("Auto") }
        key(KeyEvent.KEYCODE_DPAD_UP)
        await("Engine Close is reachable") { focused("Close Choose player") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, closes.get())
        NavigationAuditEvidence.capture("compact-engine-$wide")
    }
}
