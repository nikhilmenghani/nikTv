package com.nikhil.niktv.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.media.AudioManager
import android.util.Log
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
    private var originalFlags: Int? = null
    private var originalDisplay: AuditDisplayState? = null
    private data class AudioState(val volume: Int, val muted: Boolean)
    private var originalAudio: AudioState? = null

    @Suppress("DEPRECATION")
    private fun displayState() = AuditDisplayState.capture()

    override fun testStarted(description: Description) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(instrumentation.targetContext.packageName.endsWith(".regression")) {
            "Audit automation is restricted to the isolated regression package"
        }
        val audio = instrumentation.targetContext.getSystemService(AudioManager::class.java)
        originalAudio = AudioState(audio.getStreamVolume(AudioManager.STREAM_MUSIC), audio.isStreamMute(AudioManager.STREAM_MUSIC))
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != 0 && !audio.isStreamMute(AudioManager.STREAM_MUSIC))
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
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
        val savedAudio = originalAudio
        originalDisplay = null
        originalFlags = null
        originalAudio = null
        try {
            if (savedDisplay != null) {
                val current = displayState()
                if (current != savedDisplay) {
                    savedDisplay.restore()
                    Log.i("NikTvAuditAutomation", "Restored display from $current to $savedDisplay")
                }
            }
        } catch (error: Exception) {
            Log.e("NikTvAuditAutomation", "Could not restore display state", error)
        } finally {
            if (savedAudio != null) runCatching {
                val audio = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(AudioManager::class.java)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, savedAudio.volume, 0)
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    if (savedAudio.muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
            }.onFailure { Log.e("NikTvAuditAutomation", "Could not restore audio state", it) }
            if (savedFlags != null) runCatching {
                val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
                automation.serviceInfo = automation.serviceInfo.apply { flags = savedFlags }
            }.onFailure { Log.e("NikTvAuditAutomation", "Could not restore automation flags", it) }
        }
    }
}
