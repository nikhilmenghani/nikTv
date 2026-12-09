package com.nikhil.niktv.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.view.accessibility.AccessibilityWindowInfo

/** Search can own a dialog window while its Activity correctly lacks input focus. */
internal object SearchTestWindows {
    fun observe(ins: Instrumentation) {
        ins.uiAutomation.serviceInfo = ins.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    fun keyboardVisible(ins: Instrumentation): Boolean = ins.uiAutomation.windows.any {
        it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
    }

    fun appOwnsInput(ins: Instrumentation): Boolean = ins.uiAutomation.windows.any {
        it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused &&
            it.root?.packageName?.toString() == ins.targetContext.packageName
    }
}
