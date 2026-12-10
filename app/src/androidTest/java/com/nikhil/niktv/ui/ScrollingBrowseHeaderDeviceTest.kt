package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** Existing native rows and production menu; no shortcut, provider or playback. */
class ScrollingBrowseHeaderDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(message: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < until) { if (check()) return; SystemClock.sleep(40) }
        NavigationAuditEvidence.capture("scrolling-menu-failure")
        assertTrue(message, check())
    }
    @Test fun wideMenuScrollsAwayAndNormalUpReturnsThroughTheHero() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        val headerFocus = FocusRequester(); val bodyFocus = FocusRequester(); val heroFocus = FocusRequester()
        var heroFocused = false
        val normalBack = AtomicInteger()
        val rows = (0..12).map { row -> NativeDiscoveryRow("row$row", "Fixture row $row",
            (0..4).map { column -> NativeDiscoveryItem("item$column", "Fixture media $row $column", onClick = {}) }) }
        fun tag(): String? {
            var result: String? = null
            ins.runOnMainSync { result = host.currentFocus?.tag as? String }
            return result
        }
        fun headerBounds(): androidx.compose.ui.geometry.Rect? {
            var result: androidx.compose.ui.geometry.Rect? = null
            ins.runOnMainSync {
                fun visit(v: View) {
                    if (v is ViewRootForTest) v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                        .firstOrNull { "Home" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                        ?.let { result = it.boundsInWindow }
                    if (v is android.view.ViewGroup) repeat(v.childCount) { visit(v.getChildAt(it)) }
                }
                visit(host.window.decorView)
            }
            return result
        }
        fun headerIsFocused(): Boolean {
            var result = false
            ins.runOnMainSync {
                fun visit(v: View) {
                    if (v is ViewRootForTest) result = result || v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).any {
                        it.config.getOrNull(SemanticsProperties.Focused) == true &&
                            "Home" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    }
                    if (v is android.view.ViewGroup) repeat(v.childCount) { visit(v.getChildAt(it)) }
                }
                visit(host.window.decorView)
            }
            return result
        }
        fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
        try {
            await("Host is active") { host.hasWindowFocus() }
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                BackHandler { normalBack.incrementAndGet() }
                DiscoveryArtworkShell(overlay = true, phone = false,
                    header = {
                        PortalWideNavigation("Fixture", {}, {}, listOf(PortalMenuItem("Home", Icons.Default.Home, true,
                            Modifier.focusRequester(headerFocus).focusProperties { down = heroFocus }) {}), options = {})
                    }) {
                    val density = LocalDensity.current
                    RecycledDiscoveryRows(rows, Modifier.fillMaxSize(), bodyFocus,
                        up = { headerFocus.requestFocus() }, animateFocus = false,
                        containedCaptions = true, homeTileProportions = true,
                        heroHeightPx = with(density) { 360.dp.roundToPx() },
                        hero = { focused, down, up ->
                            Column(Modifier.fillMaxSize().padding(top = LocalHeroNavigationInset.current)) {
                                NikTvSecondaryActionButton({}, Modifier.focusRequester(heroFocus)
                                    .onFocusChanged { heroFocused = it.isFocused; if (it.isFocused) focused("play") }
                                    .focusProperties { this.up = headerFocus }
                                    .onPreviewKeyEvent {
                                        if (it.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false
                                        else when (it.key) {
                                            androidx.compose.ui.input.key.Key.DirectionDown -> { down(); true }
                                            androidx.compose.ui.input.key.Key.DirectionUp -> { up(); true }
                                            else -> false
                                        }
                                    }) { Text("Hero action") }
                            }
                        }, heroFocusEntry = { heroFocus.requestFocus() })
                }
            } } }
            // This fixture mounts the real menu/feed but has no route owner to
            // choose the initial target. Enter its attached selected tab once;
            // subsequent hero/rail/header movement is entirely real D-pad input.
            await("Production menu is attached") { headerBounds()?.let { !it.isEmpty } == true }
            ins.runOnMainSync { assertTrue("Enter the attached Home tab", headerFocus.requestFocus()) }
            await("Production menu enters Home") { headerIsFocused() }
            val initial = checkNotNull(headerBounds())
            assertTrue("Home starts visibly at the top", initial.height > 0)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches hero action") { heroFocused }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches first rail") { tag() == "row0:item0" }
            for (row in 1..7) {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches row $row") { tag() == "row$row:item0" }
            }
            await("Menu scrolls completely above its original position") {
                headerBounds()?.let { it.isEmpty || it.bottom <= initial.top } == true
            }
            NavigationAuditEvidence.capture("wide-menu-scrolled-away")
            key(KeyEvent.KEYCODE_BACK)
            await("Back keeps its normal route behavior rather than a menu shortcut") { normalBack.get() == 1 }
            assertFalse("Back does not focus the offscreen menu", headerIsFocused())
            for (row in 6 downTo 0) {
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Normal Up returns through row $row") { tag() == "row$row:item0" }
            }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up reaches hero normally") { heroFocused }
            await("Menu is visible again after returning to top") { headerBounds()?.let { it.height > 0 && it.top >= initial.top - 2 } == true }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Hero Up reaches the existing menu target") { headerIsFocused() }
            NavigationAuditEvidence.capture("wide-menu-returned-at-top")
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
