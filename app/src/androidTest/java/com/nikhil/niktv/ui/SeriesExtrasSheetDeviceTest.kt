package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import org.junit.Assert.*
import org.junit.Test

/** Real TMDB series route, fake metadata; all provider series share the same sheet. */
class SeriesExtrasSheetDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    @Test fun portraitCastRelatedAndTrailerUseSheetsWithoutMovingEpisodes() = verify(false)
    @Test fun wideCastRelatedAndTrailerUseSheetsWithoutMovingEpisodes() = verify(true)
    @Test fun touchOpenedSheetCanReturnUsingDpad() = verify(false, true)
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
    private fun action(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }.firstOrNull { n -> n.isClickable } }
    private fun rect(label: String) = Rect().also { requireNotNull(action(label)).getBoundsInScreen(it) }
    private fun focus(label: String) = node(label)?.let { generateSequence(it) { n -> n.parent }.any { n -> n.isFocused } } == true
    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(35) }
        NavigationAuditEvidence.capture("series-extras-failure")
        assertTrue(label, check())
    }
    private fun click(label: String) { await("$label is reachable") { action(label) != null }; check(action(label)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)) }
    private fun key(code: Int) = ins.sendKeyDownUpSync(code)
    private fun verify(wide: Boolean, touch: Boolean = false) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(touch)
        // TV uses the wide series route. Forcing a portrait Activity there
        // letterboxes that route and hides controls outside an artificial window.
        val television = ins.targetContext.isTvLikeDevice(ins.targetContext.resources.configuration)
        val type = if (wide || television) LandscapeSearchFixtureHostActivity::class.java else PortraitFixtureHostActivity::class.java
        val host = ins.startActivitySync(Intent(ins.targetContext, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        val card = DiscoveryCard(1, true, "Series sheet fixture", overview = "Fixture description")
        val details = DiscoveryDetails(card, cast = listOf(DiscoveryPerson("Fixture actor", "Lead", id = 1)), seasons = listOf(1))
        val repo = DiscoveryRepository(ins.targetContext)
        val source = object : DiscoveryDataSource by repo {
            override suspend fun actorInfo(person: DiscoveryPerson) = DiscoveryActorInfo(person.name)
            override suspend fun actorCredits(person: DiscoveryPerson, stale: (List<DiscoveryCard>) -> Unit) = emptyList<DiscoveryCard>()
            override suspend fun related(card: DiscoveryCard) = listOf(DiscoveryCard(2, true, "Related fixture", date = "2020-01-01"))
        }
        val state = DiscoveryState(profile = "fixture", detail = card, details = details, season = 1,
            episodes = (1..12).map { DiscoveryEpisode(1, it, "Episode fixture $it") })
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
                DiscoverySeriesDetailScreen(state, NikTvState(restoring = false), {}, { _, _, _ -> fail("No playback") },
                    { _, _, _ -> }, {}, {}, {}, {}, metadataSource = source)
            } } }
            await("Series details is ready") { action("More") != null }
            val before = rect("More")
            assertNull("Trailer is not an inline hero button", node("Watch trailer"))
            assertNull("Description is not an inline hero button", node("Description"))
            for ((kind, first) in listOf("Cast" to "Fixture actor", "Related" to "Related fixture")) {
                click("More")
                await("Trailer stays available in More") { node("Watch trailer") != null }
                NavigationAuditEvidence.capture("series-more-$wide")
                await("Series description stays available in More") { action("More info") != null }
                click(kind)
                await("$kind native window is active") { action("Close $kind") != null }
                if (touch) key(KeyEvent.KEYCODE_DPAD_UP)
                await("$kind sheet enters at Close") { focus("Close $kind") }
                await("$kind metadata appears") { node(first) != null }
                var lastBounds = rect("Close $kind")
                var stableSince = SystemClock.uptimeMillis()
                await("$kind sheet finishes its entry transition") {
                    val now = rect("Close $kind")
                    if (now != lastBounds) { lastBounds = now; stableSince = SystemClock.uptimeMillis() }
                    SystemClock.uptimeMillis() - stableSince > 350
                }
                val tileBounds = rect(first)
                val density = host.resources.displayMetrics.density
                if (kind == "Cast") assertTrue("Cast uses the available screen width",
                    lastBounds.right > host.window.decorView.width * .85f)
                assertTrue("The complete $kind tile is visible", tileBounds.top >= lastBounds.bottom &&
                    tileBounds.bottom <= host.window.decorView.height &&
                    tileBounds.height() >= (if (kind == "Cast") 80 else 140) * density)
                NavigationAuditEvidence.capture("series-$kind-sheet-$wide")
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down enters $kind content") { focus(first) }
                if (kind == "Cast") {
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("Actor details opens") { node("Back to cast") != null }
                    val back = UiGeometrySettler.stableBounds(ins, host, { rect("Back to cast") })
                    val about = rect("About Fixture actor")
                    val filter = rect("Sort & filter")
                    assertEquals("Actor header controls share a row", back.top, filter.top)
                    assertEquals("Actor header controls share a height", back.height(), filter.height())
                    assertEquals("Info and filter have matching bounds", about.height(), filter.height())
                    NavigationAuditEvidence.capture("actor-header-$wide")
                    click("Sort & filter")
                    await("Actor filters open") { action("Close filters") != null }
                    click("Close filters")
                    await("Actor filters return to their origin") { node("Close filters") == null && focus("Sort & filter") }
                    key(KeyEvent.KEYCODE_BACK)
                    await("Closing actor details restores its cast tile") { node("Back to cast") == null && focus(first) }
                    UiGeometrySettler.stableBounds(ins, host, { rect(first) }, ready = { focus(first) })
                }
                key(KeyEvent.KEYCODE_DPAD_UP)
                await("Up returns to sheet Close") { focus("Close $kind") }
                key(KeyEvent.KEYCODE_BACK)
                await("Back restores More directly") { node("Close $kind") == null && focus("More") }
                assertEquals("Opening $kind leaves the detail controls in place", before, rect("More"))
            }
        } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
    }
}
