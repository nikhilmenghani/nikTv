package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** Local controls only; TV focus must not require switching the global input mode. */
class TvActionFocusabilityDeviceTest {
    @Test fun touchReportedTvActionsKeepExplicitFocusAndModalReturnWithoutFallback() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val targets = List(6) { FocusRequester() }
        val focused = List(6) { AtomicBoolean() }
        val events = CopyOnWriteArrayList<String>()
        val modeRequests = AtomicInteger()
        val mounted = AtomicBoolean()
        val fixedTouch = object : InputModeManager {
            override val inputMode = InputMode.Touch
            override fun requestInputMode(inputMode: InputMode): Boolean { modeRequests.incrementAndGet(); return false }
        }
        val open = mutableStateOf(false)
        val restoredBeforeDismissal = AtomicBoolean()
        val modalFocus = AtomicBoolean()
        fun await(message: String, check: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 6000
            while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(30) }
            NavigationAuditEvidence.capture("tv-action-touch-focus-failure")
            fail("$message; focus events=$events")
        }
        try {
            ins.setInTouchMode(true)
            ins.runOnMainSync { host.setContent {
                val television = Configuration(LocalConfiguration.current).apply {
                    uiMode = uiMode and Configuration.UI_MODE_TYPE_MASK.inv() or Configuration.UI_MODE_TYPE_TELEVISION
                }
                CompositionLocalProvider(LocalConfiguration provides television, LocalInputModeManager provides fixedTouch) {
                    MaterialTheme(colorScheme = NikColors) {
                        fun target(index: Int) = Modifier.width(220.dp).height(48.dp).focusRequester(targets[index])
                            .onFocusChanged { focused[index].set(it.isFocused); if (it.isFocused) events += "action-$index" }
                        Column(Modifier.fillMaxSize().padding(20.dp).onGloballyPositioned { mounted.set(true) },
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NikTvPrimaryActionButton({}, target(0)) { Text("Primary") }
                            NikTvSecondaryActionButton({}, target(1)) { Text("Secondary origin") }
                            NikTvTextActionButton({}, target(2)) { Text("Text action") }
                            NikTvActionButton("Direct action", {}, target(3))
                            NikTvSecondaryActionButton({}, target(4), enabled = false) { Text("Disabled") }
                            NikTvSecondaryActionButton({}, target(5).focusProperties { canFocus = false }) { Text("Excluded by caller") }
                        }
                        if (open.value) {
                            val close = remember { FocusRequester() }
                            fun dismiss() {
                                restoredBeforeDismissal.set(targets[1].requestFocus())
                                open.value = false
                            }
                            Dialog(onDismissRequest = ::dismiss) {
                                // A native dialog installs its own platform
                                // locals. Project the same TV fixture inside
                                // that owner as well as in the parent window.
                                CompositionLocalProvider(LocalConfiguration provides television, LocalInputModeManager provides fixedTouch) {
                                    Column(Modifier.initialFocusEntry(close).padding(20.dp)) {
                                        NikTvSecondaryActionButton(::dismiss, Modifier.focusRequester(close).onFocusChanged {
                                            modalFocus.set(it.isFocused); if (it.isFocused) events += "modal"
                                        }) { Text("Close modal") }
                                    }
                                }
                            }
                        }
                    }
                }
            } }
            await("The local TV window is mounted") { host.hasWindowFocus() && mounted.get() }
            ins.waitForIdleSync()
            for (index in 0..3) {
                var accepted = false
                ins.runOnMainSync { accepted = runCatching { targets[index].requestFocus() }.getOrDefault(false) }
                assertTrue("TV action $index accepts explicit focus while input remains Touch", accepted)
                await("TV action $index owns actual focus") { focused[index].get() }
            }
            for (index in 4..5) {
                var accepted = true
                ins.runOnMainSync { accepted = runCatching { targets[index].requestFocus() }.getOrDefault(false) }
                assertFalse("Disabled/excluded TV action $index cannot receive focus", accepted)
                assertFalse(focused[index].get())
            }
            ins.runOnMainSync { assertTrue(targets[1].requestFocus()) }
            await("Modal origin owns focus") { focused[1].get() }
            events.clear()
            ins.runOnMainSync { open.value = true }
            await("Modal action receives focus without changing input mode") { modalFocus.get() }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Modal returns directly to its origin") { !open.value && host.hasWindowFocus() && focused[1].get() }
            assertTrue("Origin accepts restoration before the native modal is removed", restoredBeforeDismissal.get())
            assertTrue("No unrelated action may gain focus during modal return: $events",
                events.all { it == "modal" || it == "action-1" })
            assertEquals("TV focus never requests a global Keyboard mode", 0, modeRequests.get())
            NavigationAuditEvidence.capture("tv-action-touch-modal-return")
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
