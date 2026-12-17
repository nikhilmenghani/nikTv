package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import org.junit.Assert.*
import org.junit.Test

/** Production header used by Sports and Torrent; local text only, no network. */
class SearchPresentationDeviceTest {
    @Test fun modernAndLegacySearchOpenFromHeaderAndReturnDirectly() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val previous = SearchLayoutPreferences.modern(ins.targetContext)
        SearchTestWindows.observe(ins)
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as LandscapeSearchFixtureHostActivity
        fun node(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
                if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
                for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
                return null
            }
            return find(ins.uiAutomation.rootInActiveWindow)
        }
        fun focused(label: String): Boolean {
            var n = node(label)
            while (n != null) { if (n.isFocused) return true; n = n.parent }
            return false
        }
        fun bounds(label: String) = Rect().also { checkNotNull(node(label)).getBoundsInScreen(it) }
        fun await(label: String, check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 6000
            while (SystemClock.uptimeMillis() < deadline) { if (check()) return; SystemClock.sleep(30) }
            NavigationAuditEvidence.capture("search-presentation-failure")
            ins.sendStatus(0, android.os.Bundle().apply { putString("stream", SearchTestWindows.diagnostics(ins)) })
            fail(label)
        }
        try {
            for (modern in listOf(true, false)) {
                SearchLayoutPreferences.setModern(ins.targetContext, modern)
                val origin = FocusRequester()
                val homeFocused = java.util.concurrent.atomic.AtomicBoolean()
                var open by mutableStateOf(false)
                var activation by mutableIntStateOf(0)
                var text by mutableStateOf("")
                val activationState = PortalSearchActivation()
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().initialFocusEntry(origin)) {
                        PortalWideNavigation("Fixture", {}, {}, listOf(
                            PortalMenuItem("Home", Icons.Default.Home, true, Modifier.focusRequester(origin)
                                .onFocusChanged { homeFocused.set(it.isFocused) }) {},
                            PortalMenuItem("Movies", Icons.Default.Movie, false) {}),
                            searchOpen = open, openSearch = { open = true; activation++ },
                            closeSearch = { open = false; text = "" },
                            query = { modifier -> PortalSearchField(text, { text = it }, "Search titles", modifier,
                                KeyboardType.Text, activationRequest = activation, activationState = activationState,
                                compact = true, submit = {}) },
                            options = { PortalOptionsButton("Options", it) {} })
                    }
                } } }
                ins.setInTouchMode(false)
                await("Header ready") { node("Search") != null }
                // Let the new layout own entry. Forcing it here races the initial
                // focus request and can pull the first Left press back from Search.
                await("Home receives entry") { homeFocused.get() && focused("Home") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                await("Left reaches Search") { focused("Search") }
                val originBounds = bounds("Search")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Search field opens") { open && node("Close search") != null }
                val closeBounds = bounds("Close search")
                if (modern) assertTrue("Modern query replaces the menu row", closeBounds.top <= originBounds.bottom)
                else {
                    assertNotNull("Legacy leaves the menu tabs visible", node("Movies"))
                    assertTrue("Legacy search is below the original menu", closeBounds.top >= originBounds.bottom)
                    await("Dedicated search focuses the field before editing") {
                        ins.uiAutomation.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                            ?.className?.toString()?.endsWith("EditText") == true
                    }
                    assertFalse("D-pad focus alone must not open the keyboard", SearchTestWindows.keyboardVisible(ins))
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("OK on the dedicated editor opens the keyboard") { SearchTestWindows.keyboardVisible(ins) }
                    assertTrue("Legacy editor accepts the IME Search action", SearchTestWindows.submitSearch(ins, host,
                        android.view.inputmethod.EditorInfo.IME_ACTION_NEXT))
                    await("Legacy query regains input after submit") {
                        open && SearchTestWindows.appOwnsInput(ins) &&
                            host.window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) != true
                    }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                    await("Native Up reaches legacy Search before horizontal navigation") { focused("Search") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("Right from legacy Search reaches Home, not the editor below") { focused("Home") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                    await("Left from Home returns to legacy Search") { focused("Search") }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    fun editorFocused(n: AccessibilityNodeInfo?): Boolean {
                        n ?: return false
                        if ((n.isEditable || n.className?.toString()?.endsWith("EditText") == true) && n.isFocused) return true
                        return (0 until n.childCount).any { editorFocused(n.getChild(it)) }
                    }
                    await("Down from legacy Search enters the editor") { editorFocused(ins.uiAutomation.rootInActiveWindow) }
                }
                NavigationAuditEvidence.capture("search-presentation-$modern")
                var close = checkNotNull(node("Close search"))
                while (!close.isClickable && close.parent != null) close = close.parent
                assertTrue(close.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await("Close returns directly to Search") { !open && focused("Search") }
                assertEquals("Search button keeps its original bounds", originBounds, bounds("Search"))
                assertEquals("", text)
            }
        } finally {
            SearchLayoutPreferences.setModern(ins.targetContext, previous)
            ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true)
        }
    }
}
