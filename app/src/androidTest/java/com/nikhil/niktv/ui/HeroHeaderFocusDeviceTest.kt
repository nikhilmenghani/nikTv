package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.DashboardSurface
import org.junit.Assert.*
import org.junit.Test

class HeroHeaderFocusDeviceTest {
    @Test fun providerHeroInfoCanReachMenuAfterTabSwitch() = verify(false)
    @Test fun failedMenuTransferKeepsHeroNavigationAlive() = verify(true)

    private fun verify(failedTransfer: Boolean) {
        val i = InstrumentationRegistry.getInstrumentation()
        val c = i.targetContext
        check(c.packageName.endsWith(".regression"))
        val host = i.startActivitySync(Intent(c, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val surface = mutableStateOf(DashboardSurface.HOME)
        val info = FocusRequester()
        val shared = SharedDiscoveryHeader()
        val sourceOpen = mutableStateOf(false)
        val headerReady = mutableStateOf(!failedTransfer)
        val unavailable = FocusRequester()
        val history = java.util.concurrent.CopyOnWriteArrayList<String>()
        fun find(label: String): AccessibilityNodeInfo? {
            fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
                if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
                for (index in 0 until n.childCount) walk(n.getChild(index))?.let { return it }
                return null
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) i.uiAutomation.clearCache()
            return walk(i.uiAutomation.rootInActiveWindow)
        }
        fun focused(label: String): Boolean {
            var n = find(label)
            while (n != null) { if (n.isFocused) return true; n = n.parent }
            return false
        }
        fun await(label: String, check: () -> Boolean) {
            val until = SystemClock.uptimeMillis() + 5000
            while (!check() && SystemClock.uptimeMillis() < until) Thread.sleep(30)
            if (!check()) NavigationAuditEvidence.capture("hero-header-failure-$label")
            assertTrue(label, check())
        }
        try {
            i.setInTouchMode(false)
            i.runOnMainSync { host.setContent {
                CompositionLocalProvider(LocalSharedDiscoveryHeader provides shared) {
                    MaterialTheme(colorScheme = NikColors) {
                        if (sourceOpen.value) {
                            val request = AlternateSourceRequest(com.nikhil.niktv.model.MediaItem("fixture-episode", "Fixture episode", null, null),
                                com.nikhil.niktv.model.CatalogType.SERIES, season = 1, episode = 1)
                            AlternateSourceDialog(AlternateSourcePickerState(request, alternateTargetFor(request), "fixture",
                                error = "No sources found", automaticPlay = true), { sourceOpen.value = false }, {}, {})
                        }
                        // Match the production host, which replaces the entire saved destination.
                        androidx.compose.runtime.saveable.rememberSaveableStateHolder().SaveableStateProvider(surface.value.name) {
                            val tab = remember(surface.value) { FocusRequester() }
                            val body = remember(surface.value) { FocusRequester() }
                            val play = remember(surface.value) { FocusRequester() }
                            DiscoveryArtworkShell(true, false, header = {
                                DiscoveryTopNavigation(surface.value, "Fixture", tab, body, {}, { surface.value = it },
                                    { label -> DashboardSurface.entries.firstOrNull { it.trialTitle() == label }?.let { surface.value = it } },
                                    { history += shared.focusedTab.orEmpty() }, false, {}, null, shareAcrossTabs = true)
                            }, content = {
                                key(surface.value) {
                                    RecycledDiscoveryRows(listOf(NativeDiscoveryRow("continue", "Continue Watching",
                                        listOf(NativeDiscoveryItem("one", "Fixture tile", onClick = { sourceOpen.value = true })))), Modifier.fillMaxSize(), body,
                                        up = { runCatching { (if (headerReady.value) shared.entryRequester(tab) else unavailable).requestFocus() } },
                                        hero = { focused, down, up ->
                                            DiscoveryHero(DiscoveryCard(1, true, "Fixture series"), null, 260.dp,
                                                landscape = true, compact = true, detail = false, loading = false, inList = false,
                                                playRequester = play, infoRequester = info, play = {}, add = {}, info = {},
                                                onFocus = { focused("play") }, onDown = down, previous = {}, next = {},
                                                carousel = false, index = 0, count = 1, onUp = { up(); true })
                                        }, heroFocusEntry = { info.requestFocus() })
                                }
                            })
                        }
                    }
                }
            } }
            await("Home attached") { find("Home") != null && find("Info") != null }
            // Both screens contain a Series tab and an Info action. Switch through the
            // real tab and wait for the new hero before asking it to accept focus.
            i.runOnMainSync { requireNotNull(shared.focusTargets["Home"]).requestFocus() }
            await("Home receives entry") { focused("Home") }
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Movies receives focus") { focused("Movies") }
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Series receives focus") { focused("Series") }
            history.clear()
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Series activated") { surface.value == DashboardSurface.SERIES }
            i.waitForIdleSync()
            await("Series attached") { focused("Series") && find("Info") != null }
            assertFalse("IPTV activation flashed through Back: $history", history.contains("Back"))
            i.runOnMainSync { info.requestFocus() }
            await("Info focused") { focused("Info") }
            if (failedTransfer) {
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Failed transfer retains Info") { focused("Info") }
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                await("Failed transfer keeps Left working") { focused("Watch trailer") }
                i.runOnMainSync { headerReady.value = true; info.requestFocus() }
                await("Info before successful transfer") { focused("Info") }
            }
            history.clear()
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("Info Up reaches Series") { focused("Series") }
            assertFalse("Back never receives intermediate focus", history.contains("Back"))
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches Live TV") { focused("Live TV") }
            NavigationAuditEvidence.capture("hero-info-to-live-tv")
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            // Return to the hero and then enter its native first tile.
            i.runOnMainSync { info.requestFocus() }
            await("Info before alternate") { focused("Info") }
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("First tile focused") { focused("Fixture tile") }
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Alternate source sheet opens") { find("Cancel") != null }
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Alternate source sheet closes and returns to its origin") {
                !sourceOpen.value && find("Cancel") == null && focused("Fixture tile")
            }
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("Back from alternate reaches hero") { focused("Info") }
            history.clear()
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            await("After alternate Info Up returns to last menu control") { focused("Live TV") }
            assertFalse("Alternate dismissal does not flash Back", history.contains("Back"))
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            await("After alternate Left reaches Series") { focused("Series") }
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("After alternate Right reaches Live TV") { focused("Live TV") }
            NavigationAuditEvidence.capture("alternate-return-hero-to-live-tv")
        } finally { i.runOnMainSync { host.finish() } }
    }
}
