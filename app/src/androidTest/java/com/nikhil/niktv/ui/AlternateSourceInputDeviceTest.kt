package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertEquals
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.AlternateSourceTarget
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlternateSourceInputDeviceTest {
    @Test fun choosingManualModeKeepsTheSameDpadTargetWhenLookupCompletes() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val picker = mutableStateOf(AlternateSourcePickerState(
            AlternateSourceRequest(MediaItem("fixture", "Movie", null, null), CatalogType.MOVIES),
            AlternateSourceTarget("Movie", false), "fixture", loading = true, automaticPlay = true))
        fun find(n: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
            return null
        }
        fun action(label: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            var n = find(ins.uiAutomation.rootInActiveWindow, label)
            while (n != null && !n.isClickable) n = n.parent
            return n
        }
        fun await(label: String, test: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 8000
            while (!test() && SystemClock.uptimeMillis() < until) Thread.sleep(50)
            assertTrue(label, test())
        }
        fun layoutBounds(label: String): android.graphics.Rect? {
            fun roots(view: View): List<ViewRootForTest> = buildList {
                if (view is ViewRootForTest) add(view)
                if (view is ViewGroup) for (index in 0 until view.childCount) addAll(roots(view.getChildAt(index)))
            }
            var bounds: android.graphics.Rect? = null
            ins.runOnMainSync {
                val windows = if (android.os.Build.VERSION.SDK_INT >= 29)
                    android.view.inspector.WindowInspector.getGlobalWindowViews() else listOf(host.window.decorView)
                val node = windows.filter { it.hasWindowFocus() }.flatMap(::roots)
                    .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                    .firstOrNull { candidate -> candidate.config.getOrNull(SemanticsActions.OnClick) != null &&
                        (candidate.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
                            candidate.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(label)) }
                bounds = node?.boundsInWindow?.let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }
            }
            return bounds
        }
        fun settledBounds(label: String): android.graphics.Rect {
            var previous: android.graphics.Rect? = null
            var equalFrames = 0
            await("Sheet entrance and rendered target layout settle: $label") {
                val rect = layoutBounds(label)
                if (rect != null && rect == previous && rect.width() > 0 && rect.height() > 0) equalFrames++ else equalFrames = 0
                previous = rect
                equalFrames >= 4
            }
            return checkNotNull(previous)
        }
        fun evidence(stage: String, label: String) {
            val hit = android.graphics.Rect().also { action(label)?.getBoundsInScreen(it) }
            java.io.File(ins.targetContext.cacheDir, "alternate-bounds.txt").appendText("$stage layout=${layoutBounds(label)} accessibilityHit=$hit\n")
            val bitmap = checkNotNull(ins.uiAutomation.takeScreenshot())
            java.io.File(ins.targetContext.cacheDir, "alternate-manual-$stage.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }

        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                AlternateSourceDialog(picker.value, {}, {}, {}, chooseManually = {
                    picker.value = picker.value.copy(automaticPlay = false)
                })
            } } }
            await("Manual control visible") { action("Pause autoplay") != null }
            assertTrue(action("Pause autoplay")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Manual control is focused") { action("Pause autoplay")?.isFocused == true }
            // A node can be accessible during the sheet's entrance animation.
            // Measure the settled focused target, not a clipped opening frame.
            val original = settledBounds("Pause autoplay")
            assertTrue("Autoplay pause uses a compact square icon, not a full row",
                kotlin.math.abs(original.width() - original.height()) <= 2)
            evidence("before", "Pause autoplay")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Focused target survives opting out") { action("Autoplay paused")?.isFocused == true }
            assertEquals("Opting out does not resize or move the control", original, settledBounds("Autoplay paused"))
            ins.runOnMainSync { picker.value = picker.value.copy(loading = false,
                streams = listOf(com.nikhil.niktv.data.AlternateStream("fixture-hd", "1080p", "https://fixture.invalid/play", height = 1080))) }
            await("Focused target survives lookup completion") { action("Autoplay paused")?.isFocused == true }
            val finalBounds = settledBounds("Autoplay paused")
            evidence("after", "Autoplay paused")
            assertEquals("Focus frame width stays consistent", original.width(), finalBounds.width())
            assertEquals("Focus frame height stays consistent", original.height(), finalBounds.height())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            ins.waitForIdleSync()
            val bitmap = checkNotNull(ins.uiAutomation.takeScreenshot())
            java.io.File(ins.targetContext.cacheDir, "alternate-manual-mode.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun remoteFocusDoesNotOpenKeyboardButSelectDoes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val host = instrumentation.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackFixtureHostActivity
        try {
            instrumentation.runOnMainSync { host.setContent { MaterialTheme {
                AlternateSourceDialog(AlternateSourcePickerState(
                    AlternateSourceRequest(MediaItem("fixture", "Movie", null, null), CatalogType.MOVIES),
                    AlternateSourceTarget("Movie", false), "fixture"), {}, {}, {})
            } } }
            fun click(label: String) {
                fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                    n ?: return null
                    if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
                    for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
                    return null
                }
                val until = SystemClock.elapsedRealtime() + 8000
                var n: AccessibilityNodeInfo? = null
                while (n == null && SystemClock.elapsedRealtime() < until) {
                    if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
                    n = find(instrumentation.uiAutomation.rootInActiveWindow)
                    if (n == null) Thread.sleep(50)
                }
                while (n != null && !n.isClickable) n = n.parent
                assertTrue(n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
                instrumentation.waitForIdleSync()
            }
            click("Source options")
            click("Edit title or episode")
            fun field(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.className == "android.widget.EditText") return node
                for (i in 0 until node.childCount) field(node.getChild(i))?.let { return it }
                return null
            }
            val deadline = SystemClock.elapsedRealtime() + 5_000
            var node: AccessibilityNodeInfo? = null
            while (node == null && SystemClock.elapsedRealtime() < deadline) {
                node = field(instrumentation.uiAutomation.rootInActiveWindow); Thread.sleep(100)
            }
            assertTrue("Title editor must be focusable", node?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true)
            instrumentation.waitForIdleSync()
            fun imeVisible(): Boolean {
                var visible = false
                instrumentation.runOnMainSync { visible = ViewCompat.getRootWindowInsets(host.window.decorView)
                    ?.isVisible(WindowInsetsCompat.Type.ime()) == true }
                return visible
            }
            assertFalse("Focus alone must not open IME", imeVisible())
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            val imeDeadline = SystemClock.elapsedRealtime() + 5_000
            while (!imeVisible() && SystemClock.elapsedRealtime() < imeDeadline) Thread.sleep(100)
            assertTrue("Select must activate the editor and keyboard", imeVisible())
        } finally { instrumentation.runOnMainSync { host.finish() } }
    }
}
