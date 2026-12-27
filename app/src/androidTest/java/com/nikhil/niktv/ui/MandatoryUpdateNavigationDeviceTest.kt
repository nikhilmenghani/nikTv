package com.nikhil.niktv.ui

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.update.UpdateDownloadState
import com.nikhil.niktv.update.UpdateInfo
import com.nikhil.niktv.update.signerCertificates
import com.nikhil.niktv.update.updateArchiveSignatureFlags
import com.nikhil.niktv.update.verifyUpdateSigners
import org.junit.Assert.*
import org.junit.Test

/** Exercises the in-app gate only. Synthetic callbacks cannot download or launch an installer. */
class MandatoryUpdateNavigationDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val update = UpdateInfo("999.0", "https://updates.fixture.invalid/NikTV.apk", totalBytes = 90L * 1024 * 1024)
    private val apk = Uri.parse("content://fixture.invalid/NikTV.apk")

    @Suppress("DEPRECATION")
    @Test fun apkArchiveMatchesInstalledSigners() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val pm = context.packageManager
        val api = android.os.Build.VERSION.SDK_INT
        val installed = pm.getPackageInfo(context.packageName, if (api >= 28)
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES else android.content.pm.PackageManager.GET_SIGNATURES)
        val archive = requireNotNull(pm.getPackageArchiveInfo(context.applicationInfo.sourceDir, updateArchiveSignatureFlags(api)))
        verifyUpdateSigners(installed.signerCertificates(), archive.signerCertificates())
    }

    @Test fun progressShowsIntermediatePercentagesWithoutInventingBytes() {
        val ins = instrumentation
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val target = mutableStateOf(10)
        val observed = java.util.concurrent.CopyOnWriteArrayList<Int>()
        try {
            ins.runOnMainSync { host.setContent {
                val percent = steppedUpdatePercent(5L, target.value)
                androidx.compose.runtime.SideEffect { if (observed.lastOrNull() != percent) observed.add(percent) }
            } }
            await("Starts at the actual reading") { observed.lastOrNull() == 10 }
            ins.runOnMainSync { target.value = 16 }
            await("Catches up to the reported progress") { observed.lastOrNull() == 16 }
            assertEquals((10..16).toList(), observed.toList())
            ins.runOnMainSync { target.value = 0 }
            await("A restarted transfer clears progress") { observed.lastOrNull() == 0 }
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun managedUpdateSettingsExplainPolicyWithoutOfferingAnOverride() {
        fixture(managed = true) { _, _, enforcement, _, _ ->
            await("Download receives focus") { focused("Download & Install") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Update settings reachable") { focused("Update settings") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Managed policy focuses Close") { focused("Close") && label(managedUpdateDescription(true)) != null }
            assertNull(label("Require updates before using NikTV"))
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Close returns to Settings") { focused("Update settings") && label("Close") == null }
            assertTrue(enforcement.value)
        }
    }

    @Test fun downloadRetryInstallAndSettingsHaveCompleteRemotePathsInShortViewport() {
        fixture { state, checking, enforcement, downloads, installs ->
            await("Download is the initial action") { focused("Download & Install") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(1, downloads.size)
            NavigationAuditEvidence.capture("mandatory-update-download")
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Download Right reaches Settings") { focused("Update settings") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Settings initially focuses the enforcement switch") { focusedSwitch() }
            NavigationAuditEvidence.capture("mandatory-update-settings")
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Switch Up reaches Close") { focused("Close") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Close Down returns to switch") { focusedSwitch() }
            key(KeyEvent.KEYCODE_DPAD_UP)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Close restores the originating Settings action") { focused("Update settings") && label("Close") == null }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Settings Left returns to download") { focused("Download & Install") }

            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Failed(null, update.version,
                update.downloadUrl, null, "Fixture network failure") }
            await("Failure preserves focus on Retry") { focused("Retry download") && label("Fixture network failure") != null }
            NavigationAuditEvidence.capture("mandatory-update-retry")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(2, downloads.size)
            for (permission in listOf(true, false)) {
                instrumentation.runOnMainSync { state.value = UpdateDownloadState.Ready(1, update.version,
                    update.downloadUrl, apk, awaitingUnknownSourcesPermission = permission) }
                val action = if (permission) "Allow installation" else "Install update"
                await("Ready focuses $action") { focused(action) }
                NavigationAuditEvidence.capture("mandatory-update-${if (permission) "permission" else "ready"}")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
            }
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.InstallerLaunched(1,
                update.version, update.downloadUrl, apk) }
            await("Returned installer still exposes its install action") { focused("Install update") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(3, installs.size)
            assertEquals("All download callbacks received the synthetic update", listOf(update, update), downloads)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Reopened Settings focuses switch") { focusedSwitch() }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Remote toggle disables enforcement and closes settings") { !enforcement.value && label("Close") == null }
            assertFalse(checking.value)
        }
    }

    @Test fun busyStatesKeepSettingsReachableAndBackCannotBypassTheCheckingGate() {
        fixture { state, checking, _, downloads, installs ->
            val busy = listOf(
                UpdateDownloadState.Queued(1, update.version, update.downloadUrl),
                UpdateDownloadState.Downloading(1, update.version, update.downloadUrl, 50, 100, 50),
                UpdateDownloadState.Paused(1, update.version, update.downloadUrl, 50, 100, "Waiting for fixture network"),
                UpdateDownloadState.Installing(1, update.version, update.downloadUrl, apk)
            )
            for ((index, value) in busy.withIndex()) {
                instrumentation.runOnMainSync { state.value = value }
                val status = listOf("Waiting to start", "Downloading", "Download paused", "Opening installer…")[index]
                await("Busy state $index has committed") { label(status) != null }
                if (index == 0) {
                    await("Queue keeps its recovery button focused") { focused("Download now") }
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                }
                await("Busy state $index keeps Settings reachable") { focused("Update settings") }
                NavigationAuditEvidence.capture("mandatory-update-busy-$index")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Busy state $index can open Settings") { focusedSwitch() }
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Busy state $index exposes Close") { focused("Close") }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Busy state $index restores Settings") { focused("Update settings") && label("Close") == null }
            }
            assertTrue(downloads.isEmpty())
            assertTrue(installs.isEmpty())
            instrumentation.runOnMainSync { checking.value = true; state.value = UpdateDownloadState.Idle }
            await("Checking hides actions until a result exists") { label("Checking for updates…") != null && label("Update settings") == null }
            key(KeyEvent.KEYCODE_BACK)
            await("Back retains the mandatory in-app gate") { label("Checking for updates…") != null }
            NavigationAuditEvidence.capture("mandatory-update-checking")
            await("A slow check offers Skip to the remote") { focused("Skip") }
            NavigationAuditEvidence.capture("mandatory-update-skip")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Skip ends the wait") { !checking.value && label("Skip") == null }
            await("Completed check restores its first actionable control") { focused("Download & Install") }
        }
    }

    @Test fun sizeAndRemainingStayVisibleDuringDownloadAndPause() {
        fixture { state, _, _, downloads, installs ->
            await("APK size is shown before starting") { find { it.text?.toString()?.contains("APK size: 90 MB") == true } != null }
            val mb = 1024L * 1024
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Downloading(1, update.version, update.downloadUrl, 30 * mb, null, null) }
            await("Manifest size supplies total and remaining before HTTP total is known") {
                label("30 MB / 90 MB · 60 MB remaining") != null && label("Downloading") != null && label("33%") != null
            }
            NavigationAuditEvidence.capture("update-size-downloading")
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Paused(1, update.version, update.downloadUrl, 45 * mb, 90 * mb, "Waiting for network") }
            await("Paused transfer retains useful size progress") { label("45 MB / 90 MB · 45 MB remaining") != null }
            await("Progress changes keep the primary node focused") { focused("Retry download") }
            NavigationAuditEvidence.capture("update-size-paused")
            assertTrue(downloads.isEmpty()); assertTrue(installs.isEmpty())
        }
    }

    @Test fun waitingTransfersCanRetryAndDownloadCanBeCancelledWithoutLosingFocus() {
        fixture { state, _, _, downloads, _ ->
            await("Initial action") { focused("Download & Install") }
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Queued(1, update.version, update.downloadUrl) }
            await("Queued download exposes an enabled recovery action") { focused("Download now") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(1, downloads.size)
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Downloading(1, update.version, update.downloadUrl, 30L * 1024 * 1024, update.totalBytes, 33) }
            await("The same focused action can cancel a running download") { focused("Cancel download") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Cancel returns directly to the initial action") { focused("Download & Install") && label("Ready to download") != null }
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Paused(2, update.version, update.downloadUrl, 0, update.totalBytes, "Waiting for Wi-Fi") }
            await("Paused retry remains enabled and focused") { focused("Retry download") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(2, downloads.size)
            NavigationAuditEvidence.capture("modern-update-recovery")
        }
    }

    @Test fun fullWindowPreviewKeepsSizeAndActionsVisible() {
        fixture(shortViewport = false) { state, _, _, _, _ ->
            await("Full window starts on Download") { focused("Download & Install") }
            assertEqualUpdateButtons("Download & Install")
            NavigationAuditEvidence.capture("modern-update-full-window")
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Downloading(1, update.version, update.downloadUrl, 30L * 1024 * 1024, update.totalBytes, 33) }
            await("Progress is visible in the full window") { label("30 MB / 90 MB · 60 MB remaining") != null && focused("Cancel download") }
            assertEqualUpdateButtons("Cancel download")
            NavigationAuditEvidence.capture("modern-update-full-window-progress")
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right from Cancel reaches settings") { focused("Update settings") }
            assertEqualUpdateButtons("Cancel download")
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left from settings returns to Cancel") { focused("Cancel download") }
        }
    }

    @Test fun settingsEntryUsesTheSameCompactSheetAndBackDismissesIt() {
        fixture(embedded = true) { state, _, _, downloads, _ ->
            await("Settings sheet focuses its main action") { focused("Download & Install") }
            assertNotNull(label("Save APK to Downloads"))
            NavigationAuditEvidence.capture("modern-update-settings-sheet")
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Settings sheet exposes Update settings") { focused("Update settings") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Save APK is a separate reachable action") { focused("Save APK to Downloads") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(1, downloads.size)
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Failed(null, update.version, update.downloadUrl, null, "Fixture storage access denied") }
            await("Failure is visible directly in the update sheet") { label("Fixture storage access denied") != null }
            NavigationAuditEvidence.capture("modern-update-settings-error")
            key(KeyEvent.KEYCODE_BACK)
            await("Back returns to Settings") { label("Fixture settings") != null && label("Update available") == null }
        }
    }

    @Test fun mobileLandscapeKeepsUpdateActionsAndProgressInsideTheWindow() {
        fixture(shortViewport = false, landscape = true) { state, _, _, _, _ ->
            await("Landscape initially focuses Download") { focused("Download & Install") }
            instrumentation.runOnMainSync { state.value = UpdateDownloadState.Downloading(1, update.version, update.downloadUrl, 30L * 1024 * 1024, update.totalBytes, 33) }
            await("Landscape progress is rendered") { label("30 MB / 90 MB · 60 MB remaining") != null && focused("Cancel download") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Landscape Settings is reachable") { focused("Update settings") }
            NavigationAuditEvidence.capture("modern-update-landscape")
        }
    }

    private fun fixture(embedded: Boolean = false, shortViewport: Boolean = true, landscape: Boolean = false, managed: Boolean? = null, test: (androidx.compose.runtime.MutableState<UpdateDownloadState>,
        androidx.compose.runtime.MutableState<Boolean>, androidx.compose.runtime.MutableState<Boolean>,
        MutableList<UpdateInfo>, MutableList<Unit>) -> Unit) {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression")) { "Use the isolated regression package" }
        val hostClass = if (landscape) LandscapeSearchFixtureHostActivity::class.java else PlaybackFixtureHostActivity::class.java
        val activity = instrumentation.startActivitySync(Intent(context, hostClass)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as androidx.activity.ComponentActivity
        val state = mutableStateOf<UpdateDownloadState>(UpdateDownloadState.Idle)
        val checking = mutableStateOf(false)
        val enforcement = mutableStateOf(true)
        val dismissed = mutableStateOf(false)
        val downloads = java.util.concurrent.CopyOnWriteArrayList<UpdateInfo>()
        val installs = java.util.concurrent.CopyOnWriteArrayList<Unit>()
        instrumentation.setInTouchMode(false)
        try {
            if (landscape) await("Fixture owns a genuine landscape window") { activity.resources.configuration.screenWidthDp > activity.resources.configuration.screenHeightDp }
            instrumentation.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                val panel: @androidx.compose.runtime.Composable () -> Unit = {
                    androidx.compose.runtime.CompositionLocalProvider(LocalManagedUpdateEnforcement provides managed) {
                        MandatoryNikTvUpdateScreen(checking.value, update, state.value, enforcement.value,
                            setEnforcementEnabled = { enforcement.value = it },
                            onSkipCheck = { checking.value = false },
                            downloadUpdate = { downloads.add(it) }, installUpdate = { installs.add(Unit) },
                            cancelUpdate = { state.value = UpdateDownloadState.Idle },
                            embedded = embedded, onLater = if (embedded) ({ dismissed.value = true }) else null,
                            onSaveApk = if (embedded) ({ downloads.add(update); Unit }) else null)
                    }
                }
                Box(if (shortViewport) Modifier.fillMaxWidth().height(480.dp) else Modifier.fillMaxSize()) {
                    if (embedded) {
                        Text("Fixture settings")
                        if (!dismissed.value) NikContentSheet({ dismissed.value = true }, sheetMaxWidth = 640.dp, content = panel)
                    } else panel()
                }
            } } }
            await("Fixture window is active") { (embedded || activity.hasWindowFocus()) && label(if (embedded) "Update available" else "Update required") != null }
            test(state, checking, enforcement, downloads, installs)
        } finally {
            runCatching { instrumentation.runOnMainSync { activity.finish() }; instrumentation.waitForIdleSync() }
        }
    }

    private fun assertEqualUpdateButtons(action: String) {
        fun bounds(text: String) = android.graphics.Rect().also {
            owner(requireNotNull(label(text))).getBoundsInScreen(it)
        }
        val left = bounds(action)
        val right = bounds("Update settings")
        assertTrue("Actions must have equal widths: $left / $right",
            left.width() > 0 && kotlin.math.abs(left.width() - right.width()) <= 1)
        assertEquals("Align top edges", left.top, right.top)
        assertEquals("Align bottom edges", left.bottom, right.bottom)
        assertTrue("Actions must be separate on one row", left.right < right.left)
    }

    private fun key(code: Int) { instrumentation.sendKeyDownUpSync(code); instrumentation.waitForIdleSync() }
    private fun root(): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        return instrumentation.uiAutomation.rootInActiveWindow?.takeIf {
            it.packageName?.toString() == instrumentation.targetContext.packageName
        }
    }
    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (predicate(node)) return node
            for (i in 0 until node.childCount) walk(node.getChild(i))?.let { return it }
            return null
        }
        return walk(root())
    }
    private fun owner(node: AccessibilityNodeInfo) = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: node
    private fun label(text: String) = find { it.text?.toString() == text || it.contentDescription?.toString() == text }
    private fun focused(text: String): Boolean {
        val current = root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let(::owner) ?: return false
        return label(text)?.let { owner(it) == current && current.isVisibleToUser } == true
    }
    private fun focusedSwitch(): Boolean {
        val current = root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let(::owner) ?: return false
        return find { it.isCheckable && owner(it) == current && it.isVisibleToUser } != null
    }
    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(40)
        }
        NavigationAuditEvidence.capture("mandatory-update-failure")
        fail(message)
    }
}
