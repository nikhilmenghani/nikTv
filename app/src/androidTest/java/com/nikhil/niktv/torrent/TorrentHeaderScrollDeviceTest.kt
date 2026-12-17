package com.nikhil.niktv.torrent

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/** Real Torrent feed and shared wide-header host; no provider or metadata requests. */
class TorrentHeaderScrollDeviceTest {
    @Test fun wideMenuScrollsAwayWithHeroAndReturnsAtTheTop() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, LandscapeSearchFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as LandscapeSearchFixtureHostActivity
        val requests = ConcurrentHashMap<String, FocusRequester>()
        val focus = AtomicReference<String?>()
        val sections = HOME_SECTIONS
        fun request(key: String) = requests.getOrPut(key) { FocusRequester() }
        fun modifier(key: String) = Modifier.focusRequester(request(key)).onFocusChanged { if (it.isFocused) focus.set(key) }
        fun await(message: String, check: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(40) }
            NavigationAuditEvidence.capture("torrent-header-scroll-failure")
            assertTrue("$message; focus=${focus.get()}", check())
        }
        fun searchBounds(): Rect? {
            var result: Rect? = null
            ins.runOnMainSync {
                fun visit(view: View) {
                    if (view is ViewRootForTest) view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                        .firstOrNull { "Search" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                        ?.boundsInWindow?.let {
                            result = Rect(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt())
                        }
                    if (view is android.view.ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
                }
                visit(host.window.decorView)
            }
            return result
        }
        fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
        fun tile(i: Int) = "home:${sections[i].name}:${if (sections[i].series) "tv" else "movie"}:${i + 1}"
        try {
            await("Host is active") { host.hasWindowFocus() }
            ins.runOnMainSync { host.setContent {
                val cfg = Configuration(LocalConfiguration.current).apply {
                    screenWidthDp = 960; screenHeightDp = 540; smallestScreenWidthDp = 600
                    orientation = Configuration.ORIENTATION_LANDSCAPE; uiMode = Configuration.UI_MODE_TYPE_TELEVISION
                }
                CompositionLocalProvider(LocalConfiguration provides cfg) { MaterialTheme(colorScheme = NikColors) {
                    val data = remember { TorrentHomeState(shelves = sections.mapIndexed { i, section ->
                        TorrentHomeShelf(section, listOf(DiscoveryCard(i + 1, section.series, "Tile $i", date = "2020-01-01")), loaded = true)
                    }) }
                    TorrentPortalFrame(Modifier.fillMaxSize(), com.nikhil.niktv.model.DashboardSurface.HOME,
                        header = { PortalWideNavigation("Fixture", {}, {},
                            listOf(PortalMenuItem("Home", Icons.Default.Home, true) {}),
                            searchModifier = modifier("search"), openSearch = {},
                            options = { PortalOptionsButton("More options", modifier = it, open = {}) }) }) {
                        TorrentHomeContent(data, TorrentLibraryState(),
                            TorrentHomeActions({ _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, {}, { _, _ -> }, { _, _ -> }, { _, _ -> }),
                            TorrentHomeFocus(::modifier, ::request, {}, { focus.set(it) }, { _, action -> action() }),
                            null, Modifier.fillMaxSize(), TorrentDiscoveryConfiguration(sections, genres = false, providers = false),
                            series = false, showLibrary = false, presentation = {}, contentFocused = true, popup = false, reduceMotion = true)
                    }
                } }
            } }
            await("Hero and menu are attached") {
                requests["home:hero"] != null && searchBounds()?.let { !it.isEmpty } == true
            }
            val initial = UiGeometrySettler.stableBounds(ins, host, readBounds = ::searchBounds)
            ins.runOnMainSync { assertTrue("Enter the attached hero", request("home:hero").requestFocus()) }
            await("Hero owns focus") { focus.get() == "home:hero" }
            for (i in 0..4) {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches feed row $i") { focus.get() == tile(i) }
            }
            await("The menu scrolls entirely out of the content viewport") {
                searchBounds()?.let { it.isEmpty || it.bottom <= initial.top } ?: true
            }
            NavigationAuditEvidence.capture("torrent-wide-menu-scrolled-away")
            for (i in 3 downTo 0) {
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Up reaches feed row $i") { focus.get() == tile(i) }
            }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up returns to the hero") { focus.get() == "home:hero" }
            val restored = UiGeometrySettler.stableBounds(ins, host, readBounds = ::searchBounds,
                ready = { searchBounds()?.let { !it.isEmpty } == true })
            assertEquals("The original menu geometry returns at the top", initial, restored)
            NavigationAuditEvidence.capture("torrent-wide-menu-restored-at-top")
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
