package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.viewModelScope
import com.nikhil.niktv.data.SeriesDownloadBackend
import com.nikhil.niktv.data.SeriesDownloadJob
import com.nikhil.niktv.data.SeriesDownloadJobs
import com.nikhil.niktv.data.SeriesDownloadState
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.torrent.TorrentDownloadJob
import com.nikhil.niktv.torrent.TorrentPortalScreen
import com.nikhil.niktv.torrent.TorrentPortalState
import com.nikhil.niktv.torrent.TorrentPortalViewModel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import java.util.Collections
import java.io.File
import java.util.UUID

/** Real shared queue controls; local state only, with no worker or provider requests. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SeriesDownloadQueueDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < end) {
            ins.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(40)
        }
        NavigationAuditEvidence.capture("series-download-queue-failure")
        assertTrue(message, condition())
    }
    private fun action(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            node ?: return null
            if (node.text?.toString() == label) return node
            repeat(node.childCount) { find(node.getChild(it))?.let { return it } }
            return null
        }
        var node = find(ins.uiAutomation.rootInActiveWindow)
        while (node != null && !node.isClickable && node.parent != null) node = node.parent
        return node
    }
    private fun key(code: Int) = ins.sendKeyDownUpSync(code)
    private fun focused(label: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun matches(node: AccessibilityNodeInfo?): Boolean = node != null && (
            node.text?.toString() == label || node.contentDescription?.toString() == label ||
                (0 until node.childCount).any { matches(node.getChild(it)) })
        return matches(ins.uiAutomation.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT))
    }

    @Test fun torrentDownloadsOpensTheSharedQueueAndReturnsToItsTrigger() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val owner = UserScope("torrent-queue-navigation", UUID.randomUUID().toString())
        val job = SeriesDownloadJob(UUID.randomUUID().toString(), owner, SeriesDownloadBackend.TORRENT, "torrents",
            "Queue before the first file", MediaItem("fixture", "Queue before the first file", null, null),
            state = SeriesDownloadState.PAUSED)
        SeriesDownloadJobs.store(context).put(job)
        try {
            for (wide in listOf(false, true)) {
                ins.setInTouchMode(false)
                val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
                val host = ins.startActivitySync(Intent(context, type)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
                lateinit var portal: MutableStateFlow<TorrentPortalState>
                try {
                    ins.runOnMainSync {
                        val model = TorrentPortalViewModel(host.application) { _, _, _, _ -> error("No catalogue requests") }
                        model.viewModelScope.coroutineContext.cancelChildren()
                        host.viewModelStore.put("fixture-torrent-downloads", model)
                        @Suppress("UNCHECKED_CAST")
                        val fixture = model.javaClass.getDeclaredField("mutable").apply { isAccessible = true }
                            .get(model) as MutableStateFlow<TorrentPortalState>
                        portal = fixture
                        fixture.value = TorrentPortalState(home = false, downloadsOpen = true, returnFocus = "downloads-back")
                        host.setContent { MaterialTheme(colorScheme = NikColors) {
                            CompositionLocalProvider(LocalViewingOwner provides owner) {
                                TorrentPortalScreen(model, "Fixture", {}, { fail("Back must stay inside Torrent downloads") },
                                    offlineDownloads = { close ->
                                        OfflineDownloadsScreen(NikTvState(restoring = false), {}, {}, {}, close)
                                    })
                            }
                        } }
                    }
                    await("Torrent downloads exposes Manage queue with zero files and focuses Back") {
                        action("Manage queue") != null && focused("Back")
                    }
                    val bounds = Rect().also { requireNotNull(action("Manage queue")).getBoundsInScreen(it) }
                    val maxHeight = 52 * host.resources.displayMetrics.density
                    assertTrue("Queue button must leave room for downloads: $bounds", bounds.height() in 1..maxHeight.toInt())
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("Right from the Torrent downloads Back button reaches the queue") { action("Manage queue")?.isFocused == true }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("The shared queue exposes the persisted series controls") { action("Resume")?.isFocused == true && action("Cancel") != null }
                    NavigationAuditEvidence.capture("torrent-downloads-shared-queue-$wide")
                    ins.runOnMainSync {
                        val file = TorrentDownloadJob(UUID.randomUUID().toString(), "fixture-file", "Generic file fixture",
                            "", 0, "fixture.txt", 10, owner, state = "paused", genericFile = true)
                        portal.value = portal.value.copy(fileDownloads = listOf(file))
                    }
                    key(KeyEvent.KEYCODE_BACK)
                    await("Back restores focus to Manage queue") { action("Manage queue")?.isFocused == true }
                    await("The generic file row is visible under the restored header") { action("Generic file fixture") != null }
                    NavigationAuditEvidence.capture("torrent-downloads-return-from-queue-$wide")
                } finally { ins.runOnMainSync { host.finish() } }
            }
        } finally {
            SeriesDownloadJobs.store(context).remove(job.id, owner)
            ins.setInTouchMode(true)
        }
    }

    @Test fun persistedSeriesQueueIsReachableBeforeTheFirstEpisodeDownloads() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val owner = UserScope("series-queue-fixture", UUID.randomUUID().toString())
        val id = UUID.randomUUID().toString()
        val job = SeriesDownloadJob(id, owner, SeriesDownloadBackend.IPTV, "local-fixture",
            "Queued series without downloaded files", MediaItem("series-fixture", "Queued series without downloaded files", null, null),
            state = SeriesDownloadState.PAUSED)
        SeriesDownloadJobs.store(context).put(job)
        try {
            for (wide in listOf(false, true)) {
                ins.setInTouchMode(false)
                val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
                val host = ins.startActivitySync(Intent(context, type)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
                try {
                    ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                        CompositionLocalProvider(LocalViewingOwner provides owner) {
                            OfflineDownloadsScreen(NikTvState(restoring = false),
                                play = { fail("Rendering a queued series must not play media") },
                                playRecording = { fail("Rendering must not play recordings") },
                                remove = { fail("Rendering must not delete files") }, close = {})
                        }
                    } } }
                    await("Offline downloads exposes the persisted queue without a media entry") {
                        action("Resume") != null && action("Cancel") != null
                    }
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Queue-only library entry focuses Resume") { action("Resume")?.isFocused == true }
                    NavigationAuditEvidence.capture("offline-series-queue-only-$wide")
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("The actual Offline screen exposes Cancel on Right") { action("Cancel")?.isFocused == true }
                    key(KeyEvent.KEYCODE_DPAD_LEFT)
                    await("The actual Offline screen returns to Resume on Left") { action("Resume")?.isFocused == true }
                    // A persisted update simulates cancellation without invoking
                    // WorkManager or any transfer; the live UI observes it.
                    SeriesDownloadJobs.store(context).put(job.copy(state = SeriesDownloadState.CANCELLED))
                    await("Cancelled queues expose retained-file details") { action("Details") != null }
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                    await("Right reaches retained-file Details") { action("Details")?.isFocused == true }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Details uses Close as its safe initial action") { focused("Close") }
                    key(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Delete series downloads is reachable from Close") { action("Delete series downloads")?.isFocused == true }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Destructive confirmation defaults to keeping files") { action("Keep files")?.isFocused == true }
                    SystemClock.sleep(300)
                    NavigationAuditEvidence.capture("offline-series-delete-confirmation-$wide")
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Keeping files returns to the retained queue") { action("Resume") != null && action("Details") != null }
                    assertEquals(SeriesDownloadState.CANCELLED, SeriesDownloadJobs.store(context).get(id)?.state)
                    SeriesDownloadJobs.store(context).put(job)
                } finally { ins.runOnMainSync { host.finish() } }
            }
        } finally {
            // Only these exact, isolated fixture snapshots are owned by this test.
            File(context.filesDir, "series_download_jobs/$id.json").delete()
            File(context.filesDir, "series_download_jobs/$id.json.bak").delete()
            ins.setInTouchMode(true)
        }
    }

    @Test fun queueControlsPreserveFocusAcrossPauseResumeAndCancel() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        for (wide in listOf(false, true)) {
            val type = if (wide) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
            val host = ins.startActivitySync(Intent(ins.targetContext, type)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
            val entry = FocusRequester()
            val focusEvents = Collections.synchronizedList(mutableListOf<Boolean>())
            try {
                ins.setInTouchMode(false)
                ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var paused by remember { mutableStateOf(false) }
                    var cancelled by remember { mutableStateOf(false) }
                    LazyColumn(Modifier.fillMaxSize().background(NikDesign.settingsBackground)
                        .safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item("series") {
                            SeriesDownloadQueueCard(SeriesDownloadCardState(
                                "A series with a longer title that must wrap without cropping", "IPTV",
                                if (cancelled) "Cancelled · Downloaded episodes kept" else if (paused) "Paused" else "Downloading",
                                "3 / 24 episodes", 14f, if (paused || cancelled) "Resume" else "Pause", !cancelled),
                                primary = { if (cancelled) { cancelled = false; paused = false } else paused = !paused },
                                cancel = { cancelled = true }, details = {}, initialFocus = entry,
                                primaryModifier = Modifier.onFocusChanged { focusEvents.add(it.isFocused) })
                        }
                    }
                } } }
                await("Queue and controls are mounted") { action("Pause") != null && action("Cancel") != null && host.hasWindowFocus() }
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                ins.runOnMainSync { entry.requestFocus() }
                await("Queue entry focuses Pause") { action("Pause")?.isFocused == true }
                val before = Rect().also { action("Pause")!!.getBoundsInScreen(it) }
                val cancel = Rect().also { action("Cancel")!!.getBoundsInScreen(it) }
                // Equal weights split odd physical-pixel widths with one pixel
                // of rounding; the visible buttons still retain fixed bounds.
                assertTrue("Queue actions divide the available width evenly",
                    kotlin.math.abs(before.width() - cancel.width()) <= 1)
                assertEquals("Queue actions are aligned", before.top, cancel.top)
                assertEquals("Queue actions have equal heights", before.height(), cancel.height())
                focusEvents.clear()
                NavigationAuditEvidence.capture("series-queue-running-$wide")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Pause immediately becomes Resume on the same focused control") { action("Resume")?.isFocused == true }
                assertEquals("Status changes retain control bounds", before, Rect().also { action("Resume")!!.getBoundsInScreen(it) })
                assertFalse("Pausing never drops the mounted target's focus", focusEvents.contains(false))
                NavigationAuditEvidence.capture("series-queue-paused-$wide")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Resume immediately becomes Pause on the same focused control") { action("Pause")?.isFocused == true }
                assertFalse("Resuming never drops focus", focusEvents.contains(false))
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Right reaches Cancel directly") { action("Cancel")?.isFocused == true }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Cancellation retains the surviving secondary control") { action("Details")?.isFocused == true }
                key(KeyEvent.KEYCODE_DPAD_LEFT)
                await("Left returns directly to Resume") { action("Resume")?.isFocused == true }
                NavigationAuditEvidence.capture("series-queue-cancelled-$wide")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Cancelled queue can resume without replacing its controls") { action("Pause")?.isFocused == true }
            } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
        }
    }
}
