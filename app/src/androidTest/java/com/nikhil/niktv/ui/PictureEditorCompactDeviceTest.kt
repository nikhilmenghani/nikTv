package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/** Real picture preview/editor controls with local profiles only; never starts playback. */
class PictureEditorCompactDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = ins.runOnMainSync(action)
    private fun await(message: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(35) }
        NavigationAuditEvidence.capture("picture-editor-failure")
        assertTrue(message, check())
    }
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            repeat(n.childCount) { visit(n.getChild(it))?.let { found -> return found } }
            return null
        }
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun <T> semantics(merged: Boolean = true, read: (List<SemanticsNode>) -> T): T {
        var result: T? = null
        main {
            val all = mutableListOf<SemanticsNode>()
            fun visit(view: View) {
                if (view is ViewRootForTest) all += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged)
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
            result = read(all)
        }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
    private fun focused(label: String) = semantics { all -> all.any {
        it.config.getOrNull(SemanticsProperties.Focused) == true &&
            (label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == label })
    } }
    private fun tagBounds(tag: String): Rect? = semantics(merged = false) { all ->
        all.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }?.boundsInWindow?.let {
            Rect(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt())
        }
    }
    private fun actionBounds(label: String): Rect? {
        var n = node(label) ?: return null
        while (!n.isClickable && n.parent != null) n = n.parent
        return Rect().also(n::getBoundsInScreen)
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
    private fun start(wide: Boolean): ComponentActivity {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
        val host = ins.startActivitySync(Intent(ins.targetContext, type)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        await("Fixture owns input before mounting preview") { host.hasWindowFocus() }
        main { WindowCompat.getInsetsController(host.window, host.window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        } }
        // The real player is already immersive before opening its preview. Wait
        // for that state, rather than measuring during the host's bar animation.
        await("Immersive host is ready before mounting the preview window") {
            var hidden = false
            main {
                val insets = androidx.core.view.ViewCompat.getRootWindowInsets(host.window.decorView)
                hidden = insets != null && !insets.isVisible(WindowInsetsCompat.Type.statusBars()) &&
                    !insets.isVisible(WindowInsetsCompat.Type.navigationBars())
            }
            hidden
        }
        return host
    }
    private fun settledTag(host: ComponentActivity, tag: String): Rect = UiGeometrySettler.stableBounds(ins, host,
        readBounds = { tagBounds(tag) }, ready = { tagBounds(tag) != null })

    @Test fun portraitEditorKeepsAdjustmentGeometryWhileFocusMoves() = editor(false)
    @Test fun landscapeEditorKeepsAdjustmentGeometryWhileFocusMoves() = editor(true)
    @Test fun narrowLargeTextEditorKeepsActionsAndAdjustmentReachable() = editor(true, narrow = true)

    private fun editor(wide: Boolean, narrow: Boolean = false) {
        val host = start(wide)
        val profiles = VideoAppearancePreferences.profiles(ins.targetContext)
        val movie = profiles.first { it.name == "Movie" }
        val preview = AtomicReference(movie)
        val events = CopyOnWriteArrayList<String>()
        val origin = FocusRequester()
        try {
            main { host.setContent {
                val original = LocalConfiguration.current
                val density = LocalDensity.current
                CompositionLocalProvider(LocalConfiguration provides Configuration(original).apply {
                    if (narrow) { screenWidthDp = 280; fontScale = 1.3f }
                }, LocalDensity provides if (narrow) Density(density.density, 1.3f) else density) {
                    MaterialTheme(colorScheme = NikColors) {
                        var open by remember { mutableStateOf(true) }
                        Box(Modifier.fillMaxSize().background(Color(0xFF25475E)).initialFocusEntry(origin)) {
                            Text("Visible fixture video", Modifier.align(Alignment.Center))
                            Row(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                                NikTvSecondaryActionButton({}, Modifier.onFocusChanged { if (it.isFocused) events += "unrelated" }) { Text("Unrelated control") }
                                NikTvSecondaryActionButton({ open = true }, Modifier.focusRequester(origin)
                                    .onFocusChanged { if (it.isFocused) events += "origin" }) { Text("Editor origin") }
                            }
                            if (open) PlayerPictureModeEditor(profiles, movie.id, { open = false }, preview::set, {})
                        }
                    }
                }
            } }
            await("Editor selects the requested mode") { focused("Movie") && node("Picture mode · Movie") != null }
            val panelLabel = "Picture mode · Movie preview options"
            UiGeometrySettler.stableBounds(ins, host, readBounds = {
                node(panelLabel)?.let { Rect().also(it::getBoundsInScreen) }
            }, ready = { node(panelLabel) != null })
            val panel = Rect().also { checkNotNull(node(panelLabel)).getBoundsInScreen(it) }
            val screen = Rect().also { checkNotNull(ins.uiAutomation.rootInActiveWindow).getBoundsInScreen(it) }
            assertTrue("Editor fits the screen", screen.contains(panel))
            assertTrue("Wide editor stays compact", panel.width() <= (440 * host.resources.displayMetrics.density).roundToInt() + 2)
            val cancel = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { actionBounds("Cancel") }, ready = { focused("Movie") })
            val save = checkNotNull(actionBounds("Save changes"))
            assertTrue("Fixed footer Cancel is visible", panel.contains(cancel))
            assertTrue("Fixed footer Save is visible", panel.contains(save))
            assertFalse("Footer actions do not overlap", Rect.intersects(cancel, save))
            assertEquals("Footer actions share one height", cancel.height(), save.height())

            val movieBounds = checkNotNull(actionBounds("Movie"))
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Mode choices remain reachable") { focused("Standard") }
            val standardBounds = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { actionBounds("Standard") }, ready = { focused("Standard") })
            assertEquals("Picture modes have equal button widths", movieBounds.width(), standardBounds.width())
            assertEquals("Picture modes have equal button heights", movieBounds.height(), standardBounds.height())
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Return to the selected mode does not change selection") { focused("Movie") }
            for (mode in profiles.dropWhile { it.id != movie.id }.drop(1)) {
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Offscreen picture mode ${mode.name} is reachable") { focused(mode.name) }
                val at = UiGeometrySettler.stableBounds(ins, host,
                    readBounds = { actionBounds(mode.name) }, ready = { focused(mode.name) })
                assertEquals("Long and short picture mode names have equal widths", movieBounds.width(), at.width())
            }
            for (mode in profiles.dropLast(1).asReversed()) {
                key(KeyEvent.KEYCODE_DPAD_LEFT)
                await("Left returns through ${mode.name}") { focused(mode.name) }
            }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Selected Movie remains reachable after the first/last mode sweep") { focused("Movie") }

            val initial = preview.get()
            val trackBefore = settledTag(host, "Brightness adjustment track")
            val markerBefore = settledTag(host, "Brightness adjustment value")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters Brightness") { focused("Brightness adjustment") }
            val trackFocused = settledTag(host, "Brightness adjustment track")
            val markerFocused = settledTag(host, "Brightness adjustment value")
            assertEquals("Focus does not shorten the picture track", trackBefore.width(), trackFocused.width())
            assertEquals("Focus does not thicken the picture track", trackBefore.height(), trackFocused.height())
            assertEquals("Focus does not resize the value marker", markerBefore.width(), markerFocused.width())
            assertEquals(markerBefore.height(), markerFocused.height())
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches Warmth") { focused("Warmth adjustment") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up returns to Brightness") { focused("Brightness adjustment") }
            assertEquals("Up/Down cannot edit picture values", initial, preview.get())
            assertEquals(trackFocused.width(), settledTag(host, "Brightness adjustment track").width())
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right adjusts only Brightness by one percent") {
                kotlin.math.abs(preview.get().brightness - (initial.brightness + .01f)) < .0001f &&
                    preview.get().warmth == initial.warmth && preview.get().coolness == initial.coolness
            }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left restores the previewed Brightness") { kotlin.math.abs(preview.get().brightness - initial.brightness) < .0001f }
            for (name in listOf("Warmth", "Coolness", "Color tint", "Dimming", "Blue light filter")) {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches $name without skipping a slider") { focused("$name adjustment") }
            }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Last slider reaches Cancel") { focused("Cancel") }
            assertEquals("Scrolling picture settings leaves the footer fixed", cancel,
                UiGeometrySettler.stableBounds(ins, host,
                    readBounds = { actionBounds("Cancel") }, ready = { focused("Cancel") }))
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Footer Right reaches Save") { focused("Save changes") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Footer Left returns to Cancel") { focused("Cancel") }
            NavigationAuditEvidence.capture("picture-editor-compact-${if (narrow) "narrow" else if (wide) "wide" else "portrait"}")
            events.clear()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Cancel returns directly to the editor origin") { node("Picture mode · Movie") == null && focused("Editor origin") }
            assertFalse("Closing cannot focus an unrelated control", events.contains("unrelated"))
            assertEquals("Cancelled previews do not save profile changes", profiles, VideoAppearancePreferences.profiles(ins.targetContext))
        } finally { main { host.finish() }; ins.setInTouchMode(true) }
    }

    @Test fun quickSettingsEditorBackReturnsToSettingsWithoutAnotherControl() {
        val host = start(true)
        val profiles = VideoAppearancePreferences.profiles(ins.targetContext)
        val movie = profiles.first { it.name == "Movie" }
        try {
            main { host.setContent { MaterialTheme(colorScheme = NikColors) {
                var editor by remember { mutableStateOf(false) }
                var returnToSettings by remember { mutableStateOf(false) }
                var selected by remember { mutableStateOf(movie) }
                Box(Modifier.fillMaxSize().background(Color(0xFF25475E))) {
                    if (editor) PlayerPictureModeEditor(profiles, selected.id,
                        { editor = false; returnToSettings = true }, { selected = it }, {})
                    else PictureModeQuickOverlay(profiles, selected, returnToSettings,
                        { selected = it }, { editor = true }, {}, {})
                }
            } } }
            await("Quick overlay enters Movie") { focused("Movie") }
            navigateSheetDpadTo("Settings")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Settings opens the real picture editor") { node("Picture mode · Movie") != null && focused("Movie") }
            key(KeyEvent.KEYCODE_BACK)
            await("Editor Back returns directly to Settings in the compact preview") {
                node("Picture mode · Movie") == null && node("Picture mode") != null && focused("Settings")
            }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Immediate Right follows the preview footer") { focused("Skip") }
            ins.waitForIdleSync()
            assertTrue("No late editor return steals the next key", focused("Skip"))
            NavigationAuditEvidence.capture("picture-editor-back-to-quick-settings")
        } finally { main { host.finish() }; ins.setInTouchMode(true) }
    }
}
