package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class OfflineRedownloadMenuDeviceTest {
    @Test fun offlineDownloadMenuOffersRedownloadAndReturnsToItsOrigin() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val entry = OfflineMediaDownload(profileKey = "torrents", requestId = "missing-fixture",
            catalogType = CatalogType.MOVIES, media = MediaItem("fixture", "Damaged download", null, null))
        var calls = 0
        fun focused(label: String): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun visit(n: AccessibilityNodeInfo?): Boolean {
                n ?: return false
                if(n.text?.toString() == label) { var p: AccessibilityNodeInfo? = n; while(p != null) { if(p.isFocused) return true; p=p.parent } }
                repeat(n.childCount) { if(visit(n.getChild(it))) return true }; return false
            }
            return visit(ins.uiAutomation.rootInActiveWindow)
        }
        fun await(label: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 6000
            while(SystemClock.uptimeMillis() < end) { ins.waitForIdleSync(); if(condition()) return; SystemClock.sleep(40) }
            assertTrue(label, condition())
        }
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalViewingOwner provides UserScope("offline-fixture", "viewer"),
                    LocalRedownloadOffline provides { selected -> assertEquals(entry, selected); calls++ }) {
                    OfflineDownloadsScreen(NikTvState(offlineDownloads = listOf(entry)), {}, {}, { _, _ -> }, {})
                }
            } } }
            await("Missing download lands on More") { focused("More") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            navigateSheetDpadTo("Redownload")
            assertEquals(0, calls)
            NavigationAuditEvidence.capture("offline-redownload-options")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Redownload returns to the same download") { calls == 1 && focused("More") }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
