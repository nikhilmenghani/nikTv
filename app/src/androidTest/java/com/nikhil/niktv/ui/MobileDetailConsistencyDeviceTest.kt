package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.discovery.components.DiscoverySearchContent
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

/** Phone production controls with explicit metadata; no remote lookups or profile writes. */
class MobileDetailConsistencyDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (n == null) emptyList()
            else listOf(n) + (0 until n.childCount).flatMap { walk(n.getChild(it)) }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun labels(n: AccessibilityNodeInfo) = listOfNotNull(n.text?.toString(), n.contentDescription?.toString())
    private fun await(label: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 7000
        while (SystemClock.uptimeMillis() < until) { if (check()) return; SystemClock.sleep(40) }
        NavigationAuditEvidence.capture("mobile-consistency-failure")
        assertTrue(label, check())
    }
    private fun host(): PlaybackFixtureHostActivity {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(true)
        val activity = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        ins.runOnMainSync { activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        await("A real portrait phone window is ready") {
            var ready = false
            ins.runOnMainSync { ready = activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT &&
                activity.window.decorView.width < activity.window.decorView.height }
            ready
        }
        return activity
    }
    @Test fun emptyPhoneSearchPaintsTheFieldUpToItsSubmitAction() {
        val activity = host()
        try {
            val state = NikTvState(restoring = false, searchOpen = true)
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                    DiscoverySearchContent(state, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
                }
            } } }
            fun editor() = nodes().firstOrNull { it.className?.toString() == "android.widget.EditText" }
            fun submit() = nodes().firstOrNull { it.contentDescription?.toString() == "Search" }
                ?.let { generateSequence(it) { n -> n.parent }.firstOrNull { n -> n.isClickable } }
            await("Phone query and submit are present") { editor() != null && submit() != null }
            val field = Rect().also { editor()!!.getBoundsInScreen(it) }
            val arrow = Rect().also { submit()!!.getBoundsInScreen(it) }
            ins.waitForIdleSync()
            NavigationAuditEvidence.capture("phone-search-field-empty")
            val image = requireNotNull(ins.uiAutomation.takeScreenshot())
            try {
                val density = ins.targetContext.resources.displayMetrics.density
                val sampleY = field.centerY()
                val background = image.getPixel((field.right - 4 * density).toInt(), sampleY)
                val end = image.getPixel((arrow.left - 16 * density).toInt(), sampleY)
                fun distance(a: Int, b: Int) = kotlin.math.abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)) +
                    kotlin.math.abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) +
                    kotlin.math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b))
                assertTrue("There must be no unpainted blank action slot between the field and submit: $background/$end", distance(background, end) < 15)
            } finally { image.recycle() }
        } finally { ins.runOnMainSync { activity.finish() } }
    }
    @Test fun phoneSeriesDetailsHasBackAndOptionsWithoutProfile() {
        val activity = host()
        try {
            val card = DiscoveryCard(0, true, "Series header fixture", overview = "Local description", date = "2020-01-01")
            val item = MediaItem("header-fixture", card.title, null, null)
            ins.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                    ProviderDetailHeader(item, CatalogType.SERIES, null, {}, {}, {}, false, {}, {},
                        compactSeries = true, initialCard = card, discoveryDetails = DiscoveryDetails(card),
                        tools = { DiscoveryAction("Series options", Icons.Default.MoreHoriz, iconOnly = true) {} })
                }
            } } }
            await("Series header exposes Back and its menu") {
                val current = nodes().flatMap(::labels)
                "Back" in current && "Series options" in current && card.title in current
            }
            NavigationAuditEvidence.capture("phone-series-header")
            assertFalse("Series details must not expose a profile switch", nodes().flatMap(::labels).any {
                it == "N" || it.startsWith("Switch profile") || it.startsWith("Profile and portals")
            })
        } finally { ins.runOnMainSync { activity.finish() } }
    }
}
