package com.nikhil.niktv.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.ProfilePin
import com.nikhil.niktv.data.UserProfile
import org.junit.Assert.*
import org.junit.Test

class ProfilePinDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun host(): androidx.activity.ComponentActivity {
        val type = if (InstrumentationRegistry.getArguments().getString("quiet") == "true") QuietFixtureHostActivity::class.java else PlaybackFixtureHostActivity::class.java
        return ins.startActivitySync(Intent(ins.targetContext, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as androidx.activity.ComponentActivity
    }
    private fun clickable(label: String): AccessibilityNodeInfo? {
        var target = find { it.text?.toString() == label }
        while (target != null && !target.isClickable) target = target.parent
        return target
    }
    private fun activate(label: String) {
        await("Fresh enabled action $label") { clickable(label)?.isEnabled == true }
        assertTrue(requireNotNull(clickable(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        ins.waitForIdleSync()
    }
    private fun enter(value: String) { value.forEach { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_0 + (it - '0')) } }

    private fun find(test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (test(n)) return n
            for (i in 0 until n.childCount) visit(n.getChild(i))?.let { return it }
            return null
        }
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun await(label: String, test: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 8_000
        while (SystemClock.elapsedRealtime() < until) { if (test()) return; Thread.sleep(40) }
        fail(label)
    }
    private fun contains(node: AccessibilityNodeInfo, label: String): Boolean {
        if (node.text?.toString() == label) return true
        for (i in 0 until node.childCount) node.getChild(i)?.let { if (contains(it, label)) return true }
        return false
    }
    private fun focused(label: String) = find { it.isFocused && contains(it, label) } != null

    @Test fun failedPasswordCheckOffersRetryThenUnlockWithoutSetup() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val unset = UserProfile("retry-fixture", "Retry fixture")
        val known = unset.copy(pinVerifier = ProfilePin.create("1357"))
        var reads = 0
        val request = ProfilePinRequest(unset, false) { if (++reads == 1) error("offline") else known }
        val host = host()
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { ProfilePinPrompt(request) } } }
            await("Verification failure offers retry") { request.checkError != null && focused("Cancel") }
            assertNull(find { it.text?.toString() == "Set password" })
            assertNull(find { it.text?.toString() == "New password (4 digits)" })
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Retry is reachable by D-pad") { focused("Retry") }
            NavigationAuditEvidence.capture("profile-password-retry")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Retry loads the remote password and focuses PIN") {
                find { it.text?.toString() == "Unlock Retry fixture" } != null && focused("1")
            }
            assertEquals(2, reads)
            assertNull(find { it.text?.toString() == "Set password" })
            assertFalse(request.result.isCompleted)
            NavigationAuditEvidence.capture("profile-password-remote-unlock")
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun backgroundPasswordArrivalReplacesSetupAndRetainsDialogFocus() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val unset = UserProfile("arrival-fixture", "Arrival fixture")
        val known = unset.copy(pinVerifier = ProfilePin.create("1357"))
        val request = ProfilePinRequest(unset, false) { unset }
        val backgroundFocus = java.util.concurrent.CopyOnWriteArrayList<String>()
        val host = host()
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                Column {
                    NikTvSecondaryActionButton(onClick = {}, modifier = Modifier.onFocusChanged {
                        if (it.isFocused) backgroundFocus += "Back"
                    }) { Text("Fixture Back") }
                    ProfilePinPrompt(request)
                }
            } } }
            await("Verified unset profile offers setup") { focused("1") }
            activate("Confirm password")
            await("Confirmation owns focus before the remote update") { find { it.text?.toString() == "Confirm password" } != null }
            backgroundFocus.clear()
            ins.runOnMainSync { request.refresh(known) }
            await("Remote password switches directly to Unlock") {
                find { it.text?.toString() == "Unlock Arrival fixture" } != null &&
                    find { it.text?.toString() == "Confirm password" } == null && focused("1")
            }
            assertTrue("Background Back must never gain focus during this transition", backgroundFocus.isEmpty())
            assertNull(find { it.text?.toString() == "Set password" })
            assertFalse(request.completeSetup("replacement"))
            NavigationAuditEvidence.capture("profile-password-arrived-during-setup")
        } finally { ins.runOnMainSync { host.finish() } }
    }
    @Test fun unavailableGithubAllowsOverrideUnlockWithoutPasswordSetup() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val request = ProfilePinRequest(UserProfile("offline-fixture", "Offline fixture"), false) { error("offline") }
        val host = host()
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { ProfilePinPrompt(request) } } }
            await("Offline unlock is offered after a failed read") { request.checkError != null && focused("Cancel") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Retry remains in its usual place") { focused("Retry") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Offline action is reachable") { focused("Offline") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Offline opens the PIN editor, not Set password") { focused("1") && request.usingOffline }
            assertNull(find { it.text?.toString() == "Set password" })
            enter("2564")
            assertNull("PIN entry must never create an editable IME field", find { it.isEditable })
            await("Override opens the cached profile") { request.result.isCompleted }
            assertTrue(kotlinx.coroutines.runBlocking { request.result.await() })
            assertNull(request.newPinVerifier)
        } finally { ins.runOnMainSync { host.finish() } }
    }
    @Test fun fourthDigitAutomaticallyChecksLoginAndWrongPinCanBeRetried() {
        require(ins.targetContext.packageName.endsWith(".regression"))
        val profile = UserProfile("auto-pin-fixture", "Auto PIN fixture", pinVerifier = ProfilePin.create("1357"))
        for (hardware in listOf(true, false)) {
            val request = ProfilePinRequest(profile, deleting = false)
            val host = host()
            try {
                ins.setInTouchMode(false)
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { ProfilePinPrompt(request) } } }
                await("Unlock keypad is ready") { focused("1") }
                enter("135")
                ins.waitForIdleSync()
                assertFalse("Three digits cannot submit", request.result.isCompleted)
                enter("0")
                await("Wrong fourth digit is checked automatically") {
                    find { it.text?.toString() == "Incorrect PIN. Try again." } != null && focused("1")
                }
                assertFalse(request.result.isCompleted)
                if (hardware) enter("1357") else "1357".forEach { activate(it.toString()) }
                await("Fourth correct digit unlocks without OK or Unlock") { request.result.isCompleted }
                assertTrue(kotlinx.coroutines.runBlocking { request.result.await() })
                assertEquals(profile.pinVerifier, request.authorizedVerifier)
                assertNull(request.newPinVerifier)
                NavigationAuditEvidence.capture("profile-pin-auto-${if (hardware) "keyboard" else "keypad"}")
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
    @Test fun firstEntrySetsAnyChosenPasswordInsteadOfUnlocking() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val profile = UserProfile("setup-fixture", "New profile")
        val request = ProfilePinRequest(profile, deleting = false) { profile }
        val host = host()
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { ProfilePinPrompt(request) } } }
            await("First entry clearly offers password setup") { find { it.text?.toString() == "Set password for New profile" } != null }
            assertNull(find { it.text?.toString() == "Unlock" })
            await("New password field owns initial D-pad focus") { focused("1") }
            enter("4826")
            activate("Next")
            enter("4826")
            assertNull("Confirmation uses the same keypad without opening an IME", find { it.isEditable })
            NavigationAuditEvidence.capture("profile-set-password-focused")
            activate("Set password")
            await("Any chosen four-digit password completes setup") { request.result.isCompleted }
            assertTrue(kotlinx.coroutines.runBlocking { request.result.await() })
            assertTrue(ProfilePin.verifies(request.newPinVerifier, "4826"))
            assertFalse(ProfilePin.verifies(request.newPinVerifier, "0000"))
        } finally { ins.runOnMainSync { host.finish() } }
    }
    @Test fun ownerPinAndOverrideWorkButWrongPinCannotAuthorizeDeletion() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val profile = UserProfile("pin-test", "PIN fixture", pinVerifier = ProfilePin.create("1357"))
        for (correct in listOf("1357", "2564")) {
            val request = ProfilePinRequest(profile, deleting = true)
            val host = host()
            try {
                ins.setInTouchMode(false)
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { ProfilePinPrompt(request) } } }
                // The label can be exposed before the dialog owns the native
                // window. Do not inject digits into the parent during entry.
                await("Deletion keypad owns the native window") {
                    find { it.text?.toString() == "PIN" } != null && focused("1")
                }
                fun attempt(pin: String) {
                    enter(pin)
                    await("Four digits enable explicit deletion confirmation") { clickable("Unlock")?.isEnabled == true }
                    assertFalse("Deletion still requires an explicit confirmation after the fourth digit", request.result.isCompleted)
                    activate("Unlock")
                }
                attempt("0000")
                await("Wrong PIN returns directly to the persistent first digit") {
                    find { it.text?.toString() == "Incorrect PIN. Try again." } != null && focused("1")
                }
                assertFalse("Wrong PIN cannot delete", request.result.isCompleted)
                attempt(correct)
                await("Owner or override authorizes the explicit deletion") { request.result.isCompleted }
                assertTrue(kotlinx.coroutines.runBlocking { request.result.await() })
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
    @Test fun rememberedUnlockIsPerAccountPerProfileAndInvalidatedByPinChange() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val profile = UserProfile("remember-fixture", "Fixture", pinVerifier = ProfilePin.create("1357"))
        assertFalse(ProfilePin.remembered(context, "account-A", profile))
        ProfilePin.remember(context, "account-A", profile)
        assertTrue(ProfilePin.remembered(context, "account-A", profile))
        assertFalse(ProfilePin.remembered(context, "account-B", profile))
        assertFalse(ProfilePin.remembered(context, "account-A", profile.copy(id = "different")))
        assertFalse(ProfilePin.remembered(context, "account-A", profile.copy(pinVerifier = ProfilePin.create("9753"))))
    }
}
