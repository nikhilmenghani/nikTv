package com.nikhil.niktv.torrent

import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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

/** Production result rows, offline fixture state; never selects play/download or calls a provider. */
class LeetxFocusDeviceTest {
    @Test fun unresolvedRowsNavigateAndRestoreFromOptionsWithoutLosingIdentity() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        for (tv in listOf(false, true)) {
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            val store = ViewModelStore()
            lateinit var data: MutableStateFlow<TorrentPortalState>
            fun nodes(): List<AccessibilityNodeInfo> {
                ins.uiAutomation.clearCache()
                val result = mutableListOf<AccessibilityNodeInfo>()
                fun collect(node: AccessibilityNodeInfo?) {
                    node ?: return
                    result += node
                    repeat(node.childCount) { collect(node.getChild(it)) }
                }
                collect(ins.uiAutomation.rootInActiveWindow)
                return result
            }
            fun contains(node: AccessibilityNodeInfo, label: String): Boolean = node.text?.toString() == label ||
                (0 until node.childCount).any { node.getChild(it)?.let { child -> contains(child, label) } == true }
            fun focused(label: String) = nodes().any { it.isFocused && contains(it, label) }
            fun await(label: String, condition: () -> Boolean) {
                val until = SystemClock.uptimeMillis() + 8_000
                while (SystemClock.uptimeMillis() < until) { if (condition()) return; Thread.sleep(50) }
                NavigationAuditEvidence.capture("1337x-focus-failure-$tv")
                fail("$label (tv=$tv); nodes=" + nodes().mapNotNull { it.text?.toString() })
            }
            fun row(id: Int) = TorrentSource("", "Public domain film $id", "", null, 1024, 5, "1080p", "1337x",
                detailUrl = "https://1337x.to/torrent/$id/Public-domain-film/")
            val first = row(1)
            val second = row(2)
            try {
                ins.setInTouchMode(false)
                ins.runOnMainSync {
                    val model = TorrentPortalViewModel(ins.targetContext.applicationContext as Application)
                    model.viewModelScope.coroutineContext[Job]?.cancelChildren()
                    store.put("1337x-focus", model)
                    @Suppress("UNCHECKED_CAST")
                    data = model.javaClass.getDeclaredField("mutable").apply { isAccessible = true }.get(model) as MutableStateFlow<TorrentPortalState>
                    data.value = TorrentPortalState(home = false, advancedSearch = true,
                        directSources = TorrentSearchSnapshot(listOf(first, second)), returnFocus = "source:${first.key}")
                    host.setContent {
                        val config = Configuration(LocalConfiguration.current).apply {
                            screenWidthDp = if (tv) 960 else 390
                            screenHeightDp = if (tv) 540 else 800
                            uiMode = if (tv) Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                        }
                        CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(1f)) {
                            MaterialTheme(colorScheme = NikColors) {
                                Box(Modifier.size(config.screenWidthDp.dp, config.screenHeightDp.dp)) {
                                    TorrentPortalScreen(model, "Test", {}, {})
                                }
                            }
                        }
                    }
                }
                await("First unresolved result receives entry focus") { focused(first.title) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches the distinct second unresolved result") { focused(second.title) }
                NavigationAuditEvidence.capture("1337x-second-result-$tv")
                ins.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
                Thread.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 100)
                ins.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
                await("Hold opens options without playing") { nodes().any { it.text?.toString() == "Download for later" } }
                assertNull(data.value.selectedSource)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Closing options returns to the exact source") { focused(second.title) }
                ins.runOnMainSync { data.value = data.value.copy(directSources = TorrentSearchSnapshot(listOf(first, second, row(3)))) }
                ins.waitForIdleSync()
                assertTrue("Appending results retains selected source focus", focused(second.title))
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Appended source remains reachable") { focused(row(3).title) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Up returns to the second source") { focused(second.title) }
                NavigationAuditEvidence.capture("1337x-options-return-$tv")
                assertNull(data.value.error)
            } finally {
                ins.runOnMainSync { store.clear(); host.finish() }
                ins.setInTouchMode(true)
            }
        }
    }
}
