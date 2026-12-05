package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Test

/** Exercises production queues with delayed data; never authenticates or starts a player. */
class ScrollContinuityDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun root(): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        return ins.uiAutomation.rootInActiveWindow
    }
    private fun find(text: String, node: AccessibilityNodeInfo? = root()): AccessibilityNodeInfo? {
        node ?: return null
        if (node.text?.toString() == text || node.contentDescription?.toString() == text) return node
        for (i in 0 until node.childCount) find(text, node.getChild(i))?.let { return it }
        return null
    }
    private fun tile(text: String): AccessibilityNodeInfo? =
        generateSequence(find(text)) { it.parent }.firstOrNull { it.isClickable }
    private fun focused(text: String) = tile(text)?.isFocused == true
    private fun await(message: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < end) { if (test()) return; Thread.sleep(25) }
        NavigationAuditEvidence.capture("scroll-continuity-failure")
        fail(message)
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }

    @Test fun earlyEpisodePrefetchDoesNotMoveSelectionOrRepeatTheRequest() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        fun episode(n: Int) = MediaItem("prefetch-$n", "Prefetch episode $n", null, null,
            seasonNumber = 1, episodeNumber = n)
        for (layout in PlayerQueueLayout.entries) {
            PlayerQueuePreferences.setLayout(ins.targetContext, layout)
            val items = mutableStateOf((20..100).map(::episode))
            val loading = mutableStateOf(false)
            val requests = java.util.concurrent.atomic.AtomicInteger()
            ins.setInTouchMode(false)
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme {
                    PlayerQueueOverlay(items.value, "prefetch-28", CatalogType.SERIES, loadingMore = loading.value,
                        hasMore = loading.value || requests.get() == 0, onLoadMore = {
                            requests.incrementAndGet(); loading.value = true; true
                        }, onDismiss = {}, onSelect = { _, _ -> fail("Preloading must not play media") })
                } } }
                await("Prefetch starts before reaching the first loaded episode in $layout") {
                    focused("Prefetch episode 28") && requests.get() == 1
                }
                key(if (layout == PlayerQueueLayout.LIST) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_LEFT)
                await("The user can keep browsing during prefetch in $layout") { focused("Prefetch episode 27") }
                ins.runOnMainSync { items.value = (1..100).map(::episode); loading.value = false }
                ins.waitForIdleSync()
                await("Automatic arrival retains the user's episode in $layout") { focused("Prefetch episode 27") }
                assertEquals("One loaded batch has only one request", 1, requests.get())
                key(if (layout == PlayerQueueLayout.LIST) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Navigation continues naturally after prefetch in $layout") { focused("Prefetch episode 28") }
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }

    @Test fun manualEpisodePagingKeepsItsFooterFocusedUntilTheNewEpisodeIsReady() = manualEpisodePaging(false)
    @Test fun leavingThePageButtonCancelsItsPendingFocusHandoff() = manualEpisodePaging(true)

    private fun manualEpisodePaging(abandon: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        PlayerQueuePreferences.setLayout(ins.targetContext, PlayerQueueLayout.LIST)
        fun episode(n: Int) = MediaItem("manual-$n", "Manual episode $n", null, null,
            seasonNumber = 1, episodeNumber = n)
        val items = mutableStateOf((20..80).map(::episode))
        val loading = mutableStateOf(false)
        val requests = java.util.concurrent.atomic.AtomicInteger()
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme {
                PlayerQueueOverlay(items.value, "manual-20", CatalogType.SERIES, loadingMore = loading.value,
                    hasMore = true, onLoadMore = {
                        if (requests.incrementAndGet() == 1) false else { loading.value = true; true }
                    }, onDismiss = {}, onSelect = { _, _ -> fail("Paging must not play media") })
            } } }
            await("The first page enters its current episode") { focused("Manual episode 20") && requests.get() == 1 }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("The explicit previous-page action is reachable") { focused("Load previous") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Loading retains the visible footer focus") { focused("Loading previous…") && requests.get() == 2 }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("Repeated OK cannot duplicate an in-flight page request", 2, requests.get())
            if (abandon) {
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("The user can leave the pending page action") { focused("Tiles") }
            }
            ins.runOnMainSync { items.value = (1..80).map(::episode); loading.value = false }
            if (abandon) {
                ins.waitForIdleSync()
                await("Completed data cannot reclaim focus from the user's chosen control") { focused("Tiles") }
                return
            }
            await("Explicit paging hands off directly to the adjacent older episode") { focused("Manual episode 19") }
            NavigationAuditEvidence.capture("manual-player-page-handoff")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Navigation continues from the new episode") { focused("Manual episode 20") }
        } finally { ins.runOnMainSync { host.finish() } }
    }

    private fun swipe(pane: Rect, horizontal: Boolean) {
        val x = pane.exactCenterX(); val y = pane.exactCenterY()
        val distance = if (horizontal) pane.width() * .55f else pane.height() * .55f
        val start = SystemClock.uptimeMillis()
        fun event(action: Int, fraction: Float) {
            val px = if (horizontal) x + distance * (.5f - fraction) else x
            val py = if (horizontal) y else y + distance * (.5f - fraction)
            MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, px, py, 0).also {
                ins.uiAutomation.injectInputEvent(it, true); it.recycle()
            }
        }
        event(MotionEvent.ACTION_DOWN, 0f)
        for (i in 1..12) { Thread.sleep(25); event(MotionEvent.ACTION_MOVE, i / 12f) }
        Thread.sleep(100); event(MotionEvent.ACTION_MOVE, 1f); event(MotionEvent.ACTION_UP, 1f)
        ins.waitForIdleSync()
    }

    @Test fun touchPlayerListsKeepTheirViewportWhenOlderPagesArrive() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        fun episode(n: Int) = MediaItem("touch-$n", "Touch episode $n", null, null,
            seasonNumber = 1, episodeNumber = n)
        for (layout in PlayerQueueLayout.entries) {
            PlayerQueuePreferences.setLayout(ins.targetContext, layout)
            val items = mutableStateOf((20..150).map(::episode))
            ins.setInTouchMode(false)
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            try {
                ins.runOnMainSync { host.setContent { MaterialTheme {
                    PlayerQueueOverlay(items.value, "touch-50", CatalogType.SERIES,
                        onDismiss = { fail("A browsing swipe must not dismiss the queue") },
                        onSelect = { _, _ -> fail("A browsing swipe must not play media") })
                } } }
                await("Touch queue is ready in $layout") { focused("Touch episode 50") }
                val paneNode = generateSequence(tile("Touch episode 50")) { it.parent }.first { it.isScrollable }
                val pane = Rect().also(paneNode::getBoundsInScreen)
                val horizontal = host.resources.configuration.usesPhoneLayout() && layout == PlayerQueueLayout.GRID
                fun visible(): Map<String, Rect> {
                    val result = linkedMapOf<String, Rect>()
                    fun visit(node: AccessibilityNodeInfo?) {
                        node ?: return
                        val text = node.text?.toString().orEmpty()
                        if (text.startsWith("Touch episode ") && node.isVisibleToUser) {
                            val bounds = Rect().also(node::getBoundsInScreen)
                            if (pane.contains(bounds)) result[text] = bounds
                        }
                        for (i in 0 until node.childCount) visit(node.getChild(i))
                    }
                    visit(root()); return result
                }
                val initial = visible().keys.toSet()
                ins.setInTouchMode(true)
                swipe(pane, horizontal)
                await("Touch swipe browses more media in $layout") { visible().keys.toSet() != initial }
                var previous = emptyMap<String, Rect>(); var stable = 0
                await("The touch viewport settles before data arrives") {
                    val current = visible()
                    stable = if (current == previous && current.isNotEmpty()) stable + 1 else 0
                    previous = current
                    stable >= 3
                }
                val anchor = previous.entries.first()
                ins.runOnMainSync { items.value = (1..150).map(::episode) }
                ins.waitForIdleSync()
                await("Data arrival retains the touched viewport in $layout") {
                    // A vertical grid can reflow columns when an older page is prepended.
                    // Its scrolling axis must retain the exact anchored episode position.
                    visible()[anchor.key]?.let { if (horizontal)
                        kotlin.math.abs(it.left - anchor.value.left) <= 2
                    else kotlin.math.abs(it.top - anchor.value.top) <= 2 } == true
                }
                NavigationAuditEvidence.capture("touch-player-paging-$layout")
                val beforeSecondSwipe = visible().keys.toSet()
                swipe(pane, horizontal)
                await("The viewport remains touch-scrollable after paging in $layout") {
                    visible().keys.toSet() != beforeSecondSwipe
                }
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }

    @Test fun playerListAndGridKeepBrowsedEpisodeWhenOlderPagesArrive() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        fun episode(n: Int) = MediaItem("continuity-$n", "Continuity episode $n", null, null,
            seasonNumber = 1, episodeNumber = n)
        for (layout in PlayerQueueLayout.entries) {
            PlayerQueuePreferences.setLayout(ins.targetContext, layout)
            val items = mutableStateOf((20..100).map(::episode))
            ins.setInTouchMode(false)
            val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            try {
                ins.runOnMainSync { host.setContent {
                    val wide = Configuration(LocalConfiguration.current).apply {
                        uiMode = Configuration.UI_MODE_TYPE_TELEVISION
                        screenWidthDp = 960; screenHeightDp = 540
                    }
                    CompositionLocalProvider(LocalConfiguration provides wide) {
                        MaterialTheme { PlayerQueueOverlay(items.value, "continuity-40", CatalogType.SERIES,
                            onDismiss = {}, onSelect = { _, _ -> fail("Scrolling must not play media") }) }
                    }
                } }
                await("Playing episode is initially focused in $layout") { focused("Continuity episode 40") }
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                val selected = if (layout == PlayerQueueLayout.LIST) 41 else 43
                await("D-pad selects the next row in $layout") { focused("Continuity episode $selected") }
                val before = Rect().also(checkNotNull(tile("Continuity episode $selected"))::getBoundsInScreen)
                ins.runOnMainSync { items.value = (1..100).map(::episode) }
                ins.waitForIdleSync()
                await("Older pages retain the actual browsed episode in $layout") { focused("Continuity episode $selected") }
                val after = Rect().also(checkNotNull(tile("Continuity episode $selected"))::getBoundsInScreen)
                assertEquals("Data arrival must preserve the row's viewport in $layout", before.top, after.top)
                NavigationAuditEvidence.capture("player-refresh-continuity-$layout")
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                val next = selected + if (layout == PlayerQueueLayout.LIST) 1 else 3
                await("Navigation continues from the preserved identity in $layout") { focused("Continuity episode $next") }
            } finally { ins.runOnMainSync { host.finish() } }
        }
    }
}
