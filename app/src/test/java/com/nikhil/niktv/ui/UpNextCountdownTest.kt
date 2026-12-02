package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class UpNextCountdownTest {
    @Test fun seekingIntoFinalThirtySecondsImmediatelyStartsAtActualRemainingTime() {
        assertNull(upNextRemainingSeconds(60_000, 120_000, true))
        assertEquals(30, upNextRemainingSeconds(90_000, 120_000, true))
        assertEquals(24, upNextRemainingSeconds(96_500, 120_000, true))
        assertEquals(4, upNextRemainingSeconds(116_000, 120_000, true))
    }
    @Test fun seekingBackOutOrLosingDurationClearsCountdown() {
        assertNull(upNextRemainingSeconds(89_999, 120_000, true))
        assertNull(upNextRemainingSeconds(119_000, 0, true))
        assertNull(upNextRemainingSeconds(119_000, 120_000, false))
        assertEquals(0, upNextRemainingSeconds(121_000, 120_000, true))
    }
    @Test fun visibleControlsAndTheirAnimationsNeverHideEligibleCountdown() {
        assertEquals(UpNextPromptMode.COMPACT, upNextPromptMode(true, true, false))
        assertEquals(UpNextPromptMode.COMPACT, upNextPromptMode(true, false, true))
        assertEquals(UpNextPromptMode.FULL, upNextPromptMode(true, false, false))
        assertEquals(UpNextPromptMode.HIDDEN, upNextPromptMode(false, true, false))
    }
}
