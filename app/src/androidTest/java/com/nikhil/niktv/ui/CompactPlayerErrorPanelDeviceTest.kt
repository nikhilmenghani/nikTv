package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlayingMedia
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.CopyOnWriteArrayList

/** Shared production recovery UI, synthetic errors and callbacks only. */
class CompactPlayerErrorPanelDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val parentState = AtomicReference("not composed")
    private val parentKeys = CopyOnWriteArrayList<String>()

    @Composable private fun parentKeyProbe(): Modifier {
        val input = LocalInputModeManager.current
        val window = LocalWindowInfo.current
        SideEffect { parentState.set("mode=${input.inputMode}, window=${window.isWindowFocused}") }
        return Modifier.onPreviewKeyEvent {
            parentKeys += "${it.nativeKeyEvent.action}:${it.nativeKeyEvent.keyCode}, mode=${input.inputMode}, window=${window.isWindowFocused}"
            false
        }
    }

    private fun activeComposeFocusLabels(): List<String> {
        val labels = mutableListOf<String>()
        ins.runOnMainSync {
            fun visit(view: View) {
                if (view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).forEach { n ->
                    if (n.config.getOrNull(SemanticsProperties.Focused) == true) {
                        labels += n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        labels += n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                    }
                }
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
        }
        return labels.distinct()
    }

    private fun parentReady(host: ComponentActivity, label: String): Boolean {
        var nativeReady = false
        ins.runOnMainSync { nativeReady = host.hasWindowFocus() }
        return nativeReady && label in activeComposeFocusLabels()
    }

    private fun diagnostics(label: String) {
        val windows = mutableListOf<String>()
        ins.runOnMainSync {
            android.view.inspector.WindowInspector.getGlobalWindowViews().forEach { view ->
                windows += "${view.javaClass.simpleName}: focused=${view.hasWindowFocus()}, shown=${view.isShown}"
            }
        }
        ins.sendStatus(2, android.os.Bundle().apply {
            putString("stream", "\nError-panel focus [$label]: parent=${parentState.get()}, windows=$windows, active Compose=${activeComposeFocusLabels()}, parent keys=$parentKeys\n")
        })
    }
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            repeat(n.childCount) { visit(n.getChild(it))?.let { return it } }
            return null
        }
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun owner(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }.firstOrNull { n -> n.isClickable } }
    private fun focused(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }.any { n -> n.isFocused } } == true
    private fun rect(label: String) = Rect().also { requireNotNull(owner(label)).getBoundsInScreen(it) }
    private fun await(message: String, ready: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < until) { if (ready()) return; SystemClock.sleep(40) }
        diagnostics(message)
        NavigationAuditEvidence.capture("compact-error-failure")
        assertTrue(message, ready())
    }
    @Test fun touchOpenedDetailsReturnsToItsOriginAfterDpadDismissal() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(true)
        val host = ins.startActivitySync(Intent(ins.targetContext, PortraitFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val retry = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().then(parentKeyProbe())) {
                    PlayerErrorPanel("Source error: NoDeclaredBrand", retry, Modifier.align(Alignment.Center)) { copyLogs ->
                        PlayerErrorActions(false, false, {}, {}, {}, {}, {}, copyLogs, retryModifier = Modifier.focusRequester(retry))
                    }
                }
            } } }
            await("Touch action is mounted") { owner("Details") != null }
            assertTrue(owner("Details")!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("Details native window is attached") { node("Close playback details") != null }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("First D-pad input enters the child close action") { focused("Close playback details") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Child D-pad use returns to the touch-opened origin in its active native window") {
                node("Close playback details") == null && focused("Details") && parentReady(host, "Details")
            }
            diagnostics("touch before immediate Down")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            diagnostics("touch after immediate Down")
            await("Immediate Down reaches Retry without a late origin request") { focused("Retry") && parentReady(host, "Retry") }
            SystemClock.sleep(250)
            assertTrue("No later restoration steals the next key", focused("Retry"))
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
    @Test fun portraitRecoveryKeepsRetryAndDetailsReachable() = verify(false)
    @Test fun wideRecoveryKeepsRetryAndDetailsReachable() = verify(true)
    private fun verify(wide: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
        val host = ins.startActivitySync(Intent(ins.targetContext, type)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        val retries = AtomicInteger(); val selected = mutableSetOf<String>(); val authentications = AtomicInteger()
        var busy by mutableStateOf(false)
        val failure = "Error code parsing container unsupported\nNoDeclaredBrand\n" + (1..50).joinToString("\n") { "Technical detail $it" }
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val retry = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().then(parentKeyProbe())) {
                    val episode = PlayingMedia(MediaItem("episode", "Episode 12", null, null,
                        seasonNumber = 1, episodeNumber = 12), "https://media.invalid", CatalogType.SERIES,
                        series = MediaItem("show", "Bigg Boss", null, null))
                    PlayerErrorPanel(failure, retry, Modifier.align(Alignment.Center).padding(16.dp),
                        playing = episode, engine = "ExoPlayer") { copyLogs ->
                        PlayerErrorActions(false, true, { selected += "previous" }, { selected += "back" },
                            { retries.incrementAndGet() }, { selected += "next" }, { selected += "player" },
                            onCopyLogs = copyLogs,
                            retryModifier = Modifier.focusRequester(retry), onReauthenticate = { authentications.incrementAndGet(); busy = true }, reauthenticating = busy,
                            onChooseSource = { selected += "source" })
                    }
                }
            } } }
            await("Recovery enters its persistent Retry action") { focused("Retry") }
            assertNull("Technical output is hidden until requested", node("Playback error details"))
            val height = rect("Retry").height()
            NavigationAuditEvidence.capture("aligned-recovery-$wide")
            val width = rect("Retry").width()
            if (width * 2 <= host.resources.displayMetrics.widthPixels) {
                val previous = rect("Previous channel")
                val next = rect("Next channel")
                val back = rect("Go back")
                assertEquals(previous.top, next.top)
                assertTrue(previous.right < next.left)
                if (previous.top == back.top) {
                    assertTrue(previous.right < back.left && back.right < next.left)
                } else assertEquals(back.top, rect("Retry").top)
                assertEquals(rect("Choose source and quality").top, rect("Copy logs").top)
            }
            for (label in listOf("Copy logs", "Restart app", "Exit app")) {
                navigateSheetDpadTo(label)
                assertEquals("Equal height for $label", height, rect(label).height())
                assertEquals("Equal width for $label", width, rect(label).width())
            }
            for (label in listOf("Previous channel", "Go back", "Next channel", "Reauthenticate", "Choose player", "Choose source and quality")) {
                navigateSheetDpadTo(label)
                assertEquals("All recovery buttons share one compact height", height, rect(label).height())
                assertEquals("All recovery buttons share one width", width, rect(label).width())
            }
            navigateSheetDpadTo("Retry")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Explicit Retry invokes only retry") { retries.get() == 1 }
            assertTrue(selected.isEmpty())
            navigateSheetDpadTo("Reauthenticate")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Signing in preserves the mounted focus target") { focused("Signing in…") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("Repeated OK cannot start parallel authentication", 1, authentications.get())
            navigateSheetDpadTo("Details")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Details opens on its close control") { node("Playback error details") != null && focused("Close playback details") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Technical details can receive D-pad scrolling") { focused("Playback error details") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Closing details returns directly to Details in its active native window") {
                node("Playback error details") == null && focused("Details") && parentReady(host, "Details")
            }
            diagnostics("remote before immediate Down, wide=$wide")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            diagnostics("remote after immediate Down, wide=$wide")
            await("One remote Down from Details reaches Retry") { focused("Retry") && parentReady(host, "Retry") }
            NavigationAuditEvidence.capture("compact-error-$wide")
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
