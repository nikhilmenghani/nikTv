package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** Real nested sheet windows and TV choices; no profile, provider or playback access. */
@androidx.test.filters.SdkSuppress(minSdkVersion = 29)
class SettingsPickerWindowFocusDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val tracedWindows = linkedSetOf<Window>()
    private val nativeFocusObservers = linkedMapOf<ViewTreeObserver, ViewTreeObserver.OnGlobalFocusChangeListener>()
    private fun main(action: () -> Unit) = ins.runOnMainSync(action)
    private fun await(message: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8_000L
        while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(35L) }
        NavigationAuditEvidence.capture("settings-picker-window-failure")
        assertTrue(message, check())
    }
    private fun nodes(): List<SemanticsNode> {
        val result = mutableListOf<SemanticsNode>()
        main {
            fun visit(view: View) {
                if (view is ViewRootForTest) result += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() && it.hasFocus() && it.isShown }.forEach(::visit)
        }
        return result
    }
    private fun labelled(node: SemanticsNode, label: String) =
        label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().firstOrNull()?.text == label
    private fun focused(label: String, role: Role? = null) = nodes().any {
        it.config.getOrNull(SemanticsProperties.Focused) == true && labelled(it, label) &&
            (role == null || it.config.getOrNull(SemanticsProperties.Role) == role)
    }
    private fun choiceFocused(number: Int) = focused("Choice $number", Role.RadioButton)
    private fun click(label: String) {
        var accepted = false
        main {
            fun visit(view: View) {
                if (!accepted && view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                    .firstOrNull { labelled(it, label) && it.config.getOrNull(SemanticsActions.OnClick) != null }
                    ?.let { accepted = it.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true }
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
        }
        assertTrue("The current native window accepts $label", accepted)
    }
    private fun assertFocusedAcrossFrames(label: String, role: Role? = null) {
        repeat(8) {
            val frame = CountDownLatch(1)
            var observer: ViewTreeObserver? = null
            val listener = ViewTreeObserver.OnPreDrawListener { frame.countDown(); true }
            main {
                val root = WindowInspector.getGlobalWindowViews().last { it.isShown && it.hasWindowFocus() }
                observer = root.viewTreeObserver
                observer!!.addOnPreDrawListener(listener)
                root.postInvalidateOnAnimation()
            }
            val rendered = try { frame.await(1, TimeUnit.SECONDS) } finally {
                main { observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener) }
            }
            assertTrue("The active sheet renders a frame", rendered)
            assertTrue("Focus remains on $label throughout redraw", focused(label, role))
        }
    }
    private fun nativeIdentity(view: View?): String = view?.let {
        "${it.javaClass.simpleName}@${System.identityHashCode(it)}"
    } ?: "none"
    private fun recordNative(stage: String, root: View) {
        android.util.Log.d("InitialFocusEntry", "native stage=$stage root=${nativeIdentity(root)} " +
            "window=${root.hasWindowFocus()} hasFocus=${root.hasFocus()} focused=${root.isFocused} " +
            "touch=${root.isInTouchMode} owner=${nativeIdentity(root.findFocus())}")
        fun visit(view: View) {
            if (view is ViewRootForTest) android.util.Log.d("InitialFocusEntry",
                "native-compose stage=$stage view=${nativeIdentity(view)} window=${view.hasWindowFocus()} " +
                    "hasFocus=${view.hasFocus()} focused=${view.isFocused} touch=${view.isInTouchMode} " +
                    "owner=${nativeIdentity(view.findFocus())}")
            if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
        }
        visit(root)
    }
    private fun traceWindow(window: Window) {
        if (!tracedWindows.add(window)) return
        android.util.Log.d("InitialFocusEntry", "native-window id=${System.identityHashCode(window)} " +
            "type=${window.attributes.type} flags=${window.attributes.flags} softInput=${window.attributes.softInputMode} " +
            "callback=${window.callback?.javaClass?.simpleName}")
    }
    /** Observe native ownership without replacing callbacks, focusing a view or waiting. */
    private fun traceNative(stage: String, host: ComponentActivity) = main {
        traceWindow(host.window)
        val roots = WindowInspector.getGlobalWindowViews()
        fun discover(view: View) {
            generateSequence<Any>(view) { current -> when (current) {
                is View -> current.parent
                is android.view.ViewParent -> current.parent
                else -> null
            } }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window?.let(::traceWindow)
            if (view is ViewGroup) repeat(view.childCount) { discover(view.getChildAt(it)) }
        }
        roots.forEach { root ->
            discover(root)
            val observer = root.viewTreeObserver
            if (observer !in nativeFocusObservers) {
                val listener = ViewTreeObserver.OnGlobalFocusChangeListener { old, new ->
                    android.util.Log.d("InitialFocusEntry", "native-focus-change old=${nativeIdentity(old)} new=${nativeIdentity(new)}")
                    recordNative("global-focus-change", root)
                }
                nativeFocusObservers[observer] = listener
                observer.addOnGlobalFocusChangeListener(listener)
            }
            recordNative(stage, root)
        }
    }
    @Test fun tvSelectedMiddleChoiceAcceptsOneUpAndReturnsWithoutReclaimingFocus() = verify(false)
    @Test fun touchOpenedTvPickerAcceptsItsFirstRemoteKeyWithoutOpeningAnIme() = verify(true)
    private fun verify(touch: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        val selected = AtomicInteger(12)
        val redraw = mutableIntStateOf(0)
        try {
            main { host.setContent {
                val config = Configuration(LocalConfiguration.current).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
                }
                CompositionLocalProvider(LocalConfiguration provides config, LocalSettingsTv provides true) {
                    MaterialTheme(colorScheme = NikColors) {
                        var current by remember { mutableIntStateOf(12) }
                        val row = remember { FocusRequester() }
                        Column(Modifier.fillMaxSize().padding(24.dp).initialFocusEntry(row)) {
                            SettingsPickerRow("Fixture picker", (1..20).map { it to "Choice $it" }, current,
                                onSelect = { current = it; selected.set(it) }, description = "Fixture update ${redraw.intValue}",
                                modifier = Modifier.focusRequester(row))
                        }
                    }
                }
            } }
            await("The genuine host window focuses the picker row") { focused("Fixture picker") }
            if (touch) { ins.setInTouchMode(true); click("Fixture picker") }
            else ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("The new native sheet enters the actual selected choice") { choiceFocused(12) }
            // The progressive sheet grows from a list to a grid. Check vertical
            // movement in the actual column, including off-viewport options.
            val options = nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }
            var columns = 0
            main {
                val top = options.single { labelled(it, "Choice 12") }.positionInRoot.y
                columns = options.count { it.positionInRoot.y == top }
            }
            assertTrue("Expected one to three choices per row, got $columns", columns in 1..3)
            val above = 12 - columns
            val twiceAbove = above - columns
            traceNative("before-first-up", host)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            traceNative("after-first-up", host)
            await("One immediate Up reaches Choice $above in the same column") { choiceFocused(above) }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("A second Up reaches Choice $twiceAbove") { choiceFocused(twiceAbove) }
            assertFocusedAcrossFrames("Choice $twiceAbove", Role.RadioButton)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down returns to the choice above the original selection") { choiceFocused(above) }
            NavigationAuditEvidence.capture("settings-picker-first-up-$touch")
            main { redraw.intValue++ }
            assertFocusedAcrossFrames("Choice $above", Role.RadioButton)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("The real selected neighbour is applied") { selected.get() == above }
            await("Dismissing the child window returns to the surviving row") { focused("Fixture picker") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Reopening enters the updated selected choice") { choiceFocused(above) }
            traceNative("before-reopen-up", host)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            traceNative("after-reopen-up", host)
            await("A subsequent opening still accepts one Up") { choiceFocused(twiceAbove) }
            assertFocusedAcrossFrames("Choice $twiceAbove", Role.RadioButton)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back restores row focus after the native window closes") { focused("Fixture picker") }
            assertEquals("Back does not select a different value", above, selected.get())
            assertFalse("A choice picker must never open the keyboard", ins.uiAutomation.windows.any {
                it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
            })
        } finally { main {
            nativeFocusObservers.forEach { (observer, listener) ->
                if (observer.isAlive) observer.removeOnGlobalFocusChangeListener(listener)
            }
            nativeFocusObservers.clear()
            tracedWindows.clear()
            host.finish()
        } }
    }
}
