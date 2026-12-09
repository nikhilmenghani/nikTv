package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.sports.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class SportsHubDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun find(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.contentDescription?.toString() == label || n.text?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun action(label: String): AccessibilityNodeInfo? {
        var n = find(label)
        while (n != null && !n.isClickable) n = n.parent
        return n
    }
    private fun focused(label: String): Boolean {
        var n = find(label)
        while (n != null) { if (n.isFocused) return true; n = n.parent }
        return false
    }
    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (check()) return; Thread.sleep(40) }
        fail(label)
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
    @Test fun headerSourceSelectorAndContentAreReachableInBothDirections() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val available = mutableStateOf(SportsCatalogueSource.entries.toList())
        val config = host.resources.configuration
        val phone = com.nikhil.niktv.discovery.usesDiscoveryPhoneLayout(config, host.isTvLikeDevice(config))
        fun headerFocused() = focused(if (phone) "Sports options" else "Channels")
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val focus = remember { SportsCatalogueSource.entries.associateWith { FocusRequester() } }
                CompositionLocalProvider(LocalSportsHub provides SportsHubSelection(available.value, SportsCatalogueSource.CRICFY,
                    select = {}, focus = focus)) {
                    SportsBrowseContent(SportsState(source = SportsCatalogueSource.CRICFY, tab = SportsTab.CHANNELS,
                        channels = listOf(SportsChannel("one", "Fixture channel 1", "fixture-one")), loading = false),
                        Instant.now(), "All sports", {}, "All events", {}, "", {}, {}, {}, {}, {})
                }
            } } }
            await("Source selector ready") { action("Sports source: Cricfy") != null }
            assertTrue(action("Sports source: Cricfy")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Source Up reaches the active header control") { headerFocused() }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Header Down enters source row") { focused("Sports source: Cricfy") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Source Down reaches first channel") { focused("Fixture channel 1") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Content Up returns to source row") { focused("Sports source: Cricfy") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Source Up returns to the active header control again") { headerFocused() }
            ins.runOnMainSync { available.value = listOf(SportsCatalogueSource.CRICFY) }
            await("One allowed source hides the selector") { find("Sports source: Cricfy") == null }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("With no selector header Down reaches content") { focused("Fixture channel 1") }
            NavigationAuditEvidence.capture("sports-hub-header-source-content-navigation")
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun switchingSourcesRetainsFocusAndGeometryWhenTheBrowseTreeChanges() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                var selected by remember { mutableStateOf(SportsCatalogueSource.CRICFY) }
                var pending by remember { mutableStateOf(false) }
                val requesters = remember { SportsCatalogueSource.entries.associateWith { FocusRequester() } }
                CompositionLocalProvider(LocalSportsHub provides SportsHubSelection(SportsCatalogueSource.entries, selected,
                    select = { pending = true; selected = it }, focus = requesters, pendingFocus = pending, focused = { pending = false })) {
                    key(selected.name) {
                        SportsBrowseContent(SportsState(source = selected, loading = false), Instant.now(), "All sports", {}, "All events", {}, "", {},
                            {}, {}, {}, {})
                    }
                }
            } } }
            await("Both sources visible") { action("Sports source: Cricfy") != null && action("Sports source: Playfy") != null }
            val before = Rect().also { action("Sports source: Playfy")!!.getBoundsInScreen(it) }
            assertTrue(action("Sports source: Cricfy")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Playfy") { focused("Sports source: Playfy") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selection returns to Playfy after new content attaches") { focused("Sports source: Playfy") }
            repeat(12) {
                assertTrue("No final focus escape", focused("Sports source: Playfy"))
                assertEquals(before, Rect().also { action("Sports source: Playfy")!!.getBoundsInScreen(it) })
                Thread.sleep(16)
            }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left reaches Cricfy") { focused("Sports source: Cricfy") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Cricfy remains focused") { focused("Sports source: Cricfy") }
            NavigationAuditEvidence.capture("sports-hub-source-tabs")
        } finally { ins.runOnMainSync { host.finish() } }
    }
}
