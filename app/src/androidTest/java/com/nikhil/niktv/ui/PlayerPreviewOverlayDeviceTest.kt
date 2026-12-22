package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Actual shared preview pickers, local background only; no provider access or saved profile changes. */
class PlayerPreviewOverlayDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            // This node comes from the current root/child traversal. Fire OS may
            // reject refresh() for a live Compose virtual node; that return value
            // must not discard its current text, children or native focus flag.
            if (n == null) return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) visit(n.getChild(i))?.let { return it }
            return null
        }
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun focused(label: String): Boolean {
        var n = node(label)
        while (n != null) { if (n.isFocused) return true; n = n.parent }
        return false
    }
    private fun bounds(label: String, click: Boolean = false): Rect {
        var n = checkNotNull(node(label)) { label }
        if (click) while (!n.isClickable && n.parent != null) n = n.parent
        return Rect().also { n.getBoundsInScreen(it) }
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
    private fun tap(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, now, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { ins.uiAutomation.injectInputEvent(event, true) } finally { event.recycle() }
        }
        ins.waitForIdleSync()
    }
    private fun await(label: String, diagnostic: () -> String = { "" }, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 6000
        while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(30) }
        NavigationAuditEvidence.capture("preview-failure-$label")
        diagnostic().takeIf { it.isNotEmpty() }?.let { details ->
            File(ins.targetContext.cacheDir, "navigation-audit/preview-origin-diagnostic.txt")
                .apply { parentFile?.mkdirs() }.writeText(details)
            android.util.Log.e("NikTvPreviewFixture", details)
        }
        fail(label)
    }

    @Test fun resizePreviewIsCompactSelectableAndReturnsDirectly() = exercise(false, false)
    @Test fun picturePreviewIsCompactSelectableAndReturnsDirectly() = exercise(true, false)
    @Test fun sportsPictureUsesSharedCompactPreview() = exercise(true, true)

    @Test fun pictureFooterFits280DpWindowWithLargerFonts() = exercise(true, false, narrow = true)
    @Test fun resizeFooterFits280DpWindowWithLargerFonts() = exercise(false, false, narrow = true)

    private fun exercise(picture: Boolean, sports: Boolean, narrow: Boolean = false) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val events = CopyOnWriteArrayList<String>()
        val originAttached = AtomicBoolean()
        val openings = AtomicInteger()
        var applied = 0
        var skipped = 0
        try {
            // A failed previous modal may still be releasing its native window.
            // Mount entry targets only after this fresh activity owns input.
            await("Fixture window owns input before mounting controls") { host.hasWindowFocus() }
            // Match the actual full-screen players. A nonimmersive fixture can
            // animate its system-bar insets while the undimmed dialog enters.
            ins.runOnMainSync {
                WindowCompat.getInsetsController(host.window, host.window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent {
                val originalConfig = LocalConfiguration.current
                val originalDensity = LocalDensity.current
                val configuration = Configuration(originalConfig).apply { if (narrow) { screenWidthDp = 280; fontScale = 1.3f } }
                CompositionLocalProvider(LocalConfiguration provides configuration,
                    LocalDensity provides if (narrow) Density(originalDensity.density, 1.3f) else originalDensity) {
                MaterialTheme(colorScheme = NikColors) {
                var open by remember { mutableStateOf(false) }
                var mode by remember { mutableStateOf(VideoResizeMode.FIT) }
                val profiles = remember { VideoAppearancePreferences.profiles(ins.targetContext) }
                var profile by remember { mutableStateOf(profiles.first { it.id == "default" }) }
                val origin = remember { FocusRequester() }
                val dismiss = { open = false; skipped++; origin.requestFocus(); Unit }
                Box(Modifier.fillMaxSize().background(Color(0xFF25475E)).initialFocusEntry(origin)) {
                    Text("Visible video preview", Modifier.align(Alignment.Center))
                    Row(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                        NikTvSecondaryActionButton({}, Modifier.onFocusChanged { if (it.isFocused) events.add("unrelated") }) { Text("Unrelated control") }
                        NikTvSecondaryActionButton({ openings.incrementAndGet(); open = true }, Modifier.focusRequester(origin)
                            .onGloballyPositioned { originAttached.set(it.isAttached && it.size.width > 0 && it.size.height > 0) }
                            .onFocusChanged { if (it.isFocused) events.add("origin") }) { Text("Preview origin") }
                    }
                    if (open && picture) {
                        if (sports) com.nikhil.niktv.sports.player.PictureModeQuickOverlay(profiles, profile, false,
                            { profile = it }, {}, { applied++; open = false; origin.requestFocus() }, dismiss)
                        else PictureModeQuickOverlay(profiles, profile, false, { profile = it }, {},
                            { applied++; open = false; origin.requestFocus() }, dismiss)
                    } else if (open) VideoResizeQuickOverlay(mode, { mode = it },
                        { applied++; open = false; origin.requestFocus() }, dismiss)
                }
            } } } }
            await("Preview origin is attached before native remote entry") {
                originAttached.get() && host.hasWindowFocus() && node("Preview origin") != null
            }
            if (!ins.targetContext.isTvLikeDevice(host.resources.configuration)) await("The player fixture hides phone/tablet system bars") {
                ViewCompat.getRootWindowInsets(host.window.decorView)?.let {
                    !it.isVisible(WindowInsetsCompat.Type.statusBars()) && !it.isVisible(WindowInsetsCompat.Type.navigationBars())
                } == true
            }
            // Fire OS can reset the new native view to Touch mode after the
            // instrumentation flag was set. Enter through an actual remote key;
            // the shared group must select Origin without painting its first child.
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Origin focused", diagnostic = {
                "events=${events.toList()} windowFocused=${host.hasWindowFocus()} nativeFocus=${host.currentFocus} " +
                    "originPresent=${node("Preview origin") != null} nativeFocused=${focused("Preview origin")}"
            }) { focused("Preview origin") && events.contains("origin") }
            assertFalse("Initial D-pad entry cannot flash the unrelated first child", events.contains("unrelated"))
            events.clear()
            val originBefore = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { node("Preview origin")?.let { bounds("Preview origin", true) } },
                ready = { host.hasWindowFocus() && focused("Preview origin") })
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Native OK opens the preview once") { openings.get() == 1 }
            val title = if (picture) "Picture mode" else "Video resize"
            val initial = if (picture) "Default" else "Fit"
            await("Selected mode receives entry focus") { node(title) != null && focused(initial) }
            // The native window can still be sliding in after the focused
            // button has settled. Check the whole panel before sampling its children.
            val overlay = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { node("$title preview options")?.let { bounds("$title preview options") } },
                ready = { focused(initial) }, stableFrames = 16)
            val before = bounds(initial, true)
            // Accessibility bounds are screen coordinates. Application-context
            // DisplayMetrics can exclude bars or retain a previous orientation.
            val screen = if (Build.VERSION.SDK_INT >= 30) Rect(host.windowManager.currentWindowMetrics.bounds)
                else {
                    val metrics = android.util.DisplayMetrics()
                    @Suppress("DEPRECATION") host.windowManager.defaultDisplay.getRealMetrics(metrics)
                    Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
                }
            assertTrue("A corner overlay must leave most video visible", overlay.width().toLong() * overlay.height() < screen.width().toLong() * screen.height() * .55)
            if (!screen.contains(overlay)) NavigationAuditEvidence.capture("preview-outside-$initial")
            assertTrue("Overlay fits the current native window: overlay=$overlay screen=$screen", screen.contains(overlay))
            val edgeGap = (12 * host.resources.displayMetrics.density).toInt()
            assertTrue("Compact overlay stays at the right edge instead of centering in its full-width window",
                kotlin.math.abs((screen.right - overlay.right) - edgeGap) <= 2)
            val actionNames = if (picture) listOf("Settings", "Skip", "Apply") else listOf("Skip", "Save")
            val actionBounds = actionNames.map { bounds(it, true) }
            actionBounds.forEach { assertTrue("Footer action must stay inside the compact panel", overlay.contains(it)) }
            for (i in actionBounds.indices) for (j in i + 1 until actionBounds.size)
                assertFalse("Footer buttons cannot overlap", Rect.intersects(actionBounds[i], actionBounds[j]))
            assertEquals("Footer actions share one height", 1, actionBounds.map { it.height() }.distinct().size)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            val adjacent = if (picture) "Movie" else "Fill"
            await("Right reaches adjacent mode") { focused(adjacent) }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("Preview does not apply settings automatically", 0, applied)
            assertEquals("Focus does not resize a choice", before, bounds(initial, true))
            NavigationAuditEvidence.capture("compact-preview-${if (picture) "picture" else "resize"}-${if (sports) "sports" else "shared"}${if (narrow) "-narrow" else ""}")
            key(KeyEvent.KEYCODE_BACK)
            await("Back returns to exact origin") { node(title) == null && host.hasWindowFocus() && focused("Preview origin") }
            assertEquals(originBefore, bounds("Preview origin", true))
            assertEquals(1, skipped)
            assertFalse("No intermediate unrelated control may receive focus", events.contains("unrelated"))
            UiGeometrySettler.stableBounds(ins, host,
                readBounds = { node("Preview origin")?.let { bounds("Preview origin", true) } },
                ready = { node(title) == null && host.hasWindowFocus() && focused("Preview origin") })
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Native OK reopens the preview once after owner handoff", diagnostic = {
                "openings=${openings.get()} windowFocused=${host.hasWindowFocus()} nativeFocus=${host.currentFocus} " +
                    "originFocused=${focused("Preview origin")} dialogPresent=${node(title) != null} events=${events.toList()}"
            }) { openings.get() == 2 }
            await("Reopen keeps the previewed option selected") { focused(adjacent) }
            // Footer Up returns to the currently previewed mode.
            val action = node(if (picture) "Apply" else "Save")
            var target = action
            while (target != null && !target.isFocusable) target = target.parent
            checkNotNull(target).performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            key(KeyEvent.KEYCODE_DPAD_UP)
            if (picture && bounds("Settings", true).bottom <= bounds("Apply", true).top) {
                await("Narrow footer Up reaches Settings") { focused("Settings") }
                key(KeyEvent.KEYCODE_DPAD_UP)
            }
            await("Footer Up reaches current mode") { focused(adjacent) }
            // The transparent area inside the full-width native window must behave
            // like an outside-window tap, without introducing a focusable backdrop.
            tap((overlay.left / 2f).coerceAtLeast(1f), overlay.exactCenterY())
            await("Outside tap closes the preview") { node(title) == null }
            assertEquals(2, skipped)
        } finally {
            ins.runOnMainSync {
                WindowCompat.getInsetsController(host.window, host.window.decorView).show(WindowInsetsCompat.Type.systemBars())
                host.finish()
            }
            ins.setInTouchMode(true)
        }
    }
}
