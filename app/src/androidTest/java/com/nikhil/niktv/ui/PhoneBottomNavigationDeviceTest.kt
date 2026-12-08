package com.nikhil.niktv.ui

import android.app.Application
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.torrent.*
import com.nikhil.niktv.model.DashboardSurface
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import org.junit.Assert.*
import org.junit.Test

/** Phone production dock plus the shared dock under wider constraints; entirely local state. */
class PhoneBottomNavigationDeviceTest {
    @Test fun touchSelectionAndDirectionalFocusKeepTheSharedDockStable() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val standalone = InstrumentationRegistry.getArguments().getString("sharedDock") == "true"
        ins.setInTouchMode(true)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        var vm: TorrentPortalViewModel? = null
        val standaloneSelection = mutableStateOf(DiscoveryPhoneDestination.HOME)
        fun nodes(): List<AccessibilityNodeInfo> {
            ins.uiAutomation.clearCache()
            val result = mutableListOf<AccessibilityNodeInfo>()
            fun visit(n: AccessibilityNodeInfo?) { n ?: return; result += n; repeat(n.childCount) { visit(n.getChild(it)) } }
            visit(ins.uiAutomation.rootInActiveWindow)
            return result
        }
        fun bounds(n: AccessibilityNodeInfo) = Rect().also(n::getBoundsInScreen)
        fun labelled(label: String) = nodes().filter { it.contentDescription?.toString() == label || it.text?.toString() == label }
            .maxByOrNull { bounds(it).bottom }
        fun dock(label: String): AccessibilityNodeInfo? {
            var node = labelled(label)
            while (node != null && !node.isClickable && !node.isFocusable) node = node.parent
            return node
        }
        fun focused(label: String): Boolean {
            var node = labelled(label)
            while (node != null) { if (node.isFocused) return true; node = node.parent }
            return false
        }
        fun selected(label: String): Boolean {
            var node = labelled(label)
            while (node != null) { if (node.isSelected) return true; node = node.parent }
            return false
        }
        fun await(label: String, check: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < until) { ins.waitForIdleSync(); if (check()) return; SystemClock.sleep(40) }
            NavigationAuditEvidence.capture("phone-dock-failure")
            assertTrue(label, check())
        }
        fun tap(n: AccessibilityNodeInfo) {
            val rect = bounds(n)
            val now = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, rect.exactCenterX(), rect.exactCenterY(), 0)
                ins.uiAutomation.injectInputEvent(event, true); event.recycle()
            }
        }
        try {
            ins.runOnMainSync {
                if (!standalone) vm = TorrentPortalViewModel(ins.targetContext.applicationContext as Application,
                    collectionSource = { _, _, _, _ -> error("Unexpected collection lookup") }).also {
                    it.viewModelScope.coroutineContext.cancelChildren()
                }
                host.setContent { MaterialTheme(colorScheme = NikColors) {
                    val portals = listOf(DirectPortalAction("Torrent portal", Icons.Default.Movie, true) {},
                        DirectPortalAction("IPTV portal", Icons.Default.LiveTv) {})
                    CompositionLocalProvider(LocalDirectPortalActions provides portals) {
                        if (standalone) Column(Modifier.fillMaxSize().background(Color(0xFF18203A))) {
                            Spacer(Modifier.weight(1f))
                            DiscoveryPhoneBottomNavigation(standaloneSelection.value, { standaloneSelection.value = it },
                                modifier = Modifier.navigationBarsPadding(), showLiveTv = false)
                        } else TorrentPortalScreen(requireNotNull(vm), "fixture", {}, {})
                    }
                } }
            }
            await("Production phone dock visible") { dock("Home") != null && dock("Movies") != null && dock("Portals") != null }
            SystemClock.sleep(250)
            NavigationAuditEvidence.capture("stremio-style-dock-home")
            tap(dock("Movies")!!)
            await("Touch chooses Movies") { selected("Movies") }
            if (!standalone) assertEquals(DashboardSurface.MOVIES, vm!!.state.value.surface)
            val moviesBounds = bounds(dock("Movies")!!)
            NavigationAuditEvidence.capture("stremio-style-dock-touch")
            ins.setInTouchMode(false)
            assertTrue(dock("Home")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad focuses Movies") { focused("Movies") }
            assertEquals(moviesBounds, bounds(dock("Movies")!!))
            ins.waitForIdleSync(); SystemClock.sleep(100)
            NavigationAuditEvidence.capture("stremio-style-dock-focus")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad reaches Series") { focused("Series") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad reaches My List") { focused("My List") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad reaches Portals") { focused("Portals") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Portals picker focuses the selected portal") { focused("Torrent portal") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Picker returns to Portals") { focused("Portals") }
            NavigationAuditEvidence.capture("stremio-style-dock-portal-return")
        } finally { ins.runOnMainSync { vm?.viewModelScope?.cancel(); host.finish() } }
    }
}
