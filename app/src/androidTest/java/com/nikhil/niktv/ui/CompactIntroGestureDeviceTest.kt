package com.nikhil.niktv.ui

import androidx.compose.ui.unit.dp

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.UserScope
import org.junit.Assert.*
import org.junit.Test

/** Production sheets, isolated preferences and no playback/provider traffic. */
class CompactIntroGestureDeviceTest {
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
    private fun control(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }
        .firstOrNull { n -> n.isClickable || n.isFocusable } }
    private fun bounds(label: String) = Rect().also { checkNotNull(control(label)).getBoundsInScreen(it) }
    private fun focused(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }.any { n -> n.isFocused } } == true
    private fun await(label: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < until) { if (check()) return; SystemClock.sleep(40) }
        NavigationAuditEvidence.capture("compact-intro-gesture-failure")
        assertTrue(label, check())
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
    @Test fun portraitIntroAndGestureActionsHaveCompactStableFocusBounds() = verify(false, false)
    @Test fun landscapeIntroAndGestureActionsHaveCompactStableFocusBounds() = verify(true, false)
    @Test fun shortLandscapeKeepsDismissAndFooterReachable() = verify(true, true)
    private fun verify(wide: Boolean, short: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
        val host = ins.startActivitySync(Intent(ins.targetContext, type)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        try {
            await("Host window owns input") { host.hasWindowFocus() }
            ins.runOnMainSync { host.setContent {
                val configuration = LocalConfiguration.current
                val window = Configuration(configuration).apply { if (short) screenHeightDp = minOf(screenHeightDp, 300) }
                CompositionLocalProvider(LocalConfiguration provides window) {
                    MaterialTheme(colorScheme = NikColors) {
                        var selected by remember { mutableStateOf<String?>(null) }
                        val introOrigin = remember { FocusRequester() }
                        val gestureOrigin = remember { FocusRequester() }
                        val scope = rememberCoroutineScope()
                        val settings = remember {
                            IntroSkipSettings(IntroTarget("compact-intro", "season", "This episode", "Season 49"),
                                IntroTimingStore { ins.targetContext.getSharedPreferences("compact-intro-fixture", 0) }, scope)
                                .apply { endText = "0:30" }
                        }
                        Column(Modifier.fillMaxSize().padding(12.dp).initialFocusEntry(introOrigin)) {
                            NikTvSecondaryActionButton({ selected = "intro" }, Modifier.focusRequester(introOrigin)) { androidx.compose.material3.Text("Open intro") }
                            NikTvSecondaryActionButton({ selected = "gestures" }, Modifier.focusRequester(gestureOrigin)) { androidx.compose.material3.Text("Open gestures") }
                        }
                        if (selected == "intro") IntroTimingDialog(settings, 120000, { 10000 }) {
                            introOrigin.requestFocus(); selected = null
                        }
                        if (selected == "gestures") PlayerGestureControlsDialog(UserScope("compact-sheet-fixture", "viewer")) {
                            gestureOrigin.requestFocus(); selected = null
                        }
                    }
                }
            } }
            await("Intro origin is ready") { focused("Open intro") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Intro opens on Mark start") { focused("Mark start") }
            navigateSheetDpadTo("Automatically skip intro")
            await("Intro switch owns focus") { focused("Automatically skip intro") }
            val toggle = bounds("Automatically skip intro")
            val label = Rect().also { checkNotNull(node("Automatically skip intro")).getBoundsInScreen(it) }
            val density = host.resources.displayMetrics.density
            assertTrue("Switch label has comfortable inset", label.left - toggle.left >= 8 * density)
            assertTrue("Switch row contains padded switch target", toggle.height() >= 56 * density)
            val originalChecked = control("Automatically skip intro")!!.isChecked
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK toggles exactly the focused intro switch") { control("Automatically skip intro")!!.isChecked != originalChecked }
            assertEquals("Toggling does not change focus bounds", toggle, bounds("Automatically skip intro"))
            NavigationAuditEvidence.capture("compact-intro-switch-$wide-$short")
            navigateSheetDpadTo("Close")
            await("Intro footer Close is reachable") { focused("Close") }
            val close = bounds("Close"); val save = bounds("Save")
            assertEquals("Intro footer heights match", close.height(), save.height())
            assertFalse("Intro footer actions do not overlap", Rect.intersects(close, save))
            assertTrue("Intro footer uses compact button widths", close.width() <= 110 * density)
            NavigationAuditEvidence.capture("compact-intro-footer-$wide-$short")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Intro closes directly to origin") { node("Intro timing") == null && focused("Open intro") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Gestures origin is reachable") { focused("Open gestures") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Gestures enters on first switch") { focused("Channels and episodes") }
            // Input focus may arrive before the native sheet finishes entering.
            // Compare focused/unfocused geometry only after its rendered position settles.
            val first = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { node("Channels and episodes")?.let { bounds("Channels and episodes") } },
                ready = { focused("Channels and episodes") }, stableFrames = 16)
            val unfocusedClose = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { node("Close gestures")?.let { bounds("Close gestures") } },
                ready = { focused("Channels and episodes") }, stableFrames = 16)
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up reaches Gestures dismiss") { focused("Close gestures") }
            val focusedClose = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { node("Close gestures")?.let { bounds("Close gestures") } },
                ready = { focused("Close gestures") }, stableFrames = 16)
            assertEquals("Dismiss focus never scales outside its slot", unfocusedClose, focusedClose)
            assertTrue("Dismiss fits the native viewport", unfocusedClose.top >= 0 && unfocusedClose.bottom <= host.window.decorView.height)
            NavigationAuditEvidence.capture("compact-gestures-dismiss-$wide-$short")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down returns to first switch") { focused("Channels and episodes") }
            val restoredFirst = UiGeometrySettler.stableBounds(ins, host,
                readBounds = { node("Channels and episodes")?.let { bounds("Channels and episodes") } },
                ready = { focused("Channels and episodes") }, stableFrames = 16)
            assertEquals("Switch focus does not change row bounds", first, restoredFirst)
            key(KeyEvent.KEYCODE_BACK)
            await("Gesture Back returns directly to origin") { node("Close gestures") == null && focused("Open gestures") }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
