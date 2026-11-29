package com.nikhil.niktv.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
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
    private fun await(message: String, check: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 8000
        while (SystemClock.elapsedRealtime() < end) { if (check()) return; Thread.sleep(40) }
        NavigationAuditEvidence.capture("profile-code-failed")
        fail(message)
    }
    private fun key(code: Int) = ins.sendKeyDownUpSync(code)
    private fun activate(text: String) {
        await("Action $text is reachable") { button(text) != null }
        button(text)!!.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        assertTrue("Focus $text", button(text)!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("Focus settles on $text") { button(text)?.isFocused == true }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    @Test fun profileCodeOnlyLoadsOnOkAndSelectionWaitsForSave() {
        require(ins.targetContext.packageName.endsWith(".regression"))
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
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches Cancel") { button("Cancel")?.isFocused == true }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Done") { button("Done")?.isFocused == true }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Code dialog returns to its originating row") {
                find { it.isEditable } == null && button("Provider profile code")?.isFocused == true
            }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down scrolls to Load provider portals") { button("Load provider portals")?.isFocused == true }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Load is explicit") { request.get() != null }
            assertEquals("ENT|00:11:22:33:44:55|serial", request.get())
            await("Loading retains the same button focus") { button("Loading portals…")?.isFocused == true }
            NavigationAuditEvidence.capture("profile-code-loading-focused")
            ins.runOnMainSync { release.complete(Unit) }
            await("Loading completes without moving focus") { button("Load provider portals")?.isFocused == true }
            assertNull(saved.get())
            assertNull(registration.get())
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches first portal") { button("Imported")?.isFocused == true }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected portal stays focused") { button("Imported · Selected")?.isFocused == true }
            assertEquals(chosen, registration.get())
            assertNull("Choosing a portal cannot save it implicitly", saved.get())
            NavigationAuditEvidence.capture("profile-code-selected-focused")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches the other portal") { button("Other")?.isFocused == true }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches Save") { button("Save portal")?.isFocused == true }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Save commits imported credentials") { saved.get() == chosen }
        } finally {
            ins.runOnMainSync { host.finish() }
        }
    }
}
