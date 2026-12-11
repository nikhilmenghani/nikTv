package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.niktv.data.ParentalControls
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.data.UserSyncStore
import com.nikhil.niktv.model.PlaybackEngine
import com.nikhil.niktv.model.PortalProfile
import com.nikhil.niktv.update.DownloadedApkCleanup
import com.nikhil.niktv.update.UpdateDownloadState
import com.nikhil.niktv.update.UpdateInfo
import com.nikhil.niktv.update.UpdatePackage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Synthetic Settings state, isolated app ID, no provider, backup, update or reset actions. */
class CompactSettingsDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val reauthenticationChanges = AtomicInteger()
    private val initialLoad = AtomicInteger(14)
    private val safeBottom = AtomicInteger()
    private val accountNavigation = AtomicReference<String?>(null)
    private val offeredUpdate = MutableStateFlow<UpdateInfo?>(null)
    private val settingsInputMode = AtomicReference<InputMode?>(null)
    private fun await(message: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8_000
        while (!test() && SystemClock.uptimeMillis() < end) Thread.sleep(40)
        val passed = test()
        if (!passed) NavigationAuditEvidence.capture("settings-failure-${message.take(50)}")
        assertTrue(message, passed)
    }
    private fun key(code: Int) = instrumentation.sendKeyDownUpSync(code)
    private fun keyboardVisible() = visibleImeWindowRoot(instrumentation) != null
    private fun move(code: Int, target: String) {
        key(code)
        await("D-pad must focus $target") { focused(target) }
    }
    private fun activeRoot(): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        return instrumentation.uiAutomation.rootInActiveWindow
    }
    private fun focusedPinField(): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 29 && !activeCompose { nodes ->
            nodes.any { it.config.getOrNull(SemanticsProperties.Focused) == true }
        }) return null
        val focused = activeRoot()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
        focused.refresh()
        if (!focused.isFocused || focused.window?.isFocused != true) return null
        if (focused.isPassword) return focused
        // Compose can expose a read-only input as a view rather than an EditText.
        val label = find("PIN") ?: return null
        val labelBounds = Rect().also(label::getBoundsInScreen)
        val fieldBounds = Rect().also(focused::getBoundsInScreen)
        return focused.takeIf { Rect.intersects(fieldBounds, labelBounds) }
    }
    private fun matching(text: String): List<AccessibilityNodeInfo> {
        val matches = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.text?.toString()?.lineSequence()?.any { it == text } == true ||
                node.contentDescription?.toString() == text) matches += node
            for (index in 0 until node.childCount) walk(node.getChild(index))
        }
        walk(activeRoot())
        return matches
    }
    private fun find(text: String): AccessibilityNodeInfo? = matching(text).firstOrNull()
    private fun button(text: String): AccessibilityNodeInfo? = matching(text).firstNotNullOfOrNull { label ->
        generateSequence(label) { it.parent }.take(8).firstOrNull { it.isClickable }
    }
    private fun click(text: String) {
        await("Reachable action: $text") { button(text) != null }
        val bounds = if (text in setOf("Search settings", "Clear settings search", "Close settings search")) {
            // API 30's accessibility cache may retain the dock's old IME
            // coordinates after it moves. Native touch must use live layout.
            await("Current Settings search action is laid out: $text") { settingsSearchActionBounds(text) != null }
            requireNotNull(settingsSearchActionBounds(text))
        } else Rect().also { requireNotNull(button(text)).getBoundsInScreen(it) }
        if (text in setOf("Search settings", "Clear settings search", "Close settings search"))
            instrumentation.sendStatus(2, android.os.Bundle().apply { putString("stream", "\nSettings native touch: $text at $bounds\n") })
        tapBounds(bounds)
    }
    private fun settingsSearchActionBounds(label: String): Rect? {
        var result: Rect? = null
        instrumentation.runOnMainSync { result = settingsSearchActionPlacement(label)?.second }
        return result
    }
    /** Read only on the UI thread; bounds must fit the current native visible frame. */
    private fun settingsSearchActionPlacement(label: String): Pair<android.view.View, Rect>? {
        var result: Pair<android.view.View, Rect>? = null
        fun visit(view: android.view.View) {
            if (result != null) return
            if (view is ViewRootForTest && view.hasWindowFocus()) {
                val node = view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull {
                    it.config.getOrNull(SemanticsActions.OnClick) != null &&
                        label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }
                node?.boundsInWindow?.takeIf { it.width > 0 && it.height > 0 }?.let { bounds ->
                    val screen = IntArray(2).also(view::getLocationOnScreen)
                    val window = IntArray(2).also(view::getLocationInWindow)
                    val offsetX = screen[0] - window[0]
                    val offsetY = screen[1] - window[1]
                    val current = Rect((bounds.left + offsetX).toInt(), (bounds.top + offsetY).toInt(),
                        (bounds.right + offsetX).toInt(), (bounds.bottom + offsetY).toInt())
                    val visibleFrame = Rect().also(view::getWindowVisibleDisplayFrame)
                    if (visibleFrame.contains(current)) result = view to current
                }
            }
            if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
        }
        android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.isShown && it.hasWindowFocus() }.forEach(::visit)
        return result
    }
    private fun awaitApi30ImeInputHandoff(target: Rect) {
        if (android.os.Build.VERSION.SDK_INT != 30) return
        var evidence = "Native input state has not been observed"
        try {
            await("The restored Search dock owns its native input point after IME dismissal") {
                // API 30 withdraws the accessibility IME root before its exit
                // animation removes the native touchable surface. Observe the
                // actual input dispatcher; rendered dock bounds alone cannot
                // acknowledge this handoff. Never retry the tap itself.
                val dump = android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    instrumentation.uiAutomation.executeShellCommand("dumpsys input")
                ).bufferedReader().use { it.readText() }
                check("Input Dispatcher State:" in dump) { "Native input dump is unavailable: $dump" }
                val windows = dump.lineSequence().filter { "name='Window{" in it && "touchableRegion=" in it }.toList()
                check(windows.isNotEmpty()) { "Native input dump contains no window geometry: $dump" }
                val focused = windows.filter { "hasFocus=true" in it }
                val ime = windows.filter { "type=0x000007db" in it && "visible=true" in it }
                val blockingIme = ime.filter { window ->
                    val region = window.substringAfter("touchableRegion=").substringBefore(", inputFeatures=")
                    val rectangles = Regex("\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]").findAll(region).toList()
                    check(rectangles.isNotEmpty()) { "Unrecognized native IME touchable region: $window" }
                    rectangles.any { match ->
                        val (left, top, right, bottom) = match.destructured
                        Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt()).contains(target.centerX(), target.centerY())
                    }
                }
                evidence = "target=$target focused=$focused blockingIme=$blockingIme"
                focused.any { "${instrumentation.targetContext.packageName}/" in it } && blockingIme.isEmpty()
            }
        } catch (failure: AssertionError) {
            throw AssertionError("API 30 IME input handoff failed: $evidence", failure)
        }
        instrumentation.sendStatus(2, android.os.Bundle().apply {
            putString("stream", "\nSettings native input handoff: $evidence\n")
        })
    }
    private fun tapBounds(bounds: Rect) {
        val downAt = SystemClock.uptimeMillis()
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action,
                bounds.centerX().toFloat(), bounds.centerY().toFloat(), 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        instrumentation.waitForIdleSync()
    }
    private fun <T> activeCompose(read: (List<SemanticsNode>) -> T): T {
        var result: Any? = null
        instrumentation.runOnMainSync {
            val nodes = mutableListOf<SemanticsNode>()
            fun visit(view: android.view.View) {
                if (view is ViewRootForTest && view.hasWindowFocus() && view.hasFocus())
                    nodes += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.isShown && it.hasWindowFocus() }.forEach(::visit)
            result = read(nodes)
        }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
    private fun focused(text: String, choice: Boolean = false): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 29) return activeCompose { nodes -> nodes.any {
            it.config.getOrNull(SemanticsProperties.Focused) == true &&
                (!choice || it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton) &&
                (text in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                    it.config.getOrNull(SemanticsProperties.Text).orEmpty().firstOrNull()?.text
                        ?.lineSequence()?.firstOrNull { line -> line.isNotBlank() } == text)
        } }
        return matching(text).any { label ->
        // A section heading can share its label with the real control below
        // it. Test every matching control instead of stopping at the heading.
        val owner = generateSequence(label) { it.parent }.take(8)
            .firstOrNull { it.isClickable || it.isFocusable || it.isEditable }
        owner?.let {
            // API 30 keeps ancestor focus snapshots after the picker opens.
            // Refresh the actual node instead of accepting an old cached value.
            it.refresh()
            fun primaryLabel(node: AccessibilityNodeInfo): String? =
                node.text?.toString()?.lineSequence()?.firstOrNull { line -> line.isNotBlank() }
                    ?: (0 until node.childCount).firstNotNullOfOrNull { index -> node.getChild(index)?.let(::primaryLabel) }
            it.isFocused && it.window?.isFocused == true &&
                (!choice || it.className?.toString() == "android.widget.RadioButton") &&
                (it.contentDescription?.toString() == text || primaryLabel(it) == text)
        } == true
        }
    }
    private fun screenshot(name: String) {
        instrumentation.waitForIdleSync()
        instrumentation.uiAutomation.waitForIdle(400, 3_000)
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            java.io.File(instrumentation.targetContext.cacheDir, name).outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
    }
    private fun assertSettingsRowHasUnfilledSurface(label: String, evidenceName: String) {
        await("Touch input owns the visible $label row") {
            settingsInputMode.get() == InputMode.Touch && button(label)?.isVisibleToUser == true
        }
        instrumentation.waitForIdleSync()
        instrumentation.uiAutomation.waitForIdle(400, 3_000)
        val bounds = Rect().also { requireNotNull(button(label)).getBoundsInScreen(it) }
        val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            java.io.File(instrumentation.targetContext.cacheDir, "$evidenceName.png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            val density = instrumentation.targetContext.resources.displayMetrics.density
            // Row content starts at 16dp. Sample its blank left padding, well
            // inside the rounded edge and away from text, icons and switches.
            val x = bounds.left + (8 * density).toInt()
            val y = bounds.centerY()
            val radius = density.toInt().coerceAtLeast(1)
            val patch = Rect(x - radius, y - radius, x + radius + 1, y + radius + 1)
            assertTrue("$label has a visible interior sample: $bounds / $patch",
                bounds.contains(patch) && Rect(0, 0, image.width, image.height).contains(patch))
            val expected = NikDesign.samsungSettingsSurface.toArgb()
            for (sampleY in patch.top until patch.bottom) for (sampleX in patch.left until patch.right) {
                val actual = image.getPixel(sampleX, sampleY)
                val matchesSurface = listOf(0, 8, 16, 24).all { shift ->
                    kotlin.math.abs(((actual ushr shift) and 0xff) - ((expected ushr shift) and 0xff)) <= 2
                }
                assertTrue("Touch must leave $label unfilled at ($sampleX,$sampleY): " +
                    "expected #%08X, found #%08X; evidence=$evidenceName.png".format(expected, actual), matchesSurface)
            }
        } finally { image.recycle() }
    }
    private fun fixture(
        tv: Boolean,
        cleanup: DownloadedApkCleanup? = null,
        parental: Boolean = false,
        phoneLandscape: Boolean = false,
        phonePortrait: Boolean = false,
        test: (AtomicReference<PlaybackEngine>, AtomicBoolean, AtomicInteger) -> Unit,
    ) {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val automation = instrumentation.uiAutomation
        val previousFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        instrumentation.setInTouchMode(false)
        val configuration = context.resources.configuration
        val landscapeHost = tv || (phoneLandscape && configuration.smallestScreenWidthDp < 600 &&
            !context.isTvLikeDevice(configuration))
        // These tablet-contract scenarios must own a genuine wide phone window
        // on every instrumentation launch, not inherit a prior runner's rotation.
        val portraitHost = phonePortrait && !tv && configuration.smallestScreenWidthDp < 600 &&
            !context.isTvLikeDevice(configuration)
        val hostClass = when {
            landscapeHost -> LandscapeSearchFixtureHostActivity::class.java
            portraitHost -> PortraitFixtureHostActivity::class.java
            else -> PlaybackFixtureHostActivity::class.java
        }
        val host = instrumentation.startActivitySync(Intent(context, hostClass)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as androidx.activity.ComponentActivity
        val engine = AtomicReference(PlaybackEngine.AUTO)
        val closed = AtomicBoolean(false)
        val destructive = AtomicInteger()
        reauthenticationChanges.set(0)
        initialLoad.set(14)
        accountNavigation.set(null)
        offeredUpdate.value = null
        settingsInputMode.set(null)
        val oldSystemBrightness = AppBrightnessPreferences.followsSystem(context)
        AppBrightnessPreferences.setFollowsSystem(context, true)
        try {
            if (landscapeHost) await("Phone tablet-contract fixture owns a genuine landscape viewport") {
                val config = host.resources.configuration
                val metrics = host.resources.displayMetrics
                config.screenWidthDp > config.screenHeightDp && metrics.widthPixels > metrics.heightPixels
            }
            if (portraitHost) await("Phone fixture owns a genuine portrait viewport") {
                val config = host.resources.configuration
                val metrics = host.resources.displayMetrics
                config.screenHeightDp > config.screenWidthDp && metrics.heightPixels > metrics.widthPixels
            }
            instrumentation.runOnMainSync { host.setContent {
                val inputMode = LocalInputModeManager.current.inputMode
                SideEffect { settingsInputMode.set(inputMode) }
                val config = Configuration(LocalConfiguration.current).apply {
                    if (tv) uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
                }
                val profile = remember { PortalProfile("Settings fixture", "https://settings.invalid", "00:11:22:33:44:55") }
                var state by remember { mutableStateOf(NikTvState(restoring = false, savedProfile = profile, profiles = listOf(profile))) }
                val updates = remember { SettingsUpdateStreams(MutableStateFlow(UpdateDownloadState.Idle),
                    offeredUpdate, MutableStateFlow(false), MutableStateFlow(false),
                    MutableStateFlow(UpdatePackage.AUTO), { cleanup }) }
                CompositionLocalProvider(LocalConfiguration provides config, LocalSettingsUpdateStreams provides updates,
                    LocalOpenUserProfiles provides { accountNavigation.set("profiles") },
                    LocalOpenAccountScreen provides { accountNavigation.set("account") }) { MaterialTheme(colorScheme = NikColors) {
                    if (parental) ParentalPinPrompt(viewModel<NikTvViewModel>())
                    Surface(Modifier.fillMaxSize()) {
                    ModernSettingsScreen(
                        state = state, closeSettings = { closed.set(true) }, reauthenticate = {}, editProfile = {}, addProfile = {},
                        exportBackup = {}, importBackup = {}, importBackupContent = {}, switchProfile = {},
                        removeProfile = { destructive.incrementAndGet() }, setPreconfiguredProfileEnabled = { _, _ -> },
                        logout = { destructive.incrementAndGet() }, setCacheIntervalMinutes = {},
                        setInitialCatalogItems = { state = state.copy(initialCatalogItems = it); initialLoad.set(it) },
                        setPlayerControlsTimeoutSeconds = {}, setKeepAwakeOnlyDuringPlayback = { state = state.copy(keepAwakeOnlyDuringPlayback = it) },
                        setAutomaticReauthentication = { state = state.copy(automaticReauthentication = it); reauthenticationChanges.incrementAndGet() },
                        setPlaybackEngine = { state = state.copy(playbackEngine = it); engine.set(it) },
                        setSeriesStartSeason = {}, setBrowseLayout = {}, openCategoryManager = {}
                    )
                    }
                } }
            } }
            await("Settings is rendered") { button("Playback engine") != null || button("Playback") != null }
            await("Fixture owns window focus") { host.hasWindowFocus() }
            await("The previous Activity's keyboard has left the new Settings window") { !keyboardVisible() }
            instrumentation.runOnMainSync {
                @Suppress("DEPRECATION")
                val bottomInset = host.window.decorView.rootWindowInsets?.systemWindowInsetBottom ?: 0
                safeBottom.set(host.resources.displayMetrics.heightPixels - bottomInset)
            }
            instrumentation.waitForIdleSync()
            try { test(engine, closed, destructive) } catch (error: Throwable) {
                screenshot("settings-failure.png")
                fun describe(node: AccessibilityNodeInfo?, depth: Int = 0) {
                    if (node == null) return
                    android.util.Log.e("SettingsFixture", "${" ".repeat(depth)}${node.text} ${node.contentDescription} focused=${node.isFocused} editable=${node.isEditable}")
                    for (index in 0 until node.childCount) describe(node.getChild(index), depth + 1)
                }
                describe(activeRoot())
                throw error
            }
        } finally {
            instrumentation.runOnMainSync { host.finish() }
            AppBrightnessPreferences.setFollowsSystem(context, oldSystemBrightness)
            automation.serviceInfo = automation.serviceInfo.apply { flags = previousFlags }
        }
    }

    private fun settingsSearchEditor(): AccessibilityNodeInfo? {
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            node ?: return null
            if (node.isEditable && node.isVisibleToUser) return node
            for (index in 0 until node.childCount) walk(node.getChild(index))?.let { return it }
            return null
        }
        return walk(activeRoot())
    }

    private fun settingsSearchTextIs(value: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 29) return activeCompose { nodes -> nodes.any {
            it.config.getOrNull(SemanticsActions.SetText) != null &&
                it.config.getOrNull(SemanticsProperties.EditableText)?.text == value
        } }
        return settingsSearchEditor()?.text?.toString() == value
    }

    private fun setSettingsSearchText(value: String) {
        await("Settings search editor and keyboard are ready") { settingsSearchEditor() != null && keyboardVisible() }
        assertTrue("Native typing reaches the Settings query", requireNotNull(settingsSearchEditor()).performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }))
        await("The query update has reached the editor") { settingsSearchTextIs(value) }
    }

    private fun rapidSettingsKeys(vararg codes: Int) {
        // Native key events deliberately arrive without per-character idle waits;
        // ACTION_SET_TEXT replaces a whole string and cannot expose echo races.
        for (code in codes) {
            val down = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = KeyEvent(down, SystemClock.uptimeMillis(), action, code, 0, 0,
                    android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, android.view.InputDevice.SOURCE_KEYBOARD)
                assertTrue("Native key $code is delivered", instrumentation.uiAutomation.injectInputEvent(event, false))
            }
        }
    }

    private fun settingsSelectionIs(text: String, position: Int): Boolean = activeCompose { nodes -> nodes.any {
        it.config.getOrNull(SemanticsProperties.EditableText)?.text == text &&
            it.config.getOrNull(SemanticsProperties.Focused) == true &&
            it.config.getOrNull(SemanticsProperties.TextSelectionRange)?.let { range ->
                range.start == position && range.end == position
            } == true
    } }

    private fun awaitSettingsEditing(message: String, condition: () -> Boolean) {
        try { await(message, condition) }
        catch (failure: AssertionError) {
            val fields = activeCompose { nodes -> nodes.filter {
                it.config.getOrNull(SemanticsProperties.EditableText) != null
            }.map {
                "text=${it.config.getOrNull(SemanticsProperties.EditableText)?.text} " +
                    "selection=${it.config.getOrNull(SemanticsProperties.TextSelectionRange)} " +
                    "focused=${it.config.getOrNull(SemanticsProperties.Focused)} bounds=${it.boundsInWindow}"
            } }
            val details = "Settings native editor: fields=$fields keyboardVisible=${keyboardVisible()}"
            instrumentation.sendStatus(2, android.os.Bundle().apply { putString("stream", "\n$details\n") })
            throw AssertionError("$message\n$details", failure)
        }
    }

    @Test fun settingsSearchPortraitKeepsRapidNativeTypingAndCursor() = settingsRapidTyping(false)
    @Test fun settingsSearchLandscapeKeepsRapidNativeTypingAndCursor() = settingsRapidTyping(true)

    private fun settingsRapidTyping(wide: Boolean) = fixture(false, phonePortrait = !wide, phoneLandscape = wide) { _, _, _ ->
        await("The initial Search dock has visible native bounds") { settingsSearchActionBounds("Search settings") != null }
        val originalDock = requireNotNull(settingsSearchActionBounds("Search settings"))
        click("Search settings")
        awaitSettingsEditing("The native keyboard and empty editor are ready for rapid typing") {
            keyboardVisible() && settingsSearchTextIs("") && settingsSearchEditor()?.isFocused == true
        }
        // This shared rendered-frame monitor also covers the input updates;
        // it samples the editor continuously and for eight frames afterwards.
        assertEditableFocusAcrossImeDismissal(instrumentation) {
            rapidSettingsKeys(KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_U)
            awaitSettingsEditing("Rapid typing preserves every character, the caret and the keyboard") {
                settingsSelectionIs("menu", 4) && keyboardVisible() && button("Modern menu search") != null
            }
        }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        awaitSettingsEditing("Caret can move inside the query") { settingsSelectionIs("menu", 2) }
        rapidSettingsKeys(KeyEvent.KEYCODE_R)
        awaitSettingsEditing("A mid-query edit is not moved to the end by search updates") { settingsSelectionIs("mernu", 3) && keyboardVisible() }
        rapidSettingsKeys(KeyEvent.KEYCODE_DEL)
        awaitSettingsEditing("Deletion preserves the editor's own selection") { settingsSelectionIs("menu", 2) && keyboardVisible() }
        assertEditableFocusAcrossImeDismissal(instrumentation) {
            key(KeyEvent.KEYCODE_BACK)
            awaitSettingsEditing("Back hides only the keyboard after rapid typing") {
                !keyboardVisible() && settingsSelectionIs("menu", 2) && button("Modern menu search") != null
            }
        }
        NavigationAuditEvidence.capture("settings-rapid-typed-$wide")
        click("Clear settings search")
        awaitSettingsEditing("Explicit clear synchronously empties the same editor without opening IME") {
            settingsSelectionIs("", 0) && !keyboardVisible()
        }
        tapSettingsSearchEditor()
        awaitSettingsEditing("The cleared editor reopens the keyboard") { keyboardVisible() && settingsSearchEditor()?.isFocused == true }
        rapidSettingsKeys(KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_U)
        awaitSettingsEditing("Typing after clear remains complete") { settingsSelectionIs("menu", 4) && keyboardVisible() }
        click("Close settings search")
        await("Explicit close hides the keyboard and returns to the Search trigger") {
            settingsSearchEditor() == null && !keyboardVisible() && focused("Search settings")
        }
        await("The closed Search dock returns to its original window geometry") {
            settingsSearchActionBounds("Search settings") == originalDock
        }
        awaitApi30ImeInputHandoff(originalDock)
        click("Search settings")
        awaitSettingsEditing("Reopening starts with a fresh editable query") { settingsSelectionIs("", 0) && keyboardVisible() }
        rapidSettingsKeys(KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_O,
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_R)
        awaitSettingsEditing("A second rapid native query remains complete and searches locally") {
            settingsSelectionIs("decoder", 7) && keyboardVisible() && button("Playback engine") != null
        }
        NavigationAuditEvidence.capture("settings-rapid-reopened-$wide")
    }

    private fun assertSettingsSearchEditorAboveIme() {
        val metrics = instrumentation.targetContext.resources.displayMetrics
        // Pre-Android 12 resource metrics exclude a three-button navigation bar;
        // native accessibility bounds and IME insets use full display coordinates.
        val display = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val screen = Rect(0, 0, display.width, display.height)
        display.recycle()
        val maximumGap = (72 * metrics.density).toInt()
        var previous: String? = null
        var stableSamples = 0
        var geometry = "No current editor/IME geometry"
        try {
            await("Search editor is visible above its native keyboard") {
                val root = activeRoot()
                val editor = settingsSearchEditor()
                val ime = visibleImeWindowRoot(instrumentation)
                if (root == null || editor == null || ime == null || !editor.refresh() || !editor.isFocused) {
                    previous = null; stableSamples = 0
                    false
                } else {
                    val rootBounds = Rect().also(root::getBoundsInScreen)
                    val editorBounds = Rect().also(editor::getBoundsInScreen)
                    val imeBounds = Rect().also(ime::getBoundsInScreen)
                    val visibleRoot = Rect(rootBounds)
                    val hasViewport = visibleRoot.intersect(screen)
                    var imeInsetBottom: Int? = null
                    if (android.os.Build.VERSION.SDK_INT >= 29) instrumentation.runOnMainSync {
                        val decor = android.view.inspector.WindowInspector.getGlobalWindowViews()
                            .firstOrNull { it.isShown && it.hasWindowFocus() }
                        val insets = decor?.let { ViewCompat.getRootWindowInsets(it) }
                        imeInsetBottom = insets?.takeIf { it.isVisible(WindowInsetsCompat.Type.ime()) }
                            ?.getInsets(WindowInsetsCompat.Type.ime())?.bottom
                    }
                    // The accessibility IME root may cover transparent space
                    // across the entire display. The host's current native IME
                    // inset identifies the actual docked keyboard edge instead.
                    // Unknown/zero insets (including floating tablet keyboards)
                    // cannot establish that edge, but editor bounds stay strict.
                    val keyboardTop = imeInsetBottom?.takeIf { it > 0 }?.let { screen.bottom - it }
                    val gap = keyboardTop?.minus(editorBounds.bottom)
                    val headerBounds = button("Close settings search")?.let { node -> Rect().also(node::getBoundsInScreen) }
                    val headerVisible = headerBounds != null && !headerBounds.isEmpty && screen.contains(headerBounds) &&
                        headerBounds.bottom <= editorBounds.top
                    val valid = hasViewport && !editorBounds.isEmpty && visibleRoot.contains(editorBounds) && headerVisible &&
                        (gap == null || gap in 0..maximumGap)
                    geometry = "screen=$screen root=$rootBounds visible=$visibleRoot editor=$editorBounds header=$headerBounds imeRoot=$imeBounds " +
                        "imeInsetBottom=$imeInsetBottom keyboardTop=$keyboardTop gap=$gap maximumGap=$maximumGap"
                    stableSamples = if (valid && geometry == previous) stableSamples + 1 else if (valid) 1 else 0
                    previous = geometry
                    valid && stableSamples >= 2
                }
            }
        } finally {
            instrumentation.sendStatus(2, android.os.Bundle().apply {
                putString("stream", "\nSettings search native geometry: $geometry\n")
            })
        }
    }

    private fun tapSettingsSearchEditor() {
        val bounds = Rect().also { requireNotNull(settingsSearchEditor()).getBoundsInScreen(it) }
        val downAt = SystemClock.uptimeMillis()
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action,
                bounds.centerX().toFloat(), bounds.centerY().toFloat(), 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        instrumentation.waitForIdleSync()
    }

    @Test fun touchSettingsCategoryEntryAndReturnDoNotRetainFocusFill() {
        val context = instrumentation.targetContext
        org.junit.Assume.assumeFalse(context.isTvLikeDevice(context.resources.configuration))
        fixture(false, phonePortrait = true) { _, closed, destructive ->
            org.junit.Assume.assumeTrue("Category-index navigation requires a narrow touch window",
                context.resources.configuration.usesPhoneLayout())
            await("The production Settings category index is visible") {
                button("Display & controls") != null && button("Playback engine") == null
            }
            instrumentation.setInTouchMode(true)
            // On older Android, setInTouchMode alone does not notify Compose's
            // input-mode manager. A real touch on the inert heading does.
            tapBounds(Rect().also { requireNotNull(find("Settings")).getBoundsInScreen(it) })
            assertSettingsRowHasUnfilledSurface("Display & controls", "settings-touch-category-before-entry")
            click("Display & controls")
            await("Touch entry logically focuses the first Display control") {
                focused("Modern menu search") && settingsInputMode.get() == InputMode.Touch
            }
            assertSettingsRowHasUnfilledSurface("Modern menu search", "settings-touch-display-after-entry")
            click("Back")
            await("Touch Back restores the originating category without closing Settings") {
                button("Modern menu search") == null && focused("Display & controls") &&
                    settingsInputMode.get() == InputMode.Touch
            }
            assertSettingsRowHasUnfilledSurface("Display & controls", "settings-touch-category-after-return")
            assertFalse(closed.get())
            assertEquals(0, destructive.get())
        }
    }

    @Test fun touchSettingsSearchRevealDoesNotRetainFocusFill() {
        val context = instrumentation.targetContext
        org.junit.Assume.assumeFalse(context.isTvLikeDevice(context.resources.configuration))
        fixture(false, phonePortrait = true) { _, closed, destructive ->
            await("Search is reachable from the production Settings entry") { button("Search settings") != null }
            instrumentation.setInTouchMode(true)
            click("Search settings")
            setSettingsSearchText("Modern menu search")
            key(KeyEvent.KEYCODE_BACK)
            await("The exact setting result is visible after IME dismissal") {
                !keyboardVisible() && settingsSearchTextIs("Modern menu search") && button("Modern menu search") != null
            }
            // A fresh touchscreen activation establishes the mode for the
            // revealed control, independently of how Back dismissed the IME.
            NavigationAuditEvidence.capture("settings-touch-search-before-reveal")
            click("Modern menu search")
            await("Search reveals and logically focuses the exact Display control by touch") {
                settingsSearchEditor() == null && focused("Modern menu search") &&
                    settingsInputMode.get() == InputMode.Touch
            }
            assertSettingsRowHasUnfilledSurface("Modern menu search", "settings-touch-search-after-reveal")
            assertFalse("Revealing a setting keeps Settings open", closed.get())
            assertEquals(0, destructive.get())
        }
    }

    @Test fun settingsSearchPortraitKeepsPageVisibleAcrossKeyboardTransitions() = settingsKeyboardTransitions(false)
    @Test fun settingsSearchLandscapeKeepsPageVisibleAcrossKeyboardTransitions() = settingsKeyboardTransitions(true)

    private fun settingsKeyboardTransitions(wide: Boolean) = fixture(false, phonePortrait = !wide, phoneLandscape = wide) { _, _, _ ->
        click("Search settings")
        setSettingsSearchText("menu")
        repeat(3) { attempt ->
            assertSettingsSearchEditorAboveIme()
            NavigationAuditEvidence.capture("settings-keyboard-open-$wide-$attempt")
            assertEditableFocusAcrossImeDismissal(instrumentation) {
                key(KeyEvent.KEYCODE_BACK)
                await("Keyboard hides without removing query/results") {
                    !keyboardVisible() && settingsSearchTextIs("menu") && button("Modern menu search")?.isVisibleToUser == true
                }
            }
            NavigationAuditEvidence.capture("settings-keyboard-hidden-$wide-$attempt")
            tapSettingsSearchEditor()
            await("Retained editor reopens native keyboard") { keyboardVisible() && settingsSearchEditor()?.isFocused == true }
        }
        assertSettingsSearchEditorAboveIme()
    }

    @Test fun settingsSearchPortraitTargetsTheMatchedRowAndUnwindsBack() {
        org.junit.Assume.assumeTrue(instrumentation.targetContext.resources.configuration.smallestScreenWidthDp < 600)
        fixture(false, phonePortrait = true) { _, closed, destructive ->
            val context = instrumentation.targetContext
            com.nikhil.niktv.data.AppDiagnosticCapture.setEnabled(context, false)
            com.nikhil.niktv.data.AppDiagnosticCapture.setSensitive(context, false)
            try {
                await("Search is available on the real portrait Settings index") { button("Search settings") != null }
                NavigationAuditEvidence.capture("samsung-settings-phone-index")
                click("Search settings")
                setSettingsSearchText("credentials")
                assertSettingsSearchEditorAboveIme()
                NavigationAuditEvidence.capture("samsung-settings-phone-search-ime")
                assertEditableFocusAcrossImeDismissal(instrumentation) {
                    key(KeyEvent.KEYCODE_BACK)
                    await("First Back hides only the keyboard and retains the query") {
                        !keyboardVisible() && settingsSearchTextIs("credentials") && settingsSearchEditor()?.isFocused == true
                    }
                }
                await("Local nested-setting result is visible") { button("Include URLs & credentials") != null }
                NavigationAuditEvidence.capture("samsung-settings-phone-search-results")
                click("Include URLs & credentials")
                await("Search opens the exact second control in Diagnostics") {
                    settingsSearchEditor() == null && focused("Include URLs & credentials")
                }
                assertFalse("Opening a result must not toggle its switch", com.nikhil.niktv.data.AppDiagnosticCapture.sensitive(context))
                NavigationAuditEvidence.capture("samsung-settings-phone-search-target")
                key(KeyEvent.KEYCODE_BACK)
                await("Back restores the query/results without reopening the keyboard") {
                    settingsSearchTextIs("credentials") && button("Include URLs & credentials") != null && !keyboardVisible()
                }
                tapSettingsSearchEditor()
                await("Returning search editor remains editable") { keyboardVisible() && settingsSearchEditor()?.isFocused == true }
                setSettingsSearchText("capture")
                assertSettingsSearchEditorAboveIme()
                assertEditableFocusAcrossImeDismissal(instrumentation) {
                    key(KeyEvent.KEYCODE_BACK)
                    await("Revised local query remains after IME dismissal") {
                        !keyboardVisible() && settingsSearchTextIs("capture") && button("Capture logs") != null &&
                            settingsSearchEditor()?.isFocused == true
                    }
                }
                key(KeyEvent.KEYCODE_BACK)
                await("Next Back clears the query while keeping Settings search open") {
                    settingsSearchEditor() != null && settingsSearchTextIs("") && !keyboardVisible()
                }
                key(KeyEvent.KEYCODE_BACK)
                await("Final Back exits search and returns focus to its trigger") {
                    settingsSearchEditor() == null && focused("Search settings")
                }
                assertFalse(closed.get()); assertEquals(0, destructive.get())
            } finally {
                com.nikhil.niktv.data.AppDiagnosticCapture.setEnabled(context, false)
                com.nikhil.niktv.data.AppDiagnosticCapture.setSensitive(context, false)
            }
        }
    }

    @Test fun settingsSearchLandscapeFindsAliasesAndPreservesQuery() = fixture(false, phoneLandscape = true) { engine, closed, destructive ->
        await("Floating search is available on the wide Settings screen") { button("Search settings") != null }
        NavigationAuditEvidence.capture("samsung-settings-wide-index")
        click("Search settings")
        setSettingsSearchText("decoder")
        assertSettingsSearchEditorAboveIme()
        NavigationAuditEvidence.capture("samsung-settings-wide-search-ime")
        key(KeyEvent.KEYCODE_BACK)
        await("Landscape IME closes without discarding the query") { !keyboardVisible() && settingsSearchTextIs("decoder") }
        await("A local alias locates the owning setting") { button("Playback engine") != null }
        NavigationAuditEvidence.capture("samsung-settings-wide-search-results")
        click("Playback engine")
        await("The alias result opens its exact control") { settingsSearchEditor() == null && focused("Playback engine") }
        assertEquals("Searching must not change the playback engine", PlaybackEngine.AUTO, engine.get())
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores the same alias query and result") {
            settingsSearchTextIs("decoder") && button("Playback engine") != null && !keyboardVisible()
        }
        click("Clear settings search")
        await("Clear empties the editor without reopening the keyboard") {
            settingsSearchEditor() != null && settingsSearchTextIs("") && !keyboardVisible()
        }
        click("Close settings search")
        await("Explicit close restores the Search trigger") { settingsSearchEditor() == null && focused("Search settings") }
        assertFalse(closed.get()); assertEquals(0, destructive.get())
    }

    private fun assertDiagnosticRowsAreCompactAndAligned() {
        val capture = Rect().also { requireNotNull(button("Capture logs")).getBoundsInScreen(it) }
        val sensitive = Rect().also { requireNotNull(button("Include URLs & credentials")).getBoundsInScreen(it) }
        assertEquals("Capture options share their section card's left edge", capture.left, sensitive.left)
        assertEquals("Capture options share their section card's right edge", capture.right, sensitive.right)
        assertTrue("Capture options do not overlap", capture.bottom <= sensitive.top)
        assertNotNull(find("Playback and request activity"))
        assertNotNull(find("Unmasked links and authentication"))
        assertNull("Overview no longer contains the old paragraph-sized row", find("Capture diagnostic logs"))
    }

    private fun assertDiagnosticReportActionsVisible() {
        await("The native report window exposes all action targets") {
            listOf("Close", "Clear logs", "Share report").all { button(it) != null }
        }
        listOf("Close", "Clear logs", "Share report").forEach { label ->
            val node = requireNotNull(button(label)) { "Missing report action: $label" }
            val bounds = Rect().also(node::getBoundsInScreen)
            assertTrue("$label is visible", node.isVisibleToUser && bounds.width() > 0 && bounds.height() > 0)
            assertTrue("$label stays above the system navigation area", bounds.top >= 0 && bounds.bottom <= safeBottom.get())
        }
    }

    @Test fun diagnosticsViewerHasSafeRemoteEntryAndReturnsToSettings() = diagnosticsRemoteScenario(tv = false)

    @Test fun diagnosticsTvUsesGroupedCardsAndRemoteReturn() = diagnosticsRemoteScenario(tv = true)

    private fun diagnosticsRemoteScenario(tv: Boolean) = fixture(tv, phoneLandscape = !tv) { _, closed, destructive ->
        val context = instrumentation.targetContext
        com.nikhil.niktv.data.AppDiagnosticCapture.setEnabled(context, false)
        com.nikhil.niktv.data.AppDiagnosticCapture.setSensitive(context, false)
        com.nikhil.niktv.data.AppDiagnosticCapture.clear(context)
        try {
            await("Playback category owns entry focus") { focused("Playback") }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Display & controls")
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Profiles & portals")
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Library & backup")
            move(KeyEvent.KEYCODE_DPAD_DOWN, "App & updates")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("App & updates has committed before entering its controls") { button("Check for updates on startup") != null }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            instrumentation.waitForIdleSync()
            for (step in 0 until 16) {
                if (focused("Diagnostics")) break
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                instrumentation.waitForIdleSync()
            }
            await("A single Diagnostics link is reachable from the App overview") { focused("Diagnostics") }
            assertNull("Capture controls belong to the child page", button("Capture logs"))
            NavigationAuditEvidence.capture("diagnostics-app-overview")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Diagnostics enters its first capture control") { focused("Capture logs") }
            assertDiagnosticRowsAreCompactAndAligned()
            NavigationAuditEvidence.capture("diagnostics-settings-compact")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Capture receives this application's own log records") {
                android.util.Log.w("NikTvCaptureFixture", "Synthetic playback HTTP 404 fixture-diagnostic-event")
                com.nikhil.niktv.data.AppDiagnosticCapture.report(context).contains("fixture-diagnostic-event")
            }
            await("Capturing does not replace the focused switch") { focused("Capture logs") }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Include URLs & credentials")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Sensitive switch remains focused after its state changes") {
                com.nikhil.niktv.data.AppDiagnosticCapture.sensitive(context) && focused("Include URLs & credentials")
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Sensitive capture can be turned off without leaving the row") {
                !com.nikhil.niktv.data.AppDiagnosticCapture.sensitive(context) && focused("Include URLs & credentials")
            }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "View logs")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Report enters its safe Close action") { focused("Close") && find("Diagnostic logs") != null }
            assertDiagnosticReportActionsVisible()
            move(KeyEvent.KEYCODE_DPAD_RIGHT, "Clear logs")
            move(KeyEvent.KEYCODE_DPAD_RIGHT, "Share report")
            NavigationAuditEvidence.capture("diagnostics-viewer-compact")
            key(KeyEvent.KEYCODE_BACK)
            await("Back restores the originating View logs row") { find("Diagnostic logs") == null && focused("View logs") }
            move(KeyEvent.KEYCODE_DPAD_UP, "Include URLs & credentials")
            move(KeyEvent.KEYCODE_DPAD_UP, "Capture logs")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Capture can stop") { !com.nikhil.niktv.data.AppDiagnosticCapture.enabled(context) }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Include URLs & credentials")
            move(KeyEvent.KEYCODE_DPAD_DOWN, "View logs")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Report reopens on Close") { focused("Close") }
            move(KeyEvent.KEYCODE_DPAD_RIGHT, "Clear logs")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Captured records can be cleared without losing the action") {
                !com.nikhil.niktv.data.AppDiagnosticCapture.report(context).contains("fixture-diagnostic-event") && focused("Clear logs")
            }
            key(KeyEvent.KEYCODE_BACK)
            await("Cleared report returns to View logs") { focused("View logs") && find("Diagnostic logs") == null }
            key(KeyEvent.KEYCODE_BACK)
            await("Child-page Back restores the Diagnostics overview link") { focused("Diagnostics") && button("Capture logs") == null }
            assertFalse(closed.get()); assertEquals(0, destructive.get())
        } finally {
            com.nikhil.niktv.data.AppDiagnosticCapture.setEnabled(context, false)
            com.nikhil.niktv.data.AppDiagnosticCapture.setSensitive(context, false)
            com.nikhil.niktv.data.AppDiagnosticCapture.clear(context)
        }
    }

    @Test fun diagnosticsPortraitUsesTheCategoryIndexAndGroupedCards() {
        org.junit.Assume.assumeTrue(instrumentation.targetContext.resources.configuration.smallestScreenWidthDp < 600)
        fixture(false, phonePortrait = true) { _, closed, destructive ->
            val context = instrumentation.targetContext
            com.nikhil.niktv.data.AppDiagnosticCapture.setEnabled(context, false)
            com.nikhil.niktv.data.AppDiagnosticCapture.setSensitive(context, false)
            try {
                await("Portrait starts at the real Settings category index") { button("App & updates") != null && button("Playback engine") == null }
                click("App & updates")
                await("Portrait App overview exposes its Diagnostics route") { button("Diagnostics") != null }
                assertNull("Capture paragraphs are not appended to the overview", button("Capture logs"))
                NavigationAuditEvidence.capture("diagnostics-phone-overview")
                click("Diagnostics")
                await("Grouped Diagnostics controls are visible") { button("Capture logs") != null && button("View logs") != null }
                assertDiagnosticRowsAreCompactAndAligned()
                assertNotNull(find("Up to 4 MB · This device only"))
                NavigationAuditEvidence.capture("diagnostics-phone-settings")
                click("View logs")
                await("Touch opens the report") { find("Diagnostic logs") != null }
                key(KeyEvent.KEYCODE_DPAD_LEFT)
                await("First remote use enters the safe Close action") { focused("Close") }
                assertDiagnosticReportActionsVisible()
                move(KeyEvent.KEYCODE_DPAD_RIGHT, "Clear logs")
                move(KeyEvent.KEYCODE_DPAD_LEFT, "Close")
                NavigationAuditEvidence.capture("diagnostics-phone-viewer")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Closing the report restores View logs") { focused("View logs") && find("Diagnostic logs") == null }
                key(KeyEvent.KEYCODE_BACK)
                await("Portrait child Back restores its originating link") { focused("Diagnostics") && button("Capture logs") == null }
                assertFalse(closed.get()); assertEquals(0, destructive.get())
            } finally {
                com.nikhil.niktv.data.AppDiagnosticCapture.setEnabled(context, false)
                com.nikhil.niktv.data.AppDiagnosticCapture.setSensitive(context, false)
                com.nikhil.niktv.data.AppDiagnosticCapture.clear(context)
            }
        }
    }

    @Test fun pendingUpdateOpensModernSheetFromTheRealSettingsEntry() = fixture(false) { _, closed, destructive ->
        offeredUpdate.value = UpdateInfo("999.0", "https://updates.fixture.invalid/NikTV.apk", totalBytes = 90L * 1024 * 1024)
        await("The real Settings entry opens the update sheet with its primary action focused") { focused("Download & Install") }
        assertNotNull(find("Update available"))
        assertNull(find("Storage permission is needed to save the update in Downloads/NikTV. Allow it and try again."))
        NavigationAuditEvidence.capture("modern-update-real-settings-entry")
        move(KeyEvent.KEYCODE_DPAD_RIGHT, "Update settings")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Save APK to Downloads")
        key(KeyEvent.KEYCODE_BACK)
        await("Back dismisses the update sheet without leaving Settings") { find("Update available") == null && (button("Playback engine") != null || button("Playback") != null) }
        assertFalse(closed.get())
        assertEquals(0, destructive.get())
    }

    @Test fun tvPickerAndNestedBackRestoreFocus() = fixture(true) { engine, closed, destructive ->
        await("Playback category has initial remote focus") { focused("Playback") }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        await("Rail Right enters the first row") { focused("Playback engine") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Current value is focused in the picker") { focused("Automatic", choice = true) }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Picker invokes the setting callback") { engine.get() == PlaybackEngine.MEDIA3 }
        await("Picker restores row focus") { focused("Playback engine") }
        assertFalse(closed.get())
        screenshot("settings-tv-compact.png")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Player media browser")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Default season")
        // Watching preferences may insert additional rows before this link.
        // Traverse with the remote without activating or changing those values.
        for (step in 0 until 12) {
            if (focused("Compatibility")) break
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            instrumentation.waitForIdleSync()
        }
        await("Compatibility link remains reachable") { focused("Compatibility") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Compatibility subpage opens") { button("Continue video if audio fails") != null }
        await("New subpage enters its first control") { focused("Continue video if audio fails") }
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores the originating link") { focused("Compatibility") }
        assertFalse("Nested Back must keep Settings open", closed.get())
        key(KeyEvent.KEYCODE_BACK)
        await("Root Back closes Settings") { closed.get() }
        assertEquals(0, destructive.get())
    }

    @Test fun tabletBackupRoutesAndExplicitAccountActions() = fixture(false) { _, closed, destructive ->
        click("Library & backup")
        click("Back up & restore")
        assertNull("Catalog cloud backup stays hidden", button("Catalog backup"))
        click("Device backup")
        await("Device backup actions stay available") { button("Export device backup") != null && button("Import device backup") != null }
        key(KeyEvent.KEYCODE_BACK)
        await("Touch Back returns to the backups page") { button("Device backup") != null && button("Backup destination") != null }
        click("Backup destination")
        await("Destination is a compact picker") { button("Save backups to") != null }
        screenshot("settings-tablet-destination.png")
        click("App & updates")
        click("Account & profile data")
        await("Account actions are explicit destinations") { button("User profiles") != null && button("GitHub account") != null }
        assertNull("Global app wipe stays absent", button("Clear all app data"))
        click("User profiles")
        await("User-profile action opens its own management screen") { accountNavigation.get() == "profiles" }
        click("GitHub account")
        await("GitHub action opens account management") { accountNavigation.get() == "account" }
        key(KeyEvent.KEYCODE_BACK)
        await("Back returns to App settings") { button("Account & profile data") != null }
        assertFalse(closed.get())
        assertEquals(0, destructive.get())
        click("Playback")
        screenshot("settings-tablet-compact.png")
    }

    @Test fun tabletDpadTraversesCategoriesPickersAndSingleStopSwitches() = fixture(false, phoneLandscape = true) { _, closed, destructive ->
        val runtimeTv = instrumentation.targetContext.isTvLikeDevice(instrumentation.targetContext.resources.configuration)
        val phoneControls = !runtimeTv && instrumentation.targetContext.resources.configuration.smallestScreenWidthDp < 600
        await("Playback category has initial focus") { focused("Playback") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Display & controls")
        assertNotNull("Moving rail focus alone must not replace the page", button("Playback engine"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        move(KeyEvent.KEYCODE_DPAD_RIGHT, "Modern menu search")
        if (runtimeTv) {
            assertNull("TV does not expose device brightness", button("Brightness"))
            assertNull("TV does not expose device rotation", button("Screen orientation"))
        } else {
            if (phoneControls) move(KeyEvent.KEYCODE_DPAD_DOWN, "On-screen D-pad")
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Brightness")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Brightness picker focuses its current value") { focused("System", choice = true) }
            key(KeyEvent.KEYCODE_BACK)
            await("Cancel restores the picker row") { focused("Brightness") }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Screen orientation")
        }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Keep screen awake")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Current screen-awake choice is focused") { focused("While NikTV is open", choice = true) }
        move(KeyEvent.KEYCODE_DPAD_UP, "During playback")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Selection returns to Keep screen awake") { focused("Keep screen awake") }
        assertNotNull(find("During playback"))
        move(KeyEvent.KEYCODE_DPAD_UP, if (runtimeTv) "Modern menu search" else "Screen orientation")
        move(KeyEvent.KEYCODE_DPAD_LEFT, "Display & controls")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Profiles & portals")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        move(KeyEvent.KEYCODE_DPAD_RIGHT, "Profile sync")
        // Existing fixture profiles may contribute rows between sync and connections.
        repeat(6) { if (!focused("Portal connections")) key(KeyEvent.KEYCODE_DPAD_DOWN) }
        await("Portal connections remains reachable after profile rows") { focused("Portal connections") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Connection")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Connection enters its first interactive row") { focused("Renew expired sessions automatically") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("OK toggles once") { reauthenticationChanges.get() == 1 }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Re-authenticate")
        move(KeyEvent.KEYCODE_DPAD_UP, "Renew expired sessions automatically")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Second OK toggles once again") { reauthenticationChanges.get() == 2 }
        key(KeyEvent.KEYCODE_BACK)
        await("Nested Back restores Connection") { focused("Connection") }
        move(KeyEvent.KEYCODE_DPAD_LEFT, "Profiles & portals")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Library & backup")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        move(KeyEvent.KEYCODE_DPAD_RIGHT, "Catalog updates")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Use local catalog first")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Search & refresh")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Search preferences enters its first control") { focused("Automatic provider search") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Torrent sources")
        // Notification support depends on Android version. Traverse the optional row.
        repeat(3) { if (!focused("Refresh cached lists after")) key(KeyEvent.KEYCODE_DPAD_DOWN) }
        await("Cache age remains reachable") { focused("Refresh cached lists after") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Initial category load")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Initial load picker focuses 14") { focused("14 items", choice = true) }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "28 items")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Initial-load callback and focus both update") { initialLoad.get() == 28 && focused("Initial category load") }
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores Browse refresh") { focused("Search & refresh") }
        screenshot("settings-tablet-dpad-library.png")
        assertFalse(closed.get())
        assertEquals(0, destructive.get())
    }

    @Test fun sourceSettingsRemainNestedAndReturnToTheOriginatingControl() = fixture(false, phoneLandscape = true) { _, closed, destructive ->
        await("Playback category has initial focus") { focused("Playback") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Display & controls")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Profiles & portals")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Library & backup")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        move(KeyEvent.KEYCODE_DPAD_RIGHT, "Catalog updates")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Use local catalog first")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Search & refresh")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Search mode receives entry focus") { focused("Automatic provider search") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Torrent sources")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Sources enters its Torrentio control without showing the keyboard") { focused("Torrentio") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Torrentio manifest URL")
        assertFalse(keyboardVisible())
        assertFalse(hasEditableField())
        screenshot("settings-tablet-sources.png")
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores the source link") { focused("Torrent sources") }
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores Search & refresh") { focused("Search & refresh") }
        assertFalse(closed.get())
        assertEquals(0, destructive.get())
    }

    @Test fun tabletDpadScrollsLongFormAndReturnsFromAccountActions() = fixture(false, phoneLandscape = true) { _, closed, destructive ->
        await("Playback category has initial focus") { focused("Playback") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Display & controls")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Profiles & portals")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Library & backup")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        move(KeyEvent.KEYCODE_DPAD_RIGHT, "Catalog updates")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Use local catalog first")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Search & refresh")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Storage")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Back up & restore")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Backups enters Device backup") { focused("Device backup") }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Backup destination")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Destination enters its picker") { focused("Save backups to") }
        // Only traverse fields: never edit credentials or start a backup.
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Backup device name")
        assertFalse("Row focus must not activate a keyboard input", hasEditableField())
        assertFalse("Row focus must keep the keyboard hidden", keyboardVisible())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("OK explicitly opens and focuses the editor") { hasEditableField(requireFocus = true) }
        await("OK explicitly opens the editor keyboard") { keyboardVisible() }
        screenshot("settings-tablet-edit-popup.png")
        if (instrumentation.targetContext.isTvLikeDevice(instrumentation.targetContext.resources.configuration)) {
            // Fire TV's native keyboard owns D-pad keys. Back dismisses that
            // window before the next arrow belongs to the application editor.
            assertEditableFocusAcrossImeDismissal(instrumentation) {
                key(KeyEvent.KEYCODE_BACK)
                await("Back dismisses the TV keyboard without closing the editor") { !keyboardVisible() && hasEditableField(requireFocus = true) }
            }
        }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Cancel")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Cancel restores the field row") { focused("Backup device name") && !hasEditableField() }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "GitHub username")
        assertFalse("Username focus must not open the keyboard", hasEditableField())
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Repository")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Personal access token (PAT)")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Backup password")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Automatic device backup")
        await("D-pad reaches the schedule below the long setup form") { focused("Automatic device backup") }
        await("Scrolled focus outline has clearance above system navigation") {
            val bounds = Rect().also { button("Automatic device backup")?.getBoundsInScreen(it) }
            bounds.top >= 0 && bounds.bottom in 1..(safeBottom.get() - 4)
        }
        screenshot("settings-tablet-dpad-scrolled.png")
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores Backup destination") { focused("Backup destination") }
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores Back up & restore") { focused("Back up & restore") }
        move(KeyEvent.KEYCODE_DPAD_LEFT, "Library & backup")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "App & updates")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        move(KeyEvent.KEYCODE_DPAD_RIGHT, "Check for updates on startup")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Check for updates")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Delete older update APKs")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Update preferences")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Account & profile data")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Account page enters User profiles") { focused("User profiles") }
        assertNull("Global app wipe stays absent", button("Clear all app data"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Remote opens User profiles explicitly") { accountNavigation.get() == "profiles" }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "GitHub account")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Remote opens GitHub account explicitly") { accountNavigation.get() == "account" }
        assertEquals("Account navigation never clears local data", 0, destructive.get())
        key(KeyEvent.KEYCODE_BACK)
        await("Back restores Account & profile data") { focused("Account & profile data") }
        assertFalse(closed.get())
    }

    @Test fun tabletDpadReachesCleanupWithRestrictedStorage() = fixture(
        tv = false,
        cleanup = DownloadedApkCleanup(0, 0, folderAccessRequired = true),
    ) { _, _, _ ->
        click("App & updates")
        await("Installer cleanup shows the storage state") { find("Allow file access to manage older installers") != null }
        instrumentation.setInTouchMode(false)
        await("The update check accepts D-pad focus") {
            val action = button("Check for updates")
            focused("Check for updates") || action?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true
        }
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Delete older update APKs")
        screenshot("settings-tablet-update-cleanup.png")
        move(KeyEvent.KEYCODE_DPAD_DOWN, "Update preferences")
    }

    private fun hasEditableField(requireFocus: Boolean = false): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 29) return activeCompose { nodes -> nodes.any {
            it.config.getOrNull(SemanticsActions.SetText) != null &&
                (!requireFocus || it.config.getOrNull(SemanticsProperties.Focused) == true)
        } }
        fun walk(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.isEditable && (!requireFocus || node.isFocused)) return true
            return (0 until node.childCount).any { walk(node.getChild(it)) }
        }
        return walk(activeRoot())
    }

    @Test fun tabletProfileFieldsOnlyEditAfterExplicitActivation() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        instrumentation.setInTouchMode(false)
        val host = instrumentation.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val saves = AtomicInteger()
        try {
            instrumentation.runOnMainSync { host.setContent {
                val entries = remember { SettingsFocusEntries() }
                val profile = remember { PortalProfile("Profile fixture", "https://settings.invalid", "00:11:22:33:44:55") }
                LaunchedEffect(Unit) { repeat(60) { withFrameNanos { }; if (host.hasWindowFocus() && entries.requestFirst()) return@LaunchedEffect } }
                MaterialTheme(colorScheme = NikColors) { CompositionLocalProvider(LocalSettingsFocusEntries provides entries) {
                    PortalConnectionEditor(profile, false, { saves.incrementAndGet() }, {}, {})
                } }
            } }
            await("Portal name row takes focus") { focused("Portal name") }
            assertFalse("Profile focus must not open an input", hasEditableField())
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Portal URL")
            assertFalse("Portal URL focus must not open an input", hasEditableField())
            move(KeyEvent.KEYCODE_DPAD_UP, "Portal name")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Explicit OK opens profile editor input") { hasEditableField(requireFocus = true) }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Cancel")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Cancel restores profile row focus") { focused("Portal name") && !hasEditableField() }
            assertEquals(0, saves.get())
        } finally { instrumentation.runOnMainSync { host.finish() } }
    }

    @Test fun profileParentalControlsRequirePinAndKeepVisibilityLocalToTheProfile() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val previousAccount = users.selectedAccount.value
        val previousViewer = users.selectedScope.value
        val account = "90000007319"
        val (profile, other) = runBlocking {
            users.selectAccount(account)
            users.createProfile("Parental fixture") to users.createProfile("Other fixture")
        }
        val owner = UserScope(account, profile.id)
        val otherOwner = UserScope(account, other.id)
        val toggle = "Show sensitive IPTV categories"
        val pin = "7319"
        ParentalControls.setPin(context, pin)
        try {
            fixture(tv = false, parental = true) { _, _, _ ->
                click("Profiles & portals")
                click(profile.name)
                click("Parental controls")
                await("Profile parental options are displayed") { button(toggle) != null }
                assertFalse(ParentalControls.policy(context, owner).showSensitiveIptv)
                assertTrue(ParentalControls.policy(context, owner).protectionEnabled)
                click(toggle)
                await("PIN prompt opens") { find("Enter parental PIN") != null }
                await("The first PIN prompt focuses its field") { focusedPinField() != null }
                assertFalse(keyboardVisible())
                key(KeyEvent.KEYCODE_BACK)
                await("Cancel leaves the profile setting off") { find("Enter parental PIN") == null && button(toggle) != null }
                assertFalse(ParentalControls.policy(context, owner).showSensitiveIptv)
                click(toggle)
                await("PIN field receives focus") { focusedPinField() != null }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Explicit activation shows the keyboard") { keyboardVisible() }
                instrumentation.sendStringSync(pin)
                await("Correct PIN enables visibility for the edited profile only") {
                    ParentalControls.policy(context, owner).showSensitiveIptv && find("Enter parental PIN") == null
                }
                await("Focus returns to the setting that opened the PIN prompt") { focused(toggle) }
                assertFalse(ParentalControls.policy(context, otherOwner).showSensitiveIptv)
                assertFalse(ParentalControls.unlocked(context, owner))
                screenshot("settings-profile-parental.png")
            }
        } finally {
            runBlocking {
                users.deleteProfile(profile.id)
                users.deleteProfile(other.id)
                if (previousAccount == null) users.disconnect() else users.selectAccount(previousAccount)
                previousViewer?.let { users.selectProfile(it.profileId) }
            }
        }
    }

    @Test fun tabletPinFocusKeepsKeyboardHiddenUntilOk() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val automation = instrumentation.uiAutomation
        val originalFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        fun keyboardVisible() = visibleImeWindowRoot(instrumentation) != null
        instrumentation.setInTouchMode(false)
        val host = instrumentation.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val cancelled = AtomicBoolean()
        try {
            instrumentation.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                var pin by remember { mutableStateOf("") }
                var open by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    NikTvPrimaryActionButton(onClick = { open = true }) { androidx.compose.material3.Text("Open PIN") }
                }
                if (open) ParentalPinDialog("PIN fixture", pin, { pin = it }, null,
                    { open = false; cancelled.set(true) }, {})
            } } }
            click("Open PIN")
            await("PIN fixture opens") { find("PIN fixture") != null }
            await("PIN input receives focus") {
                focusedPinField() != null
            }
            instrumentation.waitForIdleSync()
            assertFalse("PIN focus must not open the keyboard", keyboardVisible())
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK explicitly opens the PIN keyboard") { keyboardVisible() }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Cancel")
            await("Moving to Cancel hides the keyboard") { !keyboardVisible() }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up returns to the read-only PIN input") {
                focusedPinField() != null
            }
            assertFalse("Returning focus must keep the keyboard hidden", keyboardVisible())
            val bounds = Rect().also {
                requireNotNull(focusedPinField()).getBoundsInScreen(it)
            }
            val downAt = SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val event = android.view.MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action,
                    bounds.centerX().toFloat(), bounds.centerY().toFloat(), 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
            }
            await("Touch explicitly opens the PIN keyboard") { keyboardVisible() }
            move(KeyEvent.KEYCODE_DPAD_DOWN, "Cancel")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("D-pad cancels PIN entry") { cancelled.get() }
        } finally {
            instrumentation.runOnMainSync { host.finish() }
            automation.serviceInfo = automation.serviceInfo.apply { flags = originalFlags }
        }
    }
}
