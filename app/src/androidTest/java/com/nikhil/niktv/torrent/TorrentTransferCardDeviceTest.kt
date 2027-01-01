package com.nikhil.niktv.torrent

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TorrentTransferCardDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()

    private fun findNode(label: String): AccessibilityNodeInfo? {
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            node ?: return null
            if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        return visit(ins.uiAutomation.rootInActiveWindow)
    }

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        repeat(100) {
            findNode(label)?.let { return it }
            SystemClock.sleep(75)
        }
        error("Missing $label")
    }

    @Test fun easyPhoneMyListKeepsNavigationWithoutBackAndSearch() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val config = context.resources.configuration
        org.junit.Assume.assumeTrue(config.smallestScreenWidthDp < 600 && !context.isTvLikeDevice(config))
        for (landscape in listOf(false, true)) {
            val activity = if (landscape) LandscapeSearchFixtureHostActivity::class.java else PlaybackFixtureHostActivity::class.java
            val host = ins.startActivitySync(Intent(context, activity)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as androidx.activity.ComponentActivity
            val store = ViewModelStore()
            try {
                ins.setInTouchMode(false)
                lateinit var state: MutableStateFlow<TorrentPortalState>
                ins.runOnMainSync {
                    val model = TorrentPortalViewModel(host.application) { _, _, _, _ -> error("Offline fixture") }
                    store.put("saved", model)
                    model.viewModelScope.coroutineContext.cancelChildren()
                    @Suppress("UNCHECKED_CAST")
                    state = model.javaClass.getDeclaredField("mutable").apply { isAccessible = true }
                        .get(model) as MutableStateFlow<TorrentPortalState>
                    state.value = TorrentPortalState(library = TorrentLibraryState(saved = listOf(
                        TorrentLibraryEntry("saved", 42, "Saved movie"))))
                    model.openLibraryPage(TorrentLibraryPage.MY_LIST, "my-list-tab")
                    host.setContent {
                        MaterialTheme(colorScheme = NikColors) {
                            CompositionLocalProvider(LocalViewerLayout provides ViewerLayout.EASY) {
                                Surface { TorrentPortalScreen(model, "N", {}, {}) }
                            }
                        }
                    }
                }
                awaitNode("Saved movie")
                ins.uiAutomation.waitForIdle(200, 3000)
                assertEquals(landscape, host.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                assertNull(findNode("Back"))
                assertNull(findNode("Search"))
                NavigationAuditEvidence.capture("easy-torrent-list-$landscape")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                awaitNode("Search")
                assertNull(state.value.libraryPage)
            } finally {
                ins.runOnMainSync { store.clear(); host.finish() }
                ins.waitForIdleSync()
            }
        }
    }

    @Test fun longReleaseAndPeerCountsStayOutsideActions() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val owner = UserScope("fixture-offline", "transfer-layout")
        val fileName = "Example.Movie.2026.V2.1080p.NEW.SOURCE.HDTS.CLEAN.English.Mic.Audio.x264.CHS.mkv"
        val secondName = "Example.Movie.2026.1080p.HDTC.Hindi.mkv"
        val files = listOf(fileName, secondName, "Example Movie (2026) 720p HDCAM - x264.mkv")
        val downloads = runBlocking {
            files.mapIndexed { index, name ->
                TorrentOfflineLibrary.register(context, owner, OfflineDownloadHandle(TorrentOfflineDownloads.PREFIX + java.util.UUID.randomUUID()),
                    DiscoveryCard(99001, false, "Example Movie",
                        poster = "android.resource://${context.packageName}/${com.nikhil.niktv.R.drawable.niktv_logo_foreground}"),
                    null, TorrentVideoFile(0, name, 4500000000L), null, torrentVariant = "fixture-$index")
            }
        }
        val info = OfflineDownloadInfo(OfflineDownloadStatus.DOWNLOADING, 45f, 2025000000, 4500000000L, 15, 4, 562176)
        val rows = TorrentPortalState(downloadsOpen = true, downloads = downloads, downloadInfo = mapOf(
            downloads[0].key to info,
            downloads[1].key to OfflineDownloadInfo(OfflineDownloadStatus.COMPLETE, 100f, 1900000000, 1900000000),
            downloads[2].key to OfflineDownloadInfo(OfflineDownloadStatus.COMPLETE, 100f, 1500000000, 1500000000)))
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackFixtureHostActivity
        val store = ViewModelStore()
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync {
                val model = TorrentPortalViewModel(host.application) { _, _, _, _ -> error("Offline fixture") }
                store.put("downloads", model)
                model.viewModelScope.coroutineContext.cancelChildren()
                model.javaClass.getDeclaredField("owner").apply { isAccessible = true }.set(model, owner)
                @Suppress("UNCHECKED_CAST")
                val state = model.javaClass.getDeclaredField("mutable").apply { isAccessible = true }
                    .get(model) as MutableStateFlow<TorrentPortalState>
                state.value = rows.copy(downloadsOpen = false)
                model.openDownloads()
                host.setContent {
                    MaterialTheme(colorScheme = NikColors) {
                        CompositionLocalProvider(LocalViewingOwner provides owner, LocalRedownloadOffline provides {}) {
                            Surface {
                                TorrentPortalScreen(model, "N", {}, {}, offlineDownloads = {})
                            }
                        }
                    }
                }
            }
            fun bounds(label: String) = Rect().also { awaitNode(label).getBoundsInScreen(it) }
            val tabs = listOf("All 3", "Active 1", "Paused 0", "Ready 2").map(::bounds)
            assertTrue(tabs.zipWithNext().all { (a, b) -> a.right <= b.left && a.top == b.top && a.bottom == b.bottom })
            fun focusable(label: String): AccessibilityNodeInfo {
                var button = awaitNode(label)
                while (!button.isFocusable) button = requireNotNull(button.parent)
                return button
            }
            fun select(label: String) {
                val button = focusable(label)
                if (!button.isFocused) assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                SystemClock.sleep(350)
            }
            awaitNode("1080p")
            awaitNode("HDTS · English")
            awaitNode("45%")
            ins.waitForIdleSync()
            SystemClock.sleep(500)
            NavigationAuditEvidence.capture("compact-downloads")
            select("Download options")
            val name = bounds(fileName)
            val peers = bounds("15 seeders · 4 leechers")
            assertTrue(peers.bottom <= name.top)
            assertTrue(name.bottom <= bounds("Redownload").top)
            assertTrue(peers.bottom <= bounds("Delete download").top)
            ins.waitForIdleSync()
            NavigationAuditEvidence.capture("compact-options")
            fun storedIds() = runBlocking { ProfileStore(context).scoped(owner).offlineDownloads.first().map { it.requestId }.toSet() }
            val originalIds = downloads.map { it.requestId }.toSet()
            fun checkConfirmation(file: String) {
                select("Delete download")
                awaitNode("Delete download?")
                awaitNode("Delete “Example Movie” from this device?")
                awaitNode(file)
                assertTrue("Cancel should receive initial focus", focusable("Cancel").isFocused)
                val cancel = Rect().also { focusable("Cancel").getBoundsInScreen(it) }
                val delete = Rect().also { focusable("Delete").getBoundsInScreen(it) }
                NavigationAuditEvidence.capture(if (file == fileName) "delete-download-long" else "delete-download-cancel")
                assertEquals(cancel.top, delete.top)
                assertEquals(cancel.bottom, delete.bottom)
                assertEquals(cancel.width().toDouble(), delete.width().toDouble(), 1.0)
                assertEquals(originalIds, storedIds())
            }
            checkConfirmation(fileName)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            awaitNode("All 3")
            SystemClock.sleep(350)
            assertTrue(focusable("Download options").isFocused)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            SystemClock.sleep(250)
            assertTrue(focusable("Pause").isFocused)
            select("Ready 2")
            awaitNode("HDTC · Hindi")
            awaitNode("Play")
            select("Download options")
            awaitNode(secondName)
            awaitNode("Share")
            checkConfirmation(secondName)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitNode("Play")
            assertEquals(originalIds, storedIds())
            select("Download options")
            checkConfirmation(secondName)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            SystemClock.sleep(250)
            assertTrue(focusable("Delete").isFocused)
            NavigationAuditEvidence.capture("delete-download-confirm")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitNode("Play")
            val expected = originalIds - downloads[1].requestId
            runBlocking {
                kotlinx.coroutines.withTimeout(5_000) {
                    ProfileStore(context).scoped(owner).offlineDownloads.first { rows ->
                        rows.map { it.requestId }.toSet() == expected
                    }
                }
            }
        } finally {
            ins.runOnMainSync { store.clear(); host.finish() }
            runBlocking { ProfileStore(context).removeOfflineDownloads(downloads, owner) }
        }
    }
}
