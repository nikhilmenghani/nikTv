package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class SourceReadyFocusDeviceTest {
    @Test fun readySourcesFocusPlayOnceAndLateResultsRespectNavigation() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        for (hd in listOf(true, false)) {
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            val picker = mutableStateOf(AlternateSourcePickerState(
                AlternateSourceRequest(MediaItem("fixture", "Fixture", null, null), CatalogType.MOVIES),
                AlternateSourceTarget("Fixture", false), "fixture", loading = true, searchOnly = true))
            fun nodes(): List<AccessibilityNodeInfo> {
                if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
                val result = mutableListOf<AccessibilityNodeInfo>()
                fun visit(node: AccessibilityNodeInfo?) { node ?: return; result += node; repeat(node.childCount) { visit(node.getChild(it)) } }
                visit(ins.uiAutomation.rootInActiveWindow)
                return result
            }
            fun contains(node: AccessibilityNodeInfo, label: String): Boolean = node.text?.toString() == label ||
                node.contentDescription?.toString() == label || (0 until node.childCount).any { node.getChild(it)?.let { child -> contains(child, label) } == true }
            fun focused(label: String) = nodes().any { it.isFocused && contains(it, label) }
            fun await(label: String, check: () -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 8000
                while (SystemClock.uptimeMillis() < deadline) { ins.waitForIdleSync(); if (check()) return; SystemClock.sleep(40) }
                assertTrue(label, check())
            }
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    AlternateSourceDialog(picker.value, {}, {}, {})
                } } }
                await("Empty search has a stable safe target") { focused("Close sources") }
                val links = (1..if (hd) 1 else 6).map { AlternateStream("server-$it", "${if (hd) 1080 else 720}p · Server $it", "https://fixture.invalid/$it", height = if (hd) 1080 else 720) }
                ins.runOnMainSync { picker.value = picker.value.copy(streams = links,
                    serverChecks = links.map { SourceServerStatus(it.id, it.label, ServerCheck.FOUND, listOf(it)) }) }
                await("One HD or six successful servers focuses Play") { focused("Play") }
                NavigationAuditEvidence.capture("source-ready-${if (hd) "1080" else "six"}")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                await("Left reaches Quality") { focused("Quality") }
                val more = AlternateStream("late", "2160p · Late source", "https://fixture.invalid/late", height = 2160)
                ins.runOnMainSync { picker.value = picker.value.copy(loading = false, streams = links + more) }
                ins.waitForIdleSync()
                assertTrue("Later updates do not steal focus from Quality", focused("Quality"))
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
}
