package com.nikhil.niktv.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.Description
import org.junit.runner.Result
import org.junit.runner.notification.RunListener

/**
 * Opt in with `-e listener com.nikhil.niktv.ui.AuditAutomationListener`.
 *
 * Fire OS needs the automation connection before a fixture launches its window;
 * connecting afterwards can miss the window events and expose a null root even
 * though the app has rendered. Quiet tests do not install this listener.
 */
class AuditAutomationListener : RunListener() {
    private data class DisplayState(val rotation: Int, val automatic: Int)
    private var originalFlags: Int? = null
    private var originalDisplay: DisplayState? = null

    @Suppress("DEPRECATION")
    private fun displayState(): DisplayState {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return DisplayState(context.getSystemService(WindowManager::class.java).defaultDisplay.rotation,
            Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0))
    }

    override fun testStarted(description: Description) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(instrumentation.targetContext.packageName.endsWith(".regression")) {
            "Audit automation is restricted to the isolated regression package"
        }
        val audio = instrumentation.targetContext.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        check(audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 || audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            "Navigation audit requires muted media before launching a fixture"
        }
        val automation = instrumentation.uiAutomation
        originalFlags = automation.serviceInfo.flags
        originalDisplay = displayState()
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        Log.i("NikTvAuditAutomation", "Connected before ${description.className}#${description.methodName}; " +
            "flags=${automation.serviceInfo.flags} windows=${automation.windows.map { it.id }} " +
            "root=${automation.rootInActiveWindow?.packageName} display=$originalDisplay")
    }

    override fun testFinished(description: Description) = restoreState()

    override fun testRunFinished(result: Result) = restoreState()

    private fun restoreState() {
        val savedDisplay = originalDisplay
        val savedFlags = originalFlags
        originalDisplay = null
        originalFlags = null
        try {
            if (savedDisplay != null) {
                val current = displayState()
                if (current != savedDisplay) {
                    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
                    // Unfreeze alone preserves the last test's physical angle
                    // on sensorless TVs. Restore that angle first, then only
                    // restore automatic rotation if it was originally enabled.
                    check(automation.setRotation(savedDisplay.rotation)) { "Could not restore physical rotation" }
                    if (savedDisplay.automatic == 1) {
                        check(automation.setRotation(UiAutomation.ROTATION_UNFREEZE)) { "Could not restore automatic rotation" }
                    }
                    Log.i("NikTvAuditAutomation", "Restored display from $current to $savedDisplay")
                }
            }
        } catch (error: Exception) {
            Log.e("NikTvAuditAutomation", "Could not restore display state", error)
        } finally {
            if (savedFlags != null) runCatching {
                val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
                automation.serviceInfo = automation.serviceInfo.apply { flags = savedFlags }
            }.onFailure { Log.e("NikTvAuditAutomation", "Could not restore automation flags", it) }
        }
    }
}
