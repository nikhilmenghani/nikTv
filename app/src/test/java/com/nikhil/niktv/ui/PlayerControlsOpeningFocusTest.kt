package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class PlayerControlsOpeningFocusTest {
    @Test fun anOpeningHandsOffOnlyOnceAfterItsTargetIsReady() {
        val entry = PlayerControlsOpeningFocus()
        entry.visibilityChanged(true, automatic = true)
        assertTrue(entry.pending)
        var requests = 0
        assertFalse(entry.enter { requests++; false })
        assertTrue("An unattached target can retry on a genuine readiness change", entry.pending)
        assertTrue(entry.enter { requests++; true })
        entry.visibilityChanged(true, automatic = true)
        assertFalse(entry.pending)
        assertFalse(entry.enter { error("Completed entry must not run again") })
        assertEquals(2, requests)
    }

    @Test fun aRealControlClaimCancelsThePendingOpeningRequest() {
        val entry = PlayerControlsOpeningFocus()
        entry.visibilityChanged(true, automatic = true)
        entry.focusChanged(true)
        assertFalse(entry.pending)
        assertFalse(entry.enter { error("Do not steal focus from Settings") })
    }

    @Test fun aModalRoundTripCannotRearmAnAlreadyClaimedOpening() {
        val entry = PlayerControlsOpeningFocus()
        entry.visibilityChanged(true, automatic = true)
        entry.focusChanged(true)
        entry.focusChanged(false)
        entry.cancel() // Entry is blocked while the child window owns input.
        entry.visibilityChanged(true, automatic = true)
        assertFalse(entry.pending)
        assertFalse(entry.enter { error("Returning from a picker must retain its origin") })
    }

    @Test fun hidingThenReopeningStartsANewHandoff() {
        val entry = PlayerControlsOpeningFocus()
        entry.visibilityChanged(true, automatic = true)
        entry.focusChanged(true)
        entry.visibilityChanged(false, automatic = true)
        assertFalse(entry.pending)
        assertFalse(entry.enter { error("Hidden controls must not receive focus") })
        entry.visibilityChanged(true, automatic = true)
        assertTrue(entry.pending)
        assertTrue(entry.enter { true })
    }

    @Test fun embeddedBrowsingNeverRequestsPlayUntilTheVideoActuallyOwnsEntry() {
        val entry = PlayerControlsOpeningFocus()
        entry.visibilityChanged(true, automatic = false)
        assertFalse(entry.pending)
        assertFalse(entry.enter { error("The channel list owns embedded startup focus") })
        entry.requestFromVideo()
        assertTrue(entry.enter { true })
        entry.focusChanged(true)
        entry.requestFromVideo()
        assertFalse("An existing control is never displaced", entry.pending)
    }

    @Test fun aSynchronousControlClaimSurvivesAFalsePlatformReturn() {
        val entry = PlayerControlsOpeningFocus()
        entry.visibilityChanged(true, automatic = true)
        assertTrue(entry.enter { entry.focusChanged(true); false })
        entry.focusChanged(false)
        entry.visibilityChanged(true, automatic = true)
        assertFalse(entry.pending)
    }

    @Test fun blockedOrCancelledWorkCannotRequestFocus() {
        val entry = PlayerControlsOpeningFocus()
        entry.visibilityChanged(true, automatic = true)
        assertFalse(entry.enter(allowed = false) { error("A child window blocks opening focus") })
        entry.cancel()
        entry.visibilityChanged(true, automatic = true)
        assertFalse(entry.pending)
        assertFalse(entry.enter { error("A cancelled opening cannot be automatically rearmed") })
    }
}
