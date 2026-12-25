package com.nikhil.niktv.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlayingMedia
import com.nikhil.niktv.model.PortalCatalogPage
import org.junit.Assert.*
import org.junit.Test

class MultiPlaybackPolicyTest {
    @Test fun gesturesUseOnlyNeighboursOfCurrentPaneWithoutDuplicatingOpenChannels() {
        val channels = List(5) { MediaItem("id-$it", "Channel $it", null, null, portalCategoryId = "sport") }
        val live = PlayingMedia(channels[2], "", CatalogType.LIVE_TV)
        val browse = MultiPlaybackBrowseState()
        assertEquals(null to null, browse.neighbours(live, emptySet()))
        browse.pages["sport" to 2] = PortalCatalogPage(channels.takeLast(2), 2, false)
        browse.pages["news" to 1] = PortalCatalogPage(listOf(channels.first()), 1, false)
        browse.pages["sport" to 1] = PortalCatalogPage(channels.take(3), 1, true)
        val inUse = setOf("id-1", "id-3")
        assertEquals(channels[0] to channels[4], browse.neighbours(live, inUse))
        assertEquals(channels[3] to channels[1], browse.neighbours(live.copy(episodeQueue = channels.reversed(),
            catalogType = CatalogType.SERIES), inUse))
        assertEquals(null to null, browse.neighbours(live.copy(offlinePlayback = true), emptySet()))
    }

    @Test fun fullscreenPinchAndPanAreBoundedAndTemporary() {
        val view = MultiPlaybackFullscreen()
        val size = IntSize(640, 360)
        view.transform(5f, Offset(900f, -800f), size)
        assertEquals(3f, view.scale)
        assertEquals(Offset(640f, -360f), view.pan)
        view.transform(.1f, Offset(50f, 90f), size)
        assertEquals(1f, view.scale)
        assertEquals(Offset.Zero, view.pan)
        view.transform(2f, Offset(50f, 90f), size)
        view.quickFit(VideoResizeMode.FILL)
        assertEquals(1f, view.scale)
        assertEquals(Offset.Zero, view.pan)
        assertEquals(VideoResizeMode.FILL, view.size(VideoResizeMode.FIT))
        assertEquals(VideoResizeMode.FIT, MultiPlaybackFullscreen().size(VideoResizeMode.FIT))
    }

