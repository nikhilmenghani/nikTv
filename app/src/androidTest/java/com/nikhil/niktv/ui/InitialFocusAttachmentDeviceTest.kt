package com.nikhil.niktv.ui

import android.content.Intent
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class InitialFocusAttachmentDeviceTest {
    @Test fun delayedEntryWaitsForAttachmentWithoutFocusingTheFirstChildOrStealingLaterFocus() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        // Connect before launching the window so Fire OS receives its first
        // accessibility window events through this instrumentation connection.
        val automation = ins.uiAutomation
        val originalFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val preHostWindows = "Pre-host flags=${automation.serviceInfo.flags} windows=${automation.windows.map {
            "${it.id}:type=${it.type},active=${it.isActive},focused=${it.isFocused}"
        }} root=${automation.rootInActiveWindow?.packageName}"
        android.util.Log.i("NikTvFocusDiagnostic", preHostWindows)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        var showTarget by mutableStateOf(false)
        var refresh by mutableIntStateOf(0)
        val events = CopyOnWriteArrayList<String>()
        val parentPlaced = AtomicBoolean()
        var targetPlaced by mutableStateOf(false)
        val compositionState = AtomicReference("Not composed")
        val diagnostics = CopyOnWriteArrayList<String>()
        diagnostics += preHostWindows
        var targetForProbe: FocusRequester? = null
        fun diagnostic(message: String) {
            diagnostics += message
            android.util.Log.i("NikTvFocusDiagnostic", message)
        }
        fun node(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                // Walk the newly fetched snapshot. A failed refresh of a virtual
                // Fire OS node does not make the original snapshot unusable.
                if (n == null) return null
                if (n.text?.toString() == label) return n
                for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
                return null
            }
            return walk(ins.uiAutomation.rootInActiveWindow)
        }
        fun focused(label: String): Boolean {
            var n = node(label)
            while (n != null) { if (n.isFocused) return true; n = n.parent }
            return false
        }
        fun failureDiagnostics() {
            val root = ins.uiAutomation.rootInActiveWindow
            diagnostic("Fresh accessibility root package=${root?.packageName} window=${root?.windowId} children=${root?.childCount}")
            fun walk(n: AccessibilityNodeInfo?, depth: Int = 0) {
                n ?: return
                if (n.text != null || n.isFocusable) diagnostic("${" ".repeat(depth)}${n.text ?: n.contentDescription} focused=${n.isFocused} visible=${n.isVisibleToUser} focusable=${n.isFocusable}")
                repeat(n.childCount) { walk(n.getChild(it), depth + 1) }
            }
            walk(root)
            val freshAction = node("Unrelated first action")
            diagnostic("Fresh unrelated node=${freshAction != null}; its refresh result=${freshAction?.refresh()}; root refresh result=${root?.refresh()}")
            ins.runOnMainSync {
                diagnostic("UI state: ${compositionState.get()}; hostWindowFocused=${host.hasWindowFocus()} parentPlaced=${parentPlaced.get()} targetPlaced=$targetPlaced events=$events")
                // Probe only after preserving the original failed expectation.
                // Its result cannot turn a failed entry into a passing test.
                val probe = runCatching { targetForProbe?.requestFocus() }
                diagnostic("Post-failure requestFocus probe=${probe.getOrNull()} error=${probe.exceptionOrNull()?.javaClass?.simpleName} events=$events")
            }
            java.io.File(ins.targetContext.cacheDir, "initial-focus-diagnostics.txt")
                .writeText(diagnostics.joinToString("\n"))
        }
        fun await(label: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 5000
            while (SystemClock.uptimeMillis() < end) { if (condition()) return; SystemClock.sleep(20) }
            NavigationAuditEvidence.capture("initial-focus-attachment-failure")
            runCatching { failureDiagnostics() }.onFailure {
                android.util.Log.e("NikTvFocusDiagnostic", "Could not complete failure diagnostics", it)
            }
            fail(label)
        }
        try {
            ins.setInTouchMode(false)
            await("Fresh fixture window owns focus") { host.hasWindowFocus() }
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val target = remember { FocusRequester() }
                val inputMode = LocalInputModeManager.current.inputMode
                val windowFocused = LocalWindowInfo.current.isWindowFocused
                SideEffect {
                    targetForProbe = target
                    compositionState.set("composeWindowFocused=$windowFocused inputMode=$inputMode showTarget=$showTarget")
                }
                Column(Modifier.fillMaxSize().padding(24.dp).onGloballyPositioned {
                    if (parentPlaced.compareAndSet(false, true)) diagnostic("Parent placed size=${it.size}")
                }
                    .initialFocusEntry(target, targetReady = targetPlaced), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NikTvSecondaryActionButton({}, Modifier.onFocusChanged { if (it.isFocused) events += "unrelated" }) { Text("Unrelated first action") }
                    if (showTarget) NikTvSecondaryActionButton({}, Modifier.focusRequester(target)
                        .onGloballyPositioned { if (!targetPlaced) diagnostic("Target placed size=${it.size}"); targetPlaced = true }
                        .onFocusChanged { if (it.isFocused) { assertTrue("Target is placed before entry", targetPlaced); events += "target" } }) {
                        Text("Selected action")
                    }
                    NikTvSecondaryActionButton({}, Modifier.onFocusChanged { if (it.isFocused) events += "next" }) { Text("Next action") }
                    Text("Metadata $refresh")
                }
            } } }
            await("Parent is placed while its requested target is absent") { parentPlaced.get() && node("Unrelated first action") != null }
            diagnostic("Post-mount windows=${automation.windows.map { "${it.id}:active=${it.isActive},focused=${it.isFocused}" }} root=${automation.rootInActiveWindow?.packageName}")
            // Fire OS may reset Touch mode while a newly launched native view
            // attaches. Exercise a genuine remote event while entry is pending.
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            ins.waitForIdleSync()
            assertNull(node("Selected action"))
            assertTrue("Entry cannot fall through to an unrelated first child", events.isEmpty())
            ins.runOnMainSync { showTarget = true }
            await("The attached target receives entry") { focused("Selected action") }
            assertEquals(listOf("target"), events.toList())
            NavigationAuditEvidence.capture("initial-focus-delayed-target")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("User can move to the next action") { focused("Next action") }
            ins.runOnMainSync { refresh++ }
            ins.waitForIdleSync()
            assertTrue("Later redraw cannot reclaim initial entry", focused("Next action"))
            assertEquals(listOf("target", "next"), events.toList())
        } finally {
            ins.runOnMainSync { host.finish() }
            ins.setInTouchMode(true)
            automation.serviceInfo = automation.serviceInfo.apply { flags = originalFlags }
        }
    }
}
