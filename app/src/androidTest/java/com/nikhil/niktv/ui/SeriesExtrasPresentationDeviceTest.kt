package com.nikhil.niktv.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The real sheet, card renderer and scroll owners; no network or profile data. */
class SeriesExtrasPresentationDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        ins.uiAutomation.clearCache(); val all = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { n ?: return; all += n; repeat(n.childCount) { visit(n.getChild(it)) } }
        visit(ins.uiAutomation.rootInActiveWindow); return all
    }
    private fun contains(n: AccessibilityNodeInfo, label: String): Boolean = n.text?.toString() == label ||
        n.contentDescription?.toString() == label || (0 until n.childCount).any { n.getChild(it)?.let { contains(it, label) } == true }
    private fun focused(label: String) = nodes().any { it.isFocused && contains(it, label) }
    private fun action(label: String): AccessibilityNodeInfo? {
        var node = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
        while (node != null && !node.isClickable) node = node.parent
        return node
    }
    private fun bounds(label: String) = Rect().also { requireNotNull(action(label)) { "Missing $label" }.getBoundsInScreen(it) }
    private fun await(message: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10000
        while (SystemClock.uptimeMillis() < end) { ins.waitForIdleSync(); if (test()) return; SystemClock.sleep(30) }
        NavigationAuditEvidence.capture("extras-failed"); assertTrue(message, test())
    }
    private fun settledBounds(label: String): Rect {
        var previous = Rect(); var stable = 0
        await("$label finishes the sheet opening animation") {
            val current = bounds(label)
            stable = if (current == previous) stable + 1 else 0
            previous = current
            stable >= 4
        }
        return previous
    }
    private fun key(code: Int) = ins.sendKeyDownUpSync(code)
    @Test fun wideCastAndRelatedShareBoundsAndRemoteNavigation() = verify(false, false)
    @Test fun televisionCastAndRelatedShareBoundsAndRemoteNavigation() = verify(false, true)
    @Test fun phoneCollectionsScrollInsideEqualSheets() = verify(true, false)

    private fun verify(phone: Boolean, tv: Boolean) {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        if (phone) assumeTrue(context.resources.configuration.smallestScreenWidthDp < 600)
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        var mode: InputMode? = null
        var clicks = 0
        val origin = FocusRequester()
        try {
            if (host.resources.configuration.smallestScreenWidthDp < 600) {
                ins.runOnMainSync { host.requestedOrientation = if (phone) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                await("Orientation committed") { (host.resources.configuration.screenWidthDp < host.resources.configuration.screenHeightDp) == phone }
            }
            await("Activity owns window") { var active = false; ins.runOnMainSync { active = host.window.decorView.hasWindowFocus() }; active }
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val input = LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                val inputMode = input.inputMode
                SideEffect { mode = inputMode }
                val config = Configuration(LocalConfiguration.current).apply { if (tv) uiMode = Configuration.UI_MODE_TYPE_TELEVISION }
                CompositionLocalProvider(LocalConfiguration provides config) {
                    var kind by remember { mutableStateOf<String?>(null) }
                    Column {
                        Button({ kind = "Cast" }, Modifier.focusRequester(origin)) { Text("Show Cast") }
                        Button({ kind = "Related" }) { Text("Show Related") }
                    }
                    val entry = remember { FocusRequester() }
                    val targets = remember { mutableMapOf<Int, FocusRequester>() }
                    SeriesExtrasSheet(kind != null, kind.orEmpty(), origin, close = { kind = null },
                        enter = { runCatching { entry.requestFocus() }.getOrDefault(false) }) {
                        val sheetInput = LocalInputModeManager.current
                        val sheetMode = sheetInput.inputMode
                        SideEffect { mode = sheetMode }
                        val people = (1..20).toList()
                        SeriesExtrasCollection(people, key = { it.toString() }, requester = { index, number ->
                            if (index == 0) entry else targets.getOrPut(number) { FocusRequester() }
                        }) { _, number, cell ->
                            val name = "${if (kind == "Cast") "Actor" else "Title"} $number"
                            if (kind == "Cast") DiscoveryCastTile(DiscoveryPerson(name,
                                if (number == 1) "A long primary character name (2020-present) / Another role" else "Role $number", id = number), cell) { clicks++ }
                            else SeriesRelatedPosterTile(name, "2026", null, cell, onClick = { clicks++ })
                        }
                    }
                }
            } } }
            await("Origin composed") { action("Show Cast") != null && mode == InputMode.Keyboard }
            ins.runOnMainSync { origin.requestFocus() }
            await("Origin focused") { focused("Show Cast") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Sheet owns initial Close focus") { focused("Close Cast") }
            val closeBounds = settledBounds("Close Cast")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters first actor") { focused("Actor 1") }
            val actorBounds = bounds("Actor 1")
            val actor2 = bounds("Actor 2")
            assertEquals("Different names share card height", actorBounds.height(), actor2.height())
            assertEquals("Different names share card width", actorBounds.width(), actor2.width())
            assertTrue("Full-width rail/grid uses both sides", actorBounds.left < host.resources.displayMetrics.widthPixels / 8)
            NavigationAuditEvidence.capture("cast-${if (phone) "phone" else if (tv) "tv" else "wide"}")
            if (phone) {
                key(KeyEvent.KEYCODE_DPAD_RIGHT); await("Right stays in row") { focused("Actor 2") }
                key(KeyEvent.KEYCODE_DPAD_DOWN); await("Down keeps column") { focused("Actor 4") }
                key(KeyEvent.KEYCODE_DPAD_UP); await("Up keeps column") { focused("Actor 2") }
            } else repeat(9) { index ->
                key(KeyEvent.KEYCODE_DPAD_RIGHT); await("Offscreen actor ${index + 2} is reachable") { focused("Actor ${index + 2}") }
            }
            val lastActor = if (phone) "Actor 2" else "Actor 10"
            key(KeyEvent.KEYCODE_DPAD_UP); await("Up reaches Close") { focused("Close Cast") }
            key(KeyEvent.KEYCODE_DPAD_DOWN); await("Close Down restores the last card after scrolling") { focused(lastActor) }
            key(KeyEvent.KEYCODE_DPAD_UP); await("Close remains reachable after reentry") { focused("Close Cast") }
            key(KeyEvent.KEYCODE_BACK); await("Back returns to origin") { focused("Show Cast") && action("Close Cast") == null }
            key(KeyEvent.KEYCODE_DPAD_DOWN); await("Related trigger reachable") { focused("Show Related") }
            key(KeyEvent.KEYCODE_DPAD_CENTER); await("Related Close focused") { focused("Close Related") }
            assertTrue("Related and Cast sheet top aligns", kotlin.math.abs(closeBounds.top - settledBounds("Close Related").top) <= 2)
            key(KeyEvent.KEYCODE_DPAD_DOWN); await("Related first title reached") { focused("Title 1") }
            val titleBounds = bounds("Title 1")
            assertTrue("Related retains the original TMDB poster badge", nodes().any { it.stateDescription?.toString()?.contains("Source: TMDB") == true })
            assertEquals("Related card width matches cast", actorBounds.width(), titleBounds.width())
            assertEquals("Related card height matches cast", actorBounds.height(), titleBounds.height())
            NavigationAuditEvidence.capture("related-${if (phone) "phone" else if (tv) "tv" else "wide"}")
            val x = titleBounds.centerX().toFloat(); val y = titleBounds.centerY().toFloat()
            val now = SystemClock.uptimeMillis()
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0).also { ins.uiAutomation.injectInputEvent(it, true); it.recycle() }
            }
            await("Touch switches input without focus chrome") { mode == InputMode.Touch && clicks == 1 }
            NavigationAuditEvidence.capture("related-touch-${if (phone) "phone" else "wide"}")
            if (phone) {
                val start = SystemClock.uptimeMillis()
                MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y + 80, 0).also { ins.uiAutomation.injectInputEvent(it, true); it.recycle() }
                repeat(8) { i -> MotionEvent.obtain(start, start + (i + 1) * 20L, MotionEvent.ACTION_MOVE, x, y + 80 - (i + 1) * 40, 0).also { ins.uiAutomation.injectInputEvent(it, true); it.recycle() } }
                MotionEvent.obtain(start, start + 180, MotionEvent.ACTION_UP, x, y - 240, 0).also { ins.uiAutomation.injectInputEvent(it, true); it.recycle() }
                await("Scrolling keeps the sheet open") { action("Close Related") != null && action("Title 5") != null }
                assertEquals("Swipe never lowers the sheet", closeBounds.top, bounds("Close Related").top)
            }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
