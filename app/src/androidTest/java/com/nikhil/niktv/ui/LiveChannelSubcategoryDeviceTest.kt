package com.nikhil.niktv.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.components.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Synthetic catalogue and isolated profile: zero provider requests. */
class LiveChannelSubcategoryDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun find(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString()?.lineSequence()?.any { it == label } == true || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun action(label: String): AccessibilityNodeInfo? {
        var n = find(label)
        while (n != null && !n.isClickable) n = n.parent
        return n
    }
    private fun focused(label: String): Boolean {
        var n = find(label)
        while (n != null) { if (n.isFocused) return true; n = n.parent }
        return false
    }
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (condition()) return; Thread.sleep(50) }
        NavigationAuditEvidence.capture("live-subcategory-failure-$message")
        fail(message)
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
    private fun phoneLayout(): Boolean {
        val configuration = ins.targetContext.resources.configuration
        return configuration.usesPhoneLayout(ins.targetContext.isTvLikeDevice(configuration))
    }
    private fun focus(label: String) {
        val node = checkNotNull(action(label)) { "Missing action $label" }
        node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
        await("Focused $label") { focused(label) }
    }
    private fun screenshot(name: String) {
        val bitmap = checkNotNull(ins.uiAutomation.takeScreenshot())
        java.io.File(ins.targetContext.cacheDir, "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
    private val sources = listOf(Category("11", "ENGLISH | NEWS", CatalogType.LIVE_TV),
        Category("22", "INDIA | ENGLISH MOVIES", CatalogType.LIVE_TV),
        Category("33", "ENGLISH | MOVIES 24/7", CatalogType.LIVE_TV))
    private val english get() = CategoryOrganization.organize(sources, CategoryBrowseMode.LANGUAGE).first()

    @Test fun categoryHeaderKeepsTitleSeparateFromCompactReachableActions() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(18.dp)) {
                    CategoryBrowseControls(CategoryBrowseMode.LANGUAGE, "", {}, {}, {}, {},
                        visibleCount = 157, totalCount = 157, arrange = {})
                }
            } } }
            await("Header ready") { action("Find a category") != null }
            val labels = listOf("Find a category", "Refresh categories", "Arrange categories", "Browse by", "Create collection")
            focus(labels.first())
            labels.forEachIndexed { index, label ->
                await("D-pad reaches $label") { focused(label) }
                val bounds = android.graphics.Rect().also { action(label)!!.getBoundsInScreen(it) }
                assertTrue("Compact controls fit their target", bounds.width() <= 49 * ins.targetContext.resources.displayMetrics.density)
                if (index < labels.lastIndex) key(KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            repeat(4) { key(KeyEvent.KEYCODE_DPAD_LEFT) }
            await("Return to first action") { focused(labels.first()) }
            screenshot("category-header-compact")
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun selectedFilterGetsDpadFocusAndReturnsDirectlyToTrigger() {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                var selected by remember { mutableStateOf<String?>(null) }
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
                    Text("Offline channel filters")
                    LiveChannelCollectionFilters(english, sources, "fixture-navigation", LiveChannelSubcategory.entries.toSet(),
                        selected, { selected = it }, {})
                }
            } } }
            await("Trigger ready") { action("Filter channels") != null }
            focus("Filter channels"); key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("All entry focused") { focused("All enabled subcategories") }
            if (phoneLayout()) repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
            else { key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_RIGHT) }
            await("News reached by D-pad") { focused("News") }
            screenshot("subcategory-news-focused")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Returns directly to selected trigger") { find("Done") == null && focused("Filter channels") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Reopen focuses selected entry") { find("Done") != null && focused("News") }
            screenshot("subcategory-selected-reopened")
            key(KeyEvent.KEYCODE_BACK)
            await("Back returns to trigger") { find("Done") == null && focused("Filter channels") }
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun programmeUpdatesDoNotResizeOpenActorsFilterOrDropFocus() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val category = Category("actors-fixture", "ENGLISH | 24x7 ACTORS", CatalogType.LIVE_TV)
        val rows = mutableStateOf((0 until 400).map { index ->
            MediaItem("actor-$index", "ACTOR | Performer $index", null, null, portalCategoryId = category.id)
        })
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                ModernIptvCollection(NikTvState(items = rows.value, loading = false, restoring = false,
                    rawCategoriesByType = mapOf(CatalogType.LIVE_TV to listOf(category))),
                    category, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, isTv = false)
            } } }
            await("Actors loaded") { find("Performer 0") != null }
            assertTrue(action("Filter channels")!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("Actors filter entry") { focused("All channels") }
            repeat(if (phoneLayout()) 2 else 1) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
            await("Actors type focused") { focused("Flagged only") }
            // Sample the actual dialog window on every frame, including the
            // composition/layout transition rather than only its final state.
            val sizes = java.util.concurrent.CopyOnWriteArrayList<Int>()
            val finished = java.util.concurrent.CountDownLatch(1)
            ins.runOnMainSync {
                var frame = 0
                val callback = object : android.view.Choreographer.FrameCallback {
                    override fun doFrame(time: Long) {
                        android.view.inspector.WindowInspector.getGlobalWindowViews()
                            .filter { it !== host.window.decorView && it.isShown }
                            .maxOfOrNull { it.height }?.let(sizes::add)
                        if (frame % 3 == 0 && frame < 60) {
                            val now = System.currentTimeMillis()
                            rows.value = rows.value.map { it.copy(liveProgramme =
                                LiveProgramme("Programme $frame", now - 60000, now + 600000)) }
                        }
                        if (++frame < 72) android.view.Choreographer.getInstance().postFrameCallback(this)
                        else finished.countDown()
                    }
                }
                android.view.Choreographer.getInstance().postFrameCallback(callback)
            }
            assertTrue("Frame capture completed", finished.await(8, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("Dialog frames sampled", sizes.size >= 60)
            assertEquals("Programme updates must not collapse and re-expand the dialog: $sizes", 1, sizes.distinct().size)
            assertTrue("Loaded filter choice keeps focus through programme updates", focused("Flagged only"))
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun profileChoicesSaveAndCollectionShowsChannelTypesWithCompactPhoneHeader() {
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        LiveChannelCardStyle.set(context, true)
        val users = UserSyncStore.get(context)
        val account = "99114455"
        val owner = UserScope(account, UserSyncStore.defaultProfileId(account, UserProfileType.GENERAL))
        val portal = PortalProfile("Fixture", "https://fixture-subcategories.invalid", "fixture", portalType = PortalType.XTREAM)
        val scope = LiveChannelSubcategories.scope(english)
        runBlocking(Dispatchers.IO) {
            users.selectAccount(account); users.initializeDefaults(account); users.selectProfile(owner.profileId)
            LiveChannelVisibilityPreferences.save(context, owner, portal.cacheKey(), mapOf(scope to emptySet()))
        }
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                CompositionLocalProvider(LocalViewingOwner provides owner) {
                    var editing by remember { mutableStateOf(true) }
                    if (editing) LiveChannelSubcategoryDialog(portal.cacheKey(), listOf(english), english, { editing = false })
                    else {
                        val now = System.currentTimeMillis()
                        val rows = listOf(MediaItem("cnn", "CNN", null, null, portalCategoryId = "11"),
                            MediaItem("tlc", "TLC", null, null, portalCategoryId = "22",
                                liveProgramme = LiveProgramme("Big Time Bake", now - 60000, now + 600000)),
                            MediaItem("movie", "STAR MOVIE", null, null, portalCategoryId = "22"))
                        val category = english.copy(title = "English movies, news and discovery channels")
                        val state = NikTvState(savedProfile = portal, items = rows, loading = false, restoring = false,
                            rawCategoriesByType = mapOf(CatalogType.LIVE_TV to sources))
                        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                            ModernIptvCollection(state, category, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, isTv = false)
                        }
                    }
                }
            } } }
            await("Initial group focused") { focused("English") }
            repeat(4) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
            await("News checkbox focus") { focused("News") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            screenshot("subcategory-config-news-disabled")
            focus("Save"); key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Profile preference saved") { runBlocking(Dispatchers.IO) {
                "NEWS" in LiveChannelVisibilityPreferences.read(context, owner, portal.cacheKey())[scope].orEmpty()
            } }
            await("Visible filtered catalogue retains channel and programme information") {
                find("STAR MOVIE") != null && find("TLC") != null && find("Big Time Bake") != null
            }
            assertNotNull("No-programme cards show their channel subcategory", find("Movies"))
            assertNull("Excluded News cannot appear in the channel list", find("CNN"))
            screenshot("subcategory-filtered-catalogue")
        } finally {
            runBlocking(Dispatchers.IO) { LiveChannelVisibilityPreferences.save(context, owner, portal.cacheKey(), mapOf(scope to emptySet())) }
            ins.runOnMainSync { host.finish() }
        }
    }
}
