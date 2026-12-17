package com.nikhil.niktv.torrent

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.discovery.LocalPortalSearchTrace
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class TorrentSearchFocusDeviceTest {
    @Test fun touchActivationOpensKeyboard() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.setInTouchMode(true)
            val expanded = mutableStateOf(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                if (expanded.value) TorrentTextField("", {}, "Search movies or series", Modifier.padding(top = 48.dp),
                    androidx.compose.ui.text.input.KeyboardType.Text, activationRequest = 1, submit = {})
                else androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    NikTvActionButton("Search", { expanded.value = true })
                }
            } } }
            ins.waitForIdleSync()
            val view = host.window.decorView
            val time = SystemClock.uptimeMillis()
            for (action in 0..1) {
                val event = android.view.MotionEvent.obtain(time, SystemClock.uptimeMillis(), action,
                    view.width / 2f, view.height / 2f, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
                try { ins.sendPointerSync(event) } finally { event.recycle() }
            }
            ins.waitForIdleSync()
            assertTrue("Tap activated Search", expanded.value)
            val until = SystemClock.uptimeMillis() + 6_000
            while (SystemClock.uptimeMillis() < until) {
                if (host.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return
                Thread.sleep(50)
            }
            fail("Touch activation did not open the keyboard")
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun arrowsExitReadOnlyFieldAndSecondOkReopensKeyboard() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        SearchTestWindows.observe(ins)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val field = FocusRequester()
        val submissions = AtomicInteger()
        val unhandledBacks = AtomicInteger()
        val focusHistory = CopyOnWriteArrayList<String>()
        val trace = CopyOnWriteArrayList<String>()
        val imeAnimating = java.util.concurrent.atomic.AtomicBoolean()
        fun await(label: String, check: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 8_000
            while (SystemClock.uptimeMillis() < until) { if (check()) return; Thread.sleep(50) }
            NavigationAuditEvidence.capture("torrent-field-failure")
            trace.forEach { android.util.Log.w("NikTvSearchAudit", it) }
            ins.sendStatus(0, android.os.Bundle().apply { putString("stream", SearchTestWindows.diagnostics(ins)) })
            fail("$label; focus events=$focusHistory")
        }
        fun focused(label: String): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun find(n: AccessibilityNodeInfo?): Boolean {
                n ?: return false
                if (n.isFocused && ((label == "field" && n.className?.toString() == "android.widget.EditText") ||
                    (label == "next" && n.text?.toString() == "Next control"))) return true
                fun containsText(child: AccessibilityNodeInfo?): Boolean {
                    child ?: return false
                    if (child.text?.toString() == "Next control") return true
                    return (0 until child.childCount).any { containsText(child.getChild(it)) }
                }
                if (n.isFocused && label == "next" && containsText(n)) return true
                for (i in 0 until n.childCount) if (find(n.getChild(i))) return true
                return false
            }
            return find(ins.uiAutomation.rootInActiveWindow)
        }
        fun imeInsets() = host.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        fun ime() = imeInsets() || SearchTestWindows.keyboardVisible(ins)
        fun keyboardReady(): Boolean {
            var ready = false
            ins.runOnMainSync {
                val input = host.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                ready = !imeAnimating.get() && input.isAcceptingText && (host.hasWindowFocus() || !imeInsets())
            }
            return ready && ime()
        }
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync {
                host.window.decorView.setWindowInsetsAnimationCallback(object : android.view.WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                    override fun onPrepare(animation: android.view.WindowInsetsAnimation) {
                        if (animation.typeMask and WindowInsets.Type.ime() != 0) imeAnimating.set(true)
                    }
                    override fun onProgress(insets: WindowInsets, runningAnimations: MutableList<android.view.WindowInsetsAnimation>): WindowInsets = insets
                    override fun onEnd(animation: android.view.WindowInsetsAnimation) {
                        if (animation.typeMask and WindowInsets.Type.ime() != 0) imeAnimating.set(false)
                    }
                })
                host.onBackPressedDispatcher.addCallback(host, object : androidx.activity.OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() { unhandledBacks.incrementAndGet() }
                })
            }
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalPortalSearchTrace provides { trace.add("${SystemClock.uptimeMillis()} $it") }) {
                var value by remember { mutableStateOf("") }
                Column(Modifier.padding(top = 48.dp)) {
                    TorrentTextField(value, { value = it }, "Search movies or series",
                        Modifier.focusRequester(field).onFocusChanged { if (it.isFocused) focusHistory += "field" },
                        androidx.compose.ui.text.input.KeyboardType.Text, activationRequest = 1,
                        submit = { submissions.incrementAndGet() })
                    NikTvActionButton("Next control", {}, Modifier.onFocusChanged { if (it.isFocused) focusHistory += "next" })
                }
                }
            } } }
            ins.waitForIdleSync()
            await("Opening search via remote focuses the field") { focused("field") }
            assertFalse("Directional focus does not open IME", ime())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down exits the read-only editor") { focused("next") }
            NavigationAuditEvidence.capture("torrent-search-next-focus")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("Up returns to field") { focused("field") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK opens an attached keyboard after its native animation") { keyboardReady() }
            ins.sendStringSync("Bunny")
            focusHistory.clear()
            // Deliver a real hardware pair to the editor. Raw Enter aimed at
            // Fire TV's floating IME selects its current letter instead.
            assertTrue("The editor handles both hardware Enter halves", SearchTestWindows.hardwareEnter(ins, host))
            await("Search submits once and retains the read-only field") {
                submissions.get() == 1 && !imeInsets() && focused("field") && SearchTestWindows.appOwnsInput(ins)
            }
            ins.waitForIdleSync()
            assertFalse("No temporary focus on another control", focusHistory.contains("next"))
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Enter release leaves real Down navigation available") { focused("next") }
            assertEquals("Hardware release never submits again", 1, submissions.get())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("Up returns to the surviving read-only field") { focused("field") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Second OK opens an attached keyboard after its native animation") { keyboardReady() }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back returns the keyboard window to the app") { !imeInsets() && SearchTestWindows.appOwnsInput(ins) }
            assertTrue("IME dismissal retains field focus", focused("field"))
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down still navigates after second edit") { focused("next") }
            assertEquals("Editor Back must not reach the Activity fallback", 0, unhandledBacks.get())
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
