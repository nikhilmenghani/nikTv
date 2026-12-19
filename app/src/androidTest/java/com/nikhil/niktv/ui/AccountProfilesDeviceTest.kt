package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.AccountSyncState
import com.nikhil.niktv.data.UserProfile
import com.nikhil.niktv.data.UserProfileType
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/** Token-free UI fixtures exercise the same phone, tablet and TV composables. */
class AccountProfilesDeviceTest {
    @Test fun adaptivePortalSelectorsShrinkAndHideWithoutChangingFocusGeometry() {
        val count = mutableIntStateOf(3)
        val selected = mutableStateOf("Xtream")
        val focus = com.nikhil.niktv.discovery.PortalFocusReturn()
        fixture({
            val portals = listOf("Xtream", "Stalker", "Sports").take(count.intValue).map { name ->
                com.nikhil.niktv.discovery.DirectPortalAction(name, androidx.compose.material.icons.Icons.Default.Tv,
                    selected = selected.value == name) { selected.value = name }
            }
            CompositionLocalProvider(com.nikhil.niktv.discovery.LocalDirectPortalActions provides portals,
                com.nikhil.niktv.discovery.LocalPortalFocusReturn provides focus) {
                Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                    com.nikhil.niktv.discovery.DiscoveryClockProfile("Fixture", Modifier
                        .width(com.nikhil.niktv.discovery.discoveryProfileHeaderWidth(clock = true)).height(56.dp),
                        null, androidx.compose.ui.geometry.Rect.Zero) {}
                    com.nikhil.niktv.discovery.DiscoveryPhoneBottomNavigation(null, {})
                }
            }
        }) { host ->
            instrumentation.runOnMainSync { host.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            await("Landscape fixture ready") { host.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && host.hasWindowFocus() }
            Thread.sleep(800) // Wait for Android's rotation animation, not just its configuration.
            instrumentation.waitForIdleSync()
            await("Three portals visible") { find("Sports") != null }
            fun bounds(label: String): android.graphics.Rect {
                var node = requireNotNull(find(label))
                // Icon semantics describe visible geometry; clickable ancestors
                // include Android's expanded minimum touch targets on phones.
                return android.graphics.Rect().also(node::getBoundsInScreen)
            }
            if (!host.resources.configuration.usesShortWideLayout(false)) {
                await("Clock remains visible at exact fitted width") {
                    find(android.text.format.DateFormat.getTimeFormat(host).format(java.util.Date())) != null
                }
            }
            val full = bounds("Portals").width()
            instrumentation.setInTouchMode(false)
            instrumentation.runOnMainSync { focus.requester("Xtream").requestFocus() }
            screenshot("adaptive-portals-three-focused.png")
            instrumentation.runOnMainSync { count.intValue = 2 }
            await("Third portal removed") { find("Sports") == null }
            instrumentation.waitForIdleSync()
            Thread.sleep(150)
            val first = bounds("Xtream")
            val second = bounds("Stalker")
            assertEquals("Two portal icons have equal width", first.width(), second.width())
            assertEquals("Buttons align vertically", first.top, second.top)
            assertTrue("Two portals shrink their container", bounds("Portals").width() < full)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Remote activates the adjacent portal") { selected.value == "Stalker" }
            assertEquals("Focus does not resize the button", second, bounds("Stalker"))
            screenshot("adaptive-portals-two-focused.png")
            instrumentation.runOnMainSync { focus.clicked("Xtream"); count.intValue = 1 }
            await("Single portal removes header selector and phone dock entry") { find("Portals") == null }
            await("Removed selector clears pending portal focus") { !focus.waiting }
            assertNotNull("Profile remains reachable", find("Switch profile: Fixture"))
            assertNotNull("Main navigation remains", find("Home"))
            screenshot("adaptive-portals-one.png")
        }
    }
    @Test fun portalMenuOpensSelectedPortalDirectly() {
        val current = com.nikhil.niktv.model.PortalProfile("Fixture Stalker", "http://fixture.invalid", "fixture")
        val other = current.copy(name = "Fixture Xtream", portalType = com.nikhil.niktv.model.PortalType.XTREAM)
        val action = AtomicReference("")
        // Match the activity-scoped production owner. The fake click never mounts
        // the destination that would normally consume this focus request.
        val focusReturn = com.nikhil.niktv.discovery.PortalFocusReturn()
        fixture({ CompositionLocalProvider(com.nikhil.niktv.discovery.LocalPortalFocusReturn provides focusReturn,
            com.nikhil.niktv.discovery.LocalDirectPortalActions provides listOf(
            com.nikhil.niktv.discovery.DirectPortalAction(current.name, androidx.compose.material.icons.Icons.Default.Tv, true) { action.set(current.name) },
            com.nikhil.niktv.discovery.DirectPortalAction(other.name, androidx.compose.material.icons.Icons.Default.Tv) { action.set(other.name) },
            com.nikhil.niktv.discovery.DirectPortalAction("Sports", androidx.compose.material.icons.Icons.Default.Tv) { action.set("Sports") }
        )) { com.nikhil.niktv.discovery.DirectPortalButtons(labels = true) } }) {
            await("Direct portal menu appears") { find(other.name) != null }
            screenshot("direct-portal-menu.png")
            click(other.name)
            await("Portal button switches directly") { action.get() == other.name }
        }
    }
    @Test fun deviceProfilesStartDisabledAndNewProfilesBecomeSettingsOptions() = kotlinx.coroutines.runBlocking {
        val store = com.nikhil.niktv.data.UserSyncStore.get(instrumentation.targetContext)
        check(instrumentation.targetContext.packageName.endsWith(".regression"))
        val oldAccount = store.selectedAccount.value
        store.selectAccount("999910011")
        val first = store.createProfile("Opt-in fixture")
        val settingsVisible = mutableStateOf(true)
        try {
            ProfileAdministration.lock()
            assertFalse(store.enabledProfileIds("999910011").contains(first.id))
            fixture({
                if (settingsVisible.value) CompositionLocalProvider(LocalSettingsPage provides SettingsPage.PROFILES) { DeviceProfileSettings(manage = {}) }
                else UserProfilesScreen(emptyList(), AccountSyncState(initialized = true), null,
                    {}, { _, _, _, _, _ -> }, {}, {}, {}, onSettings = {})
            }) {
                await("Regular settings list the disabled profile for opt-in") { find(first.name) != null }
                assertNull(find("Add profile"))
                assertNull(find("Delete profile"))
                screenshot("profile-opt-in-settings.png")
                kotlinx.coroutines.runBlocking { store.setProfileEnabled(first.id, true) }
                assertTrue(store.enabledProfileIds("999910011").contains(first.id))
                val second = kotlinx.coroutines.runBlocking { store.createProfile("New profile fixture") }
                try {
                    await("New profile becomes an option dynamically") { find(second.name) != null }
                    assertFalse(store.enabledProfileIds("999910011").contains(second.id))
                } finally { kotlinx.coroutines.runBlocking { store.deleteProfile(second.id) } }
                instrumentation.runOnMainSync { settingsVisible.value = false }
                await("Empty picker keeps the Dev Admin entry without regular creation") { find("Who's watching?") != null }
                assertNull(find(first.name))
                assertNotNull(reveal("Settings"))
                screenshot("profile-opt-in-empty-picker.png")
            }
            store.setProfileEnabled(first.id, false)
            assertFalse(store.enabledProfileIds("999910011").contains(first.id))
        } finally {
            ProfileAdministration.lock()
            store.deleteProfile(first.id)
            oldAccount?.let { store.selectAccount(it) }
        }
    }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun find(text: String): AccessibilityNodeInfo? {
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.text?.toString() == text || node.contentDescription?.toString() == text) return node
            for (i in 0 until node.childCount) walk(node.getChild(i))?.let { return it }
            return null
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        val root = instrumentation.uiAutomation.rootInActiveWindow
        if (root?.packageName?.toString() != instrumentation.targetContext.packageName) return null
        return walk(root)
    }
    private fun await(label: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 6_000
        while (!check() && SystemClock.uptimeMillis() < until) Thread.sleep(30)
        if (!check()) screenshot("profile-fixture-failure.png")
        assertTrue(label, check())
    }
    private fun click(label: String) {
        var node = reveal(label)
        while (node != null && !node.isClickable) node = node.parent
        assertTrue("$label is actionable", node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }
    private fun reveal(label: String): AccessibilityNodeInfo? {
        fun scroll(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.isScrollable && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true
            return (0 until node.childCount).any { scroll(node.getChild(it)) }
        }
        repeat(5) {
            find(label)?.let { return it }
            scroll(instrumentation.uiAutomation.rootInActiveWindow)
            Thread.sleep(100)
        }
        return find(label)
    }
    private fun fixture(content: @Composable () -> Unit, verify: (PlaybackFixtureHostActivity) -> Unit) {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression"))
        val host = instrumentation.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            instrumentation.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { Surface { content() } } } }
            verify(host)
        } finally { instrumentation.runOnMainSync { host.finish() } }
    }
    private fun screenshot(name: String) {
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            instrumentation.targetContext.filesDir.resolve(name).outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            java.io.File(instrumentation.targetContext.getExternalFilesDir(null), name).outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
    }

    @Test fun freshAccountShowsMaskedEmptyTokenBeforeContentAndOffersSettings() {
        val action = AtomicReference("")
        fixture({ GitHubAccountScreen(AccountSyncState(), { action.set("connect") }, {}, {}, { action.set("settings") }, {}) }) {
            await("Account screen appears first") { find("GitHub account") != null }
            val field = find("GitHub token")
            assertNotNull("Fresh install asks for token", field)
            fun hasPassword(node: AccessibilityNodeInfo?): Boolean {
                if (node == null) return false
                if (node.isPassword) return true
                return (0 until node.childCount).any { hasPassword(node.getChild(it)) }
            }
            assertTrue("Token field is masked", hasPassword(instrumentation.uiAutomation.rootInActiveWindow))
            assertNull("Content is gated", find("Portals"))
            assertNull("User profiles wait for sync", find("Who's watching?"))
            click("Settings")
            await("Settings is available before setup") { action.get() == "settings" }
            assertNotEquals("Blank token cannot connect", "connect", action.get())
        }
    }

    @Test fun applicationNavigationStartsAtAccountGateWithoutDevelopmentCredentials() {
        fixture({ NikTvApp() }) {
            await("Actual app navigation gates a fresh account") { find("GitHub account") != null }
            assertNotNull(find("GitHub token"))
            assertNull("Portals wait for successful sync and user selection", find("Portals"))
            assertNull(find("Who's watching?"))
            screenshot("account-gate-validation.png")
            click("Settings")
            await("Actual Settings remains accessible before account setup") { find("Playback") != null && find("GitHub token") == null }
        }
    }

    @Test fun initialFailureOffersRetryWithoutCachedAccountBypass() {
        val action = AtomicReference("")
        fixture({ GitHubAccountScreen(AccountSyncState(error = "Cannot connect. Check your network and retry."), {}, { action.set("retry") }, {}, {}, {}) }) {
            await("Initial setup error is useful") { find("Cannot connect. Check your network and retry.") != null }
            assertNull("Fresh failed setup cannot open cached profiles", find("Use cached profiles"))
            click("Retry sync")
            await("Retry is actionable") { action.get() == "retry" }
        }
    }

    @Test fun revokedAccountKeepsExplicitCachedAccessAndRecoveryActions() {
        val action = AtomicReference("")
        fixture({ GitHubAccountScreen(AccountSyncState(accountId = "42", login = "fixture", initialized = true,
            reconnectRequired = true, error = "Token revoked. Enter a replacement token."), {}, {}, { action.set("cached") }, {}, { action.set("disconnect") }) }) {
            await("Replacement token is available") { find("Replacement GitHub token") != null }
            assertNotNull(reveal("Retry sync"))
            assertNotNull("Prior setup keeps local viewing data available", reveal("Use cached profiles"))
            click("Use cached profiles")
            await("Cached access is an explicit action") { action.get() == "cached" }
            assertNotNull(reveal("Settings"))
            click("Disconnect this device")
            await("Authentication can be removed without deleting data") { action.get() == "disconnect" }
        }
    }

    @Test fun emptyPickerOffersRemoteRecoveryAndKeepsFocusAsProfilesArrive() {
        val people = mutableStateOf(emptyList<UserProfile>())
        val action = AtomicReference("")
        instrumentation.setInTouchMode(false)
        fixture({
            UserProfilesScreen(people.value, AccountSyncState(initialized = true), null, {},
                onDelete = {}, onAccount = {}, onSync = {}, onSettings = { action.set("settings") },
                onOfflineDownloads = {})
        }) {
            fun settingsFocused(): Boolean {
                var n = find("Settings")
                while (n != null) {
                    if (n.isFocused) return true
                    n = n.parent
                }
                return false
            }
            await("D-pad entry when no profiles are enabled") { settingsFocused() }
            screenshot("empty-picker-focus.png")
            instrumentation.runOnMainSync { people.value = listOf(UserProfile("one", "Alice")) }
            await("New profile is visible and Settings retains focus") {
                find("Watch as Alice") != null && find("Downloads") != null && settingsFocused()
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("OK still opens Settings") { action.get() == "settings" }
        }
    }

    @Test fun phoneProfileNameUsesAvailableRowWidth() {
        val people = mutableStateOf(listOf(UserProfile("one", "Menghani")))
        fixture({
            UserProfilesScreen(people.value, AccountSyncState(initialized = true), null, {},
                onDelete = {}, onAccount = {}, onSync = {}, onSettings = {}, onOfflineDownloads = {})
        }) { host ->
            val metrics = host.resources.displayMetrics
            org.junit.Assume.assumeTrue(metrics.widthPixels / metrics.density in 340f..599f && metrics.scaledDensity <= metrics.density * 1.2f)
            fun bounds(name: String): android.graphics.Rect {
                await(name) { find("Watch as $name") != null }
                return android.graphics.Rect().also { find("Watch as $name")!!.getBoundsInScreen(it) }
            }
            val single = bounds("Menghani")
            screenshot("profile-single.png")
            instrumentation.runOnMainSync { people.value = people.value + UserProfile("two", "M") }
            val short = bounds("M")
            val pair = bounds("Menghani")
            check(single.height() == short.height() && pair.height() == short.height()) { "$single $pair $short" }
            check(pair.right <= short.left)
            screenshot("profile-pair.png")
        }
    }
    @Test fun largePickerKeepsSettingsReachable() {
        val people = (1..24).map { UserProfile("fixture-$it", "Person $it") }
        val action = AtomicReference("")
        instrumentation.setInTouchMode(false)
        fixture({
            UserProfilesScreen(people, AccountSyncState(initialized = true), null, { action.set(it.id) },
                onDelete = {}, onAccount = {}, onSync = {}, onSettings = { action.set("settings") },
                onOfflineDownloads = {}, selectedProfileId = people.first().id)
        }) {
            fun focused(label: String): Boolean {
                var n = find(label)
                while (n != null) {
                    if (n.isFocused) return true
                    n = n.parent
                }
                return false
            }
            await("Picker has initial focus") { focused("Watch as Person 1") }
            screenshot("large-picker.png")
            val visited = mutableSetOf<Int>()
            while (!focused("Downloads")) {
                val current = (1..24).firstOrNull { focused("Watch as Person $it") }
                requireNotNull(current) { "Lost avatar focus after $visited" }
                assertTrue("Repeated row $current after $visited", visited.add(current))
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down leaves Person $current") {
                    focused("Downloads") || (current + 1..24).any { focused("Watch as Person $it") }
                }
            }
            assertTrue("Last row was visited: $visited", visited.last() >= 20)
            screenshot("large-picker-footer.png")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Middle action") { focused("Sync now") || focused("Pull profiles") }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Settings is reachable") { focused("Settings") }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Footer accessible") { action.get() == "settings" }
        }
    }

    @Test fun tvRemoteSelectsPersonBeforeAnyPortalAndManagementIsExplicit() {
        val selected = AtomicReference("")
        instrumentation.setInTouchMode(false)
        val people = listOf(UserProfile("family-fixture", "Family"), UserProfile("kids-fixture", "Kids", type = UserProfileType.KIDS))
        fixture({
            val configuration = Configuration(LocalConfiguration.current).apply {
                uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                UserProfilesScreen(people, AccountSyncState(initialized = true, message = "Up to date"), null, { selected.set(it.id) }, { _, _, _, _, _ -> }, {}, {}, {}, selectedProfileId = people.first().id)
            }
        }) {
            await("People chooser is visible") { find("Who's watching?") != null }
            assertNotNull(find("Watch as Family")); assertNotNull(find("Watch as Kids"))
            fun tileNodes(label: String): List<AccessibilityNodeInfo> {
                val nodes = mutableListOf<AccessibilityNodeInfo>()
                var node = find(label)
                repeat(5) { node?.let(nodes::add); node = node?.parent }
                return nodes
            }
            fun announcesCurrentProfile() = tileNodes("Watch as Family").any {
                it.stateDescription?.toString() == "Current profile"
            }
            val until = SystemClock.uptimeMillis() + 6_000
            while (!announcesCurrentProfile() && SystemClock.uptimeMillis() < until) Thread.sleep(30)
            assertTrue("The supplied permanent person identity is announced. Native tile/parents: " +
                tileNodes("Watch as Family").joinToString { "package=${it.packageName}, text=${it.text}, description=${it.contentDescription}, state=${it.stateDescription}, selected=${it.isSelected}, checked=${it.isChecked}, extras=${it.extras}" },
                announcesCurrentProfile())
            assertNull("Creation is admin only", find("Add user profile"))
            assertNull("No claims of active Kids restrictions", find("Restricted content"))
            assertNull("Portal navigation waits for a person", find("Stalker"))
            fun focused(text: String): Boolean {
                var node = find(text)
                repeat(6) { if (node?.isFocused == true) return true; node = node?.parent }
                return false
            }
            await("First profile receives TV focus") { focused("Watch as Family") }
            screenshot("user-profiles-tv-validation.png")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("TV OK selects exact permanent profile identity") { selected.get() == "family-fixture" }
        }
    }
}
