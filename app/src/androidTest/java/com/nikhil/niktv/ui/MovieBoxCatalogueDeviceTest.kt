package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class MovieBoxCatalogueDeviceTest {
    @Test fun movieBoxChoicesSupportDpadAndReturnDirectlyToSourceOptionsAcrossLayouts() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        for (layout in listOf("phone", "tablet", "tv")) {
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            val choices = listOf(MovieBoxCatalogueItem("101", "Friends", 1994, true), MovieBoxCatalogueItem("102", "Friends", 2002, true))
            var chosen: MovieBoxCatalogueItem? = null
            var picker by mutableStateOf(AlternateSourcePickerState(
                AlternateSourceRequest(MediaItem("series", "Friends", null, null), CatalogType.SERIES),
                AlternateSourceTarget("Friends", true), "fixture", loading = false))
            fun nodes(): List<AccessibilityNodeInfo> {
                ins.uiAutomation.clearCache()
                val result = mutableListOf<AccessibilityNodeInfo>()
                fun visit(n: AccessibilityNodeInfo?) { n ?: return; result += n; repeat(n.childCount) { visit(n.getChild(it)) } }
                visit(ins.uiAutomation.rootInActiveWindow)
                return result
            }
            fun contains(n: AccessibilityNodeInfo, label: String): Boolean = n.text?.toString() == label || n.contentDescription?.toString() == label ||
                (0 until n.childCount).any { n.getChild(it)?.let { contains(it,label) } == true }
            fun focused(label: String) = nodes().any { it.isFocused && contains(it,label) }
            fun action(label: String): AccessibilityNodeInfo? {
                var node = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
                while(node != null && !node.isClickable) node = node.parent
                return node
            }
            fun await(message: String, check: () -> Boolean) {
                val until = SystemClock.uptimeMillis()+8000
                while(SystemClock.uptimeMillis()<until) { ins.waitForIdleSync(); if(check())return; SystemClock.sleep(50) }
                assertTrue(message,check())
            }
            try {
                ins.setInTouchMode(false)
                ins.runOnMainSync { host.setContent {
                    val config = Configuration(LocalConfiguration.current).apply {
                        screenWidthDp=if(layout=="phone")390 else 1000
                        screenHeightDp=if(layout=="phone")800 else 680
                        smallestScreenWidthDp=if(layout=="phone")390 else 680
                        uiMode=if(layout=="tv")Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                    }
                    CompositionLocalProvider(LocalConfiguration provides config) { MaterialTheme(colorScheme=NikColors) {
                        AlternateSourceDialog(picker,{}, {}, {},
                            openMovieBox={picker=picker.copy(movieBoxCatalogue=MovieBoxCatalogueState("Friends",items=choices))},
                            searchMovieBox={},closeMovieBox={picker=picker.copy(movieBoxCatalogue=null)},
                            chooseMovieBox={chosen=it;picker=picker.copy(movieBoxCatalogue=null)})
                    } }
                } }
                await("Source options available") { action("Source options") != null }
                assertTrue(action("Source options")!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                await("Source options owns remote focus before activation") { focused("Source options") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("MovieBox option appears") { action("Search MovieBox") != null }
                if (focused("Close Source options")) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("MovieBox is reachable in options") { focused("Search MovieBox") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Search receives initial focus") { focused("Search MovieBox") && picker.movieBoxCatalogue != null }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("First series reference reachable") { focused("1994 · Series") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Second distinct series reachable") { focused("2002 · Series") }
                NavigationAuditEvidence.capture("moviebox-catalogue-$layout")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Back returns directly to original options button") { picker.movieBoxCatalogue==null && focused("Source options") }
                assertNull(chosen)
            } catch (error: Throwable) {
                NavigationAuditEvidence.capture("moviebox-catalogue-failure-$layout")
                throw error
            } finally { ins.runOnMainSync{host.finish()};ins.setInTouchMode(true) }
        }
    }
}
