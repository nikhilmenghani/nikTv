package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.components.*
import com.nikhil.niktv.model.LiveProgramme
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import kotlin.math.roundToInt
import org.junit.Test

class CompactLiveProgrammeDeviceTest {
    @Test fun longProgrammeFitsCompactCardsAndReorderMatchesTabs() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        fun node(text: String): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                n ?: return null
                if (n.text?.toString() == text || n.contentDescription?.toString() == text) return n
                for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
                return null
            }
            return find(ins.uiAutomation.rootInActiveWindow)
        }
        fun switchChecked(): Boolean? {
            var n = node("Modern cards")
            while (n != null && !n.isCheckable) n = n.parent
            return n?.isChecked
        }
        fun bounds(label: String, clickable: Boolean = false): Rect {
            var n = requireNotNull(node(label)) { label }
            if (clickable) while (!n.isClickable) n = requireNotNull(n.parent)
            return Rect().also(n::getBoundsInScreen)
        }
        fun await(message: String, check: () -> Boolean) {
            val until = android.os.SystemClock.uptimeMillis() + 8_000
            while (android.os.SystemClock.uptimeMillis() < until) { if (check()) return; Thread.sleep(30) }
            fail(message)
        }
        assertNull(liveTileRemainingText(null, 0))
        assertEquals("Ending", liveTileRemainingText(0, 0))
        assertEquals("1 min left", liveTileRemainingText(1, 0))
        assertEquals("10 min left", liveTileRemainingText(600_000, 0))
        assertEquals("1h 5m left", liveTileRemainingText(65 * 60_000L, 0))
        assertEquals("2d 3h left", liveTileRemainingText((2 * 1440 + 180) * 60_000L, 0))
        val title = "The Wind That Shakes the Barley (2006) — Restored Edition"
        var tvChannelHeight = 0
        val now = System.currentTimeMillis()
        for ((tv, font, phone) in listOf(Triple(true, 1f, false), Triple(false, 1f, false),
            Triple(false, 1.3f, false), Triple(false, 1f, true), Triple(false, 1.3f, true))) {
            val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            val hasProgramme = mutableStateOf(false)
            val clock = mutableLongStateOf(now)
            val first = FocusRequester()
            val design = FocusRequester()
            var focused = -1
            try {
                ins.setInTouchMode(false)
                LiveChannelCardStyle.set(context, true)
                ins.runOnMainSync { host.setContent {
                    val config = Configuration(LocalConfiguration.current).apply {
                        screenWidthDp = if (phone) 390 else 960
                        screenHeightDp = if (phone) 840 else if (tv) 540 else 400; fontScale = font
                    }
                    CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(2f, font)) {
                        MaterialTheme(colorScheme = NikColors) {
                            Column(Modifier.width((if (tv) 218 else if (phone) 360 else 280).dp).padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiveChannelCardDesignSwitch(rememberModernLiveChannelCards(), Modifier.focusRequester(design)) {
                                    LiveChannelCardStyle.set(context, it)
                                }
                                Row {
                                    LiveChannelViewTab("Arrange pinned channels", false, Modifier, Icons.Default.SwapVert) {}
                                    LiveChannelViewTab("All", true, Modifier) {}
                                }
                                repeat(2) { index ->
                                    ModernLiveChannelTile(MediaItem("layout-$index", if (index == 0) "DC (4K)" else "Second channel", null, null,
                                        liveProgramme = if (index == 0 && hasProgramme.value) LiveProgramme(title, now - 600_000, now + 600_000) else null),
                                        onRefreshProgramme = {}, categoryTitle = "Movies", guideNow = clock.longValue, programmeLoading = false,
                                        programmeWaitingUntil = null, programmeStatusNow = now, showQualityBadge = true,
                                        isFavorite = false, onFavorite = {}, isPinned = index == 0, onTogglePin = {}, onClick = {},
                                        isTv = tv, compact = true, onFocusChange = { if (it) focused = index },
                                        modifier = if (index == 0) Modifier.focusRequester(first) else Modifier)
                                }
                            }
                        }
                    }
                } }
                await("Cards attached") { node("DC") != null }
                val before = UiGeometrySettler.stableBounds(ins, host, { bounds("DC", true) })
                val nameOnlyCard = bounds("Second channel", true)
                assertTrue("Channel without programme stays inside its content inset",
                    bounds("Second channel").top > nameOnlyCard.top && bounds("Second channel").bottom < nameOnlyCard.bottom)
                assertEquals("Compact card height", (128 * font).roundToInt(), before.height())
                assertEquals("No-guide card uses the same height", before.height(), nameOnlyCard.height())
                assertEquals(bounds("All", true).height(), bounds("Arrange pinned channels", true).height())
                ins.runOnMainSync { hasProgramme.value = true }
                await("Programme arrives") { node(title) != null }
                val after = UiGeometrySettler.stableBounds(ins, host, { bounds("DC", true) })
                assertEquals("Guide arrival preserves geometry", before, after)
                val programme = bounds(title)
                assertTrue("Text respects the same 10dp inset as the sides", bounds("DC").top >= after.top + 20)
                val schedule = bounds("10 min left")
                assertTrue("Time shares the lower title line instead of narrowing the channel title", schedule.top > programme.top)
                assertTrue("Channel remains above remaining time", bounds("DC").bottom <= schedule.top)
                assertTrue("Schedule is not vertically clipped: tv=$tv font=$font phone=$phone schedule=$schedule card=$after", schedule.height() >= 17 * font)
                assertTrue("Schedule stays above the edge progress", schedule.bottom <= after.bottom - 12)
                assertEquals("Timing is right aligned to the content inset", after.right - 20, schedule.right)
                val track = bounds("Programme progress")
                assertEquals("Progress follows the bottom edge inside the focus border", after.bottom - 6, track.bottom)
                assertEquals("Progress spans the card edge", after.right - 6, track.right)
                assertTrue("Timing never overlaps progress", schedule.bottom <= track.top - 4)
                NavigationAuditEvidence.capture("balanced-programme-$tv-$font-$phone")
                if (!phone) assertTrue("Long programme uses the spare second line", programme.height() >= 40 * font)
                assertEquals("Programme uses the full card width", after.width() - 40, programme.width())
                if (font == 1f && !phone) {
                    val channelHeight = bounds("DC").height()
                    if (tv) tvChannelHeight = channelHeight
                    else assertTrue("Narrow TV cards use smaller lettering than wider tablet cards",
                        tvChannelHeight in (channelHeight * .8f).toInt()..(channelHeight * .95f).toInt())
                }
                assertTrue("Programme fits above the progress track", programme.bottom < after.bottom - 10)
                assertTrue("Quality badge stays in the header", bounds("4K").bottom <= programme.top + 1)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                ins.runOnMainSync { first.requestFocus() }
                await("First card focused") { focused == 0 }
                assertEquals("Focus does not resize the card", after, bounds("DC", true))
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reaches the next channel") { focused == 1 }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                await("Up restores the programme card") { focused == 0 }
                ins.waitForIdleSync()
                ins.runOnMainSync { clock.longValue = now + 60_000 }
                await("Remaining time advances on the local clock") { node("9 min left") != null }
                assertEquals("Local time updates do not resize cards", after, bounds("DC", true))
                assertEquals("Clock does not move D-pad focus", 0, focused)
                NavigationAuditEvidence.capture("compact-programme-$tv-$font-$phone")
                ins.runOnMainSync { design.requestFocus() }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Switch selects and renders classic cards") { !LiveChannelCardStyle.modern.value && switchChecked() == false }
                assertFalse(context.getSharedPreferences("live_channel_design", 0).getBoolean("modern_cards", true))
                ins.waitForIdleSync()
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Switch restores and renders modern style") { LiveChannelCardStyle.modern.value && switchChecked() == true }
                ins.waitForIdleSync()
                assertEquals("Switch restores modern card height", after.height(), bounds(title, true).height())
            } finally { ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true) }
        }
    }
}
