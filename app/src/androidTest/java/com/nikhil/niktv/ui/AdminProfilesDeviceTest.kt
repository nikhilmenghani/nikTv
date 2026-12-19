package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Choreographer
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

/** Isolated synthetic account; no token, portal or provider request is used. */
class AdminProfilesDeviceTest {
    @Test fun adminUpdatesApplyAcrossEnabledProfilesAndSurviveSync() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val manager = AccountSyncManager.get(context)
        val oldAccount = users.selectedAccount.value
        val oldScope = users.selectedScope.value
        val oldPullOnly = manager.manualPullOnly.value
        val account = "991219" + SystemClock.elapsedRealtime()
        val (parent, child) = runBlocking(Dispatchers.IO) {
            manager.requestManualPullOnly(true).join()
            users.selectAccount(account)
            val parent = users.createProfile("Parent")
            val child = users.createProfile("Viewer")
            users.setProfileEnabled(parent.id, true)
            users.setProfileEnabled(child.id, true)
            users.updateProfile(parent, adminEnforcement = false)
            users.selectProfile(parent.id)
            parent to child
        }
        check(ProfileAdministration.unlock(account, "2564"))
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { AdminProfilesScreen {} } } }
            activate("Manage Viewer")
            await("Admin can configure updates") { find("Enforce updates") != null }
            assertTrue(action("Show on this device").performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Visibility receives input focus") { nativeAction("Show on this device", requiresFocus = true) }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Visibility Down reaches update policy") { nativeAction("Enforce updates", requiresFocus = true) }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Updates switched on") { action("Enforce updates").isChecked }
            NavigationAuditEvidence.capture("admin-enforce-updates")
            activate("Save changes")
            await("Saved policy returns to profiles") { find("Admin profiles") != null }
            activate("Manage Viewer")
            await("Saved policy is checked") { find("Enforce updates") != null && action("Enforce updates").isChecked }
            activate("Enforce updates")
            activate("Save changes")
            await("Optional policy returns to profiles") { find("Admin profiles") != null }
            runBlocking(Dispatchers.IO) {
                suspend fun policy(default: Boolean) = managedUpdateEnforcement(
                    users.profiles.first().filter { it.id in users.enabledProfileIds(account) }, default)
                assertFalse(requireNotNull(managedUpdateEnforcement(emptyList(), true)))
                assertNull(managedUpdateEnforcement(listOf(parent, child), true))
                assertTrue(requireNotNull(managedUpdateEnforcement(listOf(parent.copy(enforceUpdates = false), child), true)))
                assertFalse(requireNotNull(policy(true)))
                val saved = users.snapshot(account).single { it.collection == "profile" && it.recordId == child.id }
                // A remote Admin changes the policy while the other profile is watching.
                val update = saved.copy(payload = UserSyncStore.json.encodeToString(UserProfile.serializer(), child.copy(enforceUpdates = true)),
                    revision = saved.revision + 100, mutationId = "policy-on")
                users.merge(account, listOf(update))
                assertTrue(requireNotNull(policy(false)))
                assertEquals(parent.id, users.selectedScope.value?.profileId)
                users.updateProfile(child.copy(name = "New name", enforceUpdates = false))
                assertTrue(requireNotNull(policy(false)))
                users.merge(account, listOf(update.copy(revision = update.revision + 100, mutationId = "legacy-edit",
                    payload = UserSyncStore.json.encodeToString(UserProfile.serializer(), child))))
                assertTrue(requireNotNull(policy(false)))
                users.setProfileEnabled(child.id, false)
                assertFalse(requireNotNull(policy(true)))
                users.setProfileEnabled(child.id, true)
                assertTrue(requireNotNull(policy(false)))
                users.deleteProfile(child.id)
                assertFalse(requireNotNull(policy(true)))
            }
            ProfileAdministration.lock()
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                ProfileSetupEditor(parent, onDismiss = {}, onSave = {}, onDelete = null,
                    load = { ProfileSetupStore.load(context, parent) })
            } } }
            await("Ordinary viewer can edit layout") { find("App layout") != null }
            assertFalse("Ordinary viewer cannot edit update policy", nativeAction("Enforce updates"))
            assertNull(find("Enforce updates"))
        } finally {
            ins.runOnMainSync { host.finish() }
            ProfileAdministration.lock()
            runBlocking(Dispatchers.IO) {
                if (users.selectedAccount.value == account) {
                    users.profiles.first().filter { it.id == parent.id || it.id == child.id }.forEach { users.deleteProfile(it.id) }
                }
                if (oldAccount != null) users.selectAccount(oldAccount) else users.disconnect()
                oldScope?.let { users.selectProfile(it.profileId) }
                manager.requestManualPullOnly(oldPullOnly).join()
            }
        }
    }
    @Test fun managingScrolledProfileReturnsToItsOwnRowWithoutHeaderFocus() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val manager = AccountSyncManager.get(context)
        val oldAccount = users.selectedAccount.value
        val oldPullOnly = manager.manualPullOnly.value
        val account = "9912090024"
        val profiles = runBlocking(Dispatchers.IO) {
            manager.requestManualPullOnly(true).join()
            users.selectAccount(account)
            val existing = users.profiles.first()
            repeat(20) { index ->
                val name = "Return fixture ${index.toString().padStart(2, '0')}"
                if (existing.none { it.name == name }) users.createProfile(name)
            }
            users.profiles.first().filter { it.name.startsWith("Return fixture ") }
        }
        check(ProfileAdministration.unlock(account, "2564"))
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        fun roots(view: View): List<ViewRootForTest> = buildList {
            if (view is ViewRootForTest) add(view)
            if (view is ViewGroup) repeat(view.childCount) { addAll(roots(view.getChildAt(it))) }
        }
        fun focusedOnMain(): String? = roots(host.window.decorView).asSequence()
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).asSequence() }
            .firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
            ?.let { node -> (node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString("|") }
        fun focused(): String? {
            var label: String? = null
            ins.runOnMainSync { label = focusedOnMain() }
            return label
        }
        fun request(label: String) {
            ins.runOnMainSync {
                val node = roots(host.window.decorView).asSequence()
                    .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).asSequence() }
                    .first { label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                check(node.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() == true)
            }
        }
        fun settledBounds(label: String): android.graphics.Rect {
            var bounds = android.graphics.Rect().also(action(label)::getBoundsInScreen)
            var stableSince = SystemClock.uptimeMillis()
            await("$label finishes scrolling") {
                val current = android.graphics.Rect().also(action(label)::getBoundsInScreen)
                if (current != bounds) { bounds = current; stableSince = SystemClock.uptimeMillis() }
                SystemClock.uptimeMillis() - stableSince >= 350
            }
            return bounds
        }
        val frames = java.util.Collections.synchronizedList(mutableListOf<String>())
        var recording = false
        val observer = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!recording) return
                focusedOnMain()?.let { frames += it }
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { AdminProfilesScreen {} } } }
            await("Admin page is ready") { find("Admin profiles") != null && find("Manage ${profiles.first().name}") != null }
            request("Manage ${profiles.first().name}")
            val target = "Manage ${profiles[15].name}"
            repeat(15) { index ->
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                val next = "Manage ${profiles[index + 1].name}"
                await("D-pad reaches the next row: $next") { focused()?.contains(next) == true }
            }
            await("D-pad reaches a profile below the first viewport") { focused()?.contains(target) == true }
            val before = settledBounds(target)
            assertTrue("First row is scrolled out", find("Manage ${profiles.first().name}")?.isVisibleToUser != true)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Existing profile opens in the editor") { find("Manage profile") != null && find("Display name") != null }
            ins.runOnMainSync { recording = true; Choreographer.getInstance().postFrameCallback(observer) }
            key(KeyEvent.KEYCODE_BACK)
            await("Back returns directly to the same Manage action") { find("Admin profiles") != null && focused()?.contains(target) == true }
            val after = settledBounds(target)
            assertEquals("Admin list viewport is preserved", before, after)
            ins.waitForIdleSync()
            ins.runOnMainSync { recording = false; Choreographer.getInstance().removeFrameCallback(observer) }
            assertFalse("Return must not paint Add profile focus: $frames", frames.any { it.contains("Add profile") })
            NavigationAuditEvidence.capture("admin-scrolled-profile-return")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Reopening Manage works") { find("Manage profile") != null && find("Display name") != null }
            // A save/sync can reorder this same UUID while its editor owns focus.
            runBlocking(Dispatchers.IO) { users.updateProfile(profiles[15].copy(name = "AAA moved return fixture")) }
            frames.clear()
            ins.runOnMainSync { recording = true; Choreographer.getInstance().postFrameCallback(observer) }
            key(KeyEvent.KEYCODE_BACK)
            await("A renamed profile returns to its moved row") {
                find("Admin profiles") != null && focused()?.contains("Manage AAA moved return fixture") == true
            }
            ins.runOnMainSync { recording = false; Choreographer.getInstance().removeFrameCallback(observer) }
            assertFalse("Moved-row return must not paint Add profile focus: $frames", frames.any { it.contains("Add profile") })
            NavigationAuditEvidence.capture("admin-renamed-profile-return")
        } finally {
            ins.runOnMainSync { recording = false; Choreographer.getInstance().removeFrameCallback(observer); host.finish() }
            ProfileAdministration.lock()
            runBlocking(Dispatchers.IO) {
                oldAccount?.let { users.selectAccount(it) }
                manager.requestManualPullOnly(oldPullOnly).join()
            }
        }
    }
    @Test fun compactPanelUnlocksOnFourthDigitAndKeepsButtonsEqual() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val manager = AccountSyncManager.get(context)
        val oldAccount = users.selectedAccount.value
        val oldPullOnly = manager.manualPullOnly.value
        val profiles = runBlocking(Dispatchers.IO) {
            manager.requestManualPullOnly(true).join()
            users.selectAccount("9912081357")
            users.initializeDefaults("9912081357")
            users.setAdminVerifier(ProfilePin.create("1357"))
            users.profiles.first()
        }
        ProfileAdministration.lock()
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                UserProfilesScreen(profiles, AccountSyncState(accountId = "9912081357", initialized = true), null,
                    onSelect = {}, onDelete = {}, onAccount = {}, onSync = {}, allProfiles = profiles)
            } } }
            openAdminFromLogo()
            digits("0000")
            await("Incorrect PIN submits automatically") { find("Incorrect Admin PIN") != null }
            assertFalse(ProfileAdministration.allowed("9912081357"))
            digits("135")
            assertNull("Three digits must not unlock", find("Admin profiles"))
            digits("7")
            await("Fourth digit opens Admin without OK") { find("Admin profiles") != null && find("Add profile") != null }
            val labels = listOf("Add profile", "Sync now", "Done") +
                listOf("Manage ${profiles.first().name}", "Password for ${profiles.first().name}", "Delete ${profiles.first().name}")
            val sizes = labels.map { label -> android.graphics.Rect().also(action(label)::getBoundsInScreen) }
            val first = sizes.first()
            sizes.forEach {
                assertTrue("Equal action width: $sizes", kotlin.math.abs(first.width() - it.width()) <= 2)
                assertTrue("Equal action height: $sizes", kotlin.math.abs(first.height() - it.height()) <= 2)
            }
            assertTrue(action("Add profile").performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            ins.waitForIdleSync()
            assertTrue("D-pad reaches Sync", action("Sync now").isFocused)
            NavigationAuditEvidence.capture("compact-admin-panel")
            activate("Manage ${profiles.first().name}")
            await("Compact profile editor") { find("Slate profile color") != null }
            val colors = listOf("Red", "Blue", "Green", "Purple", "Teal", "Orange", "Pink", "Indigo", "Cyan", "Gold", "Coral", "Slate")
            fun swatch(label: String): AccessibilityNodeInfo {
                var node = requireNotNull(find("$label profile color"))
                while (!node.isFocusable && node.parent != null) node = node.parent
                return node
            }
            val swatches = colors.map { android.graphics.Rect().also(swatch(it)::getBoundsInScreen) }
            assertTrue("Equal compact swatches", swatches.all { it.width() == swatches.first().width() && it.height() == swatches.first().height() })
            activate("Teal profile color")
            await("Chosen color is indicated") {
                val check = find("✓") ?: return@await false
                val mark = android.graphics.Rect().also(check::getBoundsInScreen)
                android.graphics.Rect().also(swatch("Teal")::getBoundsInScreen).contains(mark)
            }
            assertTrue(swatch("Teal").performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("D-pad reaches adjacent color") { action("Orange profile color").isFocused }
            NavigationAuditEvidence.capture("compact-profile-editor")
        } finally {
            ProfileAdministration.lock()
            ins.runOnMainSync { host.finish() }
            runBlocking(Dispatchers.IO) {
                oldAccount?.let { users.selectAccount(it) }
                manager.requestManualPullOnly(oldPullOnly).join()
            }
        }
    }
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    /** Profile tiles match key-up to key-down; preserve one physical gesture. */
    private fun key(code: Int) {
        val down = SystemClock.uptimeMillis()
        fun event(action: Int) = KeyEvent(down, SystemClock.uptimeMillis(), action, code, 0,
            0, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, android.view.InputDevice.SOURCE_DPAD)
        ins.sendKeySync(event(KeyEvent.ACTION_DOWN))
        ins.sendKeySync(event(KeyEvent.ACTION_UP))
    }
    private fun openAdminFromLogo() {
        await("Hidden Admin logo is available") { find("NikTV") != null }
        var logo = requireNotNull(find("NikTV"))
        while (!logo.isFocusable && logo.parent != null) logo = logo.parent
        assertTrue("The Admin logo can receive remote focus", logo.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        val down = SystemClock.uptimeMillis()
        fun event(action: Int) = KeyEvent(down, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_DPAD_CENTER, 0,
            0, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, android.view.InputDevice.SOURCE_DPAD)
        ins.sendKeySync(event(KeyEvent.ACTION_DOWN))
        try {
            val until = SystemClock.uptimeMillis() + ADMIN_HOLD_MILLIS + 4000
            while (find("Admin access") == null && SystemClock.uptimeMillis() < until) Thread.sleep(100)
        } finally { ins.sendKeySync(event(KeyEvent.ACTION_UP)) }
        await("Holding the logo opens the Admin keypad ready for input") {
            if (android.os.Build.VERSION.SDK_INT in 29..32) nativeAction("1", requiresFocus = true)
            else find("Admin access") != null && find("1") != null && action("1").isFocused
        }
    }
    private fun find(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        return visit(ins.uiAutomation.rootInActiveWindow)
    }
    private fun await(message: String, timeoutMillis: Long = 10_000L, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMillis
        while (SystemClock.uptimeMillis() < end) { if (check()) return; Thread.sleep(50) }
        NavigationAuditEvidence.capture("profile-settings-failure-$message")
        fail(message)
    }
    private fun action(label: String): AccessibilityNodeInfo {
        var node = requireNotNull(find(label)) { "Missing $label" }
        while (!node.isClickable) node = requireNotNull(node.parent)
        return node
    }
    private fun setDisplayName(value: String) {
        fun firstInput(): AccessibilityNodeInfo? {
            fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.className == "android.widget.EditText") return node
                for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
                return null
            }
            return visit(ins.uiAutomation.rootInActiveWindow)
        }
        val node = requireNotNull(firstInput())
        if (ins.targetContext.isTvLikeDevice(ins.targetContext.resources.configuration)) {
            assertTrue("Name field accepts remote focus", node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        } else {
            val rect = android.graphics.Rect().also(node::getBoundsInScreen)
            val now = SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val event = android.view.MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, rect.centerX().toFloat(), rect.centerY().toFloat(), 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue(ins.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
            }
        }
        await("Name editor activated") { firstInput()?.isEditable == true }
        assertTrue(requireNotNull(firstInput()).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        key(KeyEvent.KEYCODE_BACK)
    }
    private fun digits(value: String) { value.forEach { key(KeyEvent.KEYCODE_0 + (it - '0')) } }
    /** Fire OS can retain outgoing AX actions; use the active composed owner. */
    private fun nativeAction(label: String, invoke: Boolean = false, requiresFocus: Boolean = false): Boolean {
        var accepted = false
        ins.runOnMainSync {
            var click: (() -> Boolean)? = null
            fun visit(view: View) {
                if (click != null) return
                if (view is ViewRootForTest) {
                    val node = view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { n ->
                        (label in n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }) &&
                            n.config.getOrNull(SemanticsProperties.Disabled) == null &&
                            (!requiresFocus || n.config.getOrNull(SemanticsProperties.Focused) == true) &&
                            n.config.getOrNull(SemanticsActions.OnClick)?.action != null
                    }
                    click = node?.config?.getOrNull(SemanticsActions.OnClick)?.action
                }
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
            accepted = click?.let { if (invoke) it() else true } == true
        }
        return accepted
    }
    private fun activate(label: String) {
        if (android.os.Build.VERSION.SDK_INT in 29..32) {
            await("Fresh enabled action $label") { nativeAction(label) }
            assertTrue(nativeAction(label, invoke = true))
        } else {
            await("Fresh enabled action $label") { find(label) != null && action(label).isEnabled }
            assertTrue(action(label).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        ins.waitForIdleSync()
    }
    @Test fun regularSettingsAllowVisibilityAndPortalConfigurationWithoutAdmin() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val manager = AccountSyncManager.get(context)
        val oldAccount = users.selectedAccount.value
        val oldOwner = users.selectedScope.value
        val oldPullOnly = manager.manualPullOnly.value
        val viewer = runBlocking(Dispatchers.IO) {
            manager.requestManualPullOnly(true).join()
            users.selectAccount("9912031155")
            users.createProfile("Configurable viewer")
        }
        val owner = UserScope("9912031155", viewer.id)
        val portal = com.nikhil.niktv.model.PortalProfile("Settings fixture", "https://user-settings.invalid", "00:11:22:33:44:55")
        runBlocking(Dispatchers.IO) { ProfileStore(context).saveConnection(portal) }
        ProfileAdministration.lock()
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        fun pick(label: String) {
            // Android only exposes visible descendants of the scrollable settings pane.
            // Reveal a lower option instead of treating a scrolled-out row as absent.
            fun scrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                    node ?: return null
                    val bounds = android.graphics.Rect().also(node::getBoundsInScreen)
                    val width = context.resources.displayMetrics.widthPixels
                    if (node.isScrollable && bounds.right > width * .6 && bounds.width() > width * .5) return node
                    for (index in 0 until node.childCount) scrollable(node.getChild(index))?.let { return it }
                    return null
            }
            // Wait for each animated scroll before issuing another. A queued scroll
            // can otherwise detach the row between finding it and requesting focus.
            fun reveal(direction: Int) {
                repeat(12) {
                    if (find(label) != null) return
                    val pane = scrollable(ins.uiAutomation.rootInActiveWindow) ?: return
                    if (pane.actionList.none { it.id == direction } || !pane.performAction(direction)) return
                    SystemClock.sleep(420)
                    ins.waitForIdleSync()
                }
            }
            reveal(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            reveal(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            await("Available settings action $label") { find(label) != null }
            action(label).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            SystemClock.sleep(350)
            await("D-pad can focus $label") {
                find(label) != null && runCatching {
                    val target = action(label)
                    target.isFocused || target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                }.getOrDefault(false)
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            ins.waitForIdleSync()
        }
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { androidx.compose.material3.MaterialTheme(colorScheme = NikColors) {
                val updates = remember { SettingsUpdateStreams(kotlinx.coroutines.flow.MutableStateFlow(com.nikhil.niktv.update.UpdateDownloadState.Idle),
                    kotlinx.coroutines.flow.MutableStateFlow<com.nikhil.niktv.update.UpdateInfo?>(null), kotlinx.coroutines.flow.MutableStateFlow(false),
                    kotlinx.coroutines.flow.MutableStateFlow(false), kotlinx.coroutines.flow.MutableStateFlow(com.nikhil.niktv.update.UpdatePackage.AUTO), { null }) }
                CompositionLocalProvider(LocalSettingsUpdateStreams provides updates,
                    androidx.compose.material3.LocalContentColor provides NikColors.onBackground) {
                    ModernSettingsScreen(state = NikTvState(restoring = false, savedProfile = portal, profiles = listOf(portal)), closeSettings = {},
                        reauthenticate = {}, editProfile = {}, addProfile = {}, exportBackup = {}, importBackup = {}, importBackupContent = {},
                        switchProfile = {}, removeProfile = {}, setPreconfiguredProfileEnabled = { _, _ -> }, logout = {}, setCacheIntervalMinutes = {},
                        setInitialCatalogItems = {}, setPlayerControlsTimeoutSeconds = {}, setKeepAwakeOnlyDuringPlayback = {}, setAutomaticReauthentication = {},
                        setPlaybackEngine = {}, setSeriesStartSeason = {}, setBrowseLayout = {}, openCategoryManager = {})
                }
            } } }
            pick("Profiles & portals")
            pick("Configurable viewer")
            await("Regular user sees visibility settings") { find("Show and sync on this device") != null }
            assertFalse(ProfileAdministration.allowed(owner.accountId))
            pick("Show and sync on this device")
            await("User can enable an existing profile") { viewer.id in users.enabledProfileIds(owner.accountId) && action("Show and sync on this device").isChecked }
            assertTrue("Visibility toggle retains focus", action("Show and sync on this device").isFocused)
            NavigationAuditEvidence.capture("regular-profile-visibility-focused")
            pick("Show and sync on this device")
            await("User can disable the same profile") { viewer.id !in users.enabledProfileIds(owner.accountId) }
            pick("Sports")
            await("User can disable profile portal access") { !ProfilePortalAccess.sportsAllowed(ProfilePortalAccess.hidden(context, owner)) }
            pick("Sports")
            await("User can enable profile portal access") { ProfilePortalAccess.sportsAllowed(ProfilePortalAccess.hidden(context, owner)) && action("Sports").isChecked }
            NavigationAuditEvidence.capture("regular-profile-portal-settings-focused")
            pick("Edit profile")
            await("Existing profile editor opens without Admin") { find("Display name") != null }
            assertNull("Existing profile editor hides Delete", find("Delete profile"))
            assertNull("Editor does not offer profile creation", find("Create & open"))
            pick("Next")
            await("Regular user can save existing settings") { find("Save changes") != null }
            pick("Save changes")
            await("Save returns to profile settings") { find("Show and sync on this device") != null && find("Save changes") == null }
            assertEquals("Settings cannot create another profile", setOf(viewer.id), runBlocking { users.profiles.first().mapTo(mutableSetOf()) { it.id } })
            // Viewer portal switches are editable, shared credentials are Admin-only.
            assertNull(find("Portal connections"))
            assertNull(find("Configure portal"))
            assertNull(find("Add profile"))
            assertFalse(ProfileAdministration.allowed(owner.accountId))
            NavigationAuditEvidence.capture("regular-portal-access")
        } finally {
            ins.runOnMainSync { host.finish() }
            runBlocking(Dispatchers.IO) {
                users.deleteProfile(viewer.id)
                oldAccount?.let { users.selectAccount(it) }
                oldOwner?.let { runCatching { users.selectProfile(it.profileId) } }
                manager.requestManualPullOnly(oldPullOnly).join()
            }
            ProfileAdministration.lock()
        }
    }

    @Test fun enabledChooserDoesNotExposeOtherProfilesOrManagement() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        ProfileAdministration.lock()
        val people = listOf(UserProfile("visible-one", "Enabled viewer"), UserProfile("hidden-one", "Disabled viewer"), UserProfile("remote-one", "New remote viewer"))
        val enabled = mutableStateOf(setOf("visible-one"))
        val selected = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val ids = profileChooserIds(people, enabled.value)
                UserProfilesScreen(people.filter { it.id in ids }, AccountSyncState(accountId = "visibility-fixture", initialized = true), null,
                    onSelect = { selected.set(it.id) }, onDelete = { fail("Regular chooser cannot delete") },
                    onSave = { _, _, _, _, _ -> fail("Regular chooser cannot create") }, onAccount = {}, onSync = {}, allProfiles = people)
            } } }
            await("Enabled viewer is visible") { find("Enabled viewer") != null }
            for (label in listOf("Disabled viewer", "New remote viewer", "Add profile", "Manage profiles", "Manage profile", "Delete profile")) assertNull(label, find(label))
            val viewer = action("Enabled viewer")
            assertTrue(viewer.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("D-pad selects existing viewer") { selected.get() == "visible-one" }
            assertEquals(setOf("visible-one"), enabled.value)
            assertTrue(action("Enabled viewer").performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
            ins.waitForIdleSync()
            assertNull("Hold does not expose management", find("Manage profile"))
            assertNull("Hold does not expose deletion", find("Delete profile"))
            NavigationAuditEvidence.capture("regular-enabled-profile-chooser")
            ins.runOnMainSync { enabled.value = emptySet() }
            await("Disabled viewer disappears") { find("Enabled viewer") == null }
            assertNotNull(find("Enable a profile in Settings to show it here."))
            assertNull(find("Add profile"))
        } finally { ProfileAdministration.lock(); ins.runOnMainSync { host.finish() } }
    }

    @Test fun regularChooserHasOnlyLoadingAndAdminPinOpensTheManagementPanel() {
        val context = ins.targetContext
        require(context.packageName.endsWith(".regression"))
        val users = UserSyncStore.get(context)
        val profiles = runBlocking(Dispatchers.IO) {
            users.selectAccount("99001188"); users.initializeDefaults("99001188")
            AccountSyncManager.get(context).requestManualPullOnly(true).join()
            users.setAdminVerifier(ProfilePin.create("1357"))
            users.profiles.first()
        }
        ProfileAdministration.lock()
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                val currentProfiles by users.profiles.collectAsState(initial = profiles)
                UserProfilesScreen(currentProfiles, AccountSyncState(accountId = "99001188", initialized = true), null,
                    onSelect = {}, onDelete = { fail("Regular chooser cannot delete") }, onAccount = {}, onSync = {},
                    allProfiles = currentProfiles)
            } } }
            await("The regular chooser has the hidden Admin logo") { find("NikTV") != null }
            assertNull("Admin is not exposed as a regular viewing profile", find("Admin"))
            assertNull("Create is not a regular chooser action", find("Add profile"))
            assertNull("Manage is not a regular chooser action", find("Manage profiles"))
            openAdminFromLogo()
            for (digit in "0000") key(KeyEvent.KEYCODE_0 + (digit - '0'))
            await("Wrong PIN cannot authorize Admin") { find("Incorrect Admin PIN") != null }
            assertFalse(ProfileAdministration.allowed("99001188"))
            digits("1357")
            await("Admin panel is authorized") { find("Admin profiles") != null && find("Add profile") != null }
            assertTrue(ProfileAdministration.allowed("99001188"))
            NavigationAuditEvidence.capture("admin-profiles-panel")
            activate("Add profile")
            await("Admin can create through shared setup") { find("Display name") != null }
            assertNotNull("New profile defaults to General", find("General"))
            setDisplayName("Admin created viewer")
            activate("Next")
            await("Portal setup is visible") { find("Sports") != null }
            if (!action("Sports").isChecked) activate("Sports")
            // Editing the name used a real touchscreen tap. Return to remote mode
            // before checking the keypad's directional entry target.
            ins.setInTouchMode(false)
            activate("Create & open")
            await("Create sets a profile PIN using the keypad") { find("Set password for Admin created viewer") != null }
            await("The PIN keypad owns its native input window before typing") {
                if (android.os.Build.VERSION.SDK_INT in 29..32) nativeAction("1", requiresFocus = true)
                else find("1") != null && action("1").isFocused
            }
            digits("1357"); activate("Next")
            await("PIN keypad advances to confirmation before more digits") {
                if (android.os.Build.VERSION.SDK_INT in 29..32) nativeAction("OK") else find("OK") != null
            }
            digits("1357")
            val saveStarted = SystemClock.elapsedRealtime()
            activate("Set password")
            try {
                await("New person is persisted with a distinct identity", timeoutMillis = 30_000L) { runBlocking(Dispatchers.IO) {
                    users.profiles.first().any { it.name == "Admin created viewer" && it.id !in profiles.map { old -> old.id } }
                } }
            } finally {
                ins.sendStatus(2, android.os.Bundle().apply {
                    putString("stream", "\nAdmin asynchronous PIN/profile save awaited ${SystemClock.elapsedRealtime() - saveStarted} ms\n")
                })
            }
            val created = runBlocking(Dispatchers.IO) { users.profiles.first().first { it.name == "Admin created viewer" } }
            assertEquals("1357", created.adminPinValue)
            assertEquals(UserProfileType.GENERAL, created.type)
            assertEquals("", created.avatar)
            await("Admin creation stays in management") { find("Admin profiles") != null }
            activate("Password for Admin created viewer")
            await("Admin can read a newly synced PIN copy") { find("PIN: 1357") != null }
            activate("Done")
            activate("Manage Admin created viewer")
            await("Rename uses shared editor") { find("Display name") != null }
            setDisplayName("Renamed by Admin")
            activate("Save changes")
            await("Rename preserves UUID and PIN") { runBlocking(Dispatchers.IO) {
                users.profiles.first().any { it.id == created.id && it.name == "Renamed by Admin" && it.adminPinValue == "1357" }
            } }
            await("Renamed row appears") { find("Delete Renamed by Admin") != null }
            activate("Delete Renamed by Admin")
            await("Delete needs explicit scope confirmation") { find("Delete Renamed by Admin?") != null }
            activate("Cancel")
            assertTrue(runBlocking(Dispatchers.IO) { users.profiles.first().any { it.id == created.id } })
            activate("Delete Renamed by Admin"); activate("Delete profile")
            await("Only the selected person is removed") { runBlocking(Dispatchers.IO) {
                users.profiles.first().none { it.id == created.id } && users.profiles.first().containsAll(profiles)
            } }
            activate("Done")
            await("Leaving Admin clears its grant") { find("Admin profiles") == null && !ProfileAdministration.allowed("99001188") }
            assertNull(find("Manage profiles"))
        } finally { ProfileAdministration.lock(); ins.runOnMainSync { host.finish() } }
    }
}
