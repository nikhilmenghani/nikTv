package com.nikhil.niktv.ui

import android.app.Application
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

/** Full cast-dialog -> series route, using only fixed public metadata and fake actions. */
class DiscoveryCastEpisodeNavigationDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private var host: PlaybackFixtureHostActivity? = null

    @Test fun castSelectedSeriesRetainsSeasonToEpisodeRemoteNavigation() {
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".regression")) { "Use only the isolated regression package" }
        val configuration = context.resources.configuration
        check(configuration.smallestScreenWidthDp >= 600 || context.isTvLikeDevice(configuration)) { "Use a tablet or TV" }
        val profile = PortalProfile("Cast navigation fixture", "https://cast-fixture.invalid", "")
        val parent = DiscoveryCard(810001, true, "Fixture parent series", date = "2020-01-01")
        val target = DiscoveryCard(810002, true, "Fixture cast series", date = "2020-01-01")
        val actor = DiscoveryPerson("Fixture Actor", "Fixture role", id = 810003)
        val loads = CopyOnWriteArrayList<String>()
        val actions = CopyOnWriteArrayList<String>()
        val source = object : DiscoveryDataSource {
            override suspend fun feed(section: TmdbHomeSection, stale: (List<DiscoveryCard>) -> Unit) = emptyList<DiscoveryCard>()
            override suspend fun details(card: DiscoveryCard, stale: (DiscoveryDetails) -> Unit) =
                if (card.key == parent.key) DiscoveryDetails(card, cast = listOf(actor), seasons = listOf(1), seasonEpisodeCounts = mapOf(1 to 1))
                else DiscoveryDetails(card, seasons = listOf(1, 2), seasonEpisodeCounts = mapOf(1 to 7, 2 to 7))
            override suspend fun related(card: DiscoveryCard) = emptyList<DiscoveryCard>()
            override suspend fun collection(id: Int) = emptyList<DiscoveryCard>()
            override suspend fun reviews(card: DiscoveryCard) = emptyList<DiscoveryReview>()
            override suspend fun actorCredits(person: DiscoveryPerson, stale: (List<DiscoveryCard>) -> Unit): List<DiscoveryCard> {
                assertEquals(actor.id, person.id)
                return listOf(target)
            }
            override suspend fun episodes(card: DiscoveryCard, season: Int): List<DiscoveryEpisode> {
                loads.add("${card.key}:$season")
                return (1..if (card.key == parent.key) 1 else 7).map { number ->
                    DiscoveryEpisode(season, number, if (card.key == parent.key) "Parent episode" else "Cast series episode $number",
                        overview = "Fixture episode synopsis $number", date = "2020-01-01")
                }
            }
        }
        lateinit var vm: DiscoveryViewModel
        val activity = instrumentation.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        host = activity
        try {
            instrumentation.setInTouchMode(false)
            instrumentation.runOnMainSync {
                vm = DiscoveryViewModel(context.applicationContext as Application, source)
                vm.bind(profile.cacheKey(), DashboardSurface.SERIES, emptyList())
                vm.openDetails(parent)
                activity.setContent { MaterialTheme {
                    // Provider cast/related routes host public details in a Dialog.
                    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                    CompositionLocalProvider(LocalDiscoveryNavigationTrace provides { message ->
                        instrumentation.sendStatus(2, android.os.Bundle().apply { putString("stream", "\n$message\n") })
                    }) {
                    DiscoveryPreviewScreen(
                        app = NikTvState(savedProfile = profile, seriesStartSeason = SeriesStartSeason.FIRST,
                            restoring = false, homeOpen = false),
                        surface = DashboardSurface.SERIES,
                        selectSurface = { actions.add("surface") }, exit = { actions.add("exit") },
                        navigate = { actions.add("navigate:$it") }, playCard = { actions.add("play") },
                        playEpisode = { _, _, _ -> actions.add("episode") }, openRecent = { actions.add("recent") },
                        openWatched = { _, _ -> actions.add("watched") }, toggleFavorite = { actions.add("favorite") },
                        openCategory = { actions.add("category") }, openSection = { actions.add("section") },
                        removeRecent = {}, markWatched = { _, _ -> }, dismissEpisode = { _, _ -> }, vm = vm)
                    }
                    }
                } }
            }
            await("Parent detail owns the window and focuses Play latest") {
                focused("Play latest") && vm.state.value.episodes.isNotEmpty()
            }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Parent Right reaches My List") { focused("My List") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Parent Right reaches the combined More action") { focused("More") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            remoteTo("Cast")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Cast opens in its own sheet") { focused("Close Cast") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Cast sheet Down enters actor") { focused(actor.name) }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Actor Up reaches the sheet Close control") { focused("Close Cast") }
            key(KeyEvent.KEYCODE_BACK)
            await("Cast Back returns directly to More") { !present("Close Cast") && focused("More") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            remoteTo("Cast")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Reopening Cast still enters its Close control") { focused("Close Cast") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Reopened Cast reaches the same actor") { focused(actor.name) }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Actor credits dialog opens and focuses target series") {
                present(actor.name) && focused(target.title)
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Cast selection opens the complete target detail route") {
                vm.state.value.detail?.key == target.key && vm.state.value.season == 1 &&
                    vm.state.value.episodes.size == 7 && focused("Play latest") && !present(actor.name)
            }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Target Right reaches My List") { focused("My List") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Target Right reaches More") { focused("More") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            remoteTo("Related")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Related uses the sheet even when its result is empty") { focused("Close Related") }
            key(KeyEvent.KEYCODE_BACK)
            await("Related Back also returns directly to More") { !present("Close Related") && focused("More") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("More Down enters the current series episode") { focused("Cast series episode 7") }
            // Select the production poster layout through its real menu. Other
            // fixtures may have saved List view for this isolated viewer.
            remoteTo("Episode options")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            remoteTo("Poster row")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Choosing the layout restores its options trigger") { !present("Poster row") && focused("Episode options") }
            NavigationAuditEvidence.capture("cast-series-detail-episode-toolbar")
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Target toolbar Down enters the first poster episode") { focused("Cast series episode 7") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Episode Left reaches selected Season 1") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("The season sheet opens on selected Season 1") { present("Choose season") && focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Second and final season can focus without selecting it") { focused("Season 2") }
            assertFalse("Focusing an unselected season never loads it", loads.any { it.endsWith(":2") })
            key(KeyEvent.KEYCODE_BACK)
            await("Closing the season sheet restores the selected dropdown") { !present("Choose season") && focused("Season 1") }
            assertEquals(1, vm.state.value.season)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("The season dropdown Down restores the current episode") { focused("Cast series episode 7") }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Poster Right reaches the adjacent episode after cast navigation") { focused("Cast series episode 6") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Episode Up reaches its options toolbar") { focused("Episode options") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Toolbar Left reaches Search") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Search Left reaches the season dropdown") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Reopening seasons still focuses the selected season") { present("Choose season") && focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Another season can be browsed without selecting it") { focused("Season 2") }
            key(KeyEvent.KEYCODE_BACK)
            await("Back restores the original season control") { !present("Choose season") && focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Toolbar Down restores the remembered episode") { focused("Cast series episode 6") }
            assertFalse("Focus alone must never load Season 2", loads.any { it.endsWith(":2") })
            assertEquals("Revealing the header/episode pane must not reload the first season", 1,
                loads.count { it == "${target.key}:1" })
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Remembered episode returns to options") { focused("Episode options") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Options Left returns to Search") { focused("Search episodes") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Search Left reaches Season 1 before selecting another") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Season choices open before selection") { present("Choose season") && focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Second season is selectable") { focused("Season 2") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Second season finishes loading without losing dropdown focus") {
                vm.state.value.season == 2 && vm.state.value.episodes.size == 7 && !present("Choose season") && focused("Season 2")
            }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters newly loaded second-season episodes") { focused("Cast series episode 7") }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left returns to the now-selected Season 2") { focused("Season 2") }
            assertTrue("Opening details and navigating never plays or searches providers", actions.isEmpty())
        } finally {
            runCatching { instrumentation.runOnMainSync {
                runCatching { vm.pause() }
                activity.finish()
            }; instrumentation.waitForIdleSync() }
            host = null
        }
    }

    private fun key(code: Int) = instrumentation.sendKeyDownUpSync(code)
    private fun label(value: String) = find { it.text?.toString() == value || it.contentDescription?.toString() == value }
    private fun <T> activeCompose(read: (List<SemanticsNode>) -> T): T {
        var result: Any? = null
        instrumentation.runOnMainSync {
            val nodes = mutableListOf<SemanticsNode>()
            fun visit(view: View) {
                if (view is ViewRootForTest) nodes += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
            }
            android.view.inspector.WindowInspector.getGlobalWindowViews()
                .filter { it.hasWindowFocus() && it.isShown }.forEach(::visit)
            result = read(nodes)
        }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
    private fun labels(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun present(value: String): Boolean = if (android.os.Build.VERSION.SDK_INT >= 29)
        activeCompose { nodes -> nodes.any { value in labels(it) } } else label(value) != null
    private fun focused(value: String): Boolean {
        // Fire OS API 30 can retain virtual-node focus from a closed window in
        // accessibility's cache. Observe the actual active Compose owner.
        if (android.os.Build.VERSION.SDK_INT in 29..32) return activeCompose { nodes -> nodes.any {
            it.config.getOrNull(SemanticsProperties.Focused) == true && value in labels(it)
        } }
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        val tree = instrumentation.uiAutomation.rootInActiveWindow
        val current = tree?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val owner = current?.let { generateSequence(it) { node -> node.parent }.firstOrNull { it.isClickable } ?: it }
        return find { node ->
            if (node.text?.toString() != value && node.contentDescription?.toString() != value) false
            else {
                val action = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: node
                action.isFocused || action == owner
            }
        } != null
    }
    private data class RemoteTarget(val labels: List<String>, val bounds: Rect)
    private fun remoteGeometry(target: String): Pair<RemoteTarget?, RemoteTarget?> {
        if (android.os.Build.VERSION.SDK_INT >= 29) return activeCompose { nodes ->
            fun snapshot(node: SemanticsNode?): RemoteTarget? = node?.let {
                val bounds = it.boundsInWindow
                RemoteTarget(labels(it), Rect(bounds.left.roundToInt(), bounds.top.roundToInt(),
                    bounds.right.roundToInt(), bounds.bottom.roundToInt()))
            }
            snapshot(nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }) to
                snapshot(nodes.firstOrNull { target in labels(it) && it.config.getOrNull(SemanticsProperties.Focused) != null })
        }
        fun snapshot(node: AccessibilityNodeInfo?): RemoteTarget? = node?.let {
            RemoteTarget(listOfNotNull(it.text?.toString(), it.contentDescription?.toString()), Rect().also(it::getBoundsInScreen))
        }
        val destination = label(target)?.let { generateSequence(it) { node -> node.parent }.firstOrNull { it.isFocusable } }
        return snapshot(find { it.isFocused }) to snapshot(destination)
    }
    /** Only genuine arrow keys: the adaptive menu may use one, two or three columns. */
    private fun remoteTo(target: String) {
        await("$target and the active remote focus are attached") {
            remoteGeometry(target).let { it.first != null && it.second != null }
        }
        repeat(12) {
            if (focused(target)) return
            val (current, destination) = remoteGeometry(target)
            val from = requireNotNull(current)
            val to = requireNotNull(destination)
            key(when {
                to.bounds.centerY() < from.bounds.top -> KeyEvent.KEYCODE_DPAD_UP
                to.bounds.centerY() > from.bounds.bottom -> KeyEvent.KEYCODE_DPAD_DOWN
                to.bounds.centerX() < from.bounds.centerX() -> KeyEvent.KEYCODE_DPAD_LEFT
                else -> KeyEvent.KEYCODE_DPAD_RIGHT
            })
            await("An arrow advances remote focus toward $target") {
                focused(target) || remoteGeometry(target).first?.let { it.labels != from.labels || it.bounds != from.bounds } == true
            }
        }
        fail("Remote arrows cannot reach $target")
    }
    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun walk(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (predicate(node)) return node
            for (index in 0 until node.childCount) walk(node.getChild(index))?.let { return it }
            return null
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        val root = instrumentation.uiAutomation.rootInActiveWindow
        if (root?.packageName?.toString() != instrumentation.targetContext.packageName) return null
        return walk(root)
    }
    private fun await(message: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < until) {
            if (condition()) return
            Thread.sleep(40)
        }
        val focused = find { it.isFocused }
        val labels = mutableListOf<String>()
        fun collect(node: AccessibilityNodeInfo?) {
            if (node == null || labels.size >= 35) return
            node.text?.toString()?.takeIf(String::isNotBlank)?.let(labels::add)
            node.contentDescription?.toString()?.takeIf(String::isNotBlank)?.let(labels::add)
            for (index in 0 until node.childCount) collect(node.getChild(index))
        }
        collect(focused)
        val bounds = focused?.let { node -> Rect().also(node::getBoundsInScreen) }
        println("Cast navigation failure: $message; hostFocused=${host?.hasWindowFocus()}; focused=$labels; bounds=$bounds")
        NavigationAuditEvidence.capture("cast-series-detail-failure")
        fail(message)
    }
}
