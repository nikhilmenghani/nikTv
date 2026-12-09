package com.nikhil.niktv.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** Read fresh editor/window state; inactive IME records can outlive a hidden keyboard. */
internal object SearchTestWindows {
    fun observe(ins: Instrumentation) {
        ins.uiAutomation.serviceInfo = ins.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    private fun clearCache(ins: Instrumentation) {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
    }

    fun keyboardVisible(ins: Instrumentation): Boolean {
        clearCache(ins)
        return ins.uiAutomation.windows.any { window ->
            window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                !Rect().also(window::getBoundsInScreen).isEmpty && window.root?.isVisibleToUser == true
        }
    }

    fun appOwnsInput(ins: Instrumentation): Boolean {
        clearCache(ins)
        val root = ins.uiAutomation.rootInActiveWindow ?: return false
        return root.packageName?.toString() == ins.targetContext.packageName &&
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) != null
    }

    /** Invoke the same editor action as the IME's Search button. Remote Enter
     * selects the Fire TV keyboard's current letter and is not an IME action. */
    fun submitSearch(ins: Instrumentation, host: androidx.activity.ComponentActivity,
        action: Int = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH): Boolean {
        var accepted = false
        ins.runOnMainSync {
            val roots = if (Build.VERSION.SDK_INT >= 29)
                android.view.inspector.WindowInspector.getGlobalWindowViews()
            else listOf(host.window.decorView)
            val editor = roots.asReversed().mapNotNull { it.findFocus() }
                .firstOrNull { it.onCheckIsTextEditor() }
            val input = editor?.onCreateInputConnection(android.view.inputmethod.EditorInfo())
            accepted = input?.performEditorAction(action) == true
        }
        return accepted
    }

    /** Send hardware events to the real editor, bypassing a software IME's
     * focused letter. Both halves still traverse Compose's field key handlers. */
    fun hardwareEnter(ins: Instrumentation, host: androidx.activity.ComponentActivity): Boolean {
        var accepted = false
        ins.runOnMainSync {
            val roots = if (Build.VERSION.SDK_INT >= 29)
                android.view.inspector.WindowInspector.getGlobalWindowViews()
            else listOf(host.window.decorView)
            val editor = roots.asReversed().mapNotNull { it.findFocus() }
                .firstOrNull { it.onCheckIsTextEditor() }
            if (editor != null) {
                val at = android.os.SystemClock.uptimeMillis()
                fun event(action: Int) = android.view.KeyEvent(at, android.os.SystemClock.uptimeMillis(),
                    action, android.view.KeyEvent.KEYCODE_ENTER, 0, 0, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,
                    0, 0, android.view.InputDevice.SOURCE_KEYBOARD)
                val down = editor.dispatchKeyEvent(event(android.view.KeyEvent.ACTION_DOWN))
                val up = editor.dispatchKeyEvent(event(android.view.KeyEvent.ACTION_UP))
                accepted = down && up
            }
        }
        return accepted
    }

    fun diagnostics(ins: Instrumentation): String {
        clearCache(ins)
        val active = ins.uiAutomation.rootInActiveWindow
        return "SEARCH_WINDOWS activePackage=${active?.packageName} focused=${active?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.className}\n" +
            ins.uiAutomation.windows.joinToString("\n") { window ->
                val root = window.root
                "id=${window.id} type=${window.type} focused=${window.isFocused} active=${window.isActive} " +
                    "bounds=${Rect().also(window::getBoundsInScreen)} rootPackage=${root?.packageName} rootVisible=${root?.isVisibleToUser}"
            }
    }
}