    private val mb = 1024L * 1024
    @Test fun hardwareAndLowRamLimitsBothApply() {
        assertEquals(4, multiPlaybackCapacity(false, 16))
        assertEquals(2, multiPlaybackCapacity(true, 16))
        assertEquals(1, multiPlaybackCapacity(false, 1))
        assertEquals(1, multiPlaybackCapacity(false, 0))
        assertEquals(2, multiPlaybackCapacity(false, 16, 2L * 1024 * mb))
        assertEquals(4, multiPlaybackCapacity(false, 16, 4L * 1024 * mb))
    }
    @Test fun pendingSlotsCountAgainstTheMaximum() {
        assertNotNull(multiPlaybackAdmission(4, 4, 2048*mb, 64*mb, 128*mb, false))
        assertNull(multiPlaybackAdmission(3, 4, 2048*mb, 64*mb, 128*mb, false))
    }
    @Test fun protectSystemMemoryReserveAndJavaHeapSeparately() {
        assertNotNull(multiPlaybackAdmission(1, 4, 190*mb, 64*mb, 128*mb, false))
        assertNotNull(multiPlaybackAdmission(1, 4, 1024*mb, 64*mb, 20*mb, false))
        assertNotNull(multiPlaybackAdmission(1, 4, 1024*mb, 64*mb, 128*mb, true))
        assertNotNull(multiPlaybackAdmission(1, 4, 270*mb, 256*mb, 128*mb, false))
    }
    @Test fun repeatedOkAndRetryNeverDuplicatePendingRequests() {
        var now = 0L
        val gate = MultiPlaybackRequestGate { now }
        assertTrue(gate.begin(1)); assertFalse(gate.begin(1))
        now = 10_000; assertFalse(gate.begin(1))
        gate.finish(1); assertTrue(gate.begin(1))
    }
    @Test fun rapidCompletedRetriesAreThrottledButNewChannelsAreIndependent() {
        var now = 0L
        val gate = MultiPlaybackRequestGate { now }
        assertTrue(gate.begin(1)); gate.finish(1)
        assertFalse(gate.begin(1)); assertTrue(gate.begin(2))
        now = 1999; assertFalse(gate.begin(1))
        now = 2000; assertTrue(gate.begin(1))
    }
    @Test fun cancellationReleasesThePendingReservation() {
        var now = 0L
        val gate = MultiPlaybackRequestGate { now }
        assertTrue(gate.begin(1)); gate.finish(1)
        now = 3000; assertTrue(gate.begin(1))
    }
    @Test fun dpadHasNoWrapAndCanLeaveFirstAndLastRows() {
        val panes = multiPlaybackPanes(1920, 1080, 4, .5f)
        assertNull(multiPlaybackMove(panes, 0, 0, -1))
        assertNull(multiPlaybackMove(panes, 0, -1, 0))
        assertEquals(1, multiPlaybackMove(panes, 0, 1, 0))
        assertEquals(3, multiPlaybackMove(panes, 1, 0, 1))
        assertEquals(1, multiPlaybackMove(panes, 3, 0, -1))
        assertNull(multiPlaybackMove(panes, 3, 1, 0))
        assertNull(multiPlaybackMove(panes, 3, 0, 1))
    }
    @Test fun threeStreamsUseTheWholeLeftSideAndBothRightNeighbors() {
        val panes = multiPlaybackPanes(2400, 1080, 3, .5f)
        assertEquals(1080, panes.first().height)
        assertEquals(960, panes.last().width)
        assertEquals(1, multiPlaybackMove(panes, 0, 1, 0))
        assertEquals(2, multiPlaybackMove(panes, 1, 0, 1))
        assertEquals(0, multiPlaybackMove(panes, 2, -1, 0))
        assertEquals(1, multiPlaybackMove(panes, 2, 0, -1))
        assertNull(multiPlaybackMove(panes, 0, 0, 1))
    }
    @Test fun portraitUsesTheFullWidthWithVerticalNavigation() {
        val panes = multiPlaybackPanes(1080, 2400, 4, .5f)
        panes.forEachIndexed { index, pane ->
            assertEquals(1080, pane.width)
            assertEquals(600, pane.height)
            assertNull(multiPlaybackMove(panes, index, 1, 0))
            assertEquals((index + 1).takeIf { it < 4 }, multiPlaybackMove(panes, index, 0, 1))
            assertEquals((index - 1).takeIf { it >= 0 }, multiPlaybackMove(panes, index, 0, -1))
        }
    }
    @Test fun paneBoundsCoverEveryPixelWithoutOverlapsAfterResize() {
        for ((w, h) in listOf(1081 to 2401, 2401 to 1081, 1280 to 720, 1280 to 800, 601 to 601)) {
            for (count in 1..4) for (ratio in listOf(.25f, .5f, .65f, .75f)) {
                val panes = multiPlaybackPanes(w, h, count, ratio)
                assertEquals(count, panes.size)
                assertEquals(w * h, panes.sumOf { it.width * it.height })
                panes.forEachIndexed { i, pane ->
                    assertTrue(pane.left >= 0 && pane.top >= 0 && pane.right <= w && pane.bottom <= h)
                    assertTrue(pane.width > 0 && pane.height > 0)
                    assertFalse(panes.take(i).any { it.overlaps(pane) })
                }
            }
        }
    }
    @Test fun threePaneResizingHasNoDeadStepsOnWideScreens() {
        for (width in listOf(1920, 2400, 3200)) {
            val sizes = (25..75 step 5).map { multiPlaybackPanes(width, 1080, 3, it / 100f).first().width }
            assertEquals(width / 4, sizes.first())
            assertEquals(width * 3 / 4, sizes.last())
            assertTrue(sizes.zipWithNext().all { (a, b) -> a < b })
        }
    }
    @Test fun modeLimitsAreIndependent() {
        assertEquals(4, MultiPlaybackMode.LIVE_GRID.maximum)
        assertEquals(2, MultiPlaybackMode.SPLIT.maximum)
    }
    @org.junit.Test fun resizeFollowsPhysicalSelectedPaneAfterSwapAndRemoval() {
        org.junit.Assert.assertEquals(.05f, selectedPaneResizeDelta(listOf(0, 1), 0, false), .0001f)
        org.junit.Assert.assertEquals(-.05f, selectedPaneResizeDelta(listOf(0, 1), 1, false), .0001f)
        org.junit.Assert.assertEquals(.05f, selectedPaneResizeDelta(listOf(0, 1), 1, true), .0001f)
        org.junit.Assert.assertEquals(-.05f, selectedPaneResizeDelta(listOf(0, 1), 0, true), .0001f)
        assertEquals(-.05f, selectedPaneResizeDelta(listOf(0, 3, 5), 3, false), .0001f)
        assertEquals(-.05f, selectedPaneResizeDelta(listOf(0, 3, 5), 5, false), .0001f)
        assertEquals(-.05f, selectedPaneResizeDelta(listOf(0, 1, 2, 3), 2, false, stacked = true), .0001f)
    }
}
