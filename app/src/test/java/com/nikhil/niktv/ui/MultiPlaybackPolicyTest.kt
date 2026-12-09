package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class MultiPlaybackPolicyTest {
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
        assertNull(multiPlaybackMove(0, 4, 2, 0, -1))
        assertEquals(0, multiPlaybackMove(0, 4, 2, -1, 0))
        assertEquals(1, multiPlaybackMove(0, 4, 2, 1, 0))
        assertEquals(3, multiPlaybackMove(1, 4, 2, 0, 1))
        assertEquals(1, multiPlaybackMove(3, 4, 2, 0, -1))
        assertEquals(3, multiPlaybackMove(3, 4, 2, 1, 0))
        assertEquals(3, multiPlaybackMove(3, 4, 2, 0, 1))
    }
    @Test fun incompleteRowsRemainReachableAndDoNotFocusMissingTiles() {
        assertEquals(2, multiPlaybackMove(0, 3, 2, 0, 1))
        assertEquals(1, multiPlaybackMove(1, 3, 2, 0, 1))
        assertEquals(2, multiPlaybackMove(2, 3, 2, 1, 0))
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
        org.junit.Assert.assertEquals(-.05f, selectedPaneResizeDelta(listOf(0, 3, 5), 3, false), .0001f)
    }
}
