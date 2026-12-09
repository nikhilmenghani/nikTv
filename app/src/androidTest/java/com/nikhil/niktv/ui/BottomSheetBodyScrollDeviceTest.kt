package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Real touch gestures against every shared sheet family, without profiles or provider calls. */
class BottomSheetBodyScrollDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    @Test fun tileMenuTouchScrollsWithoutDismissal() = verify(false, listOf("tile"))
    @Test fun dropdownTouchScrollsWithoutDismissal() = verify(false, listOf("dropdown"))
    @Test fun menuTouchScrollsWithoutDismissal() = verify(false, listOf("menu"))
    @Test fun choiceTouchScrollsWithoutDismissal() = verify(false, listOf("choice"))
    @Test fun contentTouchScrollsWithoutDismissal() = verify(false, listOf("content"))
    @Test fun genericTouchScrollsWithoutDismissal() = verify(false, listOf("generic"))
    @Test fun tileMenuLandscapeTouchScrollsWithoutDismissal() = verify(true, listOf("tile"))
    @Test fun dropdownLandscapeTouchScrollsWithoutDismissal() = verify(true, listOf("dropdown"))
    @Test fun menuLandscapeTouchScrollsWithoutDismissal() = verify(true, listOf("menu"))
    @Test fun choiceLandscapeTouchScrollsWithoutDismissal() = verify(true, listOf("choice"))
    @Test fun contentLandscapeTouchScrollsWithoutDismissal() = verify(true, listOf("content"))
    @Test fun genericLandscapeTouchScrollsWithoutDismissal() = verify(true, listOf("generic"))

    private fun node(label: String): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun bounds(label: String) = Rect().also { requireNotNull(node(label)) { label }.getBoundsInScreen(it) }
    private fun await(label: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (condition()) return; SystemClock.sleep(35) }
        NavigationAuditEvidence.capture("body-scroll-failure")
        assertTrue(label, condition())
    }
    private fun stableBounds(label: String): Rect {
        var previous = bounds(label)
        var unchanged = SystemClock.uptimeMillis()
        await("$label window geometry settles") {
            val current = bounds(label)
            if (current != previous) { previous = current; unchanged = SystemClock.uptimeMillis() }
            SystemClock.uptimeMillis() - unchanged >= 400
        }
        return previous
    }
    private fun verify(landscape: Boolean, families: List<String>) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(true)
        val hostType = if (landscape) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
        val host = ins.startActivitySync(Intent(ins.targetContext, hostType)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        try {
            for (family in families) {
                val open = mutableStateOf(true)
                val clicks = java.util.concurrent.atomic.AtomicInteger()
                val title = "Scroll $family"
                val closeLabel = when (family) {
                    "tile", "dropdown" -> "Close tile options"
                    "menu" -> "Close $title"
                    else -> "Close fixture"
                }
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    val close = { open.value = false }
                    val options: @Composable () -> Unit = {
                        repeat(40) { index -> TileSheetAction("Action $index", Icons.Default.Info) { clicks.incrementAndGet() } }
                    }
                    if (open.value) when (family) {
                        "tile" -> TileActionSheet(title, close) { options() }
                        "dropdown" -> TileActionsDropdown(true, close) { options() }
                        "menu" -> NikMenuSheet(true, close, title = title) { options() }
                        "choice" -> NikChoiceSheet(close, confirmButton = {
                            NikTvActionButton("Close fixture", close, Modifier.height(44.dp).widthIn(min = 96.dp))
                        }, title = { Text(title) }, text = { Column { options() } })
                        "content" -> NikContentSheet(close) {
                            Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .85f).dp).padding(12.dp)) {
                                Text(title)
                                NikTvActionButton("Close fixture", close, Modifier.height(44.dp).widthIn(min = 96.dp))
                                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { options() }
                            }
                        }
                        else -> TileOptionsSheet(close, maxHeightFraction = .94f) {
                            Text(title); NikTvActionButton("Close fixture", close, Modifier.height(44.dp).widthIn(min = 96.dp)); options()
                        }
                    } else Text("Sheet closed")
                } } }
                await("$family opens") { node(closeLabel) != null && node("Action 0") != null }
                stableBounds(closeLabel)
                val density = ins.targetContext.resources.displayMetrics.density
                val screen = requireNotNull(ins.uiAutomation.takeScreenshot())
                val screenHeight = screen.height
                screen.recycle()
                val first = bounds("Action 0")
                val x = first.centerX().toFloat()
                val upper = first.top + first.height() * .5f
                // Choice sheets have a fixed footer: start inside the actual
                // scroll viewport, never on a button below it.
                val body = generateSequence(requireNotNull(node("Action 0"))) { it.parent }
                    .first { it.isScrollable }
                val bodyBounds = Rect().also(body::getBoundsInScreen)
                val lower = minOf(screenHeight - 85 * density, bodyBounds.bottom - 12 * density)
                check(lower > upper + 30 * density) { "$family has a usable scrolling body: $bodyBounds" }
                fun swipe(from: Float, to: Float) {
                    val start = SystemClock.uptimeMillis()
                    fun send(action: Int, y: Float) {
                        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
                        try { ins.sendPointerSync(event) } finally { event.recycle() }
                    }
                    send(MotionEvent.ACTION_DOWN, from)
                    for (step in 1..12) {
                        SystemClock.sleep(18)
                        send(MotionEvent.ACTION_MOVE, from + (to - from) * step / 12)
                        if (!open.value) {
                            send(MotionEvent.ACTION_UP, from + (to - from) * step / 12)
                            NavigationAuditEvidence.capture("$family-dismissed-during-touch")
                            fail("$family must not dismiss while scrolling or overscrolling its body")
                        }
                    }
                    send(MotionEvent.ACTION_UP, to)
                    ins.waitForIdleSync()
                    assertTrue("$family remains open", open.value)
                }
                NavigationAuditEvidence.capture("$family-touch-before-$landscape")
                // Overscroll at the first row used to hand a downward gesture to the sheet.
                repeat(3) { swipe(upper, lower) }
                repeat(12) { swipe(lower, upper) }
                await("$family reaches its last option") {
                    node("Action 39")?.let { n ->
                        val r = Rect().also(n::getBoundsInScreen)
                        n.isVisibleToUser && r.height() > 0 && r.top >= 0 && r.bottom <= screenHeight
                    } == true
                }
                repeat(2) { swipe(lower, upper) }
                NavigationAuditEvidence.capture("$family-touch-last-$landscape")
                repeat(15) { swipe(upper, lower) }
                await("$family returns to its first option") { bounds("Action 0").top >= 0 }
                assertEquals("Dragging may not activate actions", 0, clicks.get())
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Back closes $family") { !open.value }
                ins.runOnMainSync { open.value = true }
                await("$family reopens with a visible close action") { node(closeLabel) != null }
                val close = stableBounds(closeLabel)
                val down = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, close.centerX().toFloat(), close.centerY().toFloat(), 0)
                    try { ins.sendPointerSync(event) } finally { event.recycle() }
                }
                await("Explicit Close dismisses $family") { !open.value }
            }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
