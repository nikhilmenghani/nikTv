package com.nikhil.niktv.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.ProfileCodeResult
import com.nikhil.niktv.model.PortalProfile
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test

/** The real connection editor, with the network boundary replaced; never contacts a provider. */
class ProfileCodeSetupDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun find(test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            node ?: return null
            if (test(node)) return node
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun label(text: String) = find { it.text?.toString()?.lineSequence()?.any { line -> line == text } == true }
    private fun button(text: String): AccessibilityNodeInfo? {
        var node = label(text)
        repeat(8) { if (node?.isClickable == true) return node; node = node?.parent }
        return null
    }
    private fun focused(text: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT !in 29..32) return button(text)?.isFocused == true
        var result = false
        ins.runOnMainSync {
            fun visit(view: android.view.View) {
                if (view is ViewRootForTest) result = result || view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).any {
                    it.config.getOrNull(SemanticsProperties.Focused) == true &&
                        (text in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                            it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { label -> text in label.text.lineSequence() })
                }
                if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
        }
        return result
    }
    private fun nativeEditorFocused(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 29) return find { it.isEditable && it.isFocused } != null
        var focused = false
        ins.runOnMainSync {
            fun visit(view: android.view.View) {
                if (view is ViewRootForTest) focused = focused || view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).any {
                    it.config.getOrNull(SemanticsProperties.EditableText) != null &&
                        it.config.getOrNull(SemanticsProperties.Focused) == true
                }
                if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
        }
        return focused
    }
    private fun recordEditorState(stage: String) {
        val lines = mutableListOf<String>()
        if (android.os.Build.VERSION.SDK_INT >= 29) ins.runOnMainSync {
            android.view.inspector.WindowInspector.getGlobalWindowViews().forEachIndexed { index, root ->
                val location = IntArray(2).also(root::getLocationOnScreen)
                lines += "root=$index class=${root.javaClass.simpleName} focused=${root.hasWindowFocus()} shown=${root.isShown} " +
                    "bounds=${location.toList()}/${root.width}x${root.height} " +
                    "imeInsetVisible=${androidx.core.view.ViewCompat.getRootWindowInsets(root)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())}"
                fun visit(view: android.view.View) {
                    if (view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).forEach { n ->
                        val labels = n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                            n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                        val editable = n.config.getOrNull(SemanticsProperties.EditableText)?.text
                        val ownsFocus = n.config.getOrNull(SemanticsProperties.Focused) == true
                        if (ownsFocus || editable != null || labels.any { it in listOf("Provider profile code", "Cancel", "Done") })
                            lines += "root=$index focus=$ownsFocus editable=$editable labels=$labels bounds=${n.boundsInWindow}"
                    }
                    if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                }
                visit(root)
            }
        }
        lines += "native windows=" + ins.uiAutomation.windows.joinToString { "type=${it.type}/active=${it.isActive}/focused=${it.isFocused}" }
        ins.sendStatus(2, Bundle().apply { putString("stream", "\nProfile-code editor [$stage]:\n${lines.joinToString("\n")}\n") })
        NavigationAuditEvidence.capture("profile-code-$stage")
    }
    private fun await(message: String, check: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 8000
        while (SystemClock.elapsedRealtime() < end) { if (check()) return; Thread.sleep(40) }
        NavigationAuditEvidence.capture("profile-code-failed")
        fail(message)
    }
    private fun key(code: Int) = ins.sendKeyDownUpSync(code)
    private fun activate(text: String) {
        // Fire OS exposes visible descendants only. Reveal a lower form action
        // before querying its button rather than waiting on an offscreen node.
        val revealDeadline = SystemClock.elapsedRealtime() + 8000
        while (button(text) == null && SystemClock.elapsedRealtime() < revealDeadline) {
            val scroll = find { it.isScrollable } ?: break
            if (!scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break
            SystemClock.sleep(40)
        }
        await("Action $text is reachable") { button(text) != null }
        button(text)!!.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        assertTrue("Focus $text", button(text)!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("Focus settles on $text") { focused(text) }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    @Test fun profileCodeOnlyLoadsOnOkAndSelectionWaitsForSave() {
        require(ins.targetContext.packageName.endsWith(".regression"))
        val oldFlags = ins.uiAutomation.serviceInfo.flags
        ins.uiAutomation.serviceInfo = ins.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val previous = PortalProfile("Original", "https://original.invalid/c/", "00:11:22:33:44:55", "serial")
        val chosen = previous.copy(name = "Imported", portalUrl = "https://new.invalid:8080/c/")
        val saved = AtomicReference<PortalProfile?>()
        val request = AtomicReference<String?>()
        val registration = AtomicReference<PortalProfile?>()
        val release = CompletableDeferred<Unit>()
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                PortalConnectionEditor(previous, false, saved::set, {}, {}, profileCodeLoader = { code, mac, serial ->
                    request.set("$code|$mac|$serial")
                    release.await()
                    ProfileCodeResult("canonical", listOf(chosen, previous.copy(name = "Other")))
                }, profileCodeRegistration = registration::set)
            } } }
            await("Editor opened") { label("Edit portal") != null }
            NavigationAuditEvidence.capture("profile-code-editor")
            assertNull(request.get())
            activate("Use a Cast4k profile code")
            await("Code row is visible") { label("Provider profile code") != null }
            button("Provider profile code")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            assertNull("Focus must not start loading or show a text editor", find { it.isEditable })
            activate("Provider profile code")
            await("OK opens code input") { find { it.isEditable && it.isFocused } != null }
            assertTrue(find { it.isEditable && it.isFocused }!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,
                Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "ENT") }))
            // Cover the same real IME handoff on phone, tablet and TV. Arrows
            // belong to the editor only after its visible keyboard is dismissed.
            await("The native keyboard is visibly open while its field owns focus") {
                visibleImeWindowRoot(ins) != null && nativeEditorFocused()
            }
            recordEditorState("before-ime-back")
            assertEditableFocusAcrossImeDismissal(ins) {
                key(KeyEvent.KEYCODE_BACK)
                recordEditorState("after-ime-back")
                await("Keyboard closes while the code prompt retains its field focus") {
                    visibleImeWindowRoot(ins) == null && nativeEditorFocused()
                }
            }
            recordEditorState("before-form-down")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            recordEditorState("after-form-down")
            await("Down reaches Cancel") { focused("Cancel") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Done") { focused("Done") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Code dialog returns to its originating row") {
                find { it.isEditable } == null && focused("Provider profile code")
            }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down scrolls to Load provider portals") { focused("Load provider portals") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Load is explicit") { request.get() != null }
            assertEquals("ENT|00:11:22:33:44:55|serial", request.get())
            await("Loading retains the same button focus") { focused("Loading portals…") }
            NavigationAuditEvidence.capture("profile-code-loading-focused")
            ins.runOnMainSync { release.complete(Unit) }
            await("Loading completes without moving focus") { focused("Load provider portals") }
            assertNull(saved.get())
            assertNull(registration.get())
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches first portal") { focused("Imported") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected portal stays focused") { focused("Imported · Selected") }
            assertEquals(chosen, registration.get())
            assertNull("Choosing a portal cannot save it implicitly", saved.get())
            NavigationAuditEvidence.capture("profile-code-selected-focused")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches the other portal") { focused("Other") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches Save") { focused("Save portal") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Save commits imported credentials") { saved.get() == chosen }
        } finally {
            ins.runOnMainSync { host.finish() }
            ins.uiAutomation.serviceInfo = ins.uiAutomation.serviceInfo.apply { flags = oldFlags }
        }
    }
}
