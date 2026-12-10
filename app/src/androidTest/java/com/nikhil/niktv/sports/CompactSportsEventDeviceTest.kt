package com.nikhil.niktv.sports

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/** Actual event-list/card components with local fixtures and no artwork requests. */
class CompactSportsEventDeviceTest {
    @Test fun compactEventsKeepUniformGeometryAndDpadFocusWhenClockTicks() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        fun nodes(): List<AccessibilityNodeInfo> {
            ins.uiAutomation.clearCache(); val all = mutableListOf<AccessibilityNodeInfo>()
            fun visit(n: AccessibilityNodeInfo?) { n ?: return; all += n; repeat(n.childCount) { visit(n.getChild(it)) } }
            visit(ins.uiAutomation.rootInActiveWindow); return all
        }
        fun card(title: String): AccessibilityNodeInfo? {
            var node = nodes().firstOrNull { it.contentDescription?.toString() == title }
            while (node != null && !node.isClickable) node = node.parent
            return node
        }
        fun await(label: String, test: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < end) { if (test()) return; SystemClock.sleep(30) }
            NavigationAuditEvidence.capture("compact-sports-failure"); assertTrue(label, test())
        }
        val now = Instant.parse("2026-12-10T18:00:00Z")
        val titles = listOf("South Africa vs Bangladesh", "West Indies Women vs Pakistan Women", "India vs New Zealand")
        val events = titles.mapIndexed { i, title -> SportsEvent("$i", title, "cricfy:$i", "Cricket", "", "",
            "Team A", "Team B", now.minusSeconds(100), now.plusSeconds(10000), emptyList()) }
        val targets = events.associate { "Cricfy:${it.slug}" to FocusRequester() }
        var tick: (() -> Unit)? = null
        var plays = 0; var holds = 0
        val renderedTick = java.util.concurrent.atomic.AtomicInteger()
        try {
            if (host.resources.configuration.smallestScreenWidthDp < 600) {
                ins.runOnMainSync { host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                await("Portrait window is ready") { host.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            }
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val configuration = Configuration(LocalConfiguration.current).apply {
                    screenWidthDp = 390; screenHeightDp = 800; smallestScreenWidthDp = 390
                    uiMode = Configuration.UI_MODE_TYPE_NORMAL
                }
                CompositionLocalProvider(LocalConfiguration provides configuration) {
                    val above = remember { FocusRequester() }
                    val entry = remember { FocusRequester() }
                    var seconds by remember { mutableIntStateOf(0) }
                    tick = { seconds++ }
                    val displayedSeconds = seconds
                    Column(Modifier.widthIn(max = 390.dp).fillMaxSize().padding(12.dp)
                        .initialFocusEntry(targets.values.first())) {
                        NikTvSecondaryActionButton({}, Modifier.focusRequester(above)) { Text("Sports options") }
                        SportsEventRows(listOf(SportsEventSection("Cricfy", events)), Modifier.weight(1f), true,
                            above, entry, { targets.getValue(it) }) { event, _, modifier ->
                            SportsEventTile(event, now.plusSeconds(displayedSeconds.toLong()), false, modifier,
                                click = { plays++ }, menu = { holds++ }, modern = true)
                        }
                    }
                    SideEffect { renderedTick.set(displayedSeconds) }
                }
            } } }
            await("First event enters directly") { card(titles[0])?.isFocused == true }
            val initial = Rect().also { card(titles[0])!!.getBoundsInScreen(it) }
            val density = host.resources.displayMetrics.density
            assertTrue("Mobile card is compact", initial.height() / density in 110f..132f)
            val second = Rect().also { card(titles[1])!!.getBoundsInScreen(it) }
            assertEquals("Long titles retain equal card height", initial.height(), second.height())
            NavigationAuditEvidence.capture("compact-sports-phone-focused")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches long title") { card(titles[1])?.isFocused == true }
            ins.runOnMainSync { tick!!() }
            await("Clock update committed") { renderedTick.get() == 1 }
            assertTrue("Clock does not steal focus", card(titles[1])?.isFocused == true)
            assertEquals(second, Rect().also { card(titles[1])!!.getBoundsInScreen(it) })
            val down = SystemClock.uptimeMillis()
            ins.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 150)
            ins.sendKeySync(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            await("Hold remains a separate action") { holds == 1 }
            assertEquals(0, plays)
            NavigationAuditEvidence.capture("compact-sports-phone-long-title")
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
