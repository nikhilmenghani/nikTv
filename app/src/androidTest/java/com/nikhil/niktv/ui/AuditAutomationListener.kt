package com.nikhil.niktv.ui

import android.accessibilityservice.AccessibilityServiceInfo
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

    override fun testStarted(description: Description) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(instrumentation.targetContext.packageName.endsWith(".regression")) {
            "Audit automation is restricted to the isolated regression package"
        }
        val automation = instrumentation.uiAutomation
        originalFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        Log.i("NikTvAuditAutomation", "Connected before ${description.className}#${description.methodName}; " +
            "flags=${automation.serviceInfo.flags} windows=${automation.windows.map { it.id }} " +
            "root=${automation.rootInActiveWindow?.packageName}")
    }

    override fun testFinished(description: Description) = restoreFlags()

    override fun testRunFinished(result: Result) = restoreFlags()

    private fun restoreFlags() {
        val saved = originalFlags ?: return
        originalFlags = null
        runCatching {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            automation.serviceInfo = automation.serviceInfo.apply { flags = saved }
        }.onFailure { Log.e("NikTvAuditAutomation", "Could not restore automation flags", it) }
    }
}
