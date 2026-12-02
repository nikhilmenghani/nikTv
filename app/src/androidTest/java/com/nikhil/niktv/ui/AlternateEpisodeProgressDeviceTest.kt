package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.AlternateSourceTarget
import org.junit.Assert.*
import org.junit.Test

class AlternateEpisodeProgressDeviceTest {
    @Test fun progressUpdatesRetainCancelFocusAndAllActionsAreReachable() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val vm = NikTvViewModel(host.application, alternateOnlyProfileKey = "fixture")
        val progress = mutableStateOf(AlternateEpisodeTransition(AlternateSourceTarget("Fixture", true, season = 1, episode = 2), "Checking the selected server…"))
        fun find(n: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString() == label) return n
            for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
            return null
        }
        fun focused(label: String): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            var n = find(ins.uiAutomation.rootInActiveWindow, label)
            while (n != null) { if (n.isFocused) return true; n = n.parent }
            return false
        }
        fun await(label: String) {
            val deadline = SystemClock.uptimeMillis() + 5000
            while (!focused(label) && SystemClock.uptimeMillis() < deadline) Thread.sleep(40)
            assertTrue("D-pad focus on $label", focused(label))
        }
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme { AlternateEpisodeProgress(vm, progress.value) } } }
            await("Cancel")
            ins.runOnMainSync { progress.value = progress.value.copy(message = "Checking other sources…") }
            ins.waitForIdleSync(); assertTrue(focused("Cancel"))
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT); await("Choose source")
            ins.runOnMainSync { progress.value = progress.value.copy(error = "Episode unavailable.") }
            ins.waitForIdleSync(); assertTrue(focused("Choose source"))
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT); await("Retry")
            val bitmap = checkNotNull(ins.uiAutomation.takeScreenshot())
            java.io.File(ins.targetContext.cacheDir, "next-episode-progress.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        } finally { ins.runOnMainSync { host.finish() } }
    }
}
