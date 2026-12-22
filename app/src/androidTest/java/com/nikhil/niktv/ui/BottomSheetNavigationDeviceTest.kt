package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Production sheet hosts and selectors; isolated data, no provider requests. */
class BottomSheetNavigationDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val focusEvents = CopyOnWriteArrayList<String>()

    private fun node(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null || !n.refresh()) return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(ins.uiAutomation.rootInActiveWindow)
    }
    private fun focused(label: String): Boolean {
        var n = node(label)
        while (n != null) {
            if (n.isFocused) return true
            n = n.parent
        }
        return false
    }
    private fun await(message: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < end) { if (check()) return; SystemClock.sleep(40) }
        NavigationAuditEvidence.capture("bottom-sheet-failure-$message")
        fail(message)
    }
    private fun key(code: Int) { ins.sendKeyDownUpSync(code); ins.waitForIdleSync() }
    private fun focusedSeason(): Int? {
        if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
        fun find(n: AccessibilityNodeInfo?): Int? {
            n ?: return null
            val label = n.text?.toString() ?: n.contentDescription?.toString().orEmpty()
            Regex("^Season ([0-9]+)$").matchEntire(label)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
            repeat(n.childCount) { find(n.getChild(it))?.let { season -> return season } }
            return null
        }
        return find(ins.uiAutomation.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT))
    }
    private fun bounds(label: String) = Rect().also { checkNotNull(node(label)).getBoundsInScreen(it) }
    private fun fixture(content: @Composable () -> Unit, test: () -> Unit) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { content() } } }
            test()
        } finally { ins.runOnMainSync { host.finish() } }
    }

    @Test fun easySeasonHeaderDismissAndReopenRestoreFocus() = fixture({
        val origin = remember { FocusRequester() }
        CompositionLocalProvider(LocalViewerLayout provides com.nikhil.niktv.data.ViewerLayout.EASY) {
            Column(Modifier.fillMaxSize().padding(16.dp).initialFocusEntry(origin)) {
                Box(Modifier.focusRequester(origin)) {
                    com.nikhil.niktv.discovery.EasySeasonPicker(listOf(1, 2), 2, mapOf(2 to 10)) {}
                }
            }
        }
    }) {
        await("Season trigger receives entry") { focused("Season 2") }
        repeat(2) { pass ->
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected season owns initial focus") { node("Choose season") != null && focused("Season 2") }
            await("Close shares title row after the entrance animation") {
                val header = bounds("Choose season")
                val close = bounds("Close season picker")
                close.left >= header.right && header.centerY() in close.top..close.bottom
            }
            assertNotNull("Easy mode spells out Close", node("Close"))
            NavigationAuditEvidence.capture("amoled-easy-season")
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up reaches first option") { focused("Season 1") }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("Up reaches header Close") { focused("Close season picker") }
            if (pass == 0) {
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                await("Down reenters first season") { focused("Season 1") }
                key(KeyEvent.KEYCODE_BACK)
            } else key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Dismiss restores the original trigger") { node("Choose season") == null && focused("Season 2") }
        }
    }

    @Test fun seasonSheetEntersSelectedSeasonScrollsWithoutDraggingAndReturnsDirectly() = fixture({
        val origin = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().padding(16.dp).initialFocusEntry(origin)) {
            NikTvSecondaryActionButton({}, Modifier.onFocusChanged { if (it.isFocused) focusEvents.add("unrelated") }) { Text("Unrelated page action") }
            SeriesSeasonDropdown((1..25).toList(), 17, origin, choose = {}, refresh = {})
        }
    }) {
        await("Season trigger receives page entry") { focused("Season 17") }
        focusEvents.clear()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("A season sheet opens directly on the selected season") { node("Choose season") != null && focused("Season 17") }
        SystemClock.sleep(400) // Let the entrance animation finish before measuring its fixed header.
        val header = bounds("Choose season")
        NavigationAuditEvidence.capture("bottom-sheet-season-grid-selected")
        fun cardBounds(label: String): Rect {
            var n = checkNotNull(node(label))
            while (!n.isClickable && n.parent != null) n = n.parent
            return Rect().also { n.getBoundsInScreen(it) }
        }
        val selectedBounds = cardBounds("Season 17")
        val horizontal = node("Season 18") != null && selectedBounds.top == cardBounds("Season 18").top
        key(if (horizontal) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN)
        await("The adjacent season remains reachable in the measured layout") { focused("Season 18") }
        assertEquals("Season cards have equal width", selectedBounds.width(), cardBounds("Season 18").width())
        key(if (horizontal) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_UP)
        await("Reverse navigation returns to selected season") { focused("Season 17") }
        var steps = 0
        while (!focused("Refresh seasons") && steps++ < 26) {
            val previous = focusedSeason()
            assertNotNull("A season keeps focus until Refresh is reached", previous)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down advances through the season rows") {
                focused("Refresh seasons") || focusedSeason()?.let { it != previous } == true
            }
            assertEquals("Focus scrolling must not drag the sheet", header, bounds("Choose season"))
        }
        assertTrue("Refresh seasons remains reachable after the final row", focused("Refresh seasons"))
        NavigationAuditEvidence.capture("bottom-sheet-season-last")
        key(KeyEvent.KEYCODE_BACK)
        await("Back returns directly to the season trigger") { node("Choose season") == null && focused("Season 17") }
        assertFalse("The page's first action must never flash focus", focusEvents.contains("unrelated"))
    }

    @Test fun nineSeasonsUseProgressiveRowsAndSelectionReturnsToOrigin() {
        var selected by mutableStateOf(5)
        fixture({
            val origin = remember { FocusRequester() }
            Column(Modifier.fillMaxSize().padding(16.dp).initialFocusEntry(origin)) {
                SeriesSeasonDropdown((1..9).toList(), selected, origin, choose = { selected = it })
            }
        }) {
            await("Season five trigger focused") { focused("Season 5") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected grid season focused") { node("Choose season") != null && focused("Season 5") }
            SystemClock.sleep(400)
            val horizontal = node("Season 6") != null && bounds("Season 5").top == bounds("Season 6").top
            NavigationAuditEvidence.capture("bottom-sheet-season-nine-grid")
            key(if (horizontal) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN)
            await("Adjacent season is reachable") { focused("Season 6") }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Choosing a season restores directly to the updated trigger") {
                node("Choose season") == null && selected == 6 && focused("Season 6")
            }
        }
    }

    @Test fun nestedBackUpdatesContentWithoutHidingTheSurvivingSheet() = fixture({
        var open by remember { mutableStateOf(false) }
        var nested by remember { mutableStateOf(false) }
        val origin = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().padding(16.dp).initialFocusEntry(origin)) {
            NikTvSecondaryActionButton({ open = true }, Modifier.focusRequester(origin)) { Text("Sheet origin") }
            if (open) NikContentSheet(onDismissRequest = { if (nested) nested = false else open = false }) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(if (nested) "Nested choices" else "Sheet choices")
                    NikTvSecondaryActionButton({ nested = true }) { Text("Open nested choices") }
                    NikTvSecondaryActionButton({ open = false }) { Text("Finish nested sheet") }
                }
            }
        }
    }) {
        await("Origin has focus") { focused("Sheet origin") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Sheet opens") { focused("Open nested choices") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Nested content opens") { node("Nested choices") != null }
        key(KeyEvent.KEYCODE_BACK)
        await("First Back unwinds nested content without hiding the sheet") { node("Sheet choices") != null && focused("Open nested choices") }
        SystemClock.sleep(500)
        assertTrue("The surviving sheet must still be visible", bounds("Sheet choices").height() > 0)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        await("Navigation still works after nested Back") { focused("Finish nested sheet") }
        key(KeyEvent.KEYCODE_BACK)
        await("Second Back closes onto the original control") { node("Sheet choices") == null && focused("Sheet origin") }
    }

    @Test fun lazyChoiceSheetKeepsFooterVisibleAndSelectedEntryReachable() = fixture({
        var open by remember { mutableStateOf(false) }
        val origin = remember { FocusRequester() }
        val selected = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().padding(16.dp).initialFocusEntry(origin)) {
            NikTvSecondaryActionButton({ open = true }, Modifier.focusRequester(origin)) { Text("Choice origin") }
            if (open) NikChoiceSheet(onDismissRequest = { open = false },
                modifier = Modifier.initialFocusEntry(selected), title = { Text("Audio choices") }, scrollBody = false,
                text = {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), state = rememberLazyListState(17)) {
                        itemsIndexed((0..35).toList(), key = { _, n -> n }) { _, n ->
                            NikTvSecondaryActionButton({}, Modifier.fillMaxWidth()
                                .then(if (n == 17) Modifier.focusRequester(selected) else Modifier)) { Text("Track $n") }
                        }
                    }
                }, confirmButton = { NikTvSecondaryActionButton({ open = false }) { Text("Done choosing") } })
        }
    }) {
        await("Choice origin focused") { focused("Choice origin") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Selected lazy row is the first focus target") { focused("Track 17") }
        SystemClock.sleep(400)
        val footer = bounds("Done choosing")
        for (n in 18..23) {
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Lazy sheet reaches Track $n") { focused("Track $n") }
            assertEquals("The footer stays visible while the body scrolls", footer, bounds("Done choosing"))
        }
        NavigationAuditEvidence.capture("bottom-sheet-choice-scrolled")
        key(KeyEvent.KEYCODE_BACK)
        await("Choice Back restores origin") { focused("Choice origin") && node("Audio choices") == null }
    }

    @Test fun longDescriptionEntersCloseAndDpadScrollKeepsItsActionsFixed() = fixture({
        var open by remember { mutableStateOf(false) }
        val origin = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().padding(16.dp).initialFocusEntry(origin)) {
            NikTvSecondaryActionButton({ open = true }, Modifier.focusRequester(origin)) { Text("Description origin") }
            if (open) com.nikhil.niktv.discovery.components.FullDescriptionDialog("Story details",
                (1..70).joinToString("\n\n") { "Paragraph $it. A long description remains readable while its sheet header and Close action stay in place." },
                dismiss = { open = false })
        }
    }) {
        await("Description origin focused") { focused("Description origin") }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Description opens with Close selected") { node("Story details") != null && focused("Close") }
        SystemClock.sleep(400)
        val title = bounds("Story details")
        val close = bounds("Close")
        key(KeyEvent.KEYCODE_DPAD_UP)
        await("Up enters the scrollable description") { focused("Description") }
        repeat(4) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("Only the description scrolls", title, bounds("Story details"))
        assertEquals("Close remains in its original position", close, bounds("Close"))
        NavigationAuditEvidence.capture("bottom-sheet-description-scroll")
        key(KeyEvent.KEYCODE_BACK)
        await("Description Back returns directly to its trigger") { node("Story details") == null && focused("Description origin") }
    }
}
