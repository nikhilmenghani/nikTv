package com.nikhil.niktv.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Real player choice surfaces in a fullscreen dock; local data, no provider traffic. */
class PlayerSheetLayoutDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun button(label: String): AccessibilityNodeInfo? {
        var n = node(label)
        while (n != null && !n.isClickable) n = n.parent
        return n
    }
    private fun bounds(label: String) = Rect().also { requireNotNull(button(label)).getBoundsInScreen(it) }
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (!condition() && SystemClock.uptimeMillis() < end) Thread.sleep(40)
        if (!condition()) {
            NavigationAuditEvidence.capture("player-sheet-failure")
            ins.sendStatus(2, android.os.Bundle().apply { putString("stream", "\n$message; actual focus=${actualFocus()} editorPresent=${node("Find a category or collection") != null}\n") })
        }
        assertTrue(message, condition())
    }
    private fun actualFocus(): List<String> {
        val result = mutableListOf<String>()
        ins.runOnMainSync {
            fun visit(view: View) {
                if (view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).forEach { node ->
                    if (node.config.getOrNull(SemanticsProperties.Focused) == true)
                        result += node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                }
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
        }
        return result
    }
    private fun assertSeparateButtons(option: String) {
        val buttons = mutableListOf<Pair<String, Rect>>()
        fun walk(n: AccessibilityNodeInfo?): Boolean {
            n ?: return false
            var childAction = false
            for (index in 0 until n.childCount) if (walk(n.getChild(index))) childAction = true
            val actionable = n.isClickable && n.isVisibleToUser && n.contentDescription?.toString() != "Close sheet"
            if (actionable && !childAction) {
                val box = Rect().also(n::getBoundsInScreen)
                // Accessibility exposes full rows even when a lazy viewport clips
                // their final pixels. Compare actual visible/hittable portions.
                var parent = n.parent
                while (parent != null) {
                    if (parent.isScrollable) {
                        val clip = Rect().also(parent::getBoundsInScreen)
                        if (!box.intersect(clip)) box.setEmpty()
                    }
                    parent = parent.parent
                }
                if (!box.isEmpty) buttons += (n.contentDescription?.toString() ?: n.text?.toString().orEmpty()) to box
            }
            return actionable || childAction
        }
        walk(ins.uiAutomation.rootInActiveWindow)
        val distinct = buttons.distinctBy { it.second }
        distinct.forEachIndexed { index, first -> distinct.drop(index + 1).forEach { second ->
            assertFalse("$option overlapping targets: $first / $second", Rect.intersects(first.second, second.second))
        } }
    }

    @Test fun playerChoicesDoNotMoveTheFullscreenDock() = exercise(false)
    @Test fun shortLandscapeChoicesKeepButtonsSeparateAndActionsReachable() = exercise(true)

    @Test fun categorySearchBackReturnsDirectlyToSearch() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as LandscapeSearchFixtureHostActivity
        try {
            ins.runOnMainSync {
                host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var query by remember { mutableStateOf("") }
                    com.nikhil.niktv.discovery.components.CategoryBrowseControls(CategoryBrowseMode.PROVIDER, query,
                        {}, { query = it }, {}, organized = false, arrange = {})
                } }
            }
            await("Search control attached") { button("Find a category") != null }
            checkNotNull(button("Find a category")).performAction(AccessibilityNodeInfo.ACTION_CLICK)
            await("Category editor is attached") { node("Find a category or collection") != null }
            await("IME window is ready before Back") {
                androidx.core.view.ViewCompat.getRootWindowInsets(host.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true ||
                    ins.uiAutomation.rootInActiveWindow?.packageName?.toString()?.let { it != ins.targetContext.packageName } == true
            }
            val reorderFocus = java.util.concurrent.atomic.AtomicBoolean(false)
            ins.uiAutomation.setOnAccessibilityEventListener { event ->
                if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED &&
                    (event.source?.contentDescription?.toString() == "Arrange categories" ||
                        event.text.any { it?.toString() == "Arrange categories" })) reorderFocus.set(true)
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back closes editor and retains Search") {
                node("Find a category or collection") == null && actualFocus().contains("Find a category")
            }
            ins.uiAutomation.setOnAccessibilityEventListener(null)
            assertFalse("Reorder must never receive intermediate focus", reorderFocus.get())
            assertFalse("Reorder must not own focus", actualFocus().contains("Arrange categories"))
            NavigationAuditEvidence.capture("category-search-back-origin")
        } finally { ins.uiAutomation.setOnAccessibilityEventListener(null); ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }

    private fun exercise(short: Boolean) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val dock = CopyOnWriteArrayList<Rect>()
        val failures = mutableListOf<String>()
        var choose: ((String?) -> Unit)? = null
        val labels = linkedMapOf("resize" to "Video resize", "picture" to "Picture mode", "engine" to "Choose player",
            "sports-picture" to "Picture mode", "picture-editor" to "Picture mode · Movie", "quality" to "Source and quality",
            "speed" to "Playback speed \u00b7 1\u00d7", "decoder" to "Video decoder", "audio" to "Audio language",
            "subtitles" to "Subtitles", "gestures" to "Gestures", "info" to "Playback information",
            "intro" to "Intro timing", "programme" to "Programme information is unavailable.", "guide" to "Programme guide")
        try {
            ins.runOnMainSync {
                if (short) host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                host.enableEdgeToEdge()
                WindowCompat.getInsetsController(host.window, host.window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
                host.setContent { MaterialTheme(colorScheme = NikColors) {
                    var option by remember { mutableStateOf<String?>(null) }
                    choose = { option = it }
                    val origin = remember { FocusRequester() }
                    val close = { origin.requestFocus(); option = null }
                    val profiles = remember { VideoAppearancePreferences.profiles(ins.targetContext) }
                    val scope = rememberCoroutineScope()
                    val intro = remember { IntroSkipSettings(IntroTarget("fixture", "season", "This episode", "Season 1"),
                        IntroTimingStore { ins.targetContext.getSharedPreferences("sheet-fixture", 0) }, scope) }
                    Box(Modifier.fillMaxSize()) {
                        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(12.dp),
                            horizontalArrangement = Arrangement.End) {
                            NikTvSecondaryActionButton({}, Modifier.focusRequester(origin).onGloballyPositioned {
                                val at = it.localToWindow(androidx.compose.ui.geometry.Offset.Zero)
                                dock.add(Rect(at.x.toInt(), at.y.toInt(), at.x.toInt() + it.size.width, at.y.toInt() + it.size.height))
                            }) { Text("Dock anchor") }
                        }
                        when (option) {
                            "resize" -> VideoResizeQuickOverlay(VideoResizeMode.FIT, {}, {}, close)
                            "picture" -> PictureModeQuickOverlay(profiles, profiles.first(), false, {}, {}, {}, close)
                            "sports-picture" -> com.nikhil.niktv.sports.player.PictureModeQuickOverlay(profiles, profiles.first(), false, {}, {}, {}, close)
                            "picture-editor" -> PlayerPictureModeEditor(profiles, profiles.first { it.name == "Movie" }.id, close, {}, {})
                            "quality" -> PortalQualityDialog(PortalQualityPickerState(PlayingMedia(
                                MediaItem("fixture", "Local movie", null, null), "file:///local.mp4", CatalogType.MOVIES,
                                portalQuality = PortalPlaybackResolution("file:///local.mp4", listOf(
                                    PortalPlaybackVariant("1080", "1080p", 1080, "en", ""),
                                    PortalPlaybackVariant("720", "720p", 720, "en", "")), "1080")), 0L), close, {})
                            "engine" -> PlayerEngineQuickOverlay(PlaybackEngine.MEDIA3, {}, close)
                            "speed" -> PlaybackSpeedOverlay(1f, {}, close)
                            "decoder" -> VideoDecoderQuickOverlay(VideoDecoderMode.AUTO, null, {}, close)
                            "audio" -> PlayerAudioTrackDialog((1..18).map { PlayerAudioTrackOption("$it", "Audio track $it", it == 12) }, {}, close)
                            "subtitles" -> SubtitleSelectionDialog((1..18).map { SubtitleTrackOption("$it", "Subtitle track $it", it == 12) }, 0, {}, {}, close)
                            "gestures" -> PlayerGestureControlsDialog(UserScope("sheet-fixture", "viewer"), close)
                            "info" -> PlayerMoreOptionsDialog((1..30).map { "Stream detail $it" }, close)
                            "intro" -> IntroTimingDialog(intro, 120000, { 10000 }, close)
                            "programme" -> PlayerLiveScheduleSummary(MediaItem("live", "Local channel", null, null), short, {}, close)
                            "guide" -> PlayerLiveScheduleOverlay(MediaItem("live", "Local channel", null, null), close)
                        }
                    }
                } }
            }
            await("Fullscreen dock attached") { dock.isNotEmpty() }
            Thread.sleep(400)
            val anchor = dock.last()
            for ((option, label) in labels) {
                dock.clear()
                ins.runOnMainSync { choose!!(option) }
                await("$option sheet opens") { node(label) != null }
                Thread.sleep(400)
                NavigationAuditEvidence.capture("player-sheet-${if (short) "short" else "wide"}-$option")
                if (dock.any { it != anchor }) failures += "$option moved dock: $anchor -> ${dock.distinct()}"
                if (option == "resize") {
                    val fit = bounds("Fit"); val fill = bounds("Fill")
                    if (Rect.intersects(fit, fill)) failures += "Resize choices overlap: $fit / $fill"
                }
                if (option == "picture-editor") {
                    var save = button("Save changes")
                    checkNotNull(save).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                    await("Editor Save is visible") { button("Save changes")?.isVisibleToUser == true }
                    Thread.sleep(250)
                    val cancel = bounds("Cancel"); val saveBounds = bounds("Save changes")
                    assertFalse("Picture editor actions must not overlap", Rect.intersects(cancel, saveBounds))
                    assertTrue("Save must be fully inside the viewport", saveBounds.left >= 0 && saveBounds.right <= ins.targetContext.resources.displayMetrics.widthPixels)
                    val header = Rect().also { checkNotNull(node(label)).getBoundsInScreen(it) }
                    // Reach the last slider through the real focus graph; its
                    // offscreen text isn't exported to accessibility yet.
                    repeat(5) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN); ins.waitForIdleSync() }
                    await("Last editor control is visible above the fixed actions") {
                        val at = Rect().also { node("Dimming")?.getBoundsInScreen(it) }
                        !at.isEmpty && at.bottom <= bounds("Cancel").top && at.top >= header.bottom
                    }
                    assertEquals("Scrolling cannot shift editor actions", cancel, bounds("Cancel"))
                    NavigationAuditEvidence.capture("player-editor-${if (short) "landscape" else "portrait"}-actions")
                }
                assertSeparateButtons(option)
                // Exercise actual remote movement and Back through the focused sheet.
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("$option closes without a second Back") { node(label) == null }
                await("Origin returns") { button("Dock anchor")?.isFocused == true }
                if (dock.any { it != anchor }) failures += "$option close moved dock"
            }
            assertTrue(failures.joinToString("\n"), failures.isEmpty())
        } finally { ins.runOnMainSync { host.finish() } }
    }
}
