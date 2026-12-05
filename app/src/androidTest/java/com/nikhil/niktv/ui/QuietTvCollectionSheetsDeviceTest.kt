package com.nikhil.niktv.ui

import android.app.Application
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.focus.focusProperties
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.TrendingMovie
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.discovery.components.ModernTmdbCollection
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.TorrentHomeCollection
import com.nikhil.niktv.torrent.TorrentPortalScreen
import com.nikhil.niktv.torrent.TorrentPortalViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Fire OS components on a private display, never an Activity or physical input.
 * This checks local Compose navigation/layout, not HDMI presentation/IME latency. */
class QuietTvCollectionSheetsDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private var baselinePhysicalViews: Set<View> = emptySet()
    private val keyboardMode = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
    }
    private fun roots(view: View): List<ViewRootForTest> = buildList {
        if (view is ViewRootForTest) add(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) addAll(roots(view.getChildAt(i)))
    }
    private fun ownLabels(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun labels(node: SemanticsNode): List<String> = buildList {
        addAll(node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
        addAll(node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
        node.children.forEach { addAll(labels(it)) }
    }.distinct()
    private fun views(f: DiscoveryQuietPerformanceTest.QuietDisplay): List<View> {
        val views = WindowInspector.getGlobalWindowViews()
        // No test-created window may escape onto the physical display.
        check(views.none { it.isAttachedToWindow && it.display?.displayId == 0 && it !in baselinePhysicalViews }) {
            "Quiet fixture created a default-display window"
        }
        return views.filter { it.isAttachedToWindow && it.display?.displayId == f.displayId }
    }
    private fun activeNodes(f: DiscoveryQuietPerformanceTest.QuietDisplay): List<SemanticsNode> =
        views(f).lastOrNull { view ->
            // Passive TV hover hints create their own nonfocusable Popup root.
            // They must not replace the semantic input owner. The intentionally
            // nonfocusable Presentation itself still owns local Compose focus.
            view === f.host!!.fixtureWindow.decorView ||
                ((view.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0) and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0
        }?.let { view -> roots(view).flatMap {
            it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
        } }.orEmpty()
    private fun node(f: DiscoveryQuietPerformanceTest.QuietDisplay, label: String): SemanticsNode? {
        var result: SemanticsNode? = null
        ins.runOnMainSync { result = activeNodes(f).firstOrNull { label in ownLabels(it) } }
        return result
    }
    private fun focused(f: DiscoveryQuietPerformanceTest.QuietDisplay): SemanticsNode? {
        var result: SemanticsNode? = null
        ins.runOnMainSync { result = activeNodes(f).firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true } }
        return result
    }
    private fun focused(f: DiscoveryQuietPerformanceTest.QuietDisplay, label: String) =
        focused(f)?.let { label in labels(it) } == true
    private fun await(f: DiscoveryQuietPerformanceTest.QuietDisplay, message: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) {
            f.assertStillAsleep()
            if (check()) return
            Thread.sleep(30)
        }
        f.capturePreview("quiet-recent-failure.png")
        fail("$message; focus=${focused(f)?.let(::labels)}")
    }
    private fun diagnostic(message: String) {
        ins.sendStatus(2, android.os.Bundle().apply { putString("stream", "\n$message\n") })
    }
    private fun focus(f: DiscoveryQuietPerformanceTest.QuietDisplay, label: String, trace: String? = null) {
        await(f, "Focus target $label") { node(f, label) != null }
        var immediate = ""
        ins.runOnMainSync {
            val target = activeNodes(f).firstOrNull { label in ownLabels(it) && it.config.getOrNull(SemanticsActions.RequestFocus) != null }
            val before = activeNodes(f).firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let(::labels)
            val accepted = target?.config?.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() == true
            val after = activeNodes(f).firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let(::labels)
            immediate = "target=${target?.id}/${target?.boundsInRoot} before=$before accepted=$accepted after=$after"
            assertTrue("$label accepts local focus", accepted)
        }
        if (trace != null) {
            diagnostic("QUIET_FOCUS $trace $immediate")
            val frames = CopyOnWriteArrayList<List<String>?>()
            val complete = CountDownLatch(1)
            val observer = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    frames += activeNodes(f).firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let(::labels)
                    if (frames.size < 12) Choreographer.getInstance().postFrameCallback(this)
                    else complete.countDown()
                }
            }
            ins.runOnMainSync { Choreographer.getInstance().postFrameCallback(observer) }
            val observed = complete.await(3, TimeUnit.SECONDS)
            if (!observed) ins.runOnMainSync { Choreographer.getInstance().removeFrameCallback(observer) }
            diagnostic("QUIET_FOCUS_FRAMES $trace ${frames.toList()}")
            assertTrue("$trace private frame clock remains active", observed)
            if (frames.any { it?.contains(label) != true }) f.capturePreview("quiet-initial-toolbar-focus-failure.png")
            assertTrue("$trace never visibly transfers focus to another control: $frames", frames.all { it?.contains(label) == true })
        }
        await(f, "$label focused") { focused(f, label) }
    }
    private fun awaitSettledFocus(f: DiscoveryQuietPerformanceTest.QuietDisplay, label: String) {
        val complete = CountDownLatch(1)
        var previous: Pair<List<String>, androidx.compose.ui.geometry.Rect>? = null
        var stableFrames = 0
        val until = SystemClock.uptimeMillis() + 5000
        val observer = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val node = activeNodes(f).firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
                val current = node?.let { labels(it) to it.boundsInRoot }
                stableFrames = if (current != null && current == previous) stableFrames + 1 else 0
                previous = current
                if (stableFrames >= 12 || SystemClock.uptimeMillis() >= until) complete.countDown()
                else Choreographer.getInstance().postFrameCallback(this)
            }
        }
        ins.runOnMainSync { Choreographer.getInstance().postFrameCallback(observer) }
        val observed = complete.await(6, TimeUnit.SECONDS)
        if (!observed) ins.runOnMainSync { Choreographer.getInstance().removeFrameCallback(observer) }
        f.assertStillAsleep()
        diagnostic("QUIET_SETTLED $label frames=$stableFrames focus=$previous")
        assertTrue("$label user-directed smooth move settles before measuring append", observed && stableFrames >= 12)
    }
    private fun silence(view: View) {
        view.isSoundEffectsEnabled = false
        view.isHapticFeedbackEnabled = false
        if (view is ViewGroup) for (i in 0 until view.childCount) silence(view.getChildAt(i))
    }
    private fun dialogWindow(view: View): Window? {
        if (view is DialogWindowProvider) return view.window
        if (view is ViewGroup) for (i in 0 until view.childCount) dialogWindow(view.getChildAt(i))?.let { return it }
        return null
    }
    private fun key(f: DiscoveryQuietPerformanceTest.QuietDisplay, code: Int) {
        f.assertStillAsleep()
        ins.runOnMainSync {
            val view = checkNotNull(views(f).lastOrNull())
            silence(view)
            val now = SystemClock.uptimeMillis()
            for ((action, at) in listOf(KeyEvent.ACTION_DOWN to now, KeyEvent.ACTION_UP to now + 1)) {
                val event = KeyEvent(now, at, action, code, 0, 0, -1, 0, 0, InputDevice.SOURCE_DPAD)
                if (code == KeyEvent.KEYCODE_BACK) {
                    // The headless Presentation implements a Compose Back owner,
                    // but is not an Activity/ComponentDialog; route that owner
                    // locally rather than injecting a system/HDMI key.
                    if (action == KeyEvent.ACTION_UP) f.host!!.onBackPressedDispatcher.onBackPressed()
                } else roots(view).lastOrNull()?.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(event))
            }
        }
        f.assertStillAsleep()
    }
    private fun activate(f: DiscoveryQuietPerformanceTest.QuietDisplay, label: String) {
        focus(f, label); key(f, KeyEvent.KEYCODE_DPAD_CENTER)
    }
    private fun bounds(f: DiscoveryQuietPerformanceTest.QuietDisplay, label: String): Rect = checkNotNull(node(f, label)).boundsInRoot.let {
        Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
    }
    @Composable private fun QuietTheme(content: @Composable () -> Unit) {
        val window = LocalWindowInfo.current
        // Virtual readiness is local only. Native/global window focus stays false.
        val localWindow = remember(window) { object : WindowInfo by window { override val isWindowFocused = true } }
        MaterialTheme(colorScheme = NikColors) {
            CompositionLocalProvider(LocalInputModeManager provides keyboardMode,
                LocalWindowInfo provides localWindow, content = content)
        }
    }
    private fun fixture(test: (DiscoveryQuietPerformanceTest.QuietDisplay) -> Unit) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        assumeTrue("Requires quietVirtualDisplay=true", InstrumentationRegistry.getArguments().getString("quietVirtualDisplay") == "true")
        assumeTrue("WindowInspector requires API 29", Build.VERSION.SDK_INT >= 29)
        val power = ins.targetContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        assumeTrue("Never wake a physical display for this test", !power.isInteractive)
        ins.runOnMainSync { baselinePhysicalViews = WindowInspector.getGlobalWindowViews().filter { it.display?.displayId == 0 }.toSet() }
        DiscoveryQuietPerformanceTest().QuietDisplay().use { f -> f.open(); test(f); f.assertStillAsleep() }
    }

    @Test fun providerCollectionQueryAndAppendWithoutWaking() = collection("provider")
    @Test fun iptvCollectionQueryAndAppendWithoutWaking() = collection("iptv")
    @Test fun torrentCollectionQueryAndAppendWithoutWaking() = collection("torrent")

    private fun collection(kind: String) = fixture { f ->
            val calls = CopyOnWriteArrayList<Pair<TmdbBrowseOptions, Int>>()
            val pageTwo = CompletableDeferred<Unit>()
            val models = ViewModelStore()
            val loaded = AtomicInteger()
            var configure: ((TmdbBrowseOptions) -> Unit)? = null
            val source: suspend (TmdbBrowseOptions, Int, Boolean, (WatchProviderPage) -> Unit) -> WatchProviderPage = { options, page, _, _ ->
                calls += options to page
                if (page == 2) pageTwo.await()
                delay(25)
                loaded.set(page)
                WatchProviderPage((1..42).map { n -> DiscoveryCard((if (options.active) 10000 else 0) + page * 100 + n,
                    false, "Quiet $kind title $page-$n", date = "2020-01-01", rating = 8.0) }, page, 2)
            }
            try {
                ins.runOnMainSync { f.host!!.setContent(useLocalReadiness = kind != "torrent") { QuietTheme { key(kind) {
                    Box(Modifier.fillMaxSize()) {
                        when (kind) {
                            "torrent" -> {
                                val model = remember { TorrentPortalViewModel(ins.targetContext.applicationContext as Application,
                                    collectionSource = { _, options, page, stale -> source(options, page, false, stale) })
                                    .also { models.put("quiet-torrent", it) } }
                                SideEffect { configure = model::configureCollection }
                                LaunchedEffect(model) { model.homeCollection(TorrentHomeCollection("quiet", "Quiet collection", false,
                                    provider = WatchProvider(8, "Quiet provider")), "quiet") }
                                TorrentPortalScreen(model, "Quiet", {}, {})
                            }
                            "iptv" -> {
                                val scope = rememberCoroutineScope()
                                val pager = remember { TmdbCollectionPager(scope, source) }
                                val row by pager.state.collectAsState()
                                val options by pager.options.collectAsState()
                                SideEffect { configure = pager::configure }
                                LaunchedEffect(pager) { pager.load() }
                                DisposableEffect(pager) { onDispose { pager.stop() } }
                                ModernTmdbCollection(NikTvState(restoring = false, modernTmdbSection = TmdbHomeSection.HOLLYWOOD,
                                    modernTmdbBrowse = options, modernTmdbMovies = row.cards.map { TrendingMovie(it.movie()) },
                                    modernTmdbLoading = row.loading, modernTmdbHasMore = row.more),
                                    refreshMatches = { _, _ -> }, section = TmdbHomeSection.HOLLYWOOD, close = {}, openMovie = {},
                                    openSeries = {}, toggleFavorite = {}, loadMore = { pager.load(true) },
                                    enrichFocusedMetadata = { _, _ -> }, isTv = true, configureBrowse = pager::configure)
                            }
                            else -> {
                                val scope = rememberCoroutineScope()
                                val pager = remember { TmdbCollectionPager(scope, source) }
                                val row by pager.state.collectAsState()
                                val options by pager.options.collectAsState()
                                SideEffect { configure = pager::configure }
                                WatchProviderCollection(WatchProvider(8, "Quiet provider"), "IN", false, row,
                                    load = { pager.load(it) }, refresh = { pager.load(refresh = true) }, close = {},
                                    metadataActive = true, open = { _, _ -> }, cancel = pager::stop, queryKey = options,
                                    browseControls = { activated, compact -> CollectionBrowseControls(options, pager::configure,
                                        activated = activated, compact = compact) })
                            }
                        }
                    }
                } } } }
                // Presentation.setContent applies on the next frame. Different
                // portals must never pass readiness using the old portal's
                // identical labels before its composition has been replaced.
                f.awaitRendering { configure != null && node(f, "Quiet $kind title 1-1") != null }
                focus(f, "Sort & filter", trace = "$kind initial-toolbar")
                // Native Material Dialog windows need an Activity application
                // token. A private Presentation cannot supply that while asleep.
                // Apply through the actual pager/model API; do not fake a passed
                // modal interaction or launch a waking/default-display Activity.
                ins.runOnMainSync { checkNotNull(configure)(TmdbBrowseOptions(sort = TmdbBrowseSort.NEWEST)) }
                await(f, "$kind applied query retains toolbar focus and reloads") {
                    focused(f, "Sort & filter") && calls.any { it.first.sort == TmdbBrowseSort.NEWEST && it.second == 1 }
                }
                Thread.sleep(1100) // Include Fire TV's delayed passive hover window.
                val queryFocus = focused(f)?.let(::labels)
                ins.sendStatus(2, android.os.Bundle().apply { putString("stream", "\nQUIET_COLLECTION $kind query=$queryFocus\n") })
                if (!focused(f, "Sort & filter")) {
                    f.capturePreview("quiet-$kind-query-focus-failure.png")
                    fail("$kind delayed query focus changed: $queryFocus")
                }
                f.capturePreview("quiet-tmdb-$kind-query.png")
                focus(f, "Quiet $kind title 1-1")
                var steps = 0
                while (calls.none { it.first.sort == TmdbBrowseSort.NEWEST && it.second == 2 } && steps++ < 20) {
                    key(f, KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(80)
                }
                assertTrue("$kind prefetches the next page before requiring a footer click", calls.any { it.first.sort == TmdbBrowseSort.NEWEST && it.second == 2 })
                // Prefetch starts during the user-directed reveal animation.
                // Keep its response gated until that existing D-pad movement
                // settles; append must not be blamed for its pending transfer.
                awaitSettledFocus(f, "$kind before append")
                val anchor = checkNotNull(focused(f)); val anchorLabels = labels(anchor); val top = anchor.boundsInRoot.top
                val visibleAnchor = anchor.boundsInRoot.width > 0f && anchor.boundsInRoot.height > 0f
                if (kind == "provider") assumeTrue("Provider visible append anchor unsupported in this private host: " +
                    "the focused semantic tile is not placed (${anchor.boundsInRoot}). Query ownership was checked; " +
                    "do not count an empty-bounds equality as a visible-focus pass.", visibleAnchor)
                else assertTrue("$kind append anchor must be placed in the private viewport", visibleAnchor)
                pageTwo.complete(Unit)
                await(f, "$kind page two returns") { loaded.get() == 2 }
                Thread.sleep(350)
                val after = checkNotNull(focused(f))
                assertEquals("$kind auto append preserves the focused tile", anchorLabels, labels(after))
                assertEquals("$kind append preserves the viewport", top, after.boundsInRoot.top, 1f)
                assertEquals("$kind does not request the same next page twice", 1, calls.count { it.first.sort == TmdbBrowseSort.NEWEST && it.second == 2 })
                f.capturePreview("quiet-tmdb-$kind-appended.png")
            } finally { pageTwo.complete(Unit); ins.runOnMainSync { models.clear(); f.host!!.setContent {} } }
    }

    @Test fun playerRibbonKeepsDockAndAdjacentDpadOrderWithoutWaking() = fixture { f ->
        val dock = CopyOnWriteArrayList<Rect>()
        val history = CopyOnWriteArrayList<String>()
        ins.runOnMainSync { f.host!!.setContent { QuietTheme {
            val toggle = remember { FocusRequester() }
            val play = remember { FocusRequester() }
            val seek = remember { FocusRequester() }
            val requesters = remember { PlayerSettingKind.entries.associateWith { FocusRequester() } }
            val state = remember { PlayerSettingsRibbonState() }
            var open by remember { mutableStateOf(false) }
            val actions = listOf(PlayerSettingKind.SUBTITLES, PlayerSettingKind.AUDIO, PlayerSettingKind.SPEED,
                PlayerSettingKind.FIT, PlayerSettingKind.PICTURE, PlayerSettingKind.PLAYER, PlayerSettingKind.DECODER,
                PlayerSettingKind.SOURCE, PlayerSettingKind.TIMEOUT, PlayerSettingKind.GESTURES, PlayerSettingKind.INFORMATION)
                .map { kind -> PlayerSettingAction(kind, Icons.Default.Settings, kind.title, {}, requesters.getValue(kind),
                    modifier = Modifier.onFocusChanged { if (it.isFocused) history += kind.title }) }
            Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.BottomCenter) {
                Column(Modifier.fillMaxWidth()) {
                    PlayerChromeIconButton(Icons.Default.Settings, "Quiet seek", {}, Modifier.focusRequester(seek))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PlayerBottomActions(rememberScrollState()) {
                            PlayerChromeIconButton(Icons.Default.Settings, "Quiet play", {}, Modifier.focusRequester(play)
                                .onGloballyPositioned {
                                    val at = it.localToWindow(androidx.compose.ui.geometry.Offset.Zero)
                                    dock += Rect(at.x.toInt(), at.y.toInt(), at.x.toInt() + it.size.width, at.y.toInt() + it.size.height)
                                }.focusProperties { right = if (open) state.firstOr(toggle) else toggle; up = seek })
                            if (!open) Spacer(Modifier.weight(1f))
                            PlayerSettingsRibbon(open, actions, state, toggle, play, seek, { open = false })
                        }
                        PlayerChromeIconButton(Icons.Default.Settings, "Quiet settings", {
                            state.open(actions); open = true
                        }, Modifier.focusRequester(toggle).focusProperties { left = if (open) state.entry(actions) else play; up = seek }
                            .playerDpadFocusRoutes(left = if (open) state.entry(actions) else play, up = seek))
                    }
                }
            }
        } } }
        f.awaitRendering { dock.isNotEmpty() }
        focus(f, "Quiet settings"); val anchor = dock.last(); dock.clear()
        key(f, KeyEvent.KEYCODE_DPAD_CENTER)
        await(f, "Opening settings retains the trigger") { node(f, "Stream info") != null && focused(f, "Quiet settings") }
        key(f, KeyEvent.KEYCODE_DPAD_LEFT)
        await(f, "Left enters the physically adjacent last control") { focused(f, "Stream info") }
        assertEquals(listOf("Stream info"), history.toList())
        repeat(10) { key(f, KeyEvent.KEYCODE_DPAD_LEFT); Thread.sleep(40) }
        await(f, "Every compact control is reachable") { focused(f, "Subtitles") }
        assertTrue("Player controls never move their transport slot", dock.all { it == anchor })
        f.capturePreview("quiet-player-ribbon.png")
        key(f, KeyEvent.KEYCODE_BACK)
        await(f, "Local Back closes settings at the persistent trigger") { node(f, "Subtitles") == null && focused(f, "Quiet settings") }
        assertTrue("Closing settings retains transport geometry", dock.all { it == anchor })
    }

    @Test fun settingsRowsNavigateWithoutOpeningWindowsOrKeyboard() = fixture { f ->
        val keyboardShows = AtomicInteger()
        val keyboard = object : SoftwareKeyboardController {
            override fun show() { keyboardShows.incrementAndGet() }
            override fun hide() = Unit
        }
        ins.runOnMainSync { f.host!!.setContent { QuietTheme {
            var enabled by remember { mutableStateOf(false) }
            CompositionLocalProvider(LocalSettingsTv provides true, LocalSoftwareKeyboardController provides keyboard) {
                Column(Modifier.fillMaxWidth().padding(24.dp)) {
                    SettingsPickerRow("Playback engine", listOf(PlaybackEngine.AUTO to "Auto", PlaybackEngine.MEDIA3 to "Media3", PlaybackEngine.VLC to "VLC"),
                        PlaybackEngine.VLC, {})
                    SettingsTextEditRow("Base URL", "http://fixture.invalid:8080/path", {}, "User-controlled website address.")
                    SettingsControlRow("Automatic reauthentication", checked = enabled, onToggle = { enabled = it })
                }
            }
        } } }
        f.awaitRendering { node(f, "Playback engine") != null }
        focus(f, "Playback engine")
        key(f, KeyEvent.KEYCODE_DPAD_DOWN)
        await(f, "Down reaches the text setting without activating it") { focused(f, "Base URL") }
        assertEquals("Directional focus never opens the keyboard", 0, keyboardShows.get())
        key(f, KeyEvent.KEYCODE_DPAD_DOWN)
        await(f, "Down reaches one-stop switch") { focused(f, "Automatic reauthentication") }
        key(f, KeyEvent.KEYCODE_DPAD_CENTER)
        key(f, KeyEvent.KEYCODE_DPAD_UP)
        await(f, "Switch activation preserves usable local navigation") { focused(f, "Base URL") }
        key(f, KeyEvent.KEYCODE_DPAD_UP)
        await(f, "Up returns to the picker row") { focused(f, "Playback engine") }
        val picker = bounds(f, "Playback engine"); val editor = bounds(f, "Base URL"); val toggle = bounds(f, "Automatic reauthentication")
        assertEquals("Settings align left", picker.left, editor.left)
        assertEquals("Settings align right", picker.right, editor.right)
        assertTrue("Rows do not overlap", picker.bottom <= editor.top && editor.bottom <= toggle.top)
        assertEquals("No IME was requested", 0, keyboardShows.get())
        f.capturePreview("quiet-settings-controls.png")
    }

    @Test fun nativeModalSheetsAndImeAreExplicitlyUnsupportedWithoutAnActivityToken() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        assumeTrue("Requires quietVirtualDisplay=true", InstrumentationRegistry.getArguments().getString("quietVirtualDisplay") == "true")
        val power = ins.targetContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        assumeTrue("This limitation is specific to a physically sleeping device", !power.isInteractive)
        assumeTrue("Unsupported while asleep: Fire OS rejects Material TYPE_APPLICATION Dialog windows from a private Presentation (BadTokenException: no Activity token). Native player/collection/settings sheets and real IME require a foreground application-window test; no Activity, wake or default-display fallback is permitted.", false)
    }
}
