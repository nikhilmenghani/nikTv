package com.nikhil.niktv.torrent

import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.ui.NavigationAuditEvidence
import com.nikhil.niktv.ui.NikColors
import com.nikhil.niktv.ui.PlaybackFixtureHostActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class TorrentProviderFilterDeviceTest {
    @Test fun providerSelectionShowsFailuresAndRestoresFocusAcrossLayouts() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        for ((width, height, tv) in listOf(Triple(390, 800, false), Triple(780, 360, false),
            Triple(1000, 680, false), Triple(960, 540, true))) {
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            val store = ViewModelStore()
            lateinit var data: MutableStateFlow<TorrentPortalState>
            fun nodes(): List<AccessibilityNodeInfo> {
                ins.uiAutomation.clearCache()
                val result = mutableListOf<AccessibilityNodeInfo>()
                fun visit(node: AccessibilityNodeInfo?) {
                    node ?: return
                    result += node
                    repeat(node.childCount) { visit(node.getChild(it)) }
                }
                visit(ins.uiAutomation.rootInActiveWindow)
                return result
            }
            fun contains(node: AccessibilityNodeInfo, label: String): Boolean = node.text?.toString() == label ||
                node.contentDescription?.toString() == label ||
                (0 until node.childCount).any { node.getChild(it)?.let { child -> contains(child, label) } == true }
            fun focused(label: String) = nodes().any { it.isFocused && contains(it, label) }
            fun await(label: String, condition: () -> Boolean) {
                val until = SystemClock.uptimeMillis() + 8_000
                while (SystemClock.uptimeMillis() < until) { if (condition()) return; Thread.sleep(40) }
                NavigationAuditEvidence.capture("torrent-provider-filter-failure-$width")
                fail("$label ($width x $height); nodes=" + nodes().mapNotNull { it.text?.toString() ?: it.contentDescription?.toString() })
            }
            fun trigger(provider: String) = "Filter torrent providers: $provider"
            fun bounds(provider: String): Rect = Rect().also { rect ->
                requireNotNull(nodes().firstOrNull { it.contentDescription?.toString() == trigger(provider) }).getBoundsInScreen(rect)
            }
            val first = TorrentSource("a".repeat(40), "Public domain film one", "magnet:?xt=urn:btih:${"a".repeat(40)}",
                null, 1000, 5, "1080p", "Bitsearch · The Pirate Bay")
            val second = first.copy(infoHash = "b".repeat(40), title = "Public domain film two", provider = "Bitsearch")
            val snapshot = TorrentSearchSnapshot(listOf(first, second),
                errors = mapOf("1337x" to "1337x blocked this request (HTTP 403). Browser verification may be required."),
                searchedProviders = setOf("The Pirate Bay", "Bitsearch", "1337x"))
            try {
                ins.setInTouchMode(false)
                ins.runOnMainSync {
                    val model = TorrentPortalViewModel(ins.targetContext.applicationContext as Application)
                    model.viewModelScope.coroutineContext[Job]?.cancelChildren()
                    store.put("provider-filter", model)
                    @Suppress("UNCHECKED_CAST")
                    data = model.javaClass.getDeclaredField("mutable").apply { isAccessible = true }.get(model) as MutableStateFlow<TorrentPortalState>
                    data.value = TorrentPortalState(home = false, advancedSearch = true, directSources = snapshot,
                        returnFocus = "source:${first.key}")
                    host.setContent {
                        val config = Configuration(LocalConfiguration.current).apply {
                            screenWidthDp = width; screenHeightDp = height
                            uiMode = if (tv) Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                        }
                        CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(1f), LocalContentColor provides Color.White) {
                            MaterialTheme(colorScheme = NikColors) {
                                Box(Modifier.size(width.dp, height.dp)) { TorrentPortalScreen(model, "Test", {}, {}) }
                            }
                        }
                    }
                }
                await("Result receives initial focus") { focused(first.title) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Up reaches provider control") { focused(trigger("All providers")) }
                val original = bounds("All providers")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Picker focuses selected All providers") { focused("Provider: All providers") }
                for (name in listOf("The Pirate Bay", "Bitsearch", "1337x")) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Provider reachable: $name") { focused("Provider: $name") }
                }
                NavigationAuditEvidence.capture("torrent-provider-picker-$width")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Selecting blocked provider returns to trigger") { focused(trigger("1337x")) }
                assertEquals("Control bounds stay constant", original, bounds("1337x"))
                assertFalse("Other providers' cards are hidden", nodes().any { it.text?.toString() == first.title || it.text?.toString() == second.title })
                assertTrue("Failure stays visible beside filtered results", nodes().any { it.text?.toString()?.contains("HTTP 403") == true })
                NavigationAuditEvidence.capture("torrent-provider-blocked-$width")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Reopening focuses selected provider directly") { focused("Provider: 1337x") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Back returns to provider control") { focused(trigger("1337x")) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Selected provider focused again") { focused("Provider: 1337x") }
                repeat(3) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP) }
                await("All providers reachable") { focused("Provider: All providers") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("All restored with trigger focus") { focused(trigger("All providers")) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down enters first result") { focused(first.title) }
                assertEquals("Filter leaves fetched snapshot untouched", snapshot, data.value.directSources)
                assertNull("Filter did not start another search", data.value.loading)
            } finally {
                ins.runOnMainSync { store.clear(); host.finish() }
                ins.setInTouchMode(true)
            }
        }
    }
}
